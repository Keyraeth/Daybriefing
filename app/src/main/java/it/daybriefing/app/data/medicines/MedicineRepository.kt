package it.daybriefing.app.data.medicines

import androidx.room.withTransaction
import it.daybriefing.app.data.db.AppDatabase
import it.daybriefing.app.data.db.MedicineEntity
import it.daybriefing.app.data.db.MedicineIntakeEntity
import it.daybriefing.app.model.Dose
import it.daybriefing.app.model.Intake
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.model.minuteOfDayToTime
import it.daybriefing.app.model.toMinuteOfDay
import it.daybriefing.app.model.toWeekdaysMask
import it.daybriefing.app.model.weekdaysOfMask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class MedicineRepository(private val db: AppDatabase) {

    private val dao = db.medicines()

    val all: Flow<List<Medicine>> = dao.observeAll().map { list -> list.map { it.toModel() } }

    /** Anche le medicine eliminate (con [Medicine.deleted]): per lo storico delle dosi, i resoconti e il calendario. */
    val withDeleted: Flow<List<Medicine>> = dao.observeWithDeleted().map { list -> list.map { it.toModel() } }
        .flowOn(Dispatchers.Default)

    /** Dosi previste nel giorno indicato, con lo stato "presa", ordinate per orario. */
    fun dosesOn(day: LocalDate): Flow<List<Dose>> =
        combine(all, dao.observeIntakes(day.toEpochDay())) { meds, intakes ->
            DoseCalculator.dosesOn(day, meds, intakes.map { it.medicineId to it.minuteOfDay }.toSet())
        }.flowOn(Dispatchers.Default)

    suspend fun allNow(): List<Medicine> = dao.all().map { it.toModel() }

    /** Tutto lo storico delle dosi prese, per la vista analitica. */
    val intakes: Flow<List<Intake>> = dao.observeAllIntakes().map { list ->
        list.map {
            Intake(it.medicineId, LocalDate.ofEpochDay(it.epochDay), minuteOfDayToTime(it.minuteOfDay), Instant.ofEpochMilli(it.takenAt))
        }
    }.flowOn(Dispatchers.Default) // anni di storico: la conversione non deve pesare sull'interfaccia

    suspend fun get(id: Long): Medicine? = dao.get(id)?.toModel()

    /**
     * Inserisce (id = 0) o aggiorna; restituisce l'id. Se la modifica cambia il piano e c'è uno storico, la terapia
     * vecchia si chiude adesso e ne nasce una nuova: l'id restituito è quello nuovo (scelta dell'utente del 17/11/2026).
     */
    suspend fun save(m: Medicine): Long {
        if (m.id == 0L) return dao.insert(m.toEntity())
        val old = dao.get(m.id)
        // Se l'utente ricarica la scorta, l'avviso potrà ripartire la prossima volta.
        val refilled = (m.pillsLeft ?: 0) > (old?.pillsLeft ?: 0)
        val stockAlerted = (old?.stockAlerted ?: false) && !refilled
        val nowMs = System.currentTimeMillis()
        if (old == null) {
            dao.update(m.toEntity().copy(createdAt = nowMs, stockAlerted = stockAlerted))
            return m.id
        }
        val oldModel = old.toModel()
        val edited = MedicinePlan.keepAnchor(oldModel, m)
        val now = nowMs.toLocalDateTime()
        if (oldModel.samePlanAs(edited, now.toLocalDate()) || !MedicinePlan.hasHistory(oldModel, dao.intakeCountOf(m.id) > 0, now)) {
            dao.update(edited.toEntity().copy(createdAt = old.createdAt, stockAlerted = stockAlerted))
            return m.id
        }
        val (closed, next) = MedicinePlan.split(oldModel, edited, now)
        return db.withTransaction {
            dao.update(closed.toEntity().copy(createdAt = old.createdAt, stockAlerted = old.stockAlerted, endedAt = nowMs))
            dao.insert(next.toEntity().copy(createdAt = nowMs, stockAlerted = stockAlerted))
        }
    }

    /** La medicina sparisce, ma le dosi prese restano nello storico (scelta dell'utente del 16/11/2026). */
    suspend fun delete(id: Long) = dao.markDeleted(id, LocalDate.now().toEpochDay())

    suspend fun isTaken(id: Long, day: LocalDate, time: LocalTime): Boolean =
        dao.intakeCount(id, day.toEpochDay(), time.toMinuteOfDay()) > 0

    /** Segna come presa (idempotente): scala le pillole solo se la dose non era già registrata. */
    suspend fun markTaken(id: Long, day: LocalDate, time: LocalTime) = db.withTransaction {
        val inserted = dao.insertIntake(MedicineIntakeEntity(medicineId = id, epochDay = day.toEpochDay(), minuteOfDay = time.toMinuteOfDay()))
        if (inserted != -1L) adjustStock(id, -1)
    }

    /** Al bisogno: registra una presa adesso. Restituisce l'istante registrato, o null se già segnata in questo minuto. */
    suspend fun markTakenNow(id: Long): LocalDateTime? {
        val now = LocalDateTime.now().withSecond(0).withNano(0)
        if (isTaken(id, now.toLocalDate(), now.toLocalTime())) return null
        markTaken(id, now.toLocalDate(), now.toLocalTime())
        return now
    }

    /** Scorta da segnalare (una volta sola finché non si ricarica): restituisce la medicina se va avvisato. */
    suspend fun takeStockAlert(id: Long): Medicine? {
        val e = dao.get(id) ?: return null
        val m = e.toModel()
        if (e.stockAlerted || !m.isLowStock()) return null
        dao.update(e.copy(stockAlerted = true))
        return m
    }

    /** Annulla una dose segnata per errore: le pillole tornano nella scorta. */
    suspend fun unmarkTaken(id: Long, day: LocalDate, time: LocalTime) = db.withTransaction {
        val removed = dao.deleteIntake(id, day.toEpochDay(), time.toMinuteOfDay())
        if (removed > 0) adjustStock(id, +1)
    }

    private suspend fun adjustStock(id: Long, direction: Int) {
        val e = dao.get(id) ?: return
        val left = e.pillsLeft ?: return
        dao.update(e.copy(pillsLeft = (left + direction * e.pillsPerDose).coerceAtLeast(0)))
    }
}

/** Calcolo puro delle dosi del giorno (testabile senza database). */
object DoseCalculator {
    fun dosesOn(day: LocalDate, meds: List<Medicine>, taken: Set<Pair<Long, Int>>): List<Dose> =
        meds.flatMap { m ->
            m.times.filter { t -> m.hasDose(day, t) }.map { t -> Dose(m, t, (m.id to t.toMinuteOfDay()) in taken) }
        }
            .sortedWith(compareBy<Dose> { it.time }.thenBy { it.medicine.name.lowercase() })
}

/**
 * Cambio di piano di una medicina (scelta dell'utente del 17/11/2026, «Storico esatto, due periodi»): la terapia
 * vecchia si chiude nell'istante della modifica, come una medicina eliminata, e ne nasce una nuova con lo stesso nome
 * e la stessa scorta. Così i giorni passati restano contati con gli orari di allora.
 */
object MedicinePlan {
    /** Terapia senza fine: l'editor manda l'inizio vuoto, ma l'inizio nascosto è l'àncora di «ogni N giorni». */
    fun keepAnchor(old: Medicine, edited: Medicine): Medicine =
        if (edited.endDate == null && old.endDate == null && edited.startDate == null) edited.copy(startDate = old.startDate) else edited

    /** C'è qualcosa da conservare: una presa registrata o almeno una dose prevista già passata. */
    fun hasHistory(old: Medicine, hasIntakes: Boolean, now: LocalDateTime): Boolean {
        if (hasIntakes) return true
        if (old.asNeeded || old.times.isEmpty()) return false
        var d = listOfNotNull(old.startDate, old.addedAt?.toLocalDate()).maxOrNull() ?: return true
        val today = now.toLocalDate()
        while (!d.isAfter(today)) {
            val day = d
            if (old.times.any { t -> old.hasDose(day, t) && day.atTime(t).isBefore(now) }) return true
            d = d.plusDays(1)
        }
        return false
    }

    /** (vecchia chiusa, nuova da inserire). La nuova vale da [now]; con lo stesso «ogni N giorni» i giorni non si spostano. */
    fun split(old: Medicine, edited: Medicine, now: LocalDateTime): Pair<Medicine, Medicine> {
        val today = now.toLocalDate()
        val closed = old.copy(
            deleted = true, remind = false, pillsLeft = null, endedAt = now,
            endDate = minOf(old.endDate ?: today, today),
        )
        val sameRhythm = edited.everyDays > 1 && edited.everyDays == old.everyDays && edited.startDate == null
        val next = edited.copy(
            id = 0, addedAt = now, endedAt = null, deleted = false,
            startDate = if (sameRhythm) old.firstDay else edited.startDate,
        )
        return closed to next
    }

    /** Periodo chiuso da un cambio di piano (non da un'eliminazione): la terapia nuova è nata nello stesso istante. */
    fun isReplaced(m: Medicine, all: List<Medicine>): Boolean =
        m.endedAt != null && all.any { it.id != m.id && it.addedAt == m.endedAt }
}

private fun Long.toLocalDateTime(): LocalDateTime = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDateTime()

private fun MedicineEntity.toModel() = Medicine(
    id = id,
    name = name,
    dose = dose,
    times = times.split(',').mapNotNull { it.trim().toIntOrNull() }.sorted().map(::minuteOfDayToTime),
    weekdays = weekdaysOfMask(weekdaysMask),
    pillsLeft = pillsLeft,
    pillsPerDose = pillsPerDose,
    remind = remind,
    addedAt = createdAt.toLocalDateTime(),
    startDate = startEpochDay?.let(LocalDate::ofEpochDay),
    endDate = endEpochDay?.let(LocalDate::ofEpochDay),
    everyDays = everyDays.coerceAtLeast(1),
    intervalHours = intervalHours,
    asNeeded = asNeeded,
    deleted = deleted,
    endedAt = endedAt?.toLocalDateTime(),
)

// endedAt non si scrive qui: lo imposta save() in millisecondi, identico al createdAt della terapia nuova.
private fun Medicine.toEntity() = MedicineEntity(
    id = id,
    name = name.trim(),
    dose = dose.trim(),
    times = times.distinct().sorted().joinToString(",") { it.toMinuteOfDay().toString() },
    weekdaysMask = weekdays.toWeekdaysMask(),
    pillsLeft = pillsLeft,
    pillsPerDose = pillsPerDose,
    remind = remind && !asNeeded,
    startEpochDay = startDate?.toEpochDay(),
    endEpochDay = endDate?.toEpochDay(),
    everyDays = everyDays.coerceAtLeast(1),
    intervalHours = intervalHours,
    asNeeded = asNeeded,
    deleted = deleted,
)
