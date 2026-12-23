package ai.bruninha.app.voz

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

internal val ATRIBUTOS_FALA: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_ASSISTANT)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
    .build()

/**
 * Pausa a música dos outros enquanto [bloco] fala ou ouve. Se o Android negar o foco (app sem tela na
 * frente, no Android 15+), fala mesmo assim.
 */
internal inline fun <T> comFoco(contexto: Context, bloco: () -> T): T {
    val audio = contexto.getSystemService(AudioManager::class.java)
    val pedido = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(ATRIBUTOS_FALA)
        .build()
    audio.requestAudioFocus(pedido)
    try {
        return bloco()
    } finally {
        audio.abandonAudioFocusRequest(pedido)
    }
}
