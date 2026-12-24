package ai.bruninha.app.sistema

import ai.bruninha.app.habilidades.AppInstalado
import ai.bruninha.app.habilidades.Bateria
import ai.bruninha.app.habilidades.Celular
import ai.bruninha.app.habilidades.Midia
import ai.bruninha.app.habilidades.TelaSistema
import ai.bruninha.app.habilidades.Volume
import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

class CelularAndroid(contexto: Context) : Celular {
    private val app = contexto.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)

    private fun naTelaInicial() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

    override fun apps(): List<AppInstalado> {
        val pm = app.packageManager
        return pm.queryIntentActivities(naTelaInicial(), 0)
            .map { AppInstalado(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .distinctBy { it.pacote }
    }

    override fun abrirApp(pacote: String): Boolean {
        val tela = app.packageManager.getLaunchIntentForPackage(pacote) ?: return false
        return abrir(tela)
    }

    override fun abrirSite(url: String): Boolean =
        url.startsWith("https://") && abrir(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))

    override fun abrirAjustes(tela: TelaSistema): Boolean = abrir(
        Intent(
            when (tela) {
                TelaSistema.GERAL -> Settings.ACTION_SETTINGS
                TelaSistema.WIFI -> Settings.ACTION_WIFI_SETTINGS
                TelaSistema.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS
                TelaSistema.SOM -> Settings.ACTION_SOUND_SETTINGS
                TelaSistema.TELA -> Settings.ACTION_DISPLAY_SETTINGS
                TelaSistema.BATERIA -> Intent.ACTION_POWER_USAGE_SUMMARY
                TelaSistema.APPS -> Settings.ACTION_APPLICATION_SETTINGS
            },
        ),
    )

    /** Em segundo plano o Android descarta a abertura sem avisar: só tenta quando sabe que vai valer. */
    private fun abrir(tela: Intent): Boolean {
        val eu = RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        val naFrente = eu.importance == RunningAppProcessInfo.IMPORTANCE_FOREGROUND ||
            eu.importance == RunningAppProcessInfo.IMPORTANCE_VISIBLE
        if (!naFrente && !Settings.canDrawOverlays(app)) return false
        return try {
            app.startActivity(tela.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    override fun volume(): Volume? = runCatching {
        Volume(audio.getStreamVolume(AudioManager.STREAM_MUSIC), audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
    }.getOrNull()

    override fun porVolume(passo: Int): Volume? {
        if (audio.isVolumeFixed) return null
        return runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, passo, 0) }.map { volume() }.getOrNull()
    }

    override fun tocando(): Boolean = audio.isMusicActive

    override suspend fun midia(comando: Midia): Boolean? {
        val tecla = when (comando) {
            Midia.TOCAR -> KeyEvent.KEYCODE_MEDIA_PLAY
            Midia.PAUSAR -> KeyEvent.KEYCODE_MEDIA_PAUSE
            Midia.PROXIMA -> KeyEvent.KEYCODE_MEDIA_NEXT
            Midia.ANTERIOR -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        }
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, tecla))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, tecla))
        if (comando == Midia.PROXIMA || comando == Midia.ANTERIOR) return null
        val esperado = comando == Midia.TOCAR
        return withTimeoutOrNull(2_000) {
            while (audio.isMusicActive != esperado) delay(100)
            true
        } ?: false
    }

    override suspend fun lanterna(ligar: Boolean): Boolean {
        val cameras = app.getSystemService(CameraManager::class.java) ?: return false
        return try {
            val comFlash = cameras.cameraIdList.filter {
                cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            val camera = comFlash.firstOrNull {
                cameras.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: comFlash.firstOrNull() ?: return false
            val confirmou = CompletableDeferred<Unit>()
            val aviso = object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    if (cameraId == camera && enabled == ligar) confirmou.complete(Unit)
                }
            }
            cameras.registerTorchCallback(aviso, Handler(Looper.getMainLooper()))
            try {
                cameras.setTorchMode(camera, ligar)
                withTimeoutOrNull(1_500) { confirmou.await() } != null
            } finally {
                cameras.unregisterTorchCallback(aviso)
            }
        } catch (_: CameraAccessException) {
            false // câmera em uso
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    override fun bateria(): Bateria? {
        val b = app.getSystemService(BatteryManager::class.java) ?: return null
        val nivel = b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return if (nivel in 0..100) Bateria(nivel, b.isCharging) else null
    }
}
