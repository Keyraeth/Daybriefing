package it.daybriefing.app.data.deadlines

import it.daybriefing.app.data.db.DeadlineDao
import it.daybriefing.app.data.db.DeadlineDoneEntity
import it.daybriefing.app.data.db.DeadlineEntity
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.DeadlineCategory
import it.daybriefing.app.model.enumOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Cosa è successo segnando "fatto": serve per mostrare il messaggio giusto e per "Annulla". */
sealed interface DoneResult {
    val previous: DeadlineEntity
    /** Riga aggiunta all'archivio (da togliere con "Annulla"). */
    val archiveId: Long

    /** Non ricorrente: archiviata. */
    data class Completed(override val previous: DeadlineEntity, override val archiveId: Long = 0) : DoneResult

    /** Ricorrente: spostata alla prossima data. */
    data class Rescheduled(override val previous: DeadlineEntity, val next: LocalDate, override val archiveId: Long = 0) : DoneResult
}

class DeadlineRepository(private val dao: DeadlineDao) {

    val active: Flow<List<Deadline>> = dao.observeActive().map { list -> list.map { it.toModel() } }.flowOn(Dispatchers.Default)

    suspend fun get(id: Long): Deadline? = dao.get(id)?.toModel()

    /** Lettura singola (per il controllo giornaliero in background). */
    suspend fun activeNow(): List<Deadline> = dao.activeList().map { it.toModel() }

    /** Inserisce (id = 0) o aggiorna una scadenza; restituisce l'id (0 se non esiste più). */
    suspend fun save(d: Deadline): Long {
        if (d.id == 0L) return dao.insert(d.toEntity())
        val old = dao.get(d.id) ?: return 0L
        val new = d.toEntity()
        dao.update(
            new.copy(
                createdAt = old.createdAt, completedAt = old.completedAt, calendarEventId = old.calendarEventId,
                // Data non toccata: resta il giorno scelto in origine (una scadenza del 31 oggi al 28 febbraio
                // tornerà al 31). Data cambiata: il giorno scelto è quello nuovo.
                monthDay = if (old.dueEpochDay == new.dueEpochDay && old.monthDay > 0) old.monthDay else new.monthDay,
            ),
        )
        return d.id
    }

    /** Scadenza importata da un evento del calendario: resta collegata a quell'evento. */
    suspend fun insertLinked(d: Deadline, calendarEventId: Long) {
        dao.insert(d.toEntity().copy(calendarEventId = calendarEventId))
    }

    /** Tutte le scadenze, anche quelle fatte (per sincronizzazione e backup). */
    suspend fun allEntities(): List<DeadlineEntity> = dao.all()

    suspend fun linkCalendarEvent(id: Long, eventId: Long?) = dao.setCalendarEvent(id, eventId)

    suspend fun delete(id: Long): DeadlineEntity? {
        val e = dao.get(id) ?: return null
        dao.delete(e)
        return e
    }

    suspend fun markDone(id: Long): DoneResult? {
        val e = dao.get(id) ?: return null
        val model = e.toModel()
        val next = model.nextDueDate()
        // Nell'archivio finisce ogni scadenza fatta, anche quelle che si ripetono.
        val archiveId = dao.insertDone(DeadlineDoneEntity(deadlineId = e.id, title = e.title, category = e.category, dueEpochDay = e.dueEpochDay))
        return if (next != null) {
            dao.update(e.copy(dueEpochDay = next.toEpochDay()))
            DoneResult.Rescheduled(e, next, archiveId)
        } else {
            dao.update(e.copy(completedAt = System.currentTimeMillis()))
            DoneResult.Completed(e, archiveId)
        }
    }

    /** Ripristina lo stato precedente (dopo "fatto" o eliminazione). */
    suspend fun restore(previous: DeadlineEntity, archiveId: Long = 0) {
        if (dao.get(previous.id) != null) dao.update(previous) else dao.insert(previous)
        if (archiveId > 0) dao.deleteDone(archiveId)
    }

    /** Archivio delle scadenze fatte, dalla più recente. */
    val archive: Flow<List<DoneDeadline>> = dao.observeDone().map { list ->
        val zone = ZoneId.systemDefault()
        list.map {
            DoneDeadline(
                it.id, it.deadlineId, it.title,
                categoryOf(it.category),
                LocalDate.ofEpochDay(it.dueEpochDay),
                Instant.ofEpochMilli(it.doneAt).atZone(zone).toLocalDate(),
            )
        }
    }.flowOn(Dispatchers.Default)

    suspend fun removeFromArchive(id: Long) = dao.deleteDone(id)
}

/** Categoria salvata; se non si riconosce, "Altro". */
private fun categoryOf(name: String) = enumOrNull<DeadlineCategory>(name) ?: DeadlineCategory.OTHER

private fun DeadlineEntity.toModel() = Deadline(
    id = id,
    title = title,
    dueDate = LocalDate.ofEpochDay(dueEpochDay),
    notifyDaysBefore = notifyDaysBefore,
    repeatMonths = repeatMonths,
    category = categoryOf(category),
    repeatDays = repeatDays,
    monthDay = monthDay,
)

private fun Deadline.toEntity() = DeadlineEntity(
    id = id,
    title = title.trim(),
    dueEpochDay = dueDate.toEpochDay(),
    notifyDaysBefore = notifyDaysBefore,
    repeatMonths = repeatMonths,
    category = category.name,
    repeatDays = if (repeatMonths > 0) 0 else repeatDays,
    monthDay = if (repeatMonths > 0) dueDate.dayOfMonth else 0,
)

/** Una scadenza dell'archivio. */
data class DoneDeadline(
    val id: Long,
    val deadlineId: Long,
    val title: String,
    val category: DeadlineCategory,
    val dueDate: LocalDate,
    val doneOn: LocalDate,
)
