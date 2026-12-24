package ai.bruninha.app.voz

import ai.bruninha.app.base.Escuta
import ai.bruninha.app.base.Ouvido
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

internal const val SEM_MICROFONE = "Sem permissão para usar o microfone. Libere nas configurações do aparelho."

/** Reconhecimento de voz do próprio Android. Um [SpeechRecognizer] novo a cada escuta. */
class OuvidoAndroid(contexto: Context) : Ouvido {
    private val contexto = contexto.applicationContext
    private val relogio = Handler(Looper.getMainLooper())
    private var reconhecedor: SpeechRecognizer? = null
    /** Muda a cada escuta: evento atrasado de uma escuta antiga é ignorado. */
    private var geracao = 0
    private var ouvinte: ((Escuta) -> Unit)? = null
    private var parcial = ""
    private var aberto = 0L
    private var denovo: Runnable? = null

    private val vigia = Runnable { acabar(Escuta.Erro("O reconhecimento de voz não respondeu. Tente de novo.")) }
    private val limite = Runnable { acabar(Escuta.Final(parcial)) }

    override fun disponivel() = SpeechRecognizer.isRecognitionAvailable(contexto) || temNoAparelho()

    private fun temNoAparelho() =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(contexto)

    override fun ouvir(idioma: String, semInternet: Boolean, ao: (Escuta) -> Unit) {
        cancelar()
        if (contexto.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ao(Escuta.Erro(SEM_MICROFONE))
            return
        }
        ouvinte = ao
        parcial = ""
        // O Android fecha a escuta anterior com atraso e às vezes derruba junto a que acabou de abrir.
        denovo = Runnable {
            denovo = null
            geracao++
            runCatching { reconhecedor?.destroy() }
            reconhecedor = null
            abrir(idioma, semInternet)
        }
        abrir(idioma, semInternet)
    }

    private fun abrir(idioma: String, semInternet: Boolean) {
        val pedido = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, idioma)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, idioma)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, contexto.packageName)
        if (semInternet) pedido.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        try {
            val noAparelho = temNoAparelho() && (semInternet || !SpeechRecognizer.isRecognitionAvailable(contexto))
            val novo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && noAparelho) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(contexto)
            } else {
                SpeechRecognizer.createSpeechRecognizer(contexto)
            }
            reconhecedor = novo
            novo.setRecognitionListener(Eventos(geracao))
            vivo()
            aberto = SystemClock.elapsedRealtime()
            novo.startListening(pedido)
        } catch (_: Exception) {
            acabar(Escuta.Erro("Não consegui abrir o reconhecimento de voz deste aparelho."))
        }
    }

    override fun terminar() {
        val r = reconhecedor ?: return
        relogio.removeCallbacks(limite)
        relogio.postDelayed(limite, PRAZO_FINAL)
        runCatching { r.stopListening() }
    }

    override fun cancelar() {
        runCatching { reconhecedor?.cancel() }
        soltar()
    }

    private fun soltar() {
        geracao++
        ouvinte = null
        relogio.removeCallbacks(vigia)
        relogio.removeCallbacks(limite)
        denovo?.let(relogio::removeCallbacks)
        denovo = null
        runCatching { reconhecedor?.destroy() }
        reconhecedor = null
    }

    private fun acabar(evento: Escuta) {
        val ao = ouvinte ?: return
        soltar()
        ao(evento)
    }

    private fun vivo() {
        relogio.removeCallbacks(vigia)
        relogio.postDelayed(vigia, PRAZO_SILENCIO)
    }

    private fun texto(dados: Bundle?) =
        dados?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

    private inner class Eventos(private val minha: Int) : RecognitionListener {
        private inline fun seAtual(faz: () -> Unit) {
            if (minha != geracao) return
            vivo()
            faz()
        }

        override fun onReadyForSpeech(params: Bundle?) = seAtual {}
        override fun onBeginningOfSpeech() = seAtual { ouvinte?.invoke(Escuta.Comecou) }
        override fun onBufferReceived(buffer: ByteArray?) = seAtual {}
        override fun onEndOfSpeech() = seAtual {}
        override fun onEvent(eventType: Int, params: Bundle?) = seAtual {}

        // O Android costuma mandar de -2 (silêncio) a 10 (alto).
        override fun onRmsChanged(rmsdB: Float) = seAtual {
            ouvinte?.invoke(Escuta.Nivel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)))
        }

        override fun onPartialResults(partialResults: Bundle?) = seAtual {
            val t = texto(partialResults)
            if (t.isNotBlank()) {
                parcial = t
                ouvinte?.invoke(Escuta.Parcial(t))
            }
        }

        override fun onResults(results: Bundle?) = seAtual {
            acabar(Escuta.Final(texto(results).ifBlank { parcial }))
        }

        override fun onError(error: Int) = seAtual {
            val outra = denovo
            if (outra != null && error in DERRUBADA && parcial.isEmpty() && SystemClock.elapsedRealtime() - aberto < RECEM_ABERTA) {
                relogio.removeCallbacks(outra)
                relogio.postDelayed(outra, ESPERA_FECHAR)
                return@seAtual
            }
            acabar(
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Escuta.Final(parcial)
                    else -> Escuta.Erro(motivo(error))
                },
            )
        }
    }

    private fun motivo(erro: Int) = when (erro) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SEM_MICROFONE
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "Sem internet para reconhecer a voz. Confira a conexão."
        SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED ->
            "O serviço de voz do aparelho falhou. Tente de novo."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_TOO_MANY_REQUESTS ->
            "O reconhecimento de voz está ocupado. Espere um instante e tente de novo."
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            "O idioma não está instalado no reconhecimento de voz. Baixe nas configurações de voz do aparelho."
        SpeechRecognizer.ERROR_AUDIO -> "Não consegui usar o microfone. Outro aplicativo pode estar usando."
        else -> "O reconhecimento de voz falhou. Tente de novo."
    }

    private companion object {
        const val PRAZO_FINAL = 5_000L
        const val PRAZO_SILENCIO = 20_000L
        const val RECEM_ABERTA = 1_500L
        const val ESPERA_FECHAR = 250L
        val DERRUBADA = setOf(
            SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
        )
    }
}
