package it.daybriefing.app.dashboard

import it.daybriefing.app.model.AlertLevel
import it.daybriefing.app.model.Birthday
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.Dose
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.model.Todo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * Testo di «Ascolta il riepilogo» (modo «Amichevole», scelta dell'utente del 25/11/2026): cosa si dice, in che ordine,
 * cosa si salta. Le parole vere stanno in `strings.xml`; qui un finto vocabolario italiano con le frasi dell'esempio
 * approvato (`docs/aree/notizie.md`).
 */
class SpokenSummaryTest {

    private val today = LocalDate.of(2026, 11, 24)

    private object Words : SpokenWords {
        override fun day(date: LocalDate) = "Oggi è martedì 24 novembre."
        override fun weather(city: String?, now: Int, min: Int, max: Int) =
            (if (city == null) "Qui" else "A $city") + " adesso ci sono $now gradi, tra $min e $max durante la giornata."
        override fun alert(level: AlertLevel) = "Attenzione: oggi c'è l'allerta ${level.name.lowercase()}."
        override fun rainNow() = "Adesso piove: meglio prendere l'ombrello."
        override fun rainFrom(from: String) = "$from arriva la pioggia: meglio prendere l'ombrello."
        override fun deadline(title: String, daysLeft: Int, due: LocalDate) = when (daysLeft) {
            0 -> "Oggi scade: $title."
            1 -> "Domani scade: $title."
            else -> "Fra $daysLeft giorni scade: $title."
        }
        override fun moreDeadlines(n: Int) = "E altre $n scadenze."
        override fun birthday(name: String, age: Int?, today: Boolean) = when {
            today && age != null -> "Oggi $name compie $age anni: ricordati di fare gli auguri."
            today -> "Oggi è il compleanno di $name: ricordati di fare gli auguri."
            age != null -> "Domani $name compie $age anni."
            else -> "Domani è il compleanno di $name."
        }
        override fun doses(part: PartOfDay, at: String, count: Int, names: List<String>?): String {
            val p = when (part) {
                PartOfDay.NIGHT -> "Stanotte"
                PartOfDay.MORNING -> "Stamattina"
                PartOfDay.AFTERNOON -> "Oggi pomeriggio"
                PartOfDay.EVENING -> "Stasera"
            }
            return when {
                names != null -> "$p $at c'è da prendere ${list(names)}."
                count == 1 -> "$p $at c'è una medicina da prendere."
                else -> "$p $at ci sono $count medicine da prendere."
            }
        }
        override fun todoAt(title: String, at: String) = "$title $at"
        override fun todos(list: String, more: Int) = if (more == 0) "Da fare oggi: $list." else "Da fare oggi: $list, e altre $more cose."
        override fun freeDay() = "Oggi niente scadenze né cose da fare: giornata libera."
        override fun newsSingle(title: String) = "Per finire, una notizia nuova: $title."
        override fun newsIntro(count: Int) = "Per finire, $count notizie nuove."
        override fun newsItem(index: Int, title: String) = listOf("La prima", "La seconda", "La terza")[index] + ": $title."
        private fun time(hour: Int, minute: Int) = if (minute == 0) "$hour" else "$hour:%02d".format(minute)
        override fun at(hour: Int, minute: Int) = when (TimeForm.of(hour, minute, twelveHour = false)) {
            TimeForm.MIDNIGHT -> "a mezzanotte"
            TimeForm.ONE -> "all'" + time(hour, minute)
            TimeForm.NORMAL -> "alle " + time(hour, minute)
        }
        override fun from(hour: Int, minute: Int) = "Dalle " + time(hour, minute)
        override fun list(items: List<String>) =
            if (items.size <= 1) items.joinToString("") else items.dropLast(1).joinToString(", ") + " e " + items.last()
    }

    private fun med(id: Long, name: String) = Medicine(id = id, name = name, dose = "", times = emptyList())
    private fun dose(name: String, h: Int, taken: Boolean = false, id: Long = name.hashCode().toLong()) =
        Dose(med(id, name), LocalTime.of(h, 0), taken)
    private fun deadline(title: String, inDays: Long) = Deadline(id = title.hashCode().toLong(), title = title, dueDate = today.plusDays(inDays), notifyDaysBefore = 7)
    private fun todo(title: String, time: LocalTime? = null, done: Boolean = false) = Todo(id = title.hashCode().toLong(), title = title, day = today, time = time, done = done)

    private fun build(
        weather: SpokenWeather? = null,
        pollen: String? = null,
        deadlines: List<Deadline> = emptyList(),
        birthdays: List<Birthday> = emptyList(),
        doses: List<Dose> = emptyList(),
        todos: List<Todo> = emptyList(),
        medicineNames: Boolean = false,
        newsCount: Int = 0,
        newsTitles: List<String> = emptyList(),
    ) = SpokenSummary.build(
        Words, "Buongiorno", today, weather, pollen, deadlines, birthdays, doses, todos, medicineNames, newsCount, newsTitles,
    )

    @Test
    fun fullDayFollowsTheApprovedExample() {
        val text = build(
            weather = SpokenWeather("Milano", now = 12, min = 8, max = 14, alert = AlertLevel.NONE, rainingNow = false, rainHour = 16),
            deadlines = listOf(deadline("bollo auto", 1)),
            birthdays = listOf(Birthday("Marco", 11, 24, 1986)),
            doses = listOf(dose("Tachipirina", 8, taken = true), dose("Tachipirina", 20, id = 1)),
            todos = listOf(todo("chiamare Luca", LocalTime.of(15, 0)), todo("comprare il pane"), todo("già fatta", done = true)),
            newsCount = 3,
            newsTitles = listOf("Primo titolo", "Secondo titolo.", "Terzo titolo"),
        )
        assertEquals(
            listOf(
                "Buongiorno!",
                "Oggi è martedì 24 novembre.",
                "A Milano adesso ci sono 12 gradi, tra 8 e 14 durante la giornata.",
                "Dalle 16 arriva la pioggia: meglio prendere l'ombrello.",
                "Domani scade: bollo auto.",
                "Oggi Marco compie 40 anni: ricordati di fare gli auguri.",
                "Stasera alle 20 c'è una medicina da prendere.",
                "Da fare oggi: chiamare Luca alle 15 e comprare il pane.",
                "Per finire, 3 notizie nuove.",
                "La prima: Primo titolo.",
                "La seconda: Secondo titolo.",
                "La terza: Terzo titolo.",
            ).joinToString("\n"),
            text,
        )
    }

    @Test
    fun emptyDaySaysFreeDayAndSkipsWhatIsMissing() {
        assertEquals(
            "Buongiorno!\nOggi è martedì 24 novembre.\nOggi niente scadenze né cose da fare: giornata libera.",
            build(),
        )
    }

    @Test
    fun freeDayOnlyWithoutDeadlinesAndOpenTodos() {
        assertFalse(build(deadlines = listOf(deadline("bolletta", 0))).contains("giornata libera"))
        assertFalse(build(todos = listOf(todo("pane"))).contains("giornata libera"))
        // Una cosa da fare già fatta non conta: la giornata è libera.
        assertTrue(build(todos = listOf(todo("pane", done = true))).contains("giornata libera"))
    }

    @Test
    fun medicineNamesOnlyWhenChosen() {
        val doses = listOf(dose("Tachipirina", 20, id = 1), dose("Moment", 20, id = 2), dose("Vitamina D", 9, id = 3))
        val hidden = build(doses = doses)
        assertTrue(hidden.contains("Stamattina alle 9 c'è una medicina da prendere."))
        assertTrue(hidden.contains("Stasera alle 20 ci sono 2 medicine da prendere."))
        assertFalse(hidden.contains("Tachipirina") || hidden.contains("Moment") || hidden.contains("Vitamina"))

        val named = build(doses = doses, medicineNames = true)
        assertTrue(named.contains("Stamattina alle 9 c'è da prendere Vitamina D."))
        assertTrue(named.contains("Stasera alle 20 c'è da prendere Tachipirina e Moment."))
        // In ordine di orario anche se le dosi arrivano mescolate.
        assertTrue(named.indexOf("Stamattina") < named.indexOf("Stasera"))
    }

    @Test
    fun takenDosesAreNotSaid() {
        assertFalse(build(doses = listOf(dose("Tachipirina", 8, taken = true))).contains("medicin"))
    }

    @Test
    fun midnightAndOneOClock() {
        // «Ogni 8 ore» dalle 8 dà una dose alle 00:00: prima si sentiva «Stanotte alle 0».
        val text = build(doses = listOf(dose("A", 0, id = 1), dose("B", 1, id = 2)))
        assertTrue(text.contains("Stanotte a mezzanotte c'è una medicina da prendere."))
        assertTrue(text.contains("Stanotte all'1 c'è una medicina da prendere."))
        assertEquals(TimeForm.MIDNIGHT, TimeForm.of(0, 0, twelveHour = true))
        assertEquals(TimeForm.NORMAL, TimeForm.of(0, 30, twelveHour = false))
        assertEquals(TimeForm.ONE, TimeForm.of(1, 30, twelveHour = false))
        assertEquals(TimeForm.ONE, TimeForm.of(13, 0, twelveHour = true))
        assertEquals(TimeForm.NORMAL, TimeForm.of(13, 0, twelveHour = false))
    }

    @Test
    fun partOfDayBoundaries() {
        assertEquals(PartOfDay.NIGHT, PartOfDay.of(0))
        assertEquals(PartOfDay.NIGHT, PartOfDay.of(4))
        assertEquals(PartOfDay.MORNING, PartOfDay.of(5))
        assertEquals(PartOfDay.MORNING, PartOfDay.of(11))
        assertEquals(PartOfDay.AFTERNOON, PartOfDay.of(12))
        assertEquals(PartOfDay.AFTERNOON, PartOfDay.of(17))
        assertEquals(PartOfDay.EVENING, PartOfDay.of(18))
        assertEquals(PartOfDay.EVENING, PartOfDay.of(23))
    }

    @Test
    fun weatherRainAlertAndPollen() {
        val base = SpokenWeather(null, now = 3, min = -1, max = 5, alert = AlertLevel.NONE, rainingNow = false, rainHour = null)
        val dry = build(weather = base)
        assertTrue(dry.contains("Qui adesso ci sono 3 gradi, tra -1 e 5 durante la giornata."))
        assertFalse(dry.contains("pioggia") || dry.contains("piove") || dry.contains("allerta"))

        val wet = build(weather = base.copy(rainingNow = true, rainHour = 10, alert = AlertLevel.ORANGE), pollen = "Pollini alti oggi: graminacee.")
        assertTrue(wet.contains("Adesso piove: meglio prendere l'ombrello."))
        assertFalse(wet.contains("Dalle"))
        val lines = wet.lines()
        assertEquals(
            listOf(
                "Qui adesso ci sono 3 gradi, tra -1 e 5 durante la giornata.",
                "Attenzione: oggi c'è l'allerta orange.",
                "Adesso piove: meglio prendere l'ombrello.",
                "Pollini alti oggi: graminacee.",
            ),
            lines.subList(2, 6),
        )
    }

    @Test
    fun longListsAreCut() {
        val deadlines = (1L..5L).map { deadline("scadenza $it", it) }
        val text = build(deadlines = deadlines)
        assertTrue(text.contains("Fra 3 giorni scade: scadenza 3."))
        assertFalse(text.contains("scadenza 4"))
        assertTrue(text.contains("E altre 2 scadenze."))

        val todos = (1..7).map { todo("cosa $it") }
        assertTrue(build(todos = todos).contains("Da fare oggi: cosa 1, cosa 2, cosa 3, cosa 4 e cosa 5, e altre 2 cose."))
    }

    @Test
    fun birthdaysTodayAndTomorrow() {
        val text = build(birthdays = listOf(Birthday("Anna", 11, 25, null), Birthday("Marco", 11, 24, null)))
        assertTrue(text.contains("Oggi è il compleanno di Marco: ricordati di fare gli auguri."))
        assertTrue(text.contains("Domani è il compleanno di Anna."))
    }

    @Test
    fun news() {
        assertFalse(build(newsCount = 0, newsTitles = listOf("x")).contains("notizi"))
        assertTrue(build(newsCount = 1, newsTitles = listOf("Solo questa.")).endsWith("Per finire, una notizia nuova: Solo questa."))
        val many = build(newsCount = 12, newsTitles = listOf("a", "b", "c", "d"))
        assertTrue(many.contains("Per finire, 12 notizie nuove.\nLa prima: a.\nLa seconda: b.\nLa terza: c."))
        assertFalse(many.contains(": d."))
        // Notizie nuove contate ma nessun titolo a portata (sono oltre le prime della lista): solo il numero.
        assertTrue(build(newsCount = 2).endsWith("Per finire, 2 notizie nuove."))
    }
}
