package ai.bruninha.app.voz

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Decide, pelo volume de cada bloco gravado, quando a pessoa terminou de falar. */
class FimDeFala {
    private var total = 0
    private var semFala = 0
    private var seguida = 0
    private var piso = PISO_MAXIMO

    var houveFala = false
        private set

    /** [volume] 0..1 e [ms] de duração do bloco. true = pode parar de gravar. */
    fun bloco(volume: Float, ms: Int): Boolean {
        total += ms
        // Ruído de fundo: desce na hora e sobe devagar. O teto impede que a fala vire "ruído".
        piso = if (volume < piso) volume else min(PISO_MAXIMO, piso + SUBIDA)
        if (volume >= max(LIMIAR, piso + MARGEM)) {
            seguida += ms
            // Um estalo curto não conta como fala.
            if (seguida >= FALA_MINIMA) houveFala = true
            if (houveFala) semFala = 0
        } else {
            seguida = 0
            semFala += ms
        }
        return total >= TOTAL || semFala >= if (houveFala) SILENCIO else ESPERA
    }

    companion object {
        const val SILENCIO = 1200
        const val ESPERA = 5000
        const val TOTAL = 15_000
        private const val FALA_MINIMA = 120
        private const val LIMIAR = 0.25f
        private const val MARGEM = 0.12f
        private const val PISO_MAXIMO = 0.4f
        private const val SUBIDA = 0.002f

        /** Volume 0..1 de PCM de 16 bits (little-endian): de -60 a -10 dB do máximo. */
        fun volume(pcm: ByteArray, tamanho: Int = pcm.size): Float {
            val amostras = tamanho / 2
            if (amostras == 0) return 0f
            var soma = 0.0
            for (i in 0 until amostras) {
                val v = ((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 0xff)).toDouble()
                soma += v * v
            }
            val rms = sqrt(soma / amostras)
            if (rms < 1.0) return 0f
            return ((20 * log10(rms / 32768.0) + 60) / 50).toFloat().coerceIn(0f, 1f)
        }
    }
}
