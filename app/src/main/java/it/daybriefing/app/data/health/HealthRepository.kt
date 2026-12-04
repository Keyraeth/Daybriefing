package it.daybriefing.app.data.health

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import it.daybriefing.app.data.db.CycleDayEntity
import it.daybriefing.app.data.db.HealthDao
import it.daybriefing.app.data.db.MoodEntity
import it.daybriefing.app.data.db.PeriodEntity
import it.daybriefing.app.model.enumOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

// ---------------- Archivio ----------------

/** Umore e ciclo: solo sul telefono. Le sezioni compaiono solo se l'utente le attiva. */
class HealthRepository(private val dao: HealthDao, private val store: DataStore<Preferences>) {

    private val moodOnKey = booleanPreferencesKey("mood_enabled")
    private val cycleOnKey = booleanPreferencesKey("cycle_enabled")
    private val moodReminderKey = booleanPreferencesKey("mood_reminder")
    private val moodMinuteKey = intPreferencesKey("mood_reminder_minute")

    data class Prefs(val mood: Boolean = false, val cycle: Boolean = false, val moodReminder: Boolean = false, val moodMinute: Int = 21 * 60)

    val prefs: Flow<Prefs> = store.data.map {
        Prefs(it[moodOnKey] ?: false, it[cycleOnKey] ?: false, it[moodReminderKey] ?: false, it[moodMinuteKey] ?: (21 * 60))
    }
    suspend fun prefsNow() = prefs.first()

    suspend fun setMoodEnabled(on: Boolean) = store.edit { it[moodOnKey] = on }
    suspend fun setCycleEnabled(on: Boolean) = store.edit { it[cycleOnKey] = on }
    suspend fun setMoodReminder(on: Boolean, minute: Int) = store.edit { it[moodReminderKey] = on; it[moodMinuteKey] = minute }

    val moods: Flow<Map<LocalDate, Mood>> = dao.observeMoods().map { it.toMoodMap() }.flowOn(Dispatchers.Default)
    suspend fun moodOn(day: LocalDate): Mood? = dao.mood(day.toEpochDay())?.toModel()
    suspend fun moodsNow(): Map<LocalDate, Mood> = dao.moods().toMoodMap()

    suspend fun saveMood(m: Mood) = dao.putMood(
        MoodEntity(m.date.toEpochDay(), m.level.coerceIn(1, 5), m.note.trim(), m.factors.joinToString(",") { it.name }),
    )

    val periods: Flow<List<Period>> = dao.observePeriods().map { list -> list.map { it.toModel() } }

    suspend fun savePeriod(p: Period) =
        dao.putPeriod(PeriodEntity(p.id, p.start.toEpochDay(), p.end?.toEpochDay()))

    suspend fun deletePeriod(id: Long) = dao.deletePeriod(id)

    /** "È iniziato oggi": nuovo ciclo (se non ce n'è già uno aperto da pochi giorni). */
    suspend fun startPeriod(day: LocalDate) {
        val open = dao.periods().lastOrNull { it.endEpochDay == null && day.toEpochDay() - it.startEpochDay in 0..9 }
        if (open == null) dao.putPeriod(PeriodEntity(startEpochDay = day.toEpochDay()))
    }

    /** "È finito": chiude il ciclo aperto più recente. */
    suspend fun endPeriod(day: LocalDate) {
        val open = dao.periods().lastOrNull { it.startEpochDay <= day.toEpochDay() } ?: return
        dao.putPeriod(open.copy(endEpochDay = day.toEpochDay()))
    }

    /** Diario del ciclo: un giorno per data. */
    val cycleDays: Flow<Map<LocalDate, CycleDay>> =
        dao.observeCycleDays().map { list -> list.map { it.toModel() }.associateBy { it.date } }.flowOn(Dispatchers.Default)

    /** Salva il giorno; se è vuoto lo toglie (così non restano righe senza niente dentro). */
    suspend fun saveCycleDay(d: CycleDay) {
        if (d.isEmpty) dao.deleteCycleDay(d.date.toEpochDay()) else dao.putCycleDay(d.toEntity())
    }

    /** Cosa aggiungerebbe l'importazione di [parsed], calcolato sui dati salvati in questo momento. */
    suspend fun importPlan(parsed: SimpleDesignPc.Parsed): CycleImportPlan = CycleImportPlan.of(
        parsed,
        dao.periods().map { it.toModel() },
        dao.cycleDays().map { it.toModel() }.associateBy { it.date },
    )

    /**
     * Importa [parsed]: il piano si ricalcola qui sui dati di adesso (tra l'anteprima e la conferma l'utente può aver
     * segnato qualcosa), una sola importazione per volta.
     */
    suspend fun importCycle(parsed: SimpleDesignPc.Parsed): CycleImportPlan = importLock.withLock {
        val plan = importPlan(parsed)
        dao.putPeriods(plan.periods.map { PeriodEntity(startEpochDay = it.start.toEpochDay(), endEpochDay = it.end?.toEpochDay()) })
        dao.putCycleDays(plan.days.map { it.toEntity() })
        plan
    }

    private val importLock = Mutex()
}

internal fun CycleDayEntity.toModel() = CycleDay(
    date = LocalDate.ofEpochDay(epochDay),
    flow = flow.coerceIn(0, 4),
    symptoms = CycleDayCodec.decodeSymptoms(symptoms),
    moods = CycleDayCodec.decodeMoods(moods),
    temperature = temperature,
    sex = sex.coerceAtLeast(0),
    protectedSex = protectedSex,
    orgasm = orgasm,
    masturbation = masturbation,
    note = note,
)

internal fun CycleDay.toEntity() = CycleDayEntity(
    epochDay = date.toEpochDay(),
    flow = flow.coerceIn(0, 4),
    symptoms = CycleDayCodec.encodeSymptoms(symptoms),
    moods = CycleDayCodec.encodeMoods(moods),
    temperature = temperature,
    sex = sex.coerceAtLeast(0),
    protectedSex = protectedSex,
    orgasm = orgasm,
    masturbation = masturbation,
    note = note.trim(),
)

private fun MoodEntity.toModel() = Mood(
    date = LocalDate.ofEpochDay(epochDay),
    level = level,
    note = note,
    factors = factors.split(',').mapNotNull { n -> enumOrNull<MoodFactor>(n) }.toSet(),
)

private fun List<MoodEntity>.toMoodMap(): Map<LocalDate, Mood> = map { it.toModel() }.associateBy { it.date }

private fun PeriodEntity.toModel() = Period(id, LocalDate.ofEpochDay(startEpochDay), endEpochDay?.let { LocalDate.ofEpochDay(it) })
