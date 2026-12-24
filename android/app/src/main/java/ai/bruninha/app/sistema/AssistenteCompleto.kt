package ai.bruninha.app.sistema

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * O Android mantém este serviço de pé enquanto a BruninhaAI for o assistente do aparelho, e só por isso deixa
 * a escuta do nome voltar sozinha depois de reiniciar o celular ou atualizar o aplicativo.
 */
class AssistenteCompleto : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        EscutaService.voltar(this)
    }

    override fun onLaunchVoiceAssistFromKeyguard() = abrirPainel(this)
}

class SessaoAssistenteService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = Sessao(this)
}

private fun abrirPainel(c: Context) {
    runCatching { c.startActivity(Intent(c, AssistenteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Só abre o painel de sempre. */
private class Sessao(private val c: Context) : VoiceInteractionSession(c) {
    override fun onCreate() {
        super.onCreate()
        // O Android oferece ao assistente o texto e a foto da tela aberta, inclusive a do banco: recusados aqui, nem são colhidos.
        disabledShowContext = SHOW_WITH_ASSIST or SHOW_WITH_SCREENSHOT
        setUiEnabled(false)
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        abrirPainel(c)
        hide()
    }
}

/**
 * O Android só aceita como assistente completo quem também declara um reconhecedor. Este não reconhece nada, e sem
 * filtro no manifesto nenhum aplicativo o encontra: quem transcreve continua sendo o reconhecedor do celular.
 */
class SemReconhecedor : RecognitionService() {
    override fun onStartListening(pedido: Intent?, quem: Callback?) {
        runCatching { quem?.error(SpeechRecognizer.ERROR_CLIENT) }
    }

    override fun onStopListening(quem: Callback?) = Unit
    override fun onCancel(quem: Callback?) = Unit
}
