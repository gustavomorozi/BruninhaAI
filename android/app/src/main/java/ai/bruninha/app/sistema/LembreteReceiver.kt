package ai.bruninha.app.sistema

import ai.bruninha.app.TelaInicial
import ai.bruninha.app.R
import ai.bruninha.app.habilidades.Agendado
import ai.bruninha.app.habilidades.Lembrete
import ai.bruninha.app.habilidades.TipoAviso
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.provider.Settings
import java.time.LocalDateTime

/** Toca os lembretes, trata "Feito" e "Adiar" e remarca tudo quando o sistema muda. */
class LembreteReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val agenda = AgendaAndroid(context)
        val id = intent.getIntExtra(ID, 0)
        val avisos = context.getSystemService(NotificationManager::class.java)
        when (intent.action) {
            TOCAR -> agenda.tocar(id)
            FEITO -> avisos.cancel(id)
            ADIAR -> {
                val texto = intent.getStringExtra(TEXTO) ?: return
                val novo = agenda.salvar(
                    Lembrete(0, texto, LocalDateTime.now().plusMinutes(10), tipo = TipoAviso.LEMBRETE, relativo = true),
                ) ?: return
                // sem confirmação da agenda o aviso fica na tela
                if (agenda.agendar(novo) == Agendado.FALHOU) agenda.apagar(novo.id) else avisos.cancel(id)
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED, AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
            -> agenda.reagendar()
        }
    }

    companion object {
        private const val CANAL = "lembretes"
        private const val ALARMES = "alarmes"
        const val ID = "id"
        private const val TEXTO = "texto"
        const val TOCAR = "ai.bruninha.app.TOCAR"
        private const val FEITO = "ai.bruninha.app.FEITO"
        private const val ADIAR = "ai.bruninha.app.ADIAR"

        /** Alarme e timer tocam como despertador: pelo volume de alarme, mesmo no silencioso. */
        fun canal(tipo: TipoAviso) = if (tipo == TipoAviso.LEMBRETE) CANAL else ALARMES

        fun criarCanais(c: Context) {
            val som = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: Settings.System.DEFAULT_ALARM_ALERT_URI
            val alarmes = NotificationChannel(ALARMES, "Alarmes e timers", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(som, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
                enableVibration(true)
            }
            c.getSystemService(NotificationManager::class.java).createNotificationChannels(
                listOf(NotificationChannel(CANAL, "Lembretes", NotificationManager.IMPORTANCE_HIGH), alarmes),
            )
        }

        fun mostrar(c: Context, l: Lembrete) {
            criarCanais(c)
            val titulo = when (l.tipo) {
                TipoAviso.LEMBRETE -> "Lembrete"
                TipoAviso.ALARME -> "Alarme"
                TipoAviso.TEMPORIZADOR -> "Timer terminado"
            }
            fun base() = Notification.Builder(c, canal(l.tipo)).setSmallIcon(R.drawable.ic_notificacao).setContentTitle(titulo)
            fun acao(nome: String, acao: String) = Notification.Action.Builder(
                Icon.createWithResource(c, R.drawable.ic_notificacao), nome,
                PendingIntent.getBroadcast(
                    c, l.id,
                    Intent(c, LembreteReceiver::class.java).setAction(acao).putExtra(ID, l.id).putExtra(TEXTO, l.texto),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            ).build()
            val feito = acao("Feito", FEITO)
            val adiar = acao("Adiar 10 min", ADIAR)
            val aviso = base()
                .setContentText(l.texto)
                .setStyle(Notification.BigTextStyle().bigText(l.texto))
                .setCategory(if (l.tipo == TipoAviso.LEMBRETE) Notification.CATEGORY_REMINDER else Notification.CATEGORY_ALARM)
                // na tela bloqueada só o título, sem o texto
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(base().addAction(feito).addAction(adiar).build())
                .setContentIntent(
                    PendingIntent.getActivity(c, l.id, Intent(c, TelaInicial::class.java), PendingIntent.FLAG_IMMUTABLE),
                )
                .setAutoCancel(true)
                .addAction(feito)
                .addAction(adiar)
                .build()
            // Repete o som até a pessoa ver.
            if (l.tipo != TipoAviso.LEMBRETE) aviso.flags = aviso.flags or Notification.FLAG_INSISTENT
            c.getSystemService(NotificationManager::class.java).notify(l.id, aviso)
        }
    }
}
