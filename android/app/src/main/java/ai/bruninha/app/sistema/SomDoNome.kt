package ai.bruninha.app.sistema

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** O toque curto do programa do PC, feito na hora: nada que o reconhecimento de voz transcreva. */
object SomDoNome {
    private const val TAXA = 22_050
    private const val VOLUME = 0.22f
    private const val DURA = 0.34

    /** Frequência e quando começa, em segundos. */
    private val NOTAS = listOf(659.26 to 0.0, 987.77 to 0.09)

    private val onda: ShortArray by lazy {
        ShortArray((TAXA * (NOTAS.maxOf { it.second } + DURA)).toInt()) { i ->
            val s = NOTAS.sumOf { (hz, em) ->
                val t = i.toDouble() / TAXA - em
                if (t < 0 || t > DURA) return@sumOf 0.0
                // A oitava acima, bem fraca, dá o brilho de sininho.
                val tom = sin(2 * PI * hz * t) + 0.18 * sin(4 * PI * hz * t)
                tom * min(1.0, t / 0.012) * exp(-t * 14)
            }
            (s * VOLUME * Short.MAX_VALUE).toInt().coerceIn(-32_768, 32_767).toShort()
        }
    }

    /** O som nunca derruba a conversa. */
    fun tocar() {
        runCatching {
            val som = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder().setSampleRate(TAXA).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(onda.size * 2).build()
            som.write(onda, 0, onda.size)
            som.notificationMarkerPosition = onda.size - 1
            som.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
                override fun onMarkerReached(track: AudioTrack) = track.release()
                override fun onPeriodicNotification(track: AudioTrack) = Unit
            })
            som.play()
        }
    }
}
