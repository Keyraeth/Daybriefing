package it.daybriefing.app.model

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.time.DayOfWeek
import java.time.LocalTime

/**
 * Come si scrivono le ore (Impostazioni › Aspetto › Ora): «Automatica» segue l'impostazione 12/24 ore del telefono
 * (scelta dell'utente del 24/11/2026). Il nome è salvato: valori nuovi in fondo, mai rinominare.
 */
enum class ClockFormat { AUTO, H24, H12;

    fun isTwelveHour(phone24: Boolean): Boolean = when (this) {
        AUTO -> !phone24
        H24 -> false
        H12 -> true
    }
}

/**
 * Formato delle ore di tutta l'app, letto da [hhmm]. Sta in SharedPreferences e non nel DataStore delle impostazioni
 * perché serve **subito e senza attese** anche a sveglie, promemoria e widget, che scrivono le ore fuori da una
 * coroutine o prima che il DataStore sia letto: [init] lo legge all'avvio del processo (`DaybriefingApp.onCreate`).
 * I valori sono stati di Compose, così le schermate si ridisegnano quando cambiano. Non va nel backup, come l'unità
 * della temperatura (25/11/2026).
 */
object Clock {
    private const val PREFS = "clock"
    private const val KEY_FORMAT = "format"

    private var prefs: SharedPreferences? = null
    private var appContext: Context? = null

    var format by mutableStateOf(ClockFormat.AUTO)
        private set
    /** Impostazione 12/24 ore del telefono, riletta a ogni ritorno nell'app e quando il telefono la cambia. */
    private var phone24 by mutableStateOf(true)

    val twelveHour: Boolean get() = format.isTwelveHour(phone24)

    fun init(context: Context) {
        appContext = context.applicationContext
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs = it }
        format = enumOrNull<ClockFormat>(p.getString(KEY_FORMAT, null)) ?: ClockFormat.AUTO
        refreshPhone()
    }

    fun choose(f: ClockFormat) {
        format = f
        prefs?.edit { putString(KEY_FORMAT, f.name) }
    }

    fun refreshPhone() {
        appContext?.let { phone24 = android.text.format.DateFormat.is24HourFormat(it) }
    }
}

private const val AM = "AM"
private const val PM = "PM"

/**
 * Orario: «08:05» a 24 ore, «8:05 AM» a 12 ore (scelta dell'utente del 25/11/2026: «AM»/«PM» anche in italiano).
 * Lo spazio prima di AM/PM non va a capo. Le cifre sono quelle del telefono, come nel resto dell'app.
 */
fun hhmm(hour: Int, minute: Int, twelve: Boolean = Clock.twelveHour): String =
    if (twelve) "%d:%02d %s".format(hour12(hour), minute, amPm(hour)) else "%02d:%02d".format(hour, minute)

fun hhmm(t: LocalTime, twelve: Boolean = Clock.twelveHour) = hhmm(t.hour, t.minute, twelve)

/**
 * Solo l'ora, per le strisce delle ore del meteo: «09» o «9» ([twoDigits]) a 24 ore, come prima; «9 AM» a 12 ore
 * (scelta dell'utente del 25/11/2026). Le cifre restano quelle di prima: del telefono con [twoDigits], normali senza.
 */
fun hourLabel(hour: Int, twoDigits: Boolean, twelve: Boolean = Clock.twelveHour): String = when {
    twelve -> "%d %s".format(hour12(hour), amPm(hour))
    twoDigits -> "%02d".format(hour)
    else -> hour.toString()
}

/** Ora piena nelle frasi («pioggia dalle 9:00»): a 24 ore senza lo zero davanti, come prima; a 12 ore «9:00 AM». */
fun onTheHour(hour: Int, twelve: Boolean = Clock.twelveHour): String =
    if (twelve) hhmm(hour, 0, twelve = true) else "%d:00".format(hour)

private fun hour12(hour: Int) = if (hour % 12 == 0) 12 else hour % 12
private fun amPm(hour: Int) = if (hour < 12) AM else PM

/** Orario salvato come minuti dalla mezzanotte (01:15 → 75). */
fun LocalTime.toMinuteOfDay(): Int = hour * 60 + minute

/** Il contrario di [toMinuteOfDay]: 75 → 01:15. */
fun minuteOfDayToTime(minute: Int): LocalTime = LocalTime.of(minute / 60, minute % 60)

/** Giorni della settimana salvati come bit (lunedì = 1, … domenica = 64); 127 = tutti, cioè nessuna scelta. */
internal fun weekdaysOfMask(mask: Int): Set<DayOfWeek> =
    if (mask == 127) emptySet() else DayOfWeek.entries.filter { mask and (1 shl (it.value - 1)) != 0 }.toSet()

internal fun Set<DayOfWeek>.toWeekdaysMask(): Int = if (isEmpty()) 127 else fold(0) { acc, d -> acc or (1 shl (d.value - 1)) }
