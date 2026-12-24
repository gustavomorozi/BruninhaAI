package ai.bruninha.app.voz

import ai.bruninha.app.base.Genero
import ai.bruninha.app.base.Voz
import ai.bruninha.app.base.VozDisponivel
import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Voz do próprio Android, de qualquer motor instalado (Google, Samsung...). */
class VozAndroid(contexto: Context) : Voz {
    private val contexto = contexto.applicationContext
    private val trava = Mutex()
    /** Por pacote do motor; "" é o motor padrão. */
    private val motores = mutableMapOf<String, TextToSpeech>()
    private val listas = mutableMapOf<String, List<Achada>>()
    /** Muda a cada calar(): o que estava para ser falado é abandonado. */
    private var geracao = 0
    private var numero = 0
    @Volatile private var atual: Trecho? = null

    /** [fim]: true = falou (ou mandaram calar), false = o motor falhou. */
    private class Trecho(val id: String, val fim: CompletableDeferred<Boolean> = CompletableDeferred())

    private class Achada(val motor: String, val voz: Voice, val info: VozDisponivel)

    override suspend fun vozes(idioma: String): List<VozDisponivel> {
        // Relê sempre: a pessoa pode ter acabado de baixar uma voz.
        listas.remove(idioma)
        return achar(idioma).map { it.info }
    }

    override suspend fun falar(texto: String, idioma: String, voz: String, velocidade: Float): Boolean {
        val minha = geracao
        if (tentar(texto, idioma, voz, velocidade)) return true
        if (minha != geracao) return true
        // O motor pode ter caído ou sido atualizado: abre de novo, uma vez só.
        fechar()
        return tentar(texto, idioma, voz, velocidade)
    }

    private suspend fun tentar(texto: String, idioma: String, voz: String, velocidade: Float): Boolean {
        val minha = geracao
        val limpo = limparParaFala(texto)
        if (limpo.isEmpty()) return true

        val pedida = voz.substringAfter('|', "")
        var motor = voz.substringBefore('|', "")
        var tts = if (pedida.isEmpty()) null else abrirInstalado(motor)
        var escolhida = tts?.let { t -> vozesDe(t).firstOrNull { it.name == pedida } }
        if (escolhida == null) {
            // Sem escolha (ou a voz sumiu): a melhor feminina conhecida que funcione sem internet.
            val melhor = achar(idioma).firstOrNull { it.info.genero == Genero.FEMININA && !it.info.precisaInternet }
            motor = melhor?.motor.orEmpty()
            tts = abrir(motor) ?: return false
            escolhida = melhor?.voz
        }
        val motorAberto = tts ?: return false
        if (minha != geracao) return true

        val idiomaOk = motorAberto.setLanguage(Locale.forLanguageTag(idioma)) >= TextToSpeech.LANG_AVAILABLE
        val vozOk = escolhida != null && motorAberto.setVoice(escolhida) == TextToSpeech.SUCCESS
        if (!idiomaOk && !vozOk) return false
        motorAberto.setSpeechRate(velocidade)
        motorAberto.setAudioAttributes(ATRIBUTOS_FALA)

        return comFoco(contexto, ::calar) {
            var ok = true
            for (parte in dividir(limpo, TextToSpeech.getMaxSpeechInputLength() - 1)) {
                if (minha != geracao) break
                ok = dizer(motorAberto, parte, velocidade)
                if (!ok) break
            }
            ok
        }
    }

    private suspend fun dizer(tts: TextToSpeech, parte: String, velocidade: Float): Boolean {
        val trecho = Trecho("fala-${numero++}")
        atual = trecho
        try {
            if (tts.speak(parte, TextToSpeech.QUEUE_FLUSH, null, trecho.id) != TextToSpeech.SUCCESS) return false
            // Prazo folgado: motor que nunca avisa o fim não pode travar o assistente.
            val prazo = 15_000L + (parte.length * 150L / velocidade.coerceIn(0.25f, 1f)).toLong()
            return withTimeoutOrNull(prazo) { trecho.fim.await() } ?: false
        } finally {
            if (atual === trecho) {
                atual = null
                if (!trecho.fim.isCompleted) tts.stop()
            }
        }
    }

    override fun calar() {
        geracao++
        atual?.fim?.complete(true)
        atual = null
        motores.values.forEach { it.stop() }
    }

    override fun fechar() {
        calar()
        motores.values.forEach { it.shutdown() }
        motores.clear()
        listas.clear()
    }

    private suspend fun abrirInstalado(motor: String): TextToSpeech? {
        val padrao = abrir("") ?: return null
        if (motor == padrao.defaultEngine) return padrao
        if (padrao.engines.none { it.name == motor }) return null
        return abrir(motor)
    }

    private suspend fun abrir(motor: String): TextToSpeech? = trava.withLock {
        motores[motor]?.let { return@withLock it }
        val pronto = CompletableDeferred<Int>()
        val tts = TextToSpeech(contexto, { pronto.complete(it) }, motor.ifEmpty { null })
        var ok = false
        try {
            ok = withTimeoutOrNull(PRAZO_INICIO) { pronto.await() } == TextToSpeech.SUCCESS
        } finally {
            if (!ok) tts.shutdown()
        }
        if (!ok) return@withLock null
        tts.setOnUtteranceProgressListener(Progresso())
        motores[motor] = tts
        tts
    }

    private fun vozesDe(tts: TextToSpeech): List<Voice> =
        runCatching { tts.voices?.filterNotNull() }.getOrNull().orEmpty()

    /** Vozes do idioma em todos os motores, femininas conhecidas e sem internet primeiro. */
    private suspend fun achar(idioma: String): List<Achada> {
        listas[idioma]?.let { return it }
        val padrao = abrir("") ?: return emptyList()
        val principal = padrao.defaultEngine.orEmpty()
        val alvo = Locale.forLanguageTag(idioma)
        val rotulos = mutableMapOf<String, String>()
        val cruas = mutableListOf<Pair<String, Voice>>()
        for (info in padrao.engines.sortedBy { it.name != principal }) {
            val tts = (if (info.name == principal) padrao else abrir(info.name)) ?: continue
            val dele = vozesDe(tts).filter {
                mesmoIdioma(it.locale, alvo) && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
            }
            if (dele.isEmpty()) continue
            rotulos[info.name] = info.label ?: info.name
            dele.forEach { cruas += info.name to it }
        }
        val ordenadas = cruas.sortedWith(
            compareBy<Pair<String, Voice>> { generoAndroid(it.second.name, it.second.features.orEmpty()) }
                .thenBy { it.second.isNetworkConnectionRequired }
                .thenBy { it.first != principal }
                .thenByDescending { it.second.quality }
                .thenBy { it.second.name },
        )
        val contagem = mutableMapOf<Genero, Int>()
        val lista = ordenadas.map { (motor, v) ->
            val genero = generoAndroid(v.name, v.features.orEmpty())
            val n = contagem.merge(genero, 1, Int::plus)!!
            val origem = "${origemDoMotor(motor, rotulos[motor])}, neste celular"
            Achada(motor, v, VozDisponivel("$motor|${v.name}", nomeDeVoz(genero, n), genero, origem, v.isNetworkConnectionRequired))
        }
        if (lista.isNotEmpty()) listas[idioma] = lista
        return lista
    }

    private fun origemDoMotor(pacote: String, rotulo: String?) = when {
        pacote == "com.google.android.tts" -> "Google"
        pacote.startsWith("com.samsung.") -> "Samsung"
        else -> rotulo ?: pacote
    }

    // Há motor que informa "por/BRA" no lugar de "pt/BR".
    private fun mesmoIdioma(voz: Locale, alvo: Locale): Boolean = runCatching {
        voz.isO3Language == alvo.isO3Language && (voz.country.isEmpty() || voz.isO3Country == alvo.isO3Country)
    }.getOrDefault(false)

    private inner class Progresso : UtteranceProgressListener() {
        private fun acabar(id: String?, ok: Boolean) {
            atual?.takeIf { it.id == id }?.fim?.complete(ok)
        }

        override fun onStart(utteranceId: String?) = Unit
        override fun onDone(utteranceId: String?) = acabar(utteranceId, true)
        override fun onStop(utteranceId: String?, interrupted: Boolean) = acabar(utteranceId, true)

        @Deprecated("Exigido pela classe base")
        override fun onError(utteranceId: String?) = acabar(utteranceId, false)
        override fun onError(utteranceId: String?, errorCode: Int) = acabar(utteranceId, false)
    }

    private companion object {
        const val PRAZO_INICIO = 8_000L
    }
}
