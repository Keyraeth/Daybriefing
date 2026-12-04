package it.daybriefing.app.dashboard

import android.content.res.Resources
import it.daybriefing.app.R
import it.daybriefing.app.data.ItalianAd
import it.daybriefing.app.model.AlertLevel
import it.daybriefing.app.model.Birthday
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.Dose
import it.daybriefing.app.model.Todo
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.model.hourLabel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Testo di «Ascolta il riepilogo» in cima a 'Oggi', nel modo «Amichevole» scelto dall'utente il 25/11/2026 (esempio
 * approvato in `docs/aree/notizie.md`): saluto, giorno, meteo della prima città, pioggia con il consiglio, scadenze,
 * compleanni, medicine, cose da fare e per finire le notizie nuove. Quello che manca si salta, senza frasi vuote.
 * Prima era un elenco secco costruito dentro `DashboardHeader`.
 */

/** Momento della giornata di una dose: «Stamattina alle 8», «Stasera alle 20». */
enum class PartOfDay {
    NIGHT, MORNING, AFTERNOON, EVENING;

    companion object {
        fun of(hour: Int): PartOfDay = when (hour) {
            in 0..4 -> NIGHT
            in 5..11 -> MORNING
            in 12..17 -> AFTERNOON
            else -> EVENING
        }
    }
}

/**
 * Come si attacca un'ora alla frase: «alle 16», ma «all'una» e «a mezzanotte» (trovato dal revisore il 25/11/2026: con
 * «ogni 8 ore» dalle 8 c'è sempre una dose alle 00:00, che si sentiva «Stanotte alle 0»).
 */
enum class TimeForm {
    NORMAL, ONE, MIDNIGHT;

    companion object {
        fun of(hour: Int, minute: Int, twelveHour: Boolean): TimeForm = when {
            hour == 0 && minute == 0 -> MIDNIGHT
            hour == 1 || (twelveHour && hour == 13) -> ONE
            else -> NORMAL
        }
    }
}

/** Meteo della prima città, con le temperature già nell'unità scelta. [city] null = posizione senza nome. */
data class SpokenWeather(
    val city: String?,
    val now: Int,
    val min: Int,
    val max: Int,
    val alert: AlertLevel,
    val rainingNow: Boolean,
    /** Prima ora di pioggia probabile di oggi, o null. */
    val rainHour: Int?,
)

/** Le frasi, nella lingua dell'app ([ResourceSpokenWords]; nei test un finto vocabolario). */
interface SpokenWords {
    fun day(date: LocalDate): String
    fun weather(city: String?, now: Int, min: Int, max: Int): String
    fun alert(level: AlertLevel): String
    fun rainNow(): String
    /** [from] = «Dalle 16», con la preposizione ([from]). */
    fun rainFrom(from: String): String
    fun deadline(title: String, daysLeft: Int, due: LocalDate): String
    fun moreDeadlines(n: Int): String
    fun birthday(name: String, age: Int?, today: Boolean): String
    /** [names] null = senza i nomi delle medicine (interruttore spento, il predefinito). */
    fun doses(part: PartOfDay, at: String, count: Int, names: List<String>?): String
    fun todoAt(title: String, at: String): String
    fun todos(list: String, more: Int): String
    fun freeDay(): String
    fun newsSingle(title: String): String
    fun newsIntro(count: Int): String
    /** [index] 0, 1 o 2: «La prima», «La seconda», «La terza». */
    fun newsItem(index: Int, title: String): String
    /** «alle 16», «all'una», «a mezzanotte». */
    fun at(hour: Int, minute: Int): String
    /** «Dalle 16», «Dall'una», «Da mezzanotte». */
    fun from(hour: Int, minute: Int): String
    fun list(items: List<String>): String
}

object SpokenSummary {
    const val MAX_DEADLINES = 3
    const val MAX_TODOS = 5
    const val MAX_NEWS = 3

    /**
     * @param doses dosi di oggi (si dicono solo quelle non prese, raggruppate per orario)
     * @param todos cose da fare di oggi e rimaste indietro (si dicono solo quelle non fatte)
     * @param newsCount notizie nuove in tutto; [newsTitles] i titoli delle prime, in ordine
     */
    fun build(
        w: SpokenWords,
        greeting: String,
        today: LocalDate,
        weather: SpokenWeather?,
        pollen: String?,
        deadlines: List<Deadline>,
        birthdays: List<Birthday>,
        doses: List<Dose>,
        todos: List<Todo>,
        medicineNames: Boolean,
        newsCount: Int,
        newsTitles: List<String>,
    ): String {
        val out = mutableListOf("$greeting!", w.day(today))

        weather?.let { c ->
            out += w.weather(c.city, c.now, c.min, c.max)
            if (c.alert != AlertLevel.NONE) out += w.alert(c.alert)
            when {
                c.rainingNow -> out += w.rainNow()
                c.rainHour != null -> out += w.rainFrom(w.from(c.rainHour, 0))
            }
        }
        pollen?.let { out += it }

        deadlines.take(MAX_DEADLINES).forEach { d -> out += w.deadline(d.title, d.daysLeft(today), d.dueDate) }
        if (deadlines.size > MAX_DEADLINES) out += w.moreDeadlines(deadlines.size - MAX_DEADLINES)

        birthdays.filter { it.daysUntil(today) <= 1 }.forEach { b ->
            out += w.birthday(b.name, b.ageAtNext(today), today = b.daysUntil(today) == 0)
        }

        doses.filter { !it.taken }.groupBy { it.time }.toSortedMap().forEach { (time, group) ->
            out += w.doses(
                PartOfDay.of(time.hour),
                w.at(time.hour, time.minute),
                group.size,
                if (medicineNames) group.map { it.medicine.name } else null,
            )
        }

        val open = todos.filter { !it.done }
        if (open.isNotEmpty()) {
            val items = open.take(MAX_TODOS).map { t -> t.time?.let { tm -> w.todoAt(t.title, w.at(tm.hour, tm.minute)) } ?: t.title }
            out += w.todos(w.list(items), (open.size - MAX_TODOS).coerceAtLeast(0))
        } else if (deadlines.isEmpty()) {
            out += w.freeDay()
        }

        val titles = newsTitles.map { it.trim().trimEnd('.') }.filter { it.isNotEmpty() }
        when {
            newsCount <= 0 -> Unit
            newsCount == 1 && titles.isNotEmpty() -> out += w.newsSingle(titles.first())
            else -> {
                out += w.newsIntro(newsCount)
                titles.take(MAX_NEWS).forEachIndexed { i, t -> out += w.newsItem(i, t) }
            }
        }
        return out.joinToString("\n")
    }
}

/** Le frasi da `strings.xml`, con le ore come le vuole l'utente (12 o 24 ore). */
class ResourceSpokenWords(private val res: Resources, private val twelveHour: Boolean) : SpokenWords {
    private val locale: Locale get() = Locale.getDefault()
    private fun String.capitalized() = replaceFirstChar { it.titlecase(locale) }

    override fun day(date: LocalDate): String =
        res.getString(R.string.speak_today, date.format(DateTimeFormatter.ofPattern(res.getString(R.string.speak_date_pattern), locale)))

    override fun weather(city: String?, now: Int, min: Int, max: Int): String {
        // Il numero che decide «grado/gradi» è quello di adesso; «-1 grado» come «1 grado».
        val q = kotlin.math.abs(now)
        return if (city == null) res.getQuantityString(R.plurals.speak_weather_here, q, now, min, max)
        else ItalianAd.text(res, res.getQuantityString(R.plurals.speak_weather, q, city, now, min, max), city)
    }

    override fun alert(level: AlertLevel): String = res.getString(
        when (level) {
            AlertLevel.RED -> R.string.speak_alert_red
            AlertLevel.ORANGE -> R.string.speak_alert_orange
            AlertLevel.YELLOW, AlertLevel.NONE -> R.string.speak_alert_yellow
        },
    )

    override fun rainNow(): String = res.getString(R.string.speak_rain_now)
    override fun rainFrom(from: String): String = res.getString(R.string.speak_rain_from, from)

    override fun deadline(title: String, daysLeft: Int, due: LocalDate): String = when {
        daysLeft < 0 -> res.getQuantityString(R.plurals.speak_deadline_overdue, -daysLeft, -daysLeft, title)
        daysLeft == 0 -> res.getString(R.string.speak_deadline_today, title)
        daysLeft == 1 -> res.getString(R.string.speak_deadline_tomorrow, title)
        daysLeft < 7 -> res.getString(R.string.speak_deadline_weekday, due.format(DateTimeFormatter.ofPattern("EEEE", locale)).capitalized(), title)
        else -> res.getQuantityString(R.plurals.speak_deadline_in_days, daysLeft, daysLeft, title)
    }

    override fun moreDeadlines(n: Int): String = res.getQuantityString(R.plurals.speak_deadlines_more, n, n)

    override fun birthday(name: String, age: Int?, today: Boolean): String = when {
        age != null && age > 0 -> res.getQuantityString(if (today) R.plurals.speak_birthday_age_today else R.plurals.speak_birthday_age_tomorrow, age, name, age)
        else -> res.getString(if (today) R.string.speak_birthday_today else R.string.speak_birthday_tomorrow, name)
    }

    override fun doses(part: PartOfDay, at: String, count: Int, names: List<String>?): String {
        val p = res.getString(
            when (part) {
                PartOfDay.NIGHT -> R.string.speak_part_night
                PartOfDay.MORNING -> R.string.speak_part_morning
                PartOfDay.AFTERNOON -> R.string.speak_part_afternoon
                PartOfDay.EVENING -> R.string.speak_part_evening
            },
        )
        return if (names != null) res.getQuantityString(R.plurals.speak_doses_named, names.size, p, at, list(names))
        else res.getQuantityString(R.plurals.speak_doses, count, p, at, count)
    }

    override fun todoAt(title: String, at: String): String = res.getString(R.string.speak_todo_at, title, at)

    override fun todos(list: String, more: Int): String =
        if (more == 0) res.getString(R.string.speak_todos, list) else res.getQuantityString(R.plurals.speak_todos_more, more, list, more)

    override fun freeDay(): String = res.getString(R.string.speak_free_day)
    override fun newsSingle(title: String): String = res.getString(R.string.speak_news_single, title)
    override fun newsIntro(count: Int): String = res.getQuantityString(R.plurals.speak_news_intro, count, count)

    override fun newsItem(index: Int, title: String): String = res.getString(
        when (index) {
            0 -> R.string.speak_news_first
            1 -> R.string.speak_news_second
            else -> R.string.speak_news_third
        },
        title,
    )

    /**
     * Ore da ascoltare: a 24 ore «alle 16» in italiano (l'ora piena senza «:00», come nell'esempio approvato) e «16:00»
     * in inglese (`speak_time_hour`); a 12 ore «4 PM» e «4:30 PM», come le scrive l'app.
     */
    override fun at(hour: Int, minute: Int): String = when (TimeForm.of(hour, minute, twelveHour)) {
        TimeForm.MIDNIGHT -> res.getString(R.string.speak_at_midnight)
        TimeForm.ONE -> if (!twelveHour && minute == 0) res.getString(R.string.speak_at_one_oclock) else res.getString(R.string.speak_at_one, time(hour, minute))
        TimeForm.NORMAL -> res.getString(R.string.speak_at, time(hour, minute))
    }

    override fun from(hour: Int, minute: Int): String = when (TimeForm.of(hour, minute, twelveHour)) {
        TimeForm.MIDNIGHT -> res.getString(R.string.speak_from_midnight)
        TimeForm.ONE -> if (!twelveHour && minute == 0) res.getString(R.string.speak_from_one_oclock) else res.getString(R.string.speak_from_one, time(hour, minute))
        TimeForm.NORMAL -> res.getString(R.string.speak_from, time(hour, minute))
    }

    private fun time(hour: Int, minute: Int): String = when {
        twelveHour && minute == 0 -> hourLabel(hour, twoDigits = false, twelve = true)
        twelveHour -> hhmm(hour, minute, twelve = true)
        minute == 0 -> res.getString(R.string.speak_time_hour, hour)
        else -> "%d:%02d".format(hour, minute)
    }

    override fun list(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> res.getString(R.string.speak_list_last, items.dropLast(1).joinToString(", "), items.last())
    }
}
