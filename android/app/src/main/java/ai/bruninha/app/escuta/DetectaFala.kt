package ai.bruninha.app.escuta

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Separa fala de silêncio pelo volume, para o reconhecedor só trabalhar quando há som. */
class DetectaFala {
    private var piso = PISO_INICIAL
    private var quieto = 0

    var falando = false
        private set

    /** [db]: volume do bloco; [ms]: duração. true = a fala acabou neste bloco. */
    fun bloco(db: Float, ms: Int): Boolean {
        val som = db > max(piso + MARGEM, MINIMO)
        // Desce rápido e sobe devagar: um ventilador ligado vira silêncio em segundos; a fala, com suas pausas, não.
        piso = if (db < piso) max(db, -90f) else min(piso + SUBIDA_POR_S * ms / 1000, PISO_MAXIMO)
        if (som) {
            quieto = 0
            falando = true
            return false
        }
        quieto += ms
        if (!falando || quieto < SILENCIO_MS) return false
        falando = false
        return true
    }

    companion object {
        /** Silêncio que encerra a frase: menos que isso corta "Edith... que horas são". */
        const val SILENCIO_MS = 800
        private const val PISO_INICIAL = -55f
        private const val PISO_MAXIMO = -25f
        private const val MARGEM = 8f
        private const val MINIMO = -65f
        private const val SUBIDA_POR_S = 1f

        /** Volume em dB (0 = máximo) de PCM de 16 bits. */
        fun volume(pcm: ShortArray, n: Int): Float {
            var soma = 0.0
            for (i in 0 until n) soma += pcm[i].toDouble() * pcm[i]
            val rms = if (n == 0) 0.0 else sqrt(soma / n)
            return if (rms < 1) -90f else (20 * log10(rms / 32768)).toFloat()
        }
    }
}
