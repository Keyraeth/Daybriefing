package it.daybriefing.app.data.tasks

import androidx.room.withTransaction
import it.daybriefing.app.data.db.AppDatabase
import it.daybriefing.app.data.db.TaskCompletionEntity
import it.daybriefing.app.data.db.TaskEntity
import it.daybriefing.app.model.toWeekdaysMask
import it.daybriefing.app.model.weekdaysOfMask
import it.daybriefing.app.model.DailyTask
import it.daybriefing.app.model.TaskDef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.LocalDate

class TaskRepository(private val db: AppDatabase) {

    private val dao = db.tasks()

    /** Anche le abitudini eliminate ([TaskDef.deletedOn]): per storico, statistiche, calendario e "il tuo mese". */
    val withDeleted: Flow<List<TaskDef>> = dao.observeAll().map { list -> list.map { it.toModel() } }

    /** Abitudini attive. */
    val defs: Flow<List<TaskDef>> = withDeleted.map { list -> list.filter { it.deletedOn == null } }

    /** Attività previste nel giorno, con lo stato "fatta". */
    fun tasksOn(day: LocalDate): Flow<List<DailyTask>> =
        combine(defs, dao.observeCompletions(day.toEpochDay())) { all, done ->
            val ids = done.map { it.taskId }.toSet()
            all.filter { it.isDueOn(day) }.map { DailyTask(it.id, it.title, it.id in ids) }
        }.flowOn(Dispatchers.Default)

    /** Tutto lo storico (giorno → attività fatte), per la vista analitica. */
    val history: Flow<Map<LocalDate, Set<Long>>> = dao.observeAllCompletions().map { list ->
        list.groupBy({ LocalDate.ofEpochDay(it.epochDay) }, { it.taskId }).mapValues { it.value.toSet() }
    }.flowOn(Dispatchers.Default)

    suspend fun save(t: TaskDef) {
        if (t.id == 0L) {
            dao.insert(t.toEntity().copy(position = dao.nextPosition(), createdEpochDay = LocalDate.now().toEpochDay()))
        } else {
            val old = dao.get(t.id) ?: return
            dao.update(old.copy(title = t.title.trim(), weekdaysMask = t.weekdays.toWeekdaysMask()))
        }
    }

    /** Salva il nuovo ordine (gli id nell'ordine voluto). */
    suspend fun reorder(ids: List<Long>) = db.withTransaction {
        ids.forEachIndexed { i, id -> dao.setPosition(id, i) }
    }

    /**
     * Non più prevista da oggi; le volte in cui è stata fatta restano nello storico.
     * Se oggi era già fatta, oggi conta ancora (altrimenti sparirebbe dallo storico di oggi).
     */
    suspend fun delete(id: Long) {
        val today = LocalDate.now().toEpochDay()
        dao.markDeleted(id, if (dao.doneCount(id, today) > 0) today + 1 else today)
    }

    suspend fun toggle(id: Long, day: LocalDate, done: Boolean) {
        if (done) {
            dao.insertCompletion(TaskCompletionEntity(taskId = id, epochDay = day.toEpochDay()))
        } else {
            dao.deleteCompletion(id, day.toEpochDay())
        }
    }
}

private fun TaskEntity.toModel() = TaskDef(
    id = id,
    title = title,
    weekdays = weekdaysOfMask(weekdaysMask),
    createdOn = LocalDate.ofEpochDay(createdEpochDay),
    deletedOn = deletedEpochDay?.let(LocalDate::ofEpochDay),
)

private fun TaskDef.toEntity() = TaskEntity(
    id = id,
    title = title.trim(),
    weekdaysMask = weekdays.toWeekdaysMask(),
    createdEpochDay = createdOn.toEpochDay(),
)
