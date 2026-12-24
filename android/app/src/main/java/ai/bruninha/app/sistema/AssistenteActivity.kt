package ai.bruninha.app.sistema

import ai.bruninha.app.AppBruninha
import ai.bruninha.app.TelaInicial
import ai.bruninha.app.nucleo.Conversa
import ai.bruninha.app.nucleo.Fase
import ai.bruninha.app.ui.PainelRapido
import ai.bruninha.app.ui.TemaBruninha
import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Painel que aparece sobre o aplicativo aberto (assistente do aparelho, bolha e atalho).
 * É aberta por outros aplicativos: nada do Intent é lido, para ninguém injetar comando.
 * Sobre a tela bloqueada (se a pessoa deixou) só atende a casa e a conversa, sem mostrar o que foi
 * dito antes; o que mexe no celular pede o desbloqueio. Chamada pelo nome com a tela bloqueada, acende a tela
 * e se fecha sozinha no fim ([mostrarChamada]).
 */
class AssistenteActivity : ComponentActivity() {
    private val app get() = application as AppBruninha
    private var ouvirPendente = false
    private var pedindoMicrofone = false
    private var desbloqueando = false
    private var indoParaOApp = false
    private var escondeAte by mutableLongStateOf(-1L)
    private var travada by mutableStateOf(false)
    /** Quando a chamada pela voz abriu esta tela; 0 = foi aberta de outro jeito. */
    private var pelaVozEm by mutableLongStateOf(0L)

    private val pedirMicrofone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { aceitou ->
        pedindoMicrofone = false
        if (aceitou) {
            ouvirPendente = true
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) ouvirSeDer()
        } else {
            Toast.makeText(
                this,
                "Sem acesso ao microfone. Libere nas configurações do aparelho, em Aplicativos.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!app.guarda.ajustes.value.primeiroUsoFeito) {
            abrirApp()
            return
        }
        @Suppress("DEPRECATION") // setShowWhenLocked só existe do Android 8.1 em diante
        if (atendeBloqueado()) window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        esconderAntigas()
        val pelaVoz = savedInstanceState == null && veioDaVoz()
        // O pedido de quem abriu antes não vale para quem abre agora.
        if (savedInstanceState == null && !pelaVoz) app.assistente.desistirDoDesbloqueio()
        // Só uma vez por abertura: girar a tela não volta a ouvir.
        ouvirPendente = savedInstanceState?.getBoolean(OUVIR) ?: (!pelaVoz && Sistema.podeOuvirSozinho(this))
        travada = bloqueado()
        pedindoMicrofone = savedInstanceState?.getBoolean(PEDINDO) ?: false
        val transparente = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(transparente, transparente)
        setContent {
            val estado by app.assistente.estado.collectAsStateWithLifecycle()
            val ajustes by app.guarda.ajustes.collectAsStateWithLifecycle()
            val cor = Color(corDoTema(ajustes.cor))
            LaunchedEffect(estado.aguardaDesbloqueio, estado.fase) {
                if (estado.aguardaDesbloqueio != null && estado.fase != Fase.PENSANDO && bloqueado()) desbloquear()
            }
            // Desbloquear com o dedo ou o rosto não avisa esta tela.
            LaunchedEffect(travada) {
                while (travada) {
                    delay(400)
                    travada = bloqueado()
                }
            }
            val falando = estado.fase != Fase.ESPERA
            LaunchedEffect(estado.cumprido) {
                if (!estado.cumprido) return@LaunchedEffect
                delay(Conversa.CUMPRIDO_MS)
                if (!desbloqueando) finish()
            }
            LaunchedEffect(pelaVozEm, falando) {
                if (pelaVozEm == 0L) return@LaunchedEffect
                // Apagar no meio da resposta calaria a assistente.
                if (falando) return@LaunchedEffect window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                delay(DESPEDIDA_MS)
                if (bloqueado() && !desbloqueando) finish()
            }
            TemaBruninha(cor = ajustes.cor) {
                PainelRapido(
                    estado = estado.copy(mensagens = estado.mensagens.filter { it.id > escondeAte && (it.bloqueada || !travada) }),
                    nome = ajustes.nome,
                    cor = cor,
                    travada = travada,
                    aoDesbloquear = ::desbloquear,
                    aoMicrofone = ::tocarMicrofone,
                    aoEnviar = { app.assistente.enviar(it) },
                    aoParar = { app.assistente.parar() },
                    aoAbrirApp = ::abrirApp,
                    aoFechar = { finish() },
                )
            }
        }
        // Toque com outra janela por cima é descartado.
        window.decorView.filterTouchesWhenObscured = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        indoParaOApp = false
        travada = bloqueado()
        esconderAntigas()
        if (veioDaVoz()) return
        app.assistente.desistirDoDesbloqueio()
        ouvirPendente = Sistema.podeOuvirSozinho(this) // o onResume vem em seguida
    }

    override fun onStart() {
        super.onStart()
        if (bloqueado() && !atendeBloqueado()) desbloquear()
    }

    override fun onResume() {
        super.onResume()
        if (bloqueado() && !atendeBloqueado()) desbloquear() else ouvirSeDer()
    }

    override fun onPause() {
        super.onPause()
        // Aqui e não no onStop: o onStop de quem fecha pode chegar depois de a próxima já estar ouvindo.
        if (isFinishing && !indoParaOApp) app.assistente.parar()
    }

    override fun onStop() {
        super.onStop()
        // Ao acender a tela, o Android pode parar e retomar a tela que acabou de abrir.
        if (pelaVozEm != 0L && SystemClock.elapsedRealtime() - pelaVozEm < ACENDENDO_MS) return
        if (isFinishing || isChangingConfigurations || desbloqueando || pedindoMicrofone) return
        app.assistente.parar()
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(OUVIR, ouvirPendente)
        outState.putBoolean(PEDINDO, pedindoMicrofone)
    }

    /** Aberta por [mostrarChamada]: a conversa já começou, só falta mostrar. */
    private fun veioDaVoz(): Boolean {
        val agora = SystemClock.elapsedRealtime()
        if (agora - chamadaEm > VALE_CHAMADA_MS) return false
        chamadaEm = NUNCA
        pelaVozEm = agora
        escondeAte = mostrarDepoisDe
        @Suppress("DEPRECATION") // setTurnScreenOn só existe do Android 8.1 em diante
        window.addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        return true
    }

    private fun bloqueado() = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun atendeBloqueado() = app.guarda.ajustes.value.casaBloqueada

    private fun esconderAntigas() {
        escondeAte = if (bloqueado()) app.assistente.estado.value.mensagens.lastOrNull()?.id ?: -1L else -1L
    }

    private fun desbloquear() {
        if (desbloqueando) return
        desbloqueando = true
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    lifecycleScope.launch {
                        // O aviso pode chegar um instante antes de o sistema se dizer desbloqueado.
                        repeat(10) { if (bloqueado()) delay(100) }
                        if (bloqueado()) desistir() else liberou()
                    }
                }

                private fun liberou() {
                    desbloqueando = false
                    travada = false
                    if (app.assistente.desbloqueou()) return
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) ouvirSeDer()
                }

                override fun onDismissCancelled() = desistir()

                override fun onDismissError() = desistir()

                private fun desistir() {
                    desbloqueando = false
                    app.assistente.desistirDoDesbloqueio()
                    if (!atendeBloqueado()) finish()
                }
            },
        )
    }

    private fun temMicrofone() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun pedir() {
        ouvirPendente = false
        pedindoMicrofone = true
        pedirMicrofone.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun ouvirSeDer() {
        if (!ouvirPendente || desbloqueando || pedindoMicrofone) return
        if (bloqueado() && !(atendeBloqueado() && temMicrofone())) return desbloquear()
        if (!temMicrofone()) return pedir()
        ouvirPendente = false
        // tocarMicrofone() encerraria uma escuta em andamento ou desistiria de um pedido já enviado.
        val fase = app.assistente.estado.value.fase
        if (fase != Fase.OUVINDO && fase != Fase.PENSANDO) app.assistente.tocarMicrofone()
    }

    private fun tocarMicrofone() {
        if (temMicrofone()) app.assistente.tocarMicrofone() else if (!pedindoMicrofone) pedir()
    }

    private fun abrirApp() {
        indoParaOApp = true // a conversa continua na tela do aplicativo
        startActivity(Intent(this, TelaInicial::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        private const val OUVIR = "ouvir"
        private const val PEDINDO = "pedindo"
        private const val DESPEDIDA_MS = 8_000L
        private const val ACENDENDO_MS = 3_000L
        private const val VALE_CHAMADA_MS = 10_000L
        private const val NUNCA = Long.MIN_VALUE / 2

        // Fica na memória deste processo, e não no Intent: outro aplicativo não consegue fingir uma chamada.
        private var chamadaEm = NUNCA
        private var mostrarDepoisDe = -1L

        /** A assistente foi chamada pelo nome com a tela bloqueada. [depoisDe]: a última mensagem de antes. */
        fun mostrarChamada(c: Context, depoisDe: Long) {
            chamadaEm = SystemClock.elapsedRealtime()
            mostrarDepoisDe = depoisDe
            runCatching { c.startActivity(Intent(c, AssistenteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}

/** "#rrggbb" em inteiro; cor inválida cai na padrão. */
internal fun corDoTema(cor: String): Int =
    runCatching { android.graphics.Color.parseColor(cor) }.getOrDefault(0xFF2F9BFF.toInt())
