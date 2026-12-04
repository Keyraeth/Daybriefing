package it.daybriefing.app.data.tasks

import it.daybriefing.app.data.db.TodoDao
import it.daybriefing.app.data.db.TodoEntity
import it.daybriefing.app.model.minuteOfDayToTime
import it.daybriefing.app.model.toMinuteOfDay
import it.daybriefing.app.model.Todo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** Attività una tantum: quelle di oggi (con quelle rimaste indietro) e quelle pianificate per i prossimi giorni. */
class TodoRepository(private val dao: TodoDao) {

    /** Da fare oggi: in ordine di orario (prima quelle con orario), poi quelle "in giornata". */
    fun on(day: LocalDate): Flow<List<Todo>> = dao.observeDay(day.toEpochDay()).map { list -> list.map { it.toModel() } }

    fun upcoming(day: LocalDate): Flow<List<Todo>> = dao.observeUpcoming(day.toEpochDay()).map { list -> list.map { it.toModel() } }

    /** Cose da fare di un periodo per il calendario: quelle fatte stanno nel giorno in cui sono state fatte. */
    fun between(from: LocalDate, to: LocalDate): Flow<List<Todo>> =
        dao.observeBetween(from.toEpochDay(), to.toEpochDay()).map { list -> list.map { it.toModelOnDoneDay() } }

    suspend fun get(id: Long): Todo? = dao.get(id)?.toModel()

    suspend fun pending(): List<Todo> = dao.pending().map { it.toModel() }

    /** Tutte (ricerca): le fatte con la data in cui sono state fatte. */
    suspend fun all(): List<Todo> = dao.all().map { it.toModelOnDoneDay() }

    /** Salva e restituisce l'id. */
    suspend fun save(t: Todo): Long {
        val e = TodoEntity(
            id = t.id,
            title = t.title.trim(),
            epochDay = t.day.toEpochDay(),
            minuteOfDay = t.time?.toMinuteOfDay(),
            remind = t.remind && t.time != null,
            undated = t.undated,
        )
        // Le cose fatte restano per sempre: sono lo storico del calendario.
        return if (t.id == 0L) {
            dao.insert(e)
        } else {
            val old = dao.get(t.id) ?: return t.id
            dao.update(e.copy(doneEpochDay = old.doneEpochDay, doneAt = old.doneAt, createdAt = old.createdAt))
            t.id
        }
    }

    /** Solo da [TodoActions.setDone], che decide il giorno e allinea promemoria e widget. */
    suspend fun setDone(id: Long, done: Boolean, today: LocalDate) {
        if (done) dao.setDone(id, today.toEpochDay(), System.currentTimeMillis()) else dao.setDone(id, null, null)
    }

    suspend fun delete(id: Long) = dao.delete(id)
}

internal fun TodoEntity.toModel() = Todo(
    id = id,
    title = title,
    day = LocalDate.ofEpochDay(epochDay),
    time = minuteOfDay?.let(::minuteOfDayToTime),
    remind = remind,
    done = doneEpochDay != null,
    undated = undated,
)

/** Come [toModel], ma quelle fatte stanno nel giorno in cui sono state fatte. */
private fun TodoEntity.toModelOnDoneDay(): Todo = toModel().let { t -> doneEpochDay?.let { t.copy(day = LocalDate.ofEpochDay(it)) } ?: t }
