package it.daybriefing.app.dashboard

import it.daybriefing.app.data.calendar.CalendarSettings
import it.daybriefing.app.data.support.TodayInvite
import it.daybriefing.app.data.calendar.PhoneCalendar
import it.daybriefing.app.data.deadlines.DoneDeadline
import it.daybriefing.app.data.diet.Diet
import it.daybriefing.app.data.health.CycleDay
import it.daybriefing.app.data.health.CycleInfo
import it.daybriefing.app.data.health.HealthRepository
import it.daybriefing.app.data.health.Mood
import it.daybriefing.app.data.parcels.Parcel
import it.daybriefing.app.data.parcels.ParcelStatus
import it.daybriefing.app.data.prices.PriceItem
import it.daybriefing.app.data.settings.BackupPrefs
import it.daybriefing.app.data.settings.MorningSettings
import it.daybriefing.app.data.settings.NavPrefs
import it.daybriefing.app.data.settings.ReadingPrefs
import it.daybriefing.app.data.settings.ReminderSettings
import it.daybriefing.app.data.settings.WeatherExtras
import it.daybriefing.app.data.shopping.ShoppingList
import it.daybriefing.app.data.tasks.TaskStatsResult
import it.daybriefing.app.data.weather.EventWeather
import it.daybriefing.app.data.weather.Pollen
import it.daybriefing.app.model.AppearancePrefs
import it.daybriefing.app.model.Birthday
import it.daybriefing.app.model.CityWeather
import it.daybriefing.app.model.DailyTask
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.Dose
import it.daybriefing.app.model.Intake
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.model.NewsItem
import it.daybriefing.app.model.NewsSource
import it.daybriefing.app.model.SavedCity
import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.TaskDef
import it.daybriefing.app.model.Todo
import it.daybriefing.app.ordering.OrderSettings
import it.daybriefing.app.ordering.SectionOrdering
import it.daybriefing.app.ordering.Urgency
import java.time.LocalDate
import java.time.LocalTime

data class WeatherUi(
    val cities: List<CityWeather> = emptyList(),
    val savedCities: List<SavedCity> = emptyList(),
    val useGps: Boolean = false,
    val loading: Boolean = false,
    /** Ultimo aggiornamento fallito (in tutto o in parte). */
    val error: Boolean = false,
    /** Posizione attiva ma non ottenuta (permesso revocato o localizzazione spenta). */
    val gpsUnavailable: Boolean = false,
    val loadedOnce: Boolean = false,
    /** Si vede l'ultimo meteo salvato sul telefono: l'aggiornamento non è riuscito. */
    val stale: Boolean = false,
) {
    val configured: Boolean get() = useGps || savedCities.isNotEmpty()
}

data class DashboardUiState(
    val weather: WeatherUi = WeatherUi(),
    val deadlines: List<Deadline> = emptyList(),
    val medicines: List<Medicine> = emptyList(),
    /** Anche le medicine eliminate: per lo storico delle dosi, il calendario e i confronti con l'umore. */
    val medicineHistory: List<Medicine> = emptyList(),
    /** Dosi di oggi (tutte le medicine), in ordine di orario. */
    val doses: List<Dose> = emptyList(),
    /** Storico completo delle dosi prese (vista analitica delle medicine). */
    val intakes: List<Intake> = emptyList(),
    /** Archivio delle scadenze fatte. */
    val deadlineArchive: List<DoneDeadline> = emptyList(),
    val tasks: List<DailyTask> = emptyList(),
    /** Attività una tantum di oggi (con quelle rimaste indietro). */
    val todos: List<Todo> = emptyList(),
    /** Cose da fare senza data ("quando puoi"): a parte, non contano nelle cose di oggi. */
    val undatedTodos: List<Todo> = emptyList(),
    /** Attività una tantum pianificate per i prossimi giorni. */
    val upcomingTodos: List<Todo> = emptyList(),
    /** Umore e ciclo (sezioni facoltative). */
    val health: HealthRepository.Prefs = HealthRepository.Prefs(),
    val moods: Map<LocalDate, Mood> = emptyMap(),
    val cycle: CycleInfo? = null,
    /** Diario del ciclo, per giorno (23/11/2026). */
    val cycleDays: Map<LocalDate, CycleDay> = emptyMap(),
    /** Tutte le attività definite (anche quelle non previste oggi), per gestirle. */
    val taskDefs: List<TaskDef> = emptyList(),
    /** Statistiche per la vista analitica delle attività. */
    val taskStats: TaskStatsResult? = null,
    val news: List<NewsItem> = emptyList(),
    /** Notizie nuove in tutto (non solo tra le prime 60 di [news]): per il numero in alto in 'Oggi'. */
    val newsUnread: Int = 0,
    val newsSources: List<NewsSource> = emptyList(),
    val newsLoading: Boolean = false,
    val followsSomething: Boolean = false,
    val orderSettings: OrderSettings = OrderSettings(),
    val sections: List<SectionType> = emptyList(),
    /** Data di riferimento: quella unica dell'app (`Today`), messa a ogni ricalcolo da [withSections]. */
    val today: LocalDate = LocalDate.now(),
    val reminders: ReminderSettings = ReminderSettings(),
    val morning: MorningSettings = MorningSettings(),
    val birthdaysEnabled: Boolean = false,
    /** Compleanni dei prossimi giorni (dai contatti, se attivo). */
    val birthdays: List<Birthday> = emptyList(),
    /** null = ancora da leggere (evita di mostrare per un attimo la schermata sbagliata). */
    val onboardingDone: Boolean? = null,
    val liveUpdates: Boolean = true,
    val backup: BackupPrefs = BackupPrefs(),
    val appearance: AppearancePrefs = AppearancePrefs(),
    /** Nessuna connessione a internet in questo momento. */
    val offline: Boolean = false,
    /** Invito sotto il saluto: recensione (versione Play) o donazione (versione GitHub), 02/12/2026. */
    val invite: TodayInvite = TodayInvite.NONE,
    /** Compleanni importati da calendario o file. */
    val importedBirthdays: Int = 0,
    /** Sezioni compresse alla sola intestazione. */
    val collapsed: Set<SectionType> = emptySet(),
    val reading: ReadingPrefs = ReadingPrefs(),
    /** Come ci si muove tra le schede. */
    val nav: NavPrefs = NavPrefs(chosen = true),
    val calendar: CalendarSettings = CalendarSettings(),
    val phoneCalendars: List<PhoneCalendar> = emptyList(),
    /** Extra del meteo: allergie, avviso pioggia, meteo degli impegni. */
    val weatherExtras: WeatherExtras = WeatherExtras(),
    /** Pollini (tra quelli a cui l'utente è allergico) alti oggi nella prima città. */
    val pollenHigh: List<Pollen> = emptyList(),
    /** Meteo dei luoghi degli impegni delle prossime 48 ore. */
    val eventWeather: List<EventWeather> = emptyList(),
    /** Link degli articoli salvati per dopo. */
    val savedLinks: Set<String> = emptySet(),
    /** Liste della spesa di oggi (da fare o già fatte). */
    val shoppingToday: List<ShoppingList> = emptyList(),
    /** Diete da mostrare in Oggi con qualcosa da mangiare oggi. */
    val dietsToday: List<Diet> = emptyList(),
    /** Spedizioni in consegna oggi o consegnate oggi. */
    val parcelsToday: List<Parcel> = emptyList(),
    /** Prodotti seguiti con il prezzo sotto la soglia "Avvisami". */
    val pricesBelow: List<PriceItem> = emptyList(),
) {
    /** Compleanni da mostrare tra le scadenze: oggi e domani. */
    val visibleBirthdays: List<Birthday> get() = birthdays.filter { it.daysUntil(today) <= 1 }

    val cities: List<CityWeather> get() = weather.cities
    val visibleDeadlines: List<Deadline> get() = Urgency.visibleDeadlines(deadlines, today)

    /** La prossima scadenza fuori dalla finestra di avviso, da mostrare quando non c'è nulla di imminente. */
    val nextDeadline: Deadline? get() = deadlines.filterNot { it.isInWindow(today) }.minByOrNull { it.dueDate }

    /** Medicine al bisogno prese oggi: id della medicina → orari (da calcolare dentro un `remember`). */
    val asNeededToday: Map<Long, List<LocalTime>> get() = intakes.filter { it.date == today }.groupBy({ it.medicineId }, { it.time })

    /**
     * Urgenza di ogni sezione (null = nascosta) e ordine di 'Oggi'. Il `when` passa da tutti i [SectionType]: una
     * sezione nuova non compila finché non ha qui la sua urgenza (prima, dimenticata in un elenco, non compariva mai).
     * L'ordine in cui si calcolano non conta: lo decide [SectionOrdering.order].
     *
     * Giorno e ora li dà chi ricalcola ([today]: la data unica dell'app, `Today`): prima si leggeva qui
     * `LocalDate.now()` e dopo mezzanotte la data passava a domani mentre dosi e cose da fare erano ancora di ieri.
     */
    fun withSections(today: LocalDate = this.today, now: LocalTime = LocalTime.now()): DashboardUiState {
        val statuses = SectionType.entries.mapNotNull { type ->
            when (type) {
                SectionType.WEATHER -> Urgency.weather(weather.cities)
                SectionType.DEADLINES -> Urgency.deadlines(deadlines, today, birthdays.filter { it.daysUntil(today) <= 1 })
                SectionType.MEDICINES -> Urgency.medicines(medicines, doses, now)
                SectionType.TASKS -> Urgency.tasks(tasks, hasAnyTask = taskDefs.isNotEmpty() || undatedTodos.isNotEmpty(), todos = todos, today = today, now = now)
                SectionType.NEWS -> Urgency.news(news, followsSomething)
                SectionType.MOOD -> Urgency.mood(health.mood, moods.containsKey(today), now)
                SectionType.CYCLE -> Urgency.cycle(health.cycle, cycle, today)
                SectionType.SHOPPING -> Urgency.shopping(open = shoppingToday.count { !it.completed }, done = shoppingToday.count { it.completed })
                SectionType.DIET -> Urgency.diet(dietsToday.isNotEmpty())
                SectionType.PARCELS -> Urgency.parcels(
                    arriving = parcelsToday.count { p -> p.status != ParcelStatus.DELIVERED },
                    delivered = parcelsToday.count { p -> p.status == ParcelStatus.DELIVERED },
                )
                SectionType.PRICES -> Urgency.prices(pricesBelow.size)
            }
        }
        return copy(sections = SectionOrdering.order(statuses, orderSettings), today = today)
    }
}
