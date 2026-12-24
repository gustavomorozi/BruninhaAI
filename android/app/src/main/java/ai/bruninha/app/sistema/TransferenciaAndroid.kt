package ai.bruninha.app.sistema

import ai.bruninha.app.habilidades.ContaCorreio
import ai.bruninha.app.habilidades.Copiado
import ai.bruninha.app.habilidades.EventoNovo
import ai.bruninha.app.habilidades.GuardaCorreio
import ai.bruninha.app.habilidades.Visor
import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.Settings
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToInt

/** Como em CelularAndroid: em segundo plano o Android descarta a abertura sem avisar. */
internal fun Context.abrirDoFundo(tela: Intent): Boolean {
    val eu = RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
    val naFrente = eu.importance == RunningAppProcessInfo.IMPORTANCE_FOREGROUND ||
        eu.importance == RunningAppProcessInfo.IMPORTANCE_VISIBLE
    if (!naFrente && !Settings.canDrawOverlays(this)) return false
    return try {
        startActivity(tela.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

/** O que vai para outros aplicativos (rascunho, evento) e o que vem da área de transferência. */
class TransferenciaAndroid(contexto: Context) {
    private val app = contexto.applicationContext

    fun rascunho(uri: String): Boolean =
        uri.startsWith("mailto:") && app.abrirDoFundo(Intent(Intent.ACTION_SENDTO, Uri.parse(uri)))

    fun evento(e: EventoNovo): Boolean {
        // Evento de dia inteiro é gravado à meia-noite UTC.
        val inicio = if (e.diaInteiro) e.inicio.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant()
        else e.inicio.atZone(ZoneId.systemDefault()).toInstant()
        val fim = inicio.plusSeconds(if (e.diaInteiro) 86_400 else e.minutos * 60)
        return app.abrirDoFundo(
            Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.Events.TITLE, e.titulo)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, inicio.toEpochMilli())
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, fim.toEpochMilli())
                .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, e.diaInteiro),
        )
    }

    fun copiado(): Copiado = runCatching<Copiado> {
        val clip = app.getSystemService(ClipboardManager::class.java).primaryClip
        // Mesmo nome de ClipDescription.EXTRA_IS_SENSITIVE, que só existe no Android 13.
        if (clip?.description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) {
            Copiado.Sigiloso
        } else {
            // Só o texto direto: não abre o que um endereço de conteúdo apontar.
            val texto = clip?.let { c -> (0 until c.itemCount).mapNotNull { c.getItemAt(it).text }.joinToString("\n") }.orEmpty()
            if (texto.isBlank()) Copiado.Nada else Copiado.Texto(texto.take(20_000))
        }
    }.getOrDefault(Copiado.Nada)
}

class VisorAndroid(contexto: Context) : Visor {
    private val app = contexto.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)

    override fun podeMudarBrilho() = Settings.System.canWrite(app)

    override fun pedirPermissaoBrilho() = app.abrirDoFundo(
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", app.packageName, null)),
    )

    override fun brilho(): Int? = runCatching {
        (Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS) * 100f / 255).roundToInt().coerceIn(0, 100)
    }.getOrNull()

    override fun porBrilho(porcento: Int): Int? = runCatching {
        val c = app.contentResolver
        // No modo automático o Android ignora o valor.
        Settings.System.putInt(c, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        val valor = (porcento * 255f / 100).roundToInt().coerceIn(1, 255)
        if (Settings.System.putInt(c, Settings.System.SCREEN_BRIGHTNESS, valor)) brilho() else null
    }.getOrNull()

    override fun porMudo(mudo: Boolean): Boolean = runCatching {
        val direcao = if (mudo) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direcao, 0)
        audio.isStreamMute(AudioManager.STREAM_MUSIC) == mudo
    }.getOrDefault(false)
}

/** Servidor e usuário em preferências privadas próprias; a senha fica só no Cofre. */
class GuardaCorreioAndroid(contexto: Context) : GuardaCorreio {
    private val prefs = contexto.applicationContext.getSharedPreferences("correio", Context.MODE_PRIVATE)

    override fun conta(): ContaCorreio {
        val padrao = ContaCorreio()
        return ContaCorreio(
            prefs.getBoolean("ligado", padrao.ligado),
            prefs.getString("servidor", null) ?: padrao.servidor,
            prefs.getString("usuario", null) ?: padrao.usuario,
        )
    }

    override fun salvar(conta: ContaCorreio) {
        prefs.edit().putBoolean("ligado", conta.ligado).putString("servidor", conta.servidor)
            .putString("usuario", conta.usuario).apply()
    }
}
