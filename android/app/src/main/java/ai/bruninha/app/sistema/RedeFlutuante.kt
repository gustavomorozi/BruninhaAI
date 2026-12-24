package ai.bruninha.app.sistema

import ai.bruninha.app.AppBruninha
import ai.bruninha.app.TelaInicial
import ai.bruninha.app.dados.GuardaTela
import ai.bruninha.app.dados.LugarRede
import ai.bruninha.app.nucleo.Conversa
import ai.bruninha.app.nucleo.EstadoTela
import ai.bruninha.app.nucleo.Fase
import ai.bruninha.app.ui.RedeSobreposta
import ai.bruninha.app.ui.pretoDaChamada
import ai.bruninha.app.ui.TemaBruninha
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive

/**
 * Mostra a rede por cima do aplicativo aberto quando a assistente trabalha sem nenhuma tela dela à vista: quem
 * chamou pelo nome vê que foi ouvido. Não recebe o teclado, e o resto da tela continua funcionando.
 * Sobre a tela bloqueada o Android não mostra janelas assim. Tudo na thread principal.
 */
class RedeFlutuante(private val app: AppBruninha, private val telas: StateFlow<Int>) {
    private class Janela(val vista: ComposeView, val dono: Dono, val relogio: Relogio, val gerente: WindowManager, val p: LayoutParams)

    private class Dono : SavedStateRegistryOwner {
        private val ciclo = LifecycleRegistry(this)
        private val guardado = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = ciclo
        override val savedStateRegistry get() = guardado.savedStateRegistry

        init {
            guardado.performRestore(null)
            ciclo.currentState = Lifecycle.State.RESUMED
        }

        fun acabar() {
            ciclo.currentState = Lifecycle.State.DESTROYED
        }
    }

    /**
     * Aparelhos Samsung param as animações de quem está em segundo plano, e esta janela nasce justamente assim: com o
     * relógio de quadros do Android, ela ficaria congelada no primeiro. Aqui o relógio é nosso, na thread principal.
     */
    private class Relogio(vista: ComposeView) {
        private val quadros = BroadcastFrameClock()
        private val escopo = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main + quadros)
        private val desenho = Recomposer(escopo.coroutineContext)

        init {
            vista.setParentCompositionContext(desenho)
            escopo.launch(start = CoroutineStart.UNDISPATCHED) { desenho.runRecomposeAndApplyChanges() }
            escopo.launch(Dispatchers.Main) {
                while (isActive) {
                    if (quadros.hasAwaiters) quadros.sendFrame(System.nanoTime())
                    delay(QUADRO_MS)
                }
            }
        }

        fun parar() {
            desenho.cancel()
            escopo.cancel()
        }
    }

    private var janela: Janela? = null
    /** Só a conversa que começou depois de a rede aparecer: a tela é de outro aplicativo. */
    private var desde = -1L

    fun observar() {
        val assistente = app.assistente
        app.escopo.launch {
            combine(assistente.estado, telas, app.guarda.ajustes) { e, abertas, a ->
                when {
                    abertas > 0 || !a.redeFlutuante -> Vez.ESCONDER
                    e.fase != Fase.ESPERA -> Vez.MOSTRAR
                    e.cumprido -> Vez.SAIR
                    else -> Vez.DESPEDIR
                }
            }.distinctUntilChanged().collectLatest { vez ->
                when (vez) {
                    Vez.MOSTRAR -> mostrar()
                    Vez.ESCONDER -> esconder()
                    Vez.SAIR -> {
                        delay(Conversa.CUMPRIDO_MS)
                        esconder()
                    }
                    Vez.DESPEDIR -> {
                        delay(DESPEDIDA_MS) // tempo de ler o fim da resposta
                        esconder()
                    }
                }
            }
        }
    }

    private enum class Vez { MOSTRAR, SAIR, DESPEDIR, ESCONDER }

    private fun visiveis(e: EstadoTela) = e.copy(mensagens = e.mensagens.filter { it.id > desde })

    private fun mostrar() {
        if (janela != null || !Settings.canDrawOverlays(app)) return
        val contexto: Context = if (Build.VERSION.SDK_INT >= 30) {
            val tela = app.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            app.createDisplayContext(tela).createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else {
            app
        }
        val gerente = contexto.getSystemService(WindowManager::class.java)
        val opcoes = GuardaTela.de(app).ajustes.value
        val medidas = contexto.resources.displayMetrics
        val p = LayoutParams(
            minOf(medidas.widthPixels, (LARGURA * medidas.density).roundToInt()),
            LayoutParams.WRAP_CONTENT,
            LayoutParams.TYPE_APPLICATION_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_HARDWARE_ACCELERATED or LayoutParams.FLAG_DIM_BEHIND,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL or when (opcoes.lugar) {
                LugarRede.EM_CIMA -> Gravity.TOP
                LugarRede.NO_MEIO -> Gravity.CENTER_VERTICAL
                LugarRede.EMBAIXO -> Gravity.BOTTOM
            }
            // Escurece a tela inteira, e o aplicativo de baixo continua aceitando o toque.
            dimAmount = pretoDaChamada(app.guarda.ajustes.value.transparencia)
            windowAnimations = android.R.style.Animation_Toast
        }
        // Com o pedido dito junto com o nome, a pergunta já entrou na conversa.
        val estado = app.assistente.estado
        val ultima = estado.value.mensagens.lastOrNull()?.id ?: -1L
        desde = if (estado.value.fase == Fase.PENSANDO) ultima - 1 else ultima
        val dono = Dono()
        val vista = ComposeView(contexto).apply {
            setViewTreeLifecycleOwner(dono)
            setViewTreeSavedStateRegistryOwner(dono)
        }
        val relogio = Relogio(vista)
        vista.apply {
            setContent {
                val e by estado.collectAsStateWithLifecycle()
                val a by app.guarda.ajustes.collectAsStateWithLifecycle()
                TemaBruninha(cor = a.cor) {
                    RedeSobreposta(
                        visiveis(e), a.nome, opcoes.tamanho.orbeDp, ::tocarMicrofone, ::abrirApp,
                        aoFechar = {
                            app.assistente.parar()
                            esconder()
                        },
                        aoArrastar = ::arrastar,
                    )
                }
            }
        }
        try {
            gerente.addView(vista, p)
            janela = Janela(vista, dono, relogio, gerente, p)
        } catch (_: Exception) {
            relogio.parar()
            dono.acabar() // permissão tirada agora há pouco
        }
    }

    private fun esconder() {
        val j = janela ?: return
        janela = null
        runCatching { j.gerente.removeView(j.vista) }
        j.relogio.parar()
        j.dono.acabar()
    }

    private fun arrastar(dy: Float) {
        val j = janela ?: return
        val livre = j.vista.resources.displayMetrics.heightPixels - j.vista.height
        val sobra = livre.coerceAtLeast(0)
        // y conta a partir da borda em que a janela está presa; no meio, a partir do centro.
        j.p.y = when (j.p.gravity and Gravity.VERTICAL_GRAVITY_MASK) {
            Gravity.TOP -> (j.p.y + dy.roundToInt()).coerceIn(0, sobra)
            Gravity.CENTER_VERTICAL -> (j.p.y + dy.roundToInt()).coerceIn(-sobra / 2, sobra / 2)
            else -> (j.p.y - dy.roundToInt()).coerceIn(0, sobra)
        }
        runCatching { j.gerente.updateViewLayout(j.vista, j.p) }
    }

    private fun tocarMicrofone() {
        // Sem a escuta pelo nome ligada, o Android só dá o microfone a uma tela aberta.
        if (EscutaService.ouvindo) return app.assistente.tocarMicrofone()
        Sistema.marcarToque()
        abrir(AssistenteActivity::class.java)
    }

    private fun abrirApp() = abrir(TelaInicial::class.java)

    private fun abrir(tela: Class<*>) {
        runCatching { app.startActivity(Intent(app, tela).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private companion object {
        const val LARGURA = 460
        const val QUADRO_MS = 16L
        const val DESPEDIDA_MS = 4_000L
    }
}
