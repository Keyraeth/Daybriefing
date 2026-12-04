package it.daybriefing.app.data.calendar

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import it.daybriefing.app.data.db.DeadlineEntity
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.data.deadlines.DeadlineRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Un calendario del telefono (Google Calendar e gli altri account sincronizzati). */
data class PhoneCalendar(val id: Long, val name: String, val account: String, val writable: Boolean)

/** Un evento proposto per l'importazione come scadenza. */
data class CalendarEvent(val id: Long, val title: String, val date: LocalDate, val calendarName: String)

data class CalendarSettings(val syncEnabled: Boolean = false, val calendarId: Long? = null)

/**
 * Collegamento con i calendari del telefono tramite CalendarContract: Google Calendar compare qui
 * se l'account Google è sul telefono, e si sincronizza da solo con il cloud. Niente login nell'app.
 *
 * - Importa: eventi dei prossimi 60 giorni → scadenze (restano collegate all'evento).
 * - Esporta / sincronizza: ogni scadenza attiva diventa un evento "tutto il giorno" nel calendario scelto;
 *   se cambia data o titolo l'evento si aggiorna, se la segni come fatta o la elimini l'evento sparisce.
 */
class CalendarSync(
    private val context: Context,
    private val store: DataStore<Preferences>,
    private val deadlines: DeadlineRepository,
) {
    private val syncKey = booleanPreferencesKey("calendar_sync_enabled")
    private val calendarKey = longPreferencesKey("calendar_id")

    val settings: Flow<CalendarSettings> = store.data.map { CalendarSettings(it[syncKey] ?: false, it[calendarKey]) }

    suspend fun setSync(enabled: Boolean, calendarId: Long?) = store.edit {
        it[syncKey] = enabled
        if (calendarId != null) it[calendarKey] = calendarId else it.remove(calendarKey)
    }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    suspend fun calendars(): List<PhoneCalendar> = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext emptyList()
        val out = mutableListOf<PhoneCalendar>()
        runLogged("Calendari del telefono non letti") {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(
                    CalendarContract.Calendars._ID,
                    CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                    CalendarContract.Calendars.ACCOUNT_NAME,
                    CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
                ),
                "${CalendarContract.Calendars.VISIBLE} = 1",
                null,
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    out += PhoneCalendar(
                        id = c.getLong(0),
                        name = c.getString(1) ?: "?",
                        account = c.getString(2) ?: "",
                        writable = c.getInt(3) >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR,
                    )
                }
            }
        }
        out
    }

    /** Eventi dei prossimi [days] giorni, esclusi quelli creati da Daybriefing e quelli già importati. */
    suspend fun upcomingEvents(days: Long = 60): List<CalendarEvent> = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext emptyList()
        val linked = deadlines.allEntities().mapNotNull { it.calendarEventId }.toSet()
        val names = calendars().associate { it.id to it.name }
        val start = Instant.now().minusSeconds(24 * 3600).toEpochMilli()
        val end = Instant.now().plusSeconds(days * 24 * 3600).toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, start)
            ContentUris.appendId(it, end)
        }.build()
        val out = mutableListOf<CalendarEvent>()
        runLogged("Eventi del calendario non letti") {
            context.contentResolver.query(
                uri,
                arrayOf(
                    CalendarContract.Instances.EVENT_ID,
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.ALL_DAY,
                    CalendarContract.Instances.CALENDAR_ID,
                    CalendarContract.Instances.DESCRIPTION,
                ),
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val description = c.getString(5).orEmpty()
                    if (id in linked || description.contains(MARKER)) continue
                    val title = c.getString(1)?.ifBlank { null } ?: continue
                    val allDay = c.getInt(3) == 1
                    // Gli eventi "tutto il giorno" sono salvati a mezzanotte UTC.
                    val zone = if (allDay) ZoneOffset.UTC else ZoneId.systemDefault()
                    val date = Instant.ofEpochMilli(c.getLong(2)).atZone(zone).toLocalDate()
                    out += CalendarEvent(id, title, date, names[c.getLong(4)].orEmpty())
                }
            }
        }
        out.distinctBy { it.id }
    }

    /**
     * Porta le scadenze nel calendario scelto. Sicura da chiamare spesso:
     * aggiorna solo ciò che è cambiato e rimuove gli eventi di scadenze fatte o eliminate.
     */
    suspend fun syncAll() = syncLock.withLock { syncAllNow() }

    // Una sincronizzazione alla volta (ritorno nell'app, salvataggi, avvisi in background): due insieme potevano
    // scambiarsi per copie in più gli eventi appena creati dall'altra e cancellarli.
    private val syncLock = Mutex()

    private suspend fun syncAllNow() = withContext(Dispatchers.IO) {
        val s = settings.first()
        val calendarId = s.calendarId
        if (!s.syncEnabled || calendarId == null || !hasPermission()) return@withContext
        val all = deadlines.allEntities()
        // Dopo un ripristino le scadenze tornano con gli stessi numeri ma senza l'id dell'evento (vale solo su quel
        // telefono, non è nel backup): si ricollegano all'evento che porta il loro "#id" invece di crearne un altro.
        // Prima nasceva una copia a ogni ripristino (revisione del 17/11/2026, parte 3, punto 6).
        val oursBefore = ourEvents(calendarId)

        all.forEach { d ->
            if (d.completedAt != null) {
                d.calendarEventId?.let {
                    deleteOurEvent(it)
                    deadlines.linkCalendarEvent(d.id, null)
                }
            } else {
                val existing = d.calendarEventId?.takeIf { eventExists(it) }
                    ?: ourEventFor(oursBefore, d.id)?.also { deadlines.linkCalendarEvent(d.id, it) }
                if (existing != null) updateEvent(existing, d) else {
                    val newId = insertEvent(calendarId, d)
                    if (newId != null) deadlines.linkCalendarEvent(d.id, newId)
                }
            }
        }
        // Eventi creati da noi per scadenze che non esistono più (eliminate) e copie in più (anche quelle lasciate
        // dai ripristini di prima). I collegamenti si rileggono: «fatta», «Annulla» o un ripristino possono averli
        // cambiati nel frattempo.
        val links = deadlines.allEntities().filter { it.completedAt == null }.associate { it.id to it.calendarEventId }
        extraEvents(ourEvents(calendarId), links).forEach { deleteOurEvent(it) }
    }

    private fun eventUri(eventId: Long) = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)

    private fun values(d: DeadlineEntity) = ContentValues().apply {
        val f = eventFields(d.title, d.dueEpochDay)
        put(CalendarContract.Events.TITLE, f.title)
        put(CalendarContract.Events.DTSTART, f.start)
        put(CalendarContract.Events.DTEND, f.end)
        put(CalendarContract.Events.ALL_DAY, f.allDay)
        put(CalendarContract.Events.EVENT_TIMEZONE, f.timeZone)
    }

    private fun insertEvent(calendarId: Long, d: DeadlineEntity): Long? = runLogged("Evento della scadenza non creato") {
        val v = values(d).apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.DESCRIPTION, "$MARKER #${d.id}")
        }
        context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v)?.lastPathSegment?.toLongOrNull()
    }.getOrNull()

    /**
     * Aggiorna solo gli eventi creati da Daybriefing. Un evento dell'utente importato come scadenza resta com'è
     * (scelta dell'utente del 17/11/2026): prima veniva riscritto come evento di tutto il giorno e perdeva l'ora.
     * Un nostro evento già uguale non si riscrive (revisione, punto 31): `syncAll` gira a ogni ritorno nell'app e ogni
     * scrittura segna l'evento come cambiato, quindi Google Calendar rimandava online tutti gli eventi ogni volta.
     */
    private fun updateEvent(eventId: Long, d: DeadlineEntity) {
        runLogged("Evento della scadenza non aggiornato") {
            val current = context.contentResolver.query(
                eventUri(eventId),
                arrayOf(
                    CalendarContract.Events.DESCRIPTION,
                    CalendarContract.Events.TITLE,
                    CalendarContract.Events.DTSTART,
                    CalendarContract.Events.DTEND,
                    CalendarContract.Events.ALL_DAY,
                    CalendarContract.Events.EVENT_TIMEZONE,
                ),
                null, null, null,
            )?.use { c ->
                if (!c.moveToFirst() || !c.getString(0).orEmpty().contains(MARKER)) return@runLogged
                EventFields(c.getString(1).orEmpty(), c.getLong(2), c.getLong(3), c.getInt(4), c.getString(5).orEmpty())
            } ?: return@runLogged
            if (current != eventFields(d.title, d.dueEpochDay)) context.contentResolver.update(eventUri(eventId), values(d), null, null)
        }
    }

    /** Vero se l'evento porta il nostro segno nella descrizione. */
    private fun isOurs(eventId: Long): Boolean =
        context.contentResolver.query(
            eventUri(eventId),
            arrayOf(CalendarContract.Events.DESCRIPTION),
            null, null, null,
        )?.use { it.moveToFirst() && it.getString(0).orEmpty().contains(MARKER) } ?: false

    private fun eventExists(eventId: Long): Boolean = runLogged("Evento della scadenza non trovato") {
        context.contentResolver.query(
            eventUri(eventId),
            arrayOf(CalendarContract.Events._ID, CalendarContract.Events.DELETED),
            null, null, null,
        )?.use { it.moveToFirst() && it.getInt(1) == 0 } ?: false
    }.getOrDefault(false)

    /** Cancella solo eventi creati da Daybriefing (mai quelli dell'utente importati come scadenze). */
    private fun deleteOurEvent(eventId: Long) {
        runLogged("Evento della scadenza non cancellato") { if (isOurs(eventId)) context.contentResolver.delete(eventUri(eventId), null, null) }
    }

    /** (id evento, id scadenza) degli eventi creati da noi nel calendario. */
    private fun ourEvents(calendarId: Long): List<Pair<Long, Long>> = runLogged("Eventi dell'app nel calendario non letti") {
        val out = mutableListOf<Pair<Long, Long>>()
        context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            arrayOf(CalendarContract.Events._ID, CalendarContract.Events.DESCRIPTION),
            "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events.DELETED} = 0 AND ${CalendarContract.Events.DESCRIPTION} LIKE ?",
            arrayOf(calendarId.toString(), "%$MARKER%"),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val deadlineId = Regex("#(\\d+)").find(c.getString(1).orEmpty())?.groupValues?.get(1)?.toLongOrNull() ?: continue
                out += c.getLong(0) to deadlineId
            }
        }
        out
    }.getOrDefault(emptyList())

    /** Ciò che l'app scrive in un suo evento (o ciò che c'è già nel calendario, per confrontarlo). */
    data class EventFields(val title: String, val start: Long, val end: Long, val allDay: Int, val timeZone: String)

    companion object {
        /** Segno lasciato nella descrizione degli eventi creati dall'app. */
        const val MARKER = "[Daybriefing]"

        /** L'evento di una scadenza: tutto il giorno, salvato a mezzanotte UTC come vuole il calendario. */
        fun eventFields(title: String, dueEpochDay: Long): EventFields {
            val start = LocalDate.ofEpochDay(dueEpochDay).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            return EventFields(title, start, start + 24 * 3600 * 1000L, 1, "UTC")
        }

        /** Il nostro evento ([ours]: id evento → id scadenza) della scadenza [deadlineId]: il più vecchio, se sono più d'uno. */
        fun ourEventFor(ours: List<Pair<Long, Long>>, deadlineId: Long): Long? =
            ours.filter { it.second == deadlineId }.minOfOrNull { it.first }

        /**
         * Nostri eventi da cancellare, dati i collegamenti delle scadenze attive ([links]: id scadenza → id evento):
         * quelli di scadenze non più attive e quelli di una scadenza attiva diversi dal suo evento. Una scadenza
         * attiva senza evento (inserimento non riuscito) tiene i suoi: meglio una copia in più che nessun evento.
         */
        fun extraEvents(ours: List<Pair<Long, Long>>, links: Map<Long, Long?>): List<Long> =
            ours.filter { (eventId, deadlineId) ->
                if (deadlineId !in links) true else links[deadlineId].let { linked -> linked != null && linked != eventId }
            }.map { it.first }
    }
}
