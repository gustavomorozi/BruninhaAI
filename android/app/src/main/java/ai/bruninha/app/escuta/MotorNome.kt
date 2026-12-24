package ai.bruninha.app.escuta

import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File

/** [certeza] 0..1: média das palavras. */
data class Dito(val texto: String, val certeza: Float)

/** Transforma som em texto dentro do celular. Sempre usado por uma única thread. */
interface MotorNome : AutoCloseable {
    /** Áudio de 16 kHz, mono. Devolve a frase quando ela termina sozinha; senão null. */
    fun ouvir(pcm: ShortArray, n: Int): Dito?
    /** A pessoa se calou: o que faltava da frase. */
    fun terminar(): Dito?
}

/**
 * Vosk com texto livre. A gramática restrita do Vosk não serve: ela ignora palavra que o modelo não
 * conhece, e "Bruninha", por exemplo, não está no vocabulário dele.
 * @throws java.io.IOException o modelo não abriu
 */
class MotorVosk(pasta: File) : MotorNome {
    private val modelo: Model
    private val reconhecedor: Recognizer

    init {
        LibVosk.setLogLevel(LogLevel.WARNINGS)
        modelo = Model(pasta.absolutePath)
        reconhecedor = try {
            Recognizer(modelo, TAXA.toFloat()).apply { setWords(true) }
        } catch (e: Exception) {
            modelo.close()
            throw e
        }
    }

    override fun ouvir(pcm: ShortArray, n: Int): Dito? =
        if (reconhecedor.acceptWaveForm(pcm, n)) ler(reconhecedor.result) else null

    override fun terminar(): Dito? = ler(reconhecedor.finalResult)

    override fun close() {
        reconhecedor.close()
        modelo.close()
    }

    private fun ler(json: String): Dito? {
        val o = JSONObject(json)
        val texto = o.optString("text").trim()
        if (texto.isEmpty()) return null
        val palavras = o.optJSONArray("result")
        val certezas = if (palavras == null) emptyList() else {
            (0 until palavras.length()).map { palavras.getJSONObject(it).optDouble("conf", 0.0) }
        }
        return Dito(texto, if (certezas.isEmpty()) 0f else certezas.average().toFloat())
    }

    companion object {
        const val TAXA = 16_000
    }
}
