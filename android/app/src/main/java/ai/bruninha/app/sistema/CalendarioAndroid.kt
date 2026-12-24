package ai.bruninha.app.sistema

import ai.bruninha.app.habilidades.Calendario
import ai.bruninha.app.habilidades.Evento
import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.JulianFields

/** Agenda do aparelho, só leitura. */
class CalendarioAndroid(contexto: Context) : Calendario {
    private val app = contexto.applicationContext

    override fun permitido() =
        app.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    override suspend fun eventos(dia: LocalDate): List<Evento>? = withContext(Dispatchers.IO) {
        val zona = ZoneId.systemDefault()
        // Folga de um dia: evento de dia inteiro é gravado em UTC; quem decide o dia são START_DAY e END_DAY.
        val endereco = Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, dia.minusDays(1).atStartOfDay(zona).toInstant().toEpochMilli())
            ContentUris.appendId(it, dia.plusDays(2).atStartOfDay(zona).toInstant().toEpochMilli())
        }.build()
        val juliano = dia.getLong(JulianFields.JULIAN_DAY).toString()
        runCatching {
            app.contentResolver.query(
                endereco,
                arrayOf(Instances.TITLE, Instances.BEGIN, Instances.ALL_DAY, Instances.START_DAY, Instances.STATUS),
                "${Instances.VISIBLE} = 1 AND ${Instances.START_DAY} <= ? AND ${Instances.END_DAY} >= ?",
                arrayOf(juliano, juliano),
                "${Instances.BEGIN} ASC",
            )?.use { c ->
                buildList {
                    while (c.moveToNext() && size < 50) {
                        if (!c.isNull(4) && c.getInt(4) == Events.STATUS_CANCELED) continue
                        // O que começou antes de hoje vale pelo dia todo.
                        val inteiro = c.getInt(2) == 1 || c.getLong(3) < juliano.toLong()
                        val hora = if (inteiro) null else Instant.ofEpochMilli(c.getLong(1)).atZone(zona).toLocalTime()
                        add(Evento(c.getString(0).orEmpty(), hora))
                    }
                }
            }
        }.getOrNull()
    }
}
