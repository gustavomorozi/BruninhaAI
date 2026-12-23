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
 * frente, no Android 15+), fala mesmo assim. [aoPerder]: chegou uma ligação, por exemplo.
 */
internal inline fun <T> comFoco(contexto: Context, noinline aoPerder: () -> Unit = {}, bloco: () -> T): T {
    val audio = contexto.getSystemService(AudioManager::class.java)
    val pedido = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(ATRIBUTOS_FALA)
        .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) aoPerder() }
        .build()
    audio.requestAudioFocus(pedido)
    try {
        return bloco()
    } finally {
        audio.abandonAudioFocusRequest(pedido)
    }
}
