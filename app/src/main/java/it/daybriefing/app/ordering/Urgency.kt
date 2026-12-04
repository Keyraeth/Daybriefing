package it.daybriefing.app.ordering

import it.daybriefing.app.data.health.CycleInfo
import it.daybriefing.app.model.AlertLevel
import it.daybriefing.app.model.Birthday
import it.daybriefing.app.model.CityWeather
import it.daybriefing.app.model.DailyTask
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.Dose
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.model.NewsItem
import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.Todo
import it.daybriefing.app.model.WeatherKind
import java.time.LocalDate
import java.time.LocalTime

/** Calcola urgenza (0..100) e completamento di ogni sezione a partire dai dati. */
object Urgency {

    /** Sempre visibile: senza città mostra l'invito a configurarle. */
    fun weather(cities: List<CityWeather>): SectionStatus =
        SectionStatus(SectionType.WEATHER, cities.maxOfOrNull { cityScore(it) } ?: 5, completed = false)

    private fun cityScore(c: CityWeather): Int = when (c.alert) {
        AlertLevel.RED -> 100
        AlertLevel.ORANGE -> 80
        AlertLevel.YELLOW -> 60
        AlertLevel.NONE -> when {
            c.kind == WeatherKind.STORM -> 55
            c.firstRainHour() != null -> 45
            // Giornata tranquilla: sopra notizie e umore, sotto le cose da fare (revisione approvata il 30/11/2026).
            else -> 25
        }
    }

    /** Scadenze dentro la finestra di avviso scelta dall'utente, più quelle già scadute. */
    fun visibleDeadlines(all: List<Deadline>, today: LocalDate = LocalDate.now()): List<Deadline> =
        all.filter { it.isInWindow(today) }.sortedBy { it.dueDate }

    /** Null se l'utente non ha nessuna scadenza: la sezione non compare. */
    fun deadlines(
        all: List<Deadline>,
        today: LocalDate = LocalDate.now(),
        /** Compleanni di oggi e domani (dai contatti, se attivo). */
        birthdays: List<Birthday> = emptyList(),
    ): SectionStatus? {
        if (all.isEmpty() && birthdays.isEmpty()) return null
        val nearest = visibleDeadlines(all, today).minOfOrNull { it.daysLeft(today) }
        val deadlineScore = when {
            nearest == null -> 0
            nearest < 0 -> 95 // scaduta: la cosa più urgente
            nearest == 0 -> 90
            nearest == 1 -> 65
            // Oltre domani: sotto le cose da fare di oggi (30), revisione approvata il 30/11/2026.
            else -> 25
        }
        val birthdayScore = when {
            birthdays.any { it.daysUntil(today) == 0 } -> 60
            birthdays.isNotEmpty() -> 30
            else -> 0
        }
        return SectionStatus(
            SectionType.DEADLINES,
            maxOf(deadlineScore, birthdayScore),
            completed = nearest == null && birthdays.isEmpty(),
        )
    }

    /**
     * Un orario di oggi non più tardi di un'ora da [now]. Dopo le 23:00 «fra un'ora» passa la mezzanotte (23:30 → 00:30)
     * e il confronto diretto dava sempre «no» (revisione, punto 29): lì ogni orario rimasto di oggi è entro un'ora.
     */
    private fun withinAnHour(time: LocalTime, now: LocalTime): Boolean {
        val limit = now.plusMinutes(60)
        return limit.isBefore(now) || !time.isAfter(limit)
    }

    /**
     * Null se l'utente non ha medicine (sezione nascosta).
     * Dose in ritardo > dose entro un'ora > dosi più tardi oggi; la scorta in esaurimento aggiunge urgenza.
     */
    fun medicines(meds: List<Medicine>, doses: List<Dose>, now: LocalTime = LocalTime.now()): SectionStatus? {
        if (meds.isEmpty()) return null
        val pending = doses.filterNot { it.taken }
        val lowStock = meds.any { it.lowStock }
        val base = when {
            pending.any { it.isLate(now) } -> 85
            pending.any { withinAnHour(it.time, now) } -> 75
            pending.isNotEmpty() -> 40
            else -> 0
        }
        val score = (base + if (lowStock) 15 else 0).coerceAtMost(100)
        return SectionStatus(SectionType.MEDICINES, score, completed = pending.isEmpty() && !lowStock)
    }

    /** Null se l'utente non ha attività. Se oggi non ce ne sono previste, la sezione è "completata". */
    fun tasks(
        all: List<DailyTask>,
        hasAnyTask: Boolean = all.isNotEmpty(),
        todos: List<Todo> = emptyList(),
        today: LocalDate = LocalDate.now(),
        now: LocalTime = LocalTime.now(),
    ): SectionStatus? {
        if (!hasAnyTask && todos.isEmpty()) return null
        val allDone = all.all { it.done } && todos.all { it.done }
        val pending = todos.filterNot { it.done }
        // Un'attività con orario già passato (o rimasta indietro) sale in alto; una entro un'ora quasi.
        val score = when {
            pending.any { it.isLate(today, now) } -> 70
            pending.any { it.time != null && withinAnHour(it.time, now) } -> 60
            !allDone -> 30
            else -> 0
        }
        return SectionStatus(SectionType.TASKS, score, completed = allDone)
    }

    /** Umore: compare solo se attivato; più in alto la sera se non è ancora segnato. */
    fun mood(enabled: Boolean, loggedToday: Boolean, now: LocalTime = LocalTime.now()): SectionStatus? {
        if (!enabled) return null
        val score = when {
            loggedToday -> 0
            now.hour >= 18 -> 35
            else -> 15
        }
        return SectionStatus(SectionType.MOOD, score, completed = loggedToday)
    }

    /** Ciclo: compare solo se attivato; sale quando il ciclo è vicino, in corso o in ritardo. */
    fun cycle(enabled: Boolean, info: CycleInfo?, today: LocalDate = LocalDate.now()): SectionStatus? {
        if (!enabled) return null
        val toNext = info?.daysToNext(today)
        val score = when {
            info == null || info.dayOfCycle == null -> 5
            info.inPeriod -> 40
            toNext != null && toNext <= 2 -> 50
            else -> 5
        }
        return SectionStatus(SectionType.CYCLE, score, completed = score <= 5)
    }

    /**
     * Lista della spesa: compare solo se c'è una spesa di oggi ([open] da fare, [done] già fatte).
     * Da fare sale come una cosa da fare; fatta resta in fondo.
     */
    fun shopping(open: Int, done: Int): SectionStatus? {
        if (open + done == 0) return null
        return SectionStatus(SectionType.SHOPPING, if (open > 0) 30 else 0, completed = open == 0)
    }

    /** Dieta: compare solo se una dieta da mostrare in Oggi ha qualcosa per oggi. Promemoria tranquillo. */
    fun diet(hasMealsToday: Boolean): SectionStatus? =
        if (hasMealsToday) SectionStatus(SectionType.DIET, 10, completed = false) else null

    /**
     * Spedizioni: compare solo se una è in consegna oggi ([arriving]) o è stata consegnata oggi ([delivered]).
     * In consegna sale come un impegno di oggi; consegnate e basta resta in fondo.
     */
    fun parcels(arriving: Int, delivered: Int): SectionStatus? {
        if (arriving + delivered == 0) return null
        return SectionStatus(SectionType.PARCELS, if (arriving > 0) 50 else 0, completed = arriving == 0)
    }

    /**
     * Prodotti seguiti: compare solo se almeno un prezzo è sotto la soglia "Avvisami". Non riguarda oggi: sotto le cose
     * da fare (revisione approvata il 30/11/2026).
     */
    fun prices(belowTarget: Int): SectionStatus? =
        if (belowTarget > 0) SectionStatus(SectionType.PRICES, 25, completed = false) else null

    /** Null se l'utente non segue nessuna pagina/topic: la sezione non compare. */
    fun news(items: List<NewsItem>, followsSomething: Boolean): SectionStatus? {
        if (!followsSomething) return null
        val fresh = items.count { it.isNew }
        return SectionStatus(SectionType.NEWS, if (fresh > 0) 20 else 0, completed = fresh == 0)
    }
}
