package ai.bruninha.app.sistema

import ai.bruninha.app.habilidades.Agendado
import ai.bruninha.app.habilidades.AgendaDeAvisos
import ai.bruninha.app.habilidades.GuardaLembretes
import ai.bruninha.app.habilidades.GuardaMemoria
import ai.bruninha.app.habilidades.Lembrete
import ai.bruninha.app.habilidades.Repeticao
import ai.bruninha.app.habilidades.TipoAviso
import ai.bruninha.app.habilidades.proximaVez
import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

private fun instante(q: LocalDateTime) = q.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** Lembretes em preferências privadas próprias, avisados pelo AlarmManager. */
class AgendaAndroid(context: Context) : GuardaLembretes, AgendaDeAvisos {
    private val c = context.applicationContext
    private val prefs = c.getSharedPreferences("lembretes", Context.MODE_PRIVATE)
    private val alarmes = c.getSystemService(AlarmManager::class.java)
    private val avisos = c.getSystemService(NotificationManager::class.java)

    override fun todos(): List<Lembrete> {
        val lista = runCatching { JSONArray(prefs.getString("lista", "[]")) }.getOrElse { JSONArray() }
        return (0 until lista.length()).mapNotNull { i ->
            runCatching {
                val o = lista.getJSONObject(i)
                val relativo = o.has("ms")
                Lembrete(
                    o.getInt("id"),
                    o.getString("texto"),
                    if (relativo) LocalDateTime.ofInstant(Instant.ofEpochMilli(o.getLong("ms")), ZoneId.systemDefault())
                    else LocalDateTime.parse(o.getString("quando")),
                    Repeticao.valueOf(o.getString("repete")),
                    TipoAviso.valueOf(o.getString("tipo")),
                    relativo,
                )
            }.getOrNull()
        }
    }

    private fun gravar(lista: List<Lembrete>, proximo: Int): Boolean {
        val json = JSONArray()
        for (l in lista) {
            val o = JSONObject().put("id", l.id).put("texto", l.texto).put("repete", l.repete.name).put("tipo", l.tipo.name)
            if (l.relativo) o.put("ms", instante(l.quando)) else o.put("quando", l.quando.toString())
            json.put(o)
        }
        return prefs.edit().putString("lista", json.toString()).putInt("proximo", proximo).commit()
    }

    // A voz grava numa thread e o aviso que toca, noutra e com outra instância: sem a trava, um apagaria o do outro.
    override fun salvar(lembrete: Lembrete): Lembrete? = synchronized(TRAVA) {
        val proximo = prefs.getInt("proximo", 1)
        val salvo = if (lembrete.id == 0) lembrete.copy(id = proximo) else lembrete
        val lista = todos().filter { it.id != salvo.id } + salvo
        salvo.takeIf { gravar(lista, if (lembrete.id == 0) proximo + 1 else proximo) }
    }

    override fun apagar(id: Int): Boolean = synchronized(TRAVA) {
        gravar(todos().filter { it.id != id }, prefs.getInt("proximo", 1))
    }

    fun alarmesExatos(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmes.canScheduleExactAlarms()

    /** false = a pessoa não vai ver o aviso. */
    fun podeAvisar(tipo: TipoAviso = TipoAviso.LEMBRETE): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        LembreteReceiver.criarCanais(c)
        return avisos.areNotificationsEnabled() &&
            avisos.getNotificationChannel(LembreteReceiver.canal(tipo))?.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun alarme(id: Int): PendingIntent = PendingIntent.getBroadcast(
        c, id,
        Intent(c, LembreteReceiver::class.java).setAction(LembreteReceiver.TOCAR).putExtra(LembreteReceiver.ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    override fun agendar(lembrete: Lembrete): Agendado = try {
        val quando = instante(lembrete.quando)
        var exato = alarmesExatos()
        if (exato) {
            try {
                alarmes.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, alarme(lembrete.id))
            } catch (_: SecurityException) {
                exato = false // a permissão saiu entre a pergunta e o pedido
            }
        }
        if (!exato) alarmes.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, alarme(lembrete.id))
        when {
            !podeAvisar(lembrete.tipo) -> Agendado.SEM_AVISO
            exato -> Agendado.NO_HORARIO
            else -> Agendado.PODE_ATRASAR
        }
    } catch (_: RuntimeException) {
        Agendado.FALHOU // limite de alarmes do aparelho, por exemplo
    }

    override fun cancelar(id: Int) {
        alarmes.cancel(alarme(id))
        avisos.cancel(id)
    }

    /** O alarme disparou (ou passou com o aparelho desligado): avisa e marca a próxima vez. */
    fun tocar(id: Int) = synchronized(TRAVA) { tocarAgora(id) }

    private fun tocarAgora(id: Int) {
        val l = todos().firstOrNull { it.id == id } ?: return
        // relógio atrasado depois de marcado: ainda não é hora
        if (instante(l.quando) > System.currentTimeMillis() + 60_000) {
            agendar(l)
            return
        }
        LembreteReceiver.mostrar(c, l)
        val proxima = proximaVez(l.quando, l.repete, LocalDateTime.now().plusMinutes(1))
        if (proxima == null) apagar(id) else salvar(l.copy(quando = proxima))?.let { agendar(it) }
    }

    /** Depois de reiniciar, atualizar o app ou mudar a hora ou o fuso. */
    fun reagendar() = synchronized(TRAVA) {
        val agoraMs = System.currentTimeMillis()
        for (l in todos()) if (instante(l.quando) <= agoraMs) tocar(l.id) else agendar(l)
    }

    private companion object {
        val TRAVA = Any()
    }
}

/** Os fatos que a pessoa pediu para guardar, um arquivo privado só deles. */
class MemoriaAndroid(context: Context) : GuardaMemoria {
    private val prefs = context.applicationContext.getSharedPreferences("memoria", Context.MODE_PRIVATE)

    override fun ler(): List<String> = runCatching {
        val lista = JSONArray(prefs.getString("fatos", "[]"))
        (0 until lista.length()).map { lista.getString(it) }
    }.getOrDefault(emptyList())

    override fun salvar(fatos: List<String>): Boolean = prefs.edit().putString("fatos", JSONArray(fatos).toString()).commit()
}
