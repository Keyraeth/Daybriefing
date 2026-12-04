package it.daybriefing.app.data.search

import it.daybriefing.app.data.deadlines.DoneDeadline
import it.daybriefing.app.data.health.Mood
import it.daybriefing.app.data.money.Expense
import it.daybriefing.app.data.notes.Note
import it.daybriefing.app.model.Birthday
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.model.NewsItem
import it.daybriefing.app.model.TaskDef
import it.daybriefing.app.model.Todo
import java.text.Normalizer
import java.time.LocalDate
import java.time.ZoneId

/** Dove si trova un risultato (decide anche cosa si apre toccandolo). */
enum class SearchKind { NOTE, DEADLINE, DEADLINE_DONE, TODO, HABIT, MEDICINE, EXPENSE, NEWS, BIRTHDAY, MOOD }

data class SearchHit(
    val kind: SearchKind,
    val id: Long,
    val title: String,
    /** Riga sotto il titolo: un pezzo del testo dove compare la parola, o un dettaglio. */
    val detail: String = "",
    val date: LocalDate? = null,
    /** Per le notizie: l'articolo da aprire. */
    val news: NewsItem? = null,
)

/** Tutto ciò in cui si cerca, letto una volta all'apertura della ricerca. */
data class SearchData(
    val notes: List<Note> = emptyList(),
    val deadlines: List<Deadline> = emptyList(),
    val done: List<DoneDeadline> = emptyList(),
    val todos: List<Todo> = emptyList(),
    val habits: List<TaskDef> = emptyList(),
    val medicines: List<Medicine> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    /** Nomi delle categorie delle spese (per cercare anche "ristoranti"). */
    val expenseCategories: Map<Long, String> = emptyMap(),
    val news: List<NewsItem> = emptyList(),
    val birthdays: List<Birthday> = emptyList(),
    /** null = umore non attivo. */
    val moods: Map<LocalDate, Mood>? = null,
)

/**
 * Ricerca in tutta l'app, tutta sul telefono. Senza differenza tra maiuscole e accenti ("citta" trova "città");
 * con più parole, devono esserci tutte.
 */
object Search {

    private val marks = Regex("\\p{Mn}+")
    private val spaces = Regex("\\s+")

    fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(marks, "")

    fun terms(query: String): List<String> = normalize(query).split(spaces).filter { it.isNotBlank() }

    fun matches(terms: List<String>, vararg fields: String?): Boolean {
        if (terms.isEmpty()) return false
        val text = normalize(fields.filterNotNull().joinToString(" "))
        return terms.all { it in text }
    }

    /** Un pezzetto di testo intorno alla prima parola trovata (al massimo ~90 caratteri). */
    fun snippet(text: String, terms: List<String>, max: Int = 90): String {
        val clean = text.replace(spaces, " ").trim()
        if (clean.length <= max) return clean
        val norm = normalize(clean)
        val at = terms.map { norm.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return clean.take(max - 1) + "…"
        val start = (at - max / 3).coerceAtLeast(0)
        val end = (start + max).coerceAtMost(clean.length)
        return (if (start > 0) "…" else "") + clean.substring(start, end).trim() + (if (end < clean.length) "…" else "")
    }

    fun run(query: String, d: SearchData, limitPerKind: Int = 50): List<SearchHit> {
        val t = terms(query)
        if (t.isEmpty()) return emptyList()
        val out = mutableListOf<SearchHit>()
        fun MutableList<SearchHit>.addCapped(items: List<SearchHit>) = addAll(items.take(limitPerKind))
        val zone = ZoneId.systemDefault()

        out.addCapped(
            d.notes.filter { matches(t, it.title, it.description, it.plain, it.checklistText, it.tags.joinToString(" ")) }
                .sortedByDescending { it.updatedAt }
                .map { n ->
                    val body = listOf(n.description, n.plain, n.checklistText).firstOrNull { matches(t, it) } ?: n.plain
                    SearchHit(SearchKind.NOTE, n.id, n.title.ifBlank { snippet(n.plain, t, 40) }, snippet(body, t))
                },
        )
        out.addCapped(d.deadlines.filter { matches(t, it.title) }.sortedBy { it.dueDate }.map { SearchHit(SearchKind.DEADLINE, it.id, it.title, date = it.dueDate) })
        out.addCapped(d.done.filter { matches(t, it.title) }.sortedByDescending { it.doneOn }.map { SearchHit(SearchKind.DEADLINE_DONE, it.id, it.title, date = it.doneOn) })
        out.addCapped(d.todos.filter { matches(t, it.title) }.sortedByDescending { it.day }.map { SearchHit(SearchKind.TODO, it.id, it.title, date = it.day) })
        out.addCapped(d.habits.filter { matches(t, it.title) }.map { SearchHit(SearchKind.HABIT, it.id, it.title) })
        out.addCapped(d.medicines.filter { matches(t, it.name) }.map { SearchHit(SearchKind.MEDICINE, it.id, it.name) })
        out.addCapped(
            d.expenses.filter { matches(t, it.note, it.sourceApp, it.categoryId?.let { c -> d.expenseCategories[c] }) }
                .sortedByDescending { it.at }
                .map { e -> SearchHit(SearchKind.EXPENSE, e.id, e.note.ifBlank { e.sourceApp.orEmpty() }, detail = e.sourceApp.orEmpty(), date = e.at.toLocalDate()) },
        )
        out.addCapped(
            d.news.filter { matches(t, it.title, it.site) }
                .sortedByDescending { it.published }
                .map { n -> SearchHit(SearchKind.NEWS, n.id, n.title, n.site, n.published.atZone(zone).toLocalDate(), news = n) },
        )
        out.addCapped(d.birthdays.filter { matches(t, it.name) }.map { b -> SearchHit(SearchKind.BIRTHDAY, 0, b.name, date = runCatching { LocalDate.of(2000, b.month, b.day) }.getOrNull()) })
        d.moods?.let { moods ->
            out.addCapped(
                moods.values.filter { it.note.isNotBlank() && matches(t, it.note) }.sortedByDescending { it.date }
                    .map { m -> SearchHit(SearchKind.MOOD, m.date.toEpochDay(), snippet(m.note, t, 60), date = m.date) },
            )
        }
        return out
    }
}
