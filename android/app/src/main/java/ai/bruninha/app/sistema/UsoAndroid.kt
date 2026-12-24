package ai.bruninha.app.sistema

import ai.bruninha.app.habilidades.Bancos
import ai.bruninha.app.habilidades.EventoDeUso
import ai.bruninha.app.habilidades.UsoApp
import ai.bruninha.app.habilidades.UsoDoCelular
import ai.bruninha.app.habilidades.somarUso
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/** Lê os eventos de uso: os totais prontos do Android misturam dias. */
class UsoAndroid(contexto: Context) : UsoDoCelular {
    private val app = contexto.applicationContext

    override fun permitido(): Boolean {
        val ops = app.getSystemService(AppOpsManager::class.java) ?: return false
        val modo = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName)
        }
        return modo == AppOpsManager.MODE_ALLOWED
    }

    override fun pedirPermissao() = app.abrirDoFundo(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))

    override suspend fun uso(dia: LocalDate): List<UsoApp>? = withContext(Dispatchers.IO) {
        runCatching {
            val zona = ZoneId.systemDefault()
            val inicio = dia.atStartOfDay(zona).toInstant().toEpochMilli()
            val fim = minOf(dia.plusDays(1).atStartOfDay(zona).toInstant().toEpochMilli(), System.currentTimeMillis())
            val sistema = app.getSystemService(UsageStatsManager::class.java)
            // Começa antes para pegar o que já estava aberto à meia-noite.
            val eventos = sistema.queryEvents(inicio - 6 * 3_600_000L, fim)
            val e = UsageEvents.Event()
            val lista = mutableListOf<EventoDeUso>()
            while (eventos.getNextEvent(e)) {
                lista += EventoDeUso(e.packageName.orEmpty(), e.className.orEmpty(), e.timeStamp, e.eventType)
            }
            val pm = app.packageManager
            val inicial = pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
            somarUso(lista, inicio, fim).mapNotNull { (pacote, ms) ->
                // Só o que a pessoa abre: sem a tela inicial nem peças do sistema.
                if (pacote == inicial || pm.getLaunchIntentForPackage(pacote) == null) return@mapNotNull null
                val nome = pm.getApplicationLabel(pm.getApplicationInfo(pacote, 0)).toString()
                if (Bancos.eh(nome, pacote)) null else UsoApp(nome, (ms / 60_000).toInt())
            }
        }.getOrNull()
    }
}
