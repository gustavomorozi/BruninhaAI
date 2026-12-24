package ai.bruninha.app.sistema

import ai.bruninha.app.AppBruninha
import ai.bruninha.app.TelaInicial
import ai.bruninha.app.nucleo.Fase
import ai.bruninha.app.ui.PainelRapido
import ai.bruninha.app.ui.TemaBruninha
import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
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
 * dito antes; o que mexe no celular pede o desbloqueio.
 */
class AssistenteActivity : ComponentActivity() {
    private val app get() = application as AppBruninha
    private var ouvirPendente = false
    private var pedindoMicrofone = false
    private var desbloqueando = false
    private var indoParaOApp = false
    private var escondeAte by mutableLongStateOf(-1L)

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
        // O pedido de quem abriu antes não vale para quem abre agora.
        if (savedInstanceState == null) app.assistente.desistirDoDesbloqueio()
        // Só uma vez por abertura: girar a tela não volta a ouvir.
        ouvirPendente = savedInstanceState?.getBoolean(OUVIR) ?: Sistema.podeOuvirSozinho(this)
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
            val travada = bloqueado()
            TemaBruninha(cor = ajustes.cor) {
                PainelRapido(
                    estado = estado.copy(mensagens = estado.mensagens.filter { it.id > escondeAte && (it.bloqueada || !travada) }),
                    nome = ajustes.nome,
                    cor = cor,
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
        esconderAntigas()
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
        if (isFinishing || isChangingConfigurations || desbloqueando || pedindoMicrofone) return
        app.assistente.parar()
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(OUVIR, ouvirPendente)
        outState.putBoolean(PEDINDO, pedindoMicrofone)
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

    private companion object {
        const val OUVIR = "ouvir"
        const val PEDINDO = "pedindo"
    }
}

/** "#rrggbb" em inteiro; cor inválida cai na padrão. */
internal fun corDoTema(cor: String): Int =
    runCatching { android.graphics.Color.parseColor(cor) }.getOrDefault(0xFF2F9BFF.toInt())
