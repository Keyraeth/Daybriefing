package it.daybriefing.app.model

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** Le sezioni della dashboard. L'ordine di dichiarazione è l'ordine "fisso" predefinito. */
enum class SectionType { WEATHER, DEADLINES, MEDICINES, TASKS, NEWS, MOOD, CYCLE, SHOPPING, DIET, PARCELS, PRICES }

// ---------- Meteo ----------

enum class WeatherKind { SUNNY, CLOUDY, FOG, RAIN, SNOW, STORM }

/** Ordinato per gravità: il confronto tra livelli funziona con compareTo. */
enum class AlertLevel { NONE, YELLOW, ORANGE, RED }

enum class HazardType {
    WIND, SNOW_ICE, THUNDERSTORM, FOG, HIGH_TEMPERATURE, LOW_TEMPERATURE,
    COASTAL, FOREST_FIRE, AVALANCHE, RAIN, FLOOD, RAIN_FLOOD, OTHER,
}

/** Allerta meteo (MeteoAlarm) già associata a una città, con orari nel fuso del telefono. */
data class WeatherAlert(
    val level: AlertLevel,
    val hazard: HazardType,
    val start: ZonedDateTime,
    val end: ZonedDateTime,
    /** true = inizia oggi o è già in corso; false = inizia domani. */
    val today: Boolean,
    val link: String?,
)

/**
 * Un'ora della striscia della pioggia.
 * @param isToday false per le ore che sconfinano nel giorno dopo (la striscia copre le prossime ore).
 */
data class HourlyRain(val hour: Int, val probability: Int, val isToday: Boolean = true)

data class CityWeather(
    val id: String,
    /** Vuoto per la posizione GPS quando il nome del luogo non è disponibile. */
    val name: String,
    val isGps: Boolean,
    val kind: WeatherKind,
    /** Di notte il sereno si mostra con la luna. */
    val isNight: Boolean = false,
    val tempNow: Int,
    val tempMin: Int,
    val tempMax: Int,
    val rain: List<HourlyRain>,
    val alerts: List<WeatherAlert> = emptyList(),
    /** Anteprima di domani (mostrata la sera). */
    val tomorrow: TomorrowWeather? = null,
    /** Vento massimo di oggi (km/h). */
    val windMax: Int = 0,
) {
    /** Vento forte (≥ 50 km/h, "burrasca moderata"). */
    val windy: Boolean get() = windMax >= 50
    /** Caldo intenso (massima ≥ 35 °C). */
    val veryHot: Boolean get() = tempMax >= 35
    /** Freddo intenso (minima ≤ 0 °C). */
    val veryCold: Boolean get() = tempMin <= 0
    /** Livello più alto tra le allerte di oggi. */
    val alert: AlertLevel get() = alerts.filter { it.today }.maxOfOrNull { it.level } ?: AlertLevel.NONE

    /** Prima ora di OGGI (da adesso in poi) con probabilità di pioggia >= soglia, oppure null. */
    fun firstRainHour(threshold: Int = 50): Int? =
        rain.firstOrNull { it.isToday && it.probability >= threshold }?.hour

    /** True se piove già nell'ora corrente. */
    fun rainingNow(threshold: Int = 50): Boolean = (rain.firstOrNull()?.probability ?: 0) >= threshold
}

data class TomorrowWeather(
    val kind: WeatherKind,
    val tempMin: Int,
    val tempMax: Int,
    /** Prima ora di pioggia probabile domani (dalle 6), o null. */
    val rainHour: Int?,
    /** Probabilità massima di pioggia nella giornata. */
    val rainChance: Int,
)

/** Città salvata dall'utente (dalla ricerca di Open-Meteo). */
@Serializable
data class SavedCity(
    val id: Long,
    val name: String,
    val region: String?,
    val country: String?,
    val latitude: Double,
    val longitude: Double,
    /** Codice ISO (es. "IT"). Null per le città salvate prima che venisse aggiunto. */
    val countryCode: String? = null,
    /** Provincia / contea / dipartimento (serve per le allerte fuori dall'Italia). */
    val admin2: String? = null,
) {
    val subtitle: String get() = listOfNotNull(region, country).joinToString(", ")
}

// ---------- Scadenze ----------

/** Modelli pronti per le scadenze più comuni: titolo, ripetizione e anticipo suggeriti. */
enum class DeadlineCategory(val repeatMonths: Int, val notifyDaysBefore: Int) {
    CAR_TAX(12, 7),        // Bollo auto
    CAR_INSPECTION(24, 14), // Revisione
    INSURANCE(12, 14),     // Assicurazione
    BILL(2, 3),            // Bolletta
    SUBSCRIPTION(1, 3),    // Abbonamento
    TAXES(0, 7),           // Tasse / F24
    OTHER(0, 1),
}

data class Deadline(
    val id: Long,
    val title: String,
    val dueDate: LocalDate,
    /** Quanti giorni prima l'utente vuole vederla (0 = solo il giorno stesso). */
    val notifyDaysBefore: Int,
    /** 0 = non si ripete; altrimenti ogni N mesi. */
    val repeatMonths: Int = 0,
    val category: DeadlineCategory = DeadlineCategory.OTHER,
    /** Ripetizione in giorni (7 = ogni settimana), usata quando [repeatMonths] è 0. */
    val repeatDays: Int = 0,
    /**
     * Giorno del mese scelto dall'utente (1-31) per le scadenze che si ripetono a mesi; 0 = non noto (scadenze
     * nate prima del 17/11/2026): vale il giorno di [dueDate].
     */
    val monthDay: Int = 0,
) {
    val isRecurring: Boolean get() = repeatMonths > 0 || repeatDays > 0
    /** Giorni mancanti (negativo = già scaduta). */
    fun daysLeft(today: LocalDate): Int =
        ChronoUnit.DAYS.between(today, dueDate).toInt()

    /** Visibile nella dashboard: dentro la finestra di avviso, oppure scaduta e non ancora fatta. */
    fun isInWindow(today: LocalDate): Boolean = daysLeft(today) <= notifyDaysBefore

    /** Prossima data per le scadenze ricorrenti (null se non si ripete). */
    fun nextDueDate(): LocalDate? = if (isRecurring) dateAfter(1) else null

    /**
     * Data dopo [steps] ripetizioni (0 = quella di adesso). A mesi si torna al giorno scelto ([monthDay]) appena il
     * mese lo permette: 31 gennaio → 28 febbraio → 31 marzo (scelta dell'utente del 17/11/2026; prima, dopo un mese
     * corto, la scadenza restava al 28 per sempre).
     */
    fun dateAfter(steps: Int): LocalDate = when {
        repeatMonths > 0 -> {
            val month = YearMonth.from(dueDate).plusMonths(repeatMonths.toLong() * steps)
            month.atDay(minOf(if (monthDay > 0) monthDay else dueDate.dayOfMonth, month.lengthOfMonth()))
        }
        repeatDays > 0 -> dueDate.plusDays(repeatDays.toLong() * steps)
        else -> dueDate
    }
}

/** Compleanno letto dai contatti del telefono (non viene salvato da nessuna parte). */
data class Birthday(val name: String, val month: Int, val day: Int, val year: Int?) {
    /** Prossima ricorrenza da oggi (il 29 febbraio, negli anni non bisestili, diventa il 28). */
    fun nextOccurrence(today: LocalDate): LocalDate {
        fun at(y: Int): LocalDate {
            val ym = YearMonth.of(y, month)
            return ym.atDay(minOf(day, ym.lengthOfMonth()))
        }
        val thisYear = at(today.year)
        return if (thisYear.isBefore(today)) at(today.year + 1) else thisYear
    }

    fun daysUntil(today: LocalDate): Int =
        ChronoUnit.DAYS.between(today, nextOccurrence(today)).toInt()

    /** Anni che compie alla prossima ricorrenza, se l'anno di nascita è noto. */
    fun ageAtNext(today: LocalDate): Int? = year?.let { nextOccurrence(today).year - it }

    /**
     * Chiave nelle liste (scheda Scadenze, giorno del calendario). Con i separatori: senza, «Anna» del 1/12 e del
     * 21/1 davano tutte e due "Anna121" e la lista andava in crash; nel calendario c'era solo il nome, e due omonimi
     * del 28 e del 29 febbraio cadono nello stesso giorno negli anni non bisestili. Unica perché i compleanni
     * arrivano già senza doppioni di nome e giorno (`distinctPeople`).
     */
    val listKey: String get() = "$name|$month|$day"
}

// ---------- Medicine ----------

data class Medicine(
    val id: Long,
    val name: String,
    val dose: String,
    /** Orari delle dosi, ordinati. */
    val times: List<LocalTime>,
    /** Giorni in cui va presa; vuoto = tutti i giorni. */
    val weekdays: Set<DayOfWeek> = emptySet(),
    /** Pillole rimaste; null = non le contiamo. */
    val pillsLeft: Int? = null,
    val pillsPerDose: Int = 1,
    val remind: Boolean = true,
    /** Quando è stata aggiunta: le dosi di quel giorno già passate non contano (non sono "in ritardo"). */
    val addedAt: LocalDateTime? = null,
    /** Primo giorno della terapia (null = dal giorno dell'aggiunta). */
    val startDate: LocalDate? = null,
    /** Ultimo giorno della terapia (null = senza fine, es. terapia cronica). */
    val endDate: LocalDate? = null,
    /** Ogni quanti giorni (2 = un giorno sì e uno no). Se > 1 i giorni della settimana non contano. */
    val everyDays: Int = 1,
    /** "Ogni N ore" scelto nell'editor (gli orari sono già in [times]); 0 = orari liberi. */
    val intervalHours: Int = 0,
    /** Al bisogno: niente orari né promemoria, si segna quando la si prende. */
    val asNeeded: Boolean = false,
    /** Eliminata: compare solo nello storico delle dosi. */
    val deleted: Boolean = false,
    /**
     * Istante in cui questo periodo è stato chiuso (eliminazione per cambio di piano, `MedicinePlan.split`): le dosi da
     * quell'istante in poi non sono sue. null = mai chiuso così.
     */
    val endedAt: LocalDateTime? = null,
) {
    /** Giorno da cui contano le dosi (e da cui parte il "ogni N giorni"). */
    val firstDay: LocalDate? get() = startDate ?: addedAt?.toLocalDate()

    /** La terapia è finita (dopo l'ultimo giorno). */
    fun isFinished(today: LocalDate): Boolean = endDate != null && today.isAfter(endDate)

    /** Terapia non ancora iniziata. */
    fun notStarted(today: LocalDate): Boolean = startDate != null && today.isBefore(startDate)

    fun isScheduledOn(date: LocalDate): Boolean {
        if (asNeeded) return false
        if (startDate != null && date.isBefore(startDate)) return false
        if (endDate != null && date.isAfter(endDate)) return false
        if (everyDays > 1) {
            val anchor = firstDay ?: return true
            val diff = ChronoUnit.DAYS.between(anchor, date)
            return diff >= 0 && diff % everyDays == 0L
        }
        return weekdays.isEmpty() || date.dayOfWeek in weekdays
    }

    /** La dose di quel giorno a quell'ora esiste? (esclude quelle precedenti all'aggiunta della medicina) */
    fun hasDose(date: LocalDate, time: LocalTime): Boolean {
        if (!isScheduledOn(date)) return false
        // Periodo chiuso da un cambio di piano: dall'istante del cambio le dosi sono della terapia nuova.
        val ended = endedAt
        if (ended != null && (date.isAfter(ended.toLocalDate()) || (date == ended.toLocalDate() && !time.isBefore(ended.toLocalTime())))) return false
        // Anche se la terapia è iniziata prima, i giorni precedenti all'aggiunta nell'app non contano (non li tracciavamo).
        val added = addedAt ?: return true
        return date.isAfter(added.toLocalDate()) || (date == added.toLocalDate() && !time.isBefore(added.toLocalTime()))
    }

    /**
     * Stesso piano delle dosi (orari, giorni, inizio, fine): se cambia, lo storico va tenuto con il piano vecchio
     * (scelta dell'utente del 17/11/2026). Nome, dose, scorta e promemoria non sono piano. Una data di fine spostata
     * restando da oggi in poi non cambia i giorni passati.
     */
    fun samePlanAs(o: Medicine, today: LocalDate): Boolean {
        if (asNeeded != o.asNeeded) return false
        if (asNeeded) return true
        fun days(m: Medicine) = if (m.weekdays.isEmpty()) DayOfWeek.entries.toSet() else m.weekdays
        fun futureOrNone(d: LocalDate?) = d == null || !d.isBefore(today)
        // Inizio vuoto = giorno dell'aggiunta (l'editor non manda addedAt: vale quello salvato). Così mettere o togliere
        // la fine senza cambiare l'inizio vero non crea un periodo nuovo.
        val otherFirstDay = o.startDate ?: o.addedAt?.toLocalDate() ?: addedAt?.toLocalDate()
        return times.toSet() == o.times.toSet() &&
            everyDays == o.everyDays &&
            (everyDays > 1 || days(this) == days(o)) &&
            firstDay == otherFirstDay &&
            (endDate == o.endDate || (futureOrNone(endDate) && futureOrNone(o.endDate)))
    }

    /** Giorni di scorta rimasti, in media (null se non contiamo le pillole). */
    fun daysOfStock(): Int? {
        val left = pillsLeft ?: return null
        if (asNeeded) return null
        val perDay = if (everyDays > 1) {
            pillsPerDose * times.size / everyDays.toDouble()
        } else {
            val daysPerWeek = if (weekdays.isEmpty()) 7 else weekdays.size
            pillsPerDose * times.size * daysPerWeek / 7.0
        }
        return if (perDay <= 0) null else (left / perDay).toInt()
    }

    /**
     * Scorta in esaurimento: 5 giorni o meno (al bisogno: 5 dosi o meno).
     * Se la terapia finisce prima che le pillole finiscano, non serve ricomprarle.
     */
    fun isLowStock(today: LocalDate = LocalDate.now()): Boolean {
        val left = pillsLeft ?: return false
        if (asNeeded) return left <= LOW_STOCK_DAYS * pillsPerDose
        val days = daysOfStock() ?: return false
        if (endDate != null && !today.plusDays(days.toLong()).isBefore(endDate)) return false
        return days <= LOW_STOCK_DAYS
    }

    val lowStock: Boolean get() = isLowStock()

    companion object {
        const val LOW_STOCK_DAYS = 5
    }
}

/** Una dose presa (dallo storico). */
data class Intake(
    val medicineId: Long,
    val date: LocalDate,
    val time: LocalTime,
    val takenAt: Instant,
)

/** Una dose di oggi: la medicina, l'orario e se è già stata presa. */
data class Dose(val medicine: Medicine, val time: LocalTime, val taken: Boolean) {
    /** Non presa e passata da più di 30 minuti. */
    fun isLate(now: LocalTime): Boolean = !taken && now.isAfter(time.plusMinutes(30)) && time.isBefore(LocalTime.of(23, 30))
}

// ---------- Attività giornaliere ----------

/** Definizione di un'attività ricorrente. */
data class TaskDef(
    val id: Long,
    val title: String,
    /** Vuoto = tutti i giorni. */
    val weekdays: Set<DayOfWeek> = emptySet(),
    /** Da quando esiste (i giorni precedenti non contano). */
    val createdOn: LocalDate = LocalDate.now(),
    /** Giorno in cui è stata eliminata (null = attiva): da quel giorno non è più prevista, lo storico resta. */
    val deletedOn: LocalDate? = null,
) {
    fun isDueOn(date: LocalDate): Boolean =
        !date.isBefore(createdOn) && (deletedOn == null || date.isBefore(deletedOn)) &&
            (weekdays.isEmpty() || date.dayOfWeek in weekdays)
}

/** Un'attività del giorno, con lo stato "fatta". */
data class DailyTask(val id: Long, val title: String, val done: Boolean)

/** Attività una tantum ("Chiamare il dentista alle 15"): se non fatta, passa al giorno dopo. */
data class Todo(
    val id: Long,
    val title: String,
    /** Giorno previsto. */
    val day: LocalDate,
    /** Orario, null = in giornata. */
    val time: LocalTime? = null,
    val remind: Boolean = true,
    val done: Boolean = false,
    /** Senza data ("quando puoi"): non passa al giorno dopo, non è mai in ritardo. [day] = giorno in cui è stata creata. */
    val undated: Boolean = false,
) {
    /** Rimasta indietro da un giorno precedente. */
    fun carriedOver(today: LocalDate): Boolean = !done && !undated && day.isBefore(today)

    /** Orario già passato e non ancora fatta. */
    fun isLate(today: LocalDate, now: LocalTime): Boolean =
        !done && !undated && (day.isBefore(today) || (day == today && time != null && now.isAfter(time)))

    /**
     * Quando deve suonare il prossimo promemoria (null = mai). Una cosa non fatta passa al giorno dopo, e il suo
     * promemoria con lei: suona ogni giorno all'orario scelto finché non è fatta (scelta dell'utente del
     * 17/11/2026; prima restava legato al giorno previsto e una cosa «da ieri» non suonava più).
     */
    fun nextReminder(now: LocalDateTime): LocalDateTime? {
        val t = time ?: return null
        if (!remind || done || undated) return null
        val first = maxOf(day, now.toLocalDate()).atTime(t)
        return if (first.isAfter(now)) first else first.plusDays(1)
    }
}

// ---------- Notizie ----------

enum class NewsSourceType { PAGE, TOPIC }

/** Una pagina o un topic seguito. */
data class NewsSource(
    val id: Long,
    val type: NewsSourceType,
    val title: String,
    val query: String?,
    /** Ultimo errore di aggiornamento (es. sito non raggiungibile), da mostrare nella gestione fonti. */
    val lastError: String? = null,
    /** Indirizzo del feed (per riconoscere i siti consigliati già seguiti). */
    val feedUrl: String? = null,
)

data class NewsItem(
    val id: Long,
    /** Nome della fonte: la pagina ("Il Post") o il topic ("Formula 1"). */
    val source: String,
    val isTopic: Boolean,
    val title: String,
    val link: String,
    /** Testata, quando diversa dalla fonte (articoli dei topic). */
    val publisher: String?,
    val published: Instant,
    val isNew: Boolean,
    val sourceId: Long = 0,
    /** Altre fonti che hanno lo stesso articolo (doppioni nascosti: es. il sito e una ricerca di Google News). */
    val alsoIn: List<Long> = emptyList(),
    /** Id dei doppioni nascosti: si segnano letti insieme a questo. */
    val sameAs: List<Long> = emptyList(),
    /** Immagine di anteprima: null = da cercare, "" = non c'è. */
    val imageUrl: String? = null,
    /** Contiene una delle parole da nascondere: fuori dagli elenchi e dai conteggi (`NewsRepository.all`). */
    val muted: Boolean = false,
) {
    /** Il sito: la testata per i topic, il nome della pagina per i feed seguiti. */
    val site: String get() = publisher?.takeIf { it.isNotBlank() } ?: source
}
