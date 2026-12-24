package ai.bruninha.app.escuta

import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.SpeakerModel
import java.io.File

/** [certeza] 0..1; [de] e [ate] em segundos, na mesma linha do tempo para as duas escutas. */
data class Palavra(val texto: String, val certeza: Float, val de: Float, val ate: Float)

/** A mesma frase nas duas escutas: [livre] escreve tudo; [alvo] só procura o nome. [voz] só com o modelo de falante. */
data class Dito(val livre: List<Palavra>, val alvo: List<Palavra> = emptyList(), val voz: Amostra? = null) {
    val texto = livre.joinToString(" ") { it.texto }
    val certeza = livre.certeza()
}

internal fun List<Palavra>.certeza() = if (isEmpty()) 0f else map { it.certeza }.average().toFloat()

/** Transforma som em texto dentro do celular. Sempre usado por uma única thread. */
interface MotorNome : AutoCloseable {
    /** Lista de palavras (JSON) em que está o nome; ver [NomeOuvido.gramatica]. */
    fun procurar(gramatica: String)
    /** Pasta do modelo de falante, ou null para não reconhecer a voz. @throws java.io.IOException não abriu */
    fun falante(pasta: File?)
    /** Áudio de 16 kHz, mono. Devolve a frase quando ela termina sozinha; senão null. */
    fun ouvir(pcm: ShortArray, n: Int): Dito?
    /** A pessoa se calou: o que faltava da frase. */
    fun terminar(): Dito?
}

/**
 * Vosk com duas escutas do mesmo som. A livre escreve "é dita" ou "de" ao ouvir "Edith"; a do nome, com
 * poucas palavras para escolher, acerta. Só ela não basta: ignora palavra que o modelo não conhece, como "Bruninha".
 * @throws java.io.IOException o modelo não abriu
 */
class MotorVosk(pasta: File) : MotorNome {
    private val modelo: Model
    private var reconhecedor: Recognizer
    private var doNome: Recognizer? = null
    private var procurada = ""
    private val achadas = ArrayList<Palavra>()
    private var deFalante: SpeakerModel? = null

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

    override fun procurar(gramatica: String) {
        if (gramatica == procurada) return
        procurada = gramatica
        doNome?.close()
        achadas.clear()
        doNome = null
        // Cada uma conta o tempo desde que foi criada: para comparar, nascem juntas.
        reconhecedor.close()
        reconhecedor = novoLivre()
        doNome = Recognizer(modelo, TAXA.toFloat(), gramatica).apply { setWords(true) }
    }

    private fun novoLivre() = Recognizer(modelo, TAXA.toFloat()).apply {
        setWords(true)
        deFalante?.let { setSpeakerModel(it) }
    }

    override fun falante(pasta: File?) {
        if ((pasta != null) == (deFalante != null)) return
        val antigo = deFalante
        deFalante = pasta?.let { SpeakerModel(it.absolutePath) }
        // O Vosk não tira o modelo de um reconhecedor: as duas escutas nascem de novo.
        val gramatica = procurada
        procurada = ""
        if (gramatica.isEmpty()) {
            reconhecedor.close()
            reconhecedor = novoLivre()
        } else {
            procurar(gramatica)
        }
        antigo?.close()
    }

    override fun ouvir(pcm: ShortArray, n: Int): Dito? {
        doNome?.let { if (it.acceptWaveForm(pcm, n)) achadas += ler(it.result) }
        return if (reconhecedor.acceptWaveForm(pcm, n)) juntar(reconhecedor.result) else null
    }

    override fun terminar(): Dito? = juntar(reconhecedor.finalResult)

    private fun juntar(livre: String): Dito? {
        doNome?.let { achadas += ler(it.finalResult) }
        val dito = Dito(ler(livre), achadas.toList(), deFalante?.let { lerVoz(livre) })
        achadas.clear()
        return dito.takeIf { it.livre.isNotEmpty() || it.alvo.isNotEmpty() || it.voz != null }
    }

    override fun close() {
        doNome?.close()
        reconhecedor.close()
        modelo.close()
        deFalante?.close()
    }

    private fun lerVoz(json: String): Amostra? {
        val o = JSONObject(json)
        val v = o.optJSONArray("spk") ?: return null
        if (v.length() != VozDono.DIMENSAO) return null
        return Amostra(FloatArray(v.length()) { v.optDouble(it, 0.0).toFloat() }, o.optInt("spk_frames"))
    }

    private fun ler(json: String): List<Palavra> {
        val palavras = JSONObject(json).optJSONArray("result") ?: return emptyList()
        return (0 until palavras.length()).map { i ->
            val p = palavras.getJSONObject(i)
            Palavra(
                p.optString("word"), p.optDouble("conf", 0.0).toFloat(),
                p.optDouble("start", 0.0).toFloat(), p.optDouble("end", 0.0).toFloat(),
            )
        }
    }

    companion object {
        const val TAXA = 16_000
    }
}
