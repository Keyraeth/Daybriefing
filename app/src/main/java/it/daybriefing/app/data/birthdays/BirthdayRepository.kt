package it.daybriefing.app.data.birthdays

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract.Events
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.data.db.BirthdayDao
import it.daybriefing.app.data.db.BirthdayEntity
import it.daybriefing.app.model.Birthday
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Compleanni presi dalla rubrica del telefono. Facoltativo (spento di base) e serve il permesso
 * "Contatti": i dati si leggono ogni volta dalla rubrica e non vengono copiati nell'app.
 * In più, compleanni importati da Google Calendar o da un file di testo (salvati solo nel telefono).
 */
class BirthdayRepository(
    private val context: Context,
    private val store: DataStore<Preferences>,
    private val dao: BirthdayDao,
) {

    private val enabledKey = booleanPreferencesKey("birthdays_enabled")

    val enabled: Flow<Boolean> = store.data.map { it[enabledKey] ?: false }

    suspend fun setEnabled(on: Boolean) = store.edit { it[enabledKey] = on }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Compleanni importati (calendario o file), salvati solo nel telefono. */
    val importedCount: Flow<Int> = dao.observeAll().map { it.size }

    /** Compleanni dei prossimi [withinDays] giorni (0 = oggi), dal più vicino: rubrica (se attiva) + importati. */
    suspend fun upcoming(today: LocalDate, withinDays: Int = 7): List<Birthday> {
        val fromContacts = if (enabled.first() && hasPermission()) readAll() else emptyList()
        val imported = dao.all().map { Birthday(it.name, it.month, it.day, it.year) }
        return (fromContacts + imported)
            .distinctPeople()
            .filter { it.daysUntil(today) <= withinDays }
            .sortedBy { it.daysUntil(today) }
    }

    /** Salva i compleanni importati; restituisce quanti sono nuovi. */
    suspend fun import(list: List<Birthday>, source: String): Int {
        val ids = dao.insertAll(list.map { b -> BirthdayEntity(name = b.name.trim(), month = b.month, day = b.day, year = b.year, source = source) })
        return ids.count { id -> id != -1L }
    }

    suspend fun clearImported() = dao.deleteAll()

    /**
     * Compleanni dagli eventi dei calendari scelti (Google Calendar, ecc.): eventi che si ripetono ogni anno
     * o che si chiamano "Compleanno di…" / "…'s birthday". Il nome si ricava dal titolo.
     */
    suspend fun fromCalendars(calendarIds: List<Long>): List<Birthday> = withContext(Dispatchers.IO) {
        if (calendarIds.isEmpty()) return@withContext emptyList()
        val out = mutableListOf<Birthday>()
        val projection = arrayOf(Events.TITLE, Events.DTSTART, Events.RRULE, Events.ALL_DAY)
        val selection = "${Events.CALENDAR_ID} IN (${calendarIds.joinToString(",")}) AND ${Events.DELETED} = 0"
        runLogged("Compleanni dei calendari non letti") {
            context.contentResolver.query(Events.CONTENT_URI, projection, selection, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val title = c.getString(0) ?: continue
                    val start = c.getLong(1)
                    val rrule = c.getString(2).orEmpty()
                    val allDay = c.getInt(3) == 1
                    val name = CalendarBirthdayNames.nameOf(title, yearly = rrule.contains("YEARLY", ignoreCase = true)) ?: continue
                    val zone = if (allDay) ZoneOffset.UTC else ZoneId.systemDefault()
                    val date = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
                    // L'anno dell'evento è quello di nascita solo se l'evento si ripete da allora.
                    val year = date.year.takeIf { y -> y in 1900..LocalDate.now().year && rrule.isNotBlank() }
                    out += Birthday(name, date.monthValue, date.dayOfMonth, year)
                }
            }
        }
        out.distinctPeople()
    }

    private suspend fun readAll(): List<Birthday> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            ContactsContract.Data.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Event.START_DATE,
        )
        val selection = "${ContactsContract.Data.MIMETYPE} = ? AND ${ContactsContract.CommonDataKinds.Event.TYPE} = ?"
        val args = arrayOf(
            ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY.toString(),
        )
        val out = mutableListOf<Birthday>()
        runLogged("Compleanni dei contatti non letti") {
            context.contentResolver.query(ContactsContract.Data.CONTENT_URI, projection, selection, args, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0) ?: continue
                    val date = c.getString(1) ?: continue
                    BirthdayParser.parse(date)?.let { (m, d, y) -> out += Birthday(name, m, d, y) }
                }
            }
        }
        out.distinctBy { it.name to (it.month to it.day) }
    }
}

/** Stessa persona e stesso giorno (senza badare alle maiuscole): il compleanno si tiene una volta sola. */
internal fun List<Birthday>.distinctPeople(): List<Birthday> = distinctBy { Triple(it.name.lowercase(), it.month, it.day) }

/** Le rubriche salvano le date in formati diversi: "1990-05-14", "--05-14" (senza anno), "19900514". */
object BirthdayParser {
    private val iso = Regex("^(\\d{4})-(\\d{1,2})-(\\d{1,2})")
    private val noYear = Regex("^--(\\d{1,2})-?(\\d{1,2})")
    private val compact = Regex("^(\\d{4})(\\d{2})(\\d{2})$")
    private val dayFirst = Regex("^(\\d{1,2})[./](\\d{1,2})[./](\\d{4})$") // 14/05/1990

    fun parse(raw: String): Triple<Int, Int, Int?>? {
        val s = raw.trim()
        iso.find(s)?.let { m -> return valid(m.groupValues[2].toInt(), m.groupValues[3].toInt(), m.groupValues[1].toInt()) }
        noYear.find(s)?.let { m -> return valid(m.groupValues[1].toInt(), m.groupValues[2].toInt(), null) }
        compact.find(s)?.let { m -> return valid(m.groupValues[2].toInt(), m.groupValues[3].toInt(), m.groupValues[1].toInt()) }
        dayFirst.find(s)?.let { m -> return valid(m.groupValues[2].toInt(), m.groupValues[1].toInt(), m.groupValues[3].toInt()) }
        return null
    }

    private fun valid(month: Int, day: Int, year: Int?): Triple<Int, Int, Int?>? {
        if (month !in 1..12 || day !in 1..31) return null
        // Alcune rubriche usano 1604 o 0000 come "anno sconosciuto".
        val y = year?.takeIf { it in 1900..2100 }
        return Triple(month, day, y)
    }
}

/** Ricava il nome della persona dal titolo di un evento-compleanno. */
object CalendarBirthdayNames {
    private val patterns = listOf(
        Regex("""^compleanno\s+(di|del|della|dello)\s+(.+)$""", RegexOption.IGNORE_CASE) to 2,
        Regex("""^(.+?)\s*[-–:]?\s*compleanno$""", RegexOption.IGNORE_CASE) to 1,
        Regex("""^(.+?)'s\s+birthday$""", RegexOption.IGNORE_CASE) to 1,
        Regex("""^birthday\s*[-–:]?\s*(.+)$""", RegexOption.IGNORE_CASE) to 1,
        Regex("""^buon\s+compleanno\s+(.+)$""", RegexOption.IGNORE_CASE) to 1,
    )

    private val symbols = Regex("""[\p{So}\p{Cn}]""")

    /** Null se l'evento non sembra un compleanno (titolo senza la parola e non annuale). */
    fun nameOf(title: String, yearly: Boolean): String? {
        val t = title.replace(symbols, "").trim()
        patterns.forEach { (re, g) -> re.find(t)?.let { return it.groupValues[g].trim().ifEmpty { null } } }
        return if (yearly && t.isNotEmpty()) t else null
    }
}
