package it.daybriefing.app.dashboard

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import it.daybriefing.app.AppContainer
import it.daybriefing.app.BuildConfig
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.R
import it.daybriefing.app.data.CacheAge
import it.daybriefing.app.data.agenda.AgendaKind
import it.daybriefing.app.data.alerts.AlertMatcher
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.data.birthdays.BirthdayTextParser
import it.daybriefing.app.data.calendar.CalendarEvent
import it.daybriefing.app.data.calendar.PhoneCalendar
import it.daybriefing.app.data.db.DeadlineEntity
import it.daybriefing.app.data.deadlines.DeadlineActions
import it.daybriefing.app.data.diet.DietMath
import it.daybriefing.app.data.health.CycleMath
import it.daybriefing.app.data.health.Mood
import it.daybriefing.app.data.health.MoodStats
import it.daybriefing.app.data.health.WeekRecap
import it.daybriefing.app.data.medicines.MedicineActions
import it.daybriefing.app.data.medicines.MedicineStats
import it.daybriefing.app.data.news.NewsRepository
import it.daybriefing.app.data.news.ReaderArticle
import it.daybriefing.app.data.news.SuggestedSite
import it.daybriefing.app.data.parcels.ParcelPlan
import it.daybriefing.app.data.search.SearchData
import it.daybriefing.app.data.settings.toSnapshot
import it.daybriefing.app.data.shopping.ShoppingList
import it.daybriefing.app.data.shopping.ShoppingMath
import it.daybriefing.app.data.support.Invites
import it.daybriefing.app.data.support.TodayInvite
import it.daybriefing.app.data.tasks.DayResult
import it.daybriefing.app.data.tasks.TaskStats
import it.daybriefing.app.data.tasks.TodoActions
import it.daybriefing.app.data.weather.AirLevels
import it.daybriefing.app.data.weather.AirQuality
import it.daybriefing.app.data.weather.Pollen
import it.daybriefing.app.data.weather.WeatherDetail
import it.daybriefing.app.data.weather.WeatherRepository
import it.daybriefing.app.model.Birthday
import it.daybriefing.app.model.CityWeather
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.Dose
import it.daybriefing.app.model.NewsItem
import it.daybriefing.app.model.NewsSource
import it.daybriefing.app.model.SavedCity
import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.TaskDef
import it.daybriefing.app.model.Todo
import it.daybriefing.app.notifications.BudgetAlerts
import it.daybriefing.app.notifications.DeadlineReminders
import it.daybriefing.app.notifications.MoodReminder
import it.daybriefing.app.notifications.MorningBrief
import it.daybriefing.app.notifications.RainAlert
import it.daybriefing.app.notifications.TodoAlarms
import it.daybriefing.app.ordering.OrderMode
import it.daybriefing.app.ordering.OrderSettings
import it.daybriefing.app.ordering.SectionPriority
import it.daybriefing.app.ordering.move
import it.daybriefing.app.ordering.withPriority
import it.daybriefing.app.ui.Outcome
import it.daybriefing.app.widget.WidgetUpdates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/**
 * Stato della scheda Oggi e delle schede delle sezioni: legge repository e impostazioni (dati salvati sul telefono,
 * meteo e notizie da internet) e porta lì le azioni dell'utente.
 */
class DashboardViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(DashboardUiState().withSections(container.today.date.value, container.today.time()))
    val state: StateFlow<DashboardUiState> = _state.asStateFlow()

    private val _events = Channel<DashboardEvent>(Channel.BUFFERED)
    val events: Flow<DashboardEvent> = _events.receiveAsFlow()

    /**
     * Giorno corrente: la data unica dell'app (`Today`, capitolo 5 del consolidamento). Quando cambia si ricaricano dosi,
     * abitudini e cose da fare, e lo stesso giorno va in [DashboardUiState.today] (prima erano due date diverse, che
     * dopo mezzanotte potevano differire: `toggleDose` usava una, `pickMood` l'altra).
     */
    private val day: StateFlow<LocalDate> = container.today.date

    /** Giorno in cui l'app è stata installata su questo telefono: da qui si contano i giorni degli inviti. */
    private val installDay: LocalDate = run {
        val c = container.appContext
        val at = c.packageManager.getPackageInfo(c.packageName, 0).firstInstallTime
        java.time.Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    }

    private var refreshJob: Job? = null
    private var lastRefreshMillis = 0L
    /** Vero da quando le città salvate sono state lette: prima non si sa se il meteo è configurato. */
    private var citiesLoaded = false
    private var newsJob: Job? = null
    private var lastNewsRefreshMillis = 0L
    private var extrasJob: Job? = null

    init {
        container.settings.onboardingDone.into { copy(onboardingDone = it) }
        container.settings.liveUpdates.into { copy(liveUpdates = it) }
        container.settings.backup.into { copy(backup = it) }
        container.settings.appearance.into { copy(appearance = it) }
        container.settings.collapsedSections.into { copy(collapsed = it) }
        container.settings.reading.into { copy(reading = it) }
        container.settings.navigation.into { copy(nav = it) }
        // Invito sotto il saluto (fase 2 dell'app gratis, 02/12/2026): la versione decide quale, il giorno quando.
        combine(container.settings.invites, day) { p, d -> Invites.due(BuildConfig.DONATIONS, installDay, d, p) }
            .distinctUntilChanged().into { copy(invite = it) }
        viewModelScope.launch {
            container.birthdays.importedCount.collect { n -> edit { it.copy(importedBirthdays = n) }; loadBirthdays() }
        }
        viewModelScope.launch {
            // Tornata la connessione: si riprova subito invece di aspettare.
            var wasOffline = false
            container.network.online.collect { on ->
                edit { it.copy(offline = !on) }
                if (on && wasOffline) refreshAll()
                wasOffline = !on
            }
        }
        container.calendar.settings.into { copy(calendar = it) }
        container.settings.morning.into { copy(morning = it) }
        viewModelScope.launch {
            container.birthdays.enabled.collect { on ->
                edit { it.copy(birthdaysEnabled = on) }
                loadBirthdays()
            }
        }
        container.settings.order.into { copy(orderSettings = it) }
        container.settings.reminders.into { copy(reminders = it) }
        container.medicines.all.into { copy(medicines = it) }
        container.medicines.withDeleted.into { copy(medicineHistory = it) }
        container.medicines.intakes.into { copy(intakes = it) }
        container.deadlines.archive.into { copy(deadlineArchive = it) }
        // Giorno nuovo (mezzanotte con l'app aperta, ritorno nell'app il giorno dopo): compleanni riletti e 'Oggi'
        // ricalcolata con la data nuova. Il primo valore è quello di adesso: già usato dallo stato iniziale.
        viewModelScope.launch {
            day.drop(1).collect {
                loadBirthdays()
                edit { s -> s }
            }
        }
        perDay { container.medicines.dosesOn(it) }.into { copy(doses = it) }
        perDay { container.tasks.tasksOn(it) }.into { copy(tasks = it) }
        perDay { container.todos.on(it) }.into { all -> copy(todos = all.filterNot { t -> t.undated }, undatedTodos = all.filter { t -> t.undated }) }
        perDay { container.todos.upcoming(it) }.into { copy(upcomingTodos = it) }
        // Statistiche e calendario anche con le abitudini eliminate (prima di eliminarle erano previste).
        combine(container.tasks.withDeleted, container.tasks.history, day) { all, history, d ->
            all.filter { it.deletedOn == null } to TaskStats.compute(all, history, d)
        }.flowOn(Dispatchers.Default).into { (defs, stats) -> copy(taskDefs = defs, taskStats = stats) }
        container.news.sources.into { copy(newsSources = it, followsSomething = it.isNotEmpty()) }
        container.news.items.into { copy(news = it) }
        container.news.unreadCountFlow.into { copy(newsUnread = it) }
        refreshNewsIfStale()
        container.health.prefs.into { copy(health = it) }
        container.settings.weatherExtras.into { copy(weatherExtras = it) }
        container.news.saved.into { copy(savedLinks = it.map { s -> s.item.link }.toSet()) }
        container.health.moods.into { copy(moods = it) }
        combine(container.health.periods, day) { p, d -> CycleMath.compute(p, d) }.into { copy(cycle = it) }
        container.health.cycleDays.into { copy(cycleDays = it) }
        container.deadlines.active.into { copy(deadlines = it) }
        combine(container.shopping.lists, day) { lists, d -> ShoppingMath.ofDay(lists, d, ZoneId.systemDefault()) }
            .distinctUntilChanged().into { copy(shoppingToday = it) }
        combine(container.diets.diets, day) { diets, d -> DietMath.forToday(diets, d) }
            .distinctUntilChanged().into { copy(dietsToday = it) }
        combine(container.parcels.parcels, day) { list, d ->
            val zone = ZoneId.systemDefault()
            list.filter { ParcelPlan.arrivingToday(it, d, zone) }
        }.distinctUntilChanged().into { copy(parcelsToday = it) }
        // Con il piano dei controlli, così la riga in 'Oggi' dice «Prioritario» come quella in Spese.
        combine(container.prices.items, container.prices.prefs) { list, prefs ->
            container.prices.withPlan(list, prefs).filter { it.targetReached && it.available }
        }.distinctUntilChanged().into { copy(pricesBelow = it) }
        // Ogni volta che cambiano le città o l'uso della posizione, ricarico il meteo.
        viewModelScope.launch {
            combine(container.cities.cities, container.cities.useGps) { saved, gps -> saved to gps }
                .distinctUntilChanged()
                .collect { (saved, gps) ->
                    citiesLoaded = true
                    edit { it.copy(weather = it.weather.copy(savedCities = saved, useGps = gps)) }
                    refreshWeather()
                }
        }
        // Widget sulla home: si aggiornano quando cambia qualcosa che mostrano. [WidgetUpdates] raccoglie una raffica di
        // modifiche (anche dalle Spese, dalle Note o da una notifica) in un solo aggiornamento, nell'ambito dell'app:
        // nel `viewModelScope` si perdeva uscendo dall'app entro quel secondo (su Android 8-11 «indietro» la chiude),
        // es. una dose segnata e subito «indietro» restava non presa sul widget (revisione, punto 69).
        viewModelScope.launch {
            _state
                .map { s ->
                    listOf(
                        s.cities.firstOrNull(), s.visibleDeadlines, s.doses.map { it.taken },
                        s.tasks, s.todos, s.newsUnread, s.followsSomething, s.today,
                    )
                }
                .distinctUntilChanged()
                .collect { WidgetUpdates.request(container.appContext) }
        }
    }

    /** Copia ogni valore del flusso nello stato (con [reduce]), finché vive il ViewModel. */
    private fun <T> Flow<T>.into(reduce: DashboardUiState.(T) -> DashboardUiState) {
        viewModelScope.launch { collect { v -> edit { it.reduce(v) } } }
    }

    /** Dati del giorno corrente: si ricaricano quando cambia il giorno. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T> perDay(load: (LocalDate) -> Flow<T>): Flow<T> = day.flatMapLatest(load)

    /** Salva il meteo della prima città per il widget (che non scarica dati da solo). */
    private suspend fun saveWeatherForWidget(cities: List<CityWeather>, configured: Boolean) {
        val c = cities.firstOrNull()
        container.settings.saveWeatherSnapshot(if (c == null || !configured) null else c.toSnapshot())
    }

    fun refreshWeather() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val w = _state.value.weather
            if (!w.configured) {
                edit { it.copy(weather = it.weather.copy(cities = emptyList(), loading = false, error = false, loadedOnce = true)) }
                saveWeatherForWidget(emptyList(), configured = false)
                return@launch
            }
            edit { it.copy(weather = it.weather.copy(loading = true)) }
            // Niente meteo sullo schermo (apertura dell'app): ogni città si mostra appena arriva, senza aspettare le altre.
            val progressive = w.cities.isEmpty()
            val result = runLogged("Meteo non aggiornato") {
                container.weather.load(w.savedCities, w.useGps) { partial ->
                    if (progressive) edit { it.copy(weather = it.weather.copy(cities = partial)) }
                }
            }
            // Caricamento annullato da uno più recente: non deve scrivere «errore» sopra quello nuovo (una lettura di
            // rete interrotta dall'annullamento può finire con un errore che non è l'annullamento).
            ensureActive()
            val loaded = result.getOrNull()
            lastRefreshMillis = System.currentTimeMillis()
            edit { s ->
                val cities = loaded?.cities?.takeIf { it.isNotEmpty() || !loaded.hadErrors } ?: s.weather.cities
                s.copy(
                    weather = s.weather.copy(
                        cities = cities,
                        loading = false,
                        error = loaded == null || loaded.hadErrors,
                        stale = loaded?.stale ?: s.weather.stale,
                        gpsUnavailable = s.weather.useGps && loaded != null &&
                            loaded.cities.none { it.id == WeatherRepository.GPS_ID },
                        loadedOnce = true,
                    ),
                    // Meteo arrivato e rete presente: non siamo offline. Il meteo da solo non basta: può venire dalla
                    // copia in memoria degli ultimi 5 minuti anche senza rete (l'avviso spariva aggiornando a mano).
                    offline = if (loaded != null && !loaded.hadErrors && loaded.cities.isNotEmpty() && container.network.onlineNow()) false else s.offline,
                )
            }
            if (loaded != null && loaded.cities.isNotEmpty() && !loaded.stale) saveWeatherForWidget(loaded.cities, configured = true)
            refreshWeatherExtras()
        }
    }

    /** Pollini alti (per chi ha scelto le sue allergie) e meteo degli impegni: solo se attivati dall'utente. */
    fun refreshWeatherExtras() {
        extrasJob?.cancel()
        extrasJob = viewModelScope.launch {
            val s = _state.value
            val ex = container.settings.weatherExtras.first()
            val place = runLogged("Luogo del meteo non trovato") { container.weather.firstPlace(s.weather.savedCities, s.weather.useGps) }.getOrNull()
            val pollen = if (ex.allergies.isEmpty() || place == null) emptyList() else
                runLogged("Pollini non scaricati") { container.weather.airQualityAt(place.first, place.second) }.getOrNull()
                    ?.let { aq -> AirLevels.high(aq.pollenToday, ex.allergies) }.orEmpty()
            val events = if (!ex.eventWeather) emptyList() else runLogged("Meteo degli impegni non scaricato") {
                container.eventWeather.upcoming(s.weather.savedCities, place?.let { p -> p.first to p.second }, Locale.getDefault().language)
            }.getOrDefault(emptyList())
            edit { it.copy(pollenHigh = pollen, eventWeather = events) }
        }
    }

    /** Città da mostrare all'apertura della scheda Meteo (quella che si vedeva in 'Oggi'); null = l'ultima scelta lì. */
    val weatherFocus = MutableStateFlow<String?>(null)

    suspend fun airQuality(cityId: String): Result<AirQuality> =
        runCatching { container.weather.airQuality(cityId, _state.value.weather.savedCities) }

    fun setAllergies(set: Set<Pollen>) {
        viewModelScope.launch { container.settings.setAllergies(set); refreshWeatherExtras() }
    }

    fun setRainAlert(on: Boolean) {
        viewModelScope.launch { container.settings.setRainAlert(on) }
        if (on) RainAlert.schedule(container.appContext) else RainAlert.cancel(container.appContext)
    }

    fun setEventWeather(on: Boolean) {
        viewModelScope.launch { container.settings.setEventWeather(on); refreshWeatherExtras() }
    }

    /** Al ritorno nell'app: ricalcola le date (es. dopo mezzanotte) e aggiorna il meteo se vecchio. */
    fun onResume() {
        container.today.check()
        loadBirthdays()
        syncCalendar()
        edit { it }
        refreshIfStale()
        refreshNewsIfStale()
    }

    /**
     * Dall'orologio di 'Oggi' (ogni 30 secondi): passata la mezzanotte con l'app aperta, dosi, abitudini e date
     * passano al giorno nuovo senza dover uscire e rientrare (prima restavano quelle di ieri fino a [onResume]).
     * Il giorno cambia per tutta l'app (`Today`); compleanni e ricalcolo li fa il blocco «giorno nuovo» di `init`.
     */
    fun checkDay() {
        container.today.check()
        refreshAlertsToNow()
    }

    /**
     * Allerte meteo rilette all'ora di adesso (stesso giro di 30 secondi): quelle finite spariscono anche se il meteo non
     * si è ancora aggiornato (revisione, punto 116: «Fino al 26 novembre, 12:59» restava in 'Oggi' il 27).
     */
    private fun refreshAlertsToNow() {
        val now = ZonedDateTime.now()
        val changed = _state.value.weather.cities.any { AlertMatcher.current(it.alerts, now) != it.alerts }
        if (!changed) return
        edit { s ->
            s.copy(weather = s.weather.copy(cities = s.weather.cities.map { it.copy(alerts = AlertMatcher.current(it.alerts, now)) }))
        }
    }

    /** "Trascina per aggiornare": meteo e notizie insieme. */
    fun refreshAll() {
        // Aggiornando a mano senza rete l'avviso compare subito (senza aspettare i 3 secondi del controllo della rete).
        if (!container.network.onlineNow()) edit { it.copy(offline = true) }
        refreshWeather()
        refreshNews()
    }

    /**
     * Dopo un ripristino (`BackupViewModel.restoreBackup`, che la chiama dentro il ripristino): meteo, notizie e
     * compleanni riallineati ai nuovi dati, come faceva il ripristino quando stava qui (capitolo 8).
     */
    fun refreshAfterRestore() {
        refreshAll()
        loadBirthdays()
    }

    // ---------------- Notizie ----------------

    /**
     * All'avvio e al ritorno nell'app: notizie riscaricate solo se l'ultimo scaricamento ha più di 30 minuti. Vale anche
     * quello salvato (fatto in background o prima che l'app fosse chiusa): prima l'ora stava solo in memoria e ogni
     * avvio riscaricava tutti i feed (revisione del 17/11/2026). «Trascina per aggiornare» scarica sempre.
     */
    private fun refreshNewsIfStale() {
        viewModelScope.launch {
            val saved = runLogged("Ora delle notizie non letta") { container.news.lastFetchedAt() }.getOrNull() ?: 0L
            ensureActive()
            val last = maxOf(lastNewsRefreshMillis, saved).takeIf { it > 0L }
            if (NewsRepository.needsRefresh(last, System.currentTimeMillis())) refreshNews()
        }
    }

    fun refreshNews() {
        if (newsJob?.isActive == true) return
        newsJob = viewModelScope.launch {
            edit { it.copy(newsLoading = true) }
            runLogged("Notizie non aggiornate") { container.news.refreshAll() }
            lastNewsRefreshMillis = System.currentTimeMillis()
            edit { it.copy(newsLoading = false) }
        }
    }

    suspend fun followPage(input: String): Result<NewsSource> = runCatching { container.news.addPage(input) }
    suspend fun followTopic(query: String): Result<NewsSource> = runCatching { container.news.addTopic(query) }
    suspend fun followSuggested(site: SuggestedSite): Result<NewsSource> =
        runCatching { container.news.addSuggested(site) }

    fun unfollow(source: NewsSource) {
        viewModelScope.launch { container.news.removeSource(source.id) }
    }

    // ---------------- Notizie salvate per dopo ----------------

    /** Segnalibro del lettore: salvata sparisce dagli elenchi (resta solo in Salvate), tolta torna al suo posto. */
    fun toggleSaved(item: NewsItem, article: ReaderArticle?) {
        viewModelScope.launch {
            if (item.link in _state.value.savedLinks) {
                container.news.unsave(item.link)
                container.news.unhide((listOf(item.id) + item.sameAs).filter { it != 0L })
            } else {
                container.news.hide(item)
                container.news.saveForLater(item, article)
            }
        }
    }

    suspend fun savedText(link: String): ReaderArticle? = container.news.savedText(link)

    /**
     * Passata verso destra: salva la notizia (mai la toglie dalle salvate, a differenza del segnalibro) e la toglie
     * dagli elenchi come «Ignora», così resta solo in Salvate.
     */
    fun swipeSaveNews(item: NewsItem) {
        val already = item.link in _state.value.savedLinks
        viewModelScope.launch {
            _events.send(DashboardEvent.NewsSaved(item.link, already, container.news.hide(item)))
            if (!already) runLogged("Notizia non salvata") { container.news.saveForLater(item, null) }
        }
    }

    fun unsaveNews(link: String) {
        viewModelScope.launch { container.news.unsave(link) }
    }

    /** Passata verso sinistra: la notizia sparisce dagli elenchi (con «Annulla»). */
    fun hideNews(item: NewsItem) {
        viewModelScope.launch { _events.send(DashboardEvent.NewsHidden(container.news.hide(item))) }
    }

    fun unhideNews(ids: List<Long>) {
        viewModelScope.launch { container.news.unhide(ids) }
    }

    fun markNewsRead(item: NewsItem) {
        viewModelScope.launch { container.news.markRead(item.id) }
    }

    /** Notizia da riaprire dal lettore nella tendina; null se non c'è più (o se non si legge). */
    suspend fun openedArticle(link: String): NewsItem? =
        runLogged("Notizia del lettore non trovata") { container.news.openedArticle(link) }.getOrNull()

    /** L'articolo è stato aperto: entra nello storico (solo aprendolo, non segnandolo come letto). */
    fun rememberNewsOpened(item: NewsItem) {
        viewModelScope.launch { runLogged("Notizia non aggiunta allo storico") { container.news.rememberOpened(item) } }
    }

    fun markAllNewsRead() {
        viewModelScope.launch { container.news.markAllRead() }
    }

    // ---------------- Scadenze ----------------

    fun saveDeadline(d: Deadline) {
        viewModelScope.launch {
            container.deadlines.save(d)
            syncCalendar()
        }
    }

    fun markDeadlineDone(d: Deadline) {
        viewModelScope.launch {
            // Come dalla notifica (`DeadlineActions`); il messaggio con «Annulla» porta l'id della spesa registrata.
            DeadlineActions.markDone(container.appContext, d.id)
                ?.let { _events.send(DashboardEvent.DeadlineDone(d.title, it.result, it.expenseId)) }
            syncCalendar()
        }
    }

    fun removeFromArchive(id: Long) {
        viewModelScope.launch { container.deadlines.removeFromArchive(id) }
    }

    fun deleteDeadline(d: Deadline) {
        viewModelScope.launch {
            container.deadlines.delete(d.id)?.let { _events.send(DashboardEvent.DeadlineDeleted(d.title, it)) }
            DeadlineReminders.dismiss(container.appContext, d.id)
            syncCalendar()
        }
    }

    // ---------------- Google Calendar ----------------

    fun loadPhoneCalendars() {
        viewModelScope.launch {
            val list = container.calendar.calendars()
            edit { it.copy(phoneCalendars = list) }
        }
    }

    /** Attiva la sincronizzazione; se non è scelto un calendario, propone il primo modificabile (di solito Google). */
    fun setCalendarSync(on: Boolean) {
        viewModelScope.launch {
            val calendars = container.calendar.calendars()
            edit { it.copy(phoneCalendars = calendars) }
            val current = _state.value.calendar.calendarId?.takeIf { id -> calendars.any { it.id == id } }
            val chosen = current ?: calendars.firstOrNull { it.writable && it.account.contains("@") }?.id ?: calendars.firstOrNull { it.writable }?.id
            container.calendar.setSync(on, chosen)
            if (on) container.calendar.syncAll()
        }
    }

    fun chooseCalendar(id: Long) {
        viewModelScope.launch {
            container.calendar.setSync(true, id)
            container.calendar.syncAll()
        }
    }

    fun syncCalendar() {
        viewModelScope.launch { runLogged("Calendario del telefono non sincronizzato") { container.calendar.syncAll() } }
    }

    suspend fun calendarEvents(): List<CalendarEvent> = container.calendar.upcomingEvents()

    fun importEvents(events: List<CalendarEvent>) {
        viewModelScope.launch {
            events.forEach { e ->
                container.deadlines.insertLinked(
                    Deadline(id = 0, title = e.title, dueDate = e.date, notifyDaysBefore = 1),
                    calendarEventId = e.id,
                )
            }
            syncCalendar()
        }
    }

    // ---------------- Posizione (prima configurazione) ----------------

    /** Dove si trova il telefono, per chiedere conferma all'utente ("Ti trovi a Bologna?"). */
    suspend fun locatePlaceName(): String? = runLogged("Posizione non trovata") {
        val loc = container.location.current() ?: return@runLogged null
        container.location.place(loc.latitude, loc.longitude)?.name
    }.getOrNull()

    fun toggleCollapsed(type: SectionType) { viewModelScope.launch { container.settings.toggleCollapsed(type) } }

    /**
     * L'utente ha risposto all'invito sotto il saluto (un pulsante, la X o lo swipe): quello alla recensione non torna
     * più, quello a donare torna fra un mese.
     */
    fun closeInvite() {
        val invite = _state.value.invite
        val today = day.value.toEpochDay()
        viewModelScope.launch {
            when (invite) {
                TodayInvite.REVIEW -> container.settings.setReviewInviteDone()
                TodayInvite.DONATE -> container.settings.setDonateInviteDismissed(today)
                TodayInvite.NONE -> Unit
            }
        }
    }

    // ---------------- Prima configurazione ----------------

    /** «Fatto» già toccato: un secondo tocco prima che la configurazione sparisca salvava le abitudini due volte. */
    private var finishingOnboarding = false

    fun finishOnboarding(c: OnboardingChoices) {
        if (finishingOnboarding) return
        finishingOnboarding = true
        viewModelScope.launch {
            container.settings.setRemindersEnabled(c.remindersEnabled)
            if (!c.remindersEnabled) DeadlineReminders.cancel(container.appContext)
            container.settings.setMorningTime(c.morningHour * 60 + c.morningMinute)
            container.settings.setMorningEnabled(c.morningEnabled)
            if (c.morningEnabled) MorningBrief.schedule(container.appContext, c.morningHour, c.morningMinute, reschedule = true)
            c.tasks.forEach { container.tasks.save(TaskDef(id = 0, title = it)) }
            // Sezioni facoltative scelte nella configurazione (si possono attivare o nascondere anche dopo).
            container.health.setMoodEnabled(c.moodEnabled)
            container.health.setCycleEnabled(c.cycleEnabled)
            // Il permesso per le notifiche è già stato chiesto durante la configurazione.
            container.settings.setPermissionAsked()
            container.settings.setReadMode(c.readMode)
            container.settings.setReaderImages(c.readerImages)
            // Prima di segnare la configurazione come finita: salvato dopo, 'Oggi' compariva con la navigazione
            // «non ancora scelta» e mostrava per un attimo la finestra «come vuoi muoverti».
            container.settings.setNavStyle(c.navStyle)
            container.settings.setOnboardingDone()
            // Gli argomenti si scaricano per ultimi: se manca la rete, il resto è già salvato.
            c.topics.forEach { t -> runLogged("Argomento della prima configurazione non aggiunto") { container.news.addTopic(t.query, t.title) } }
            // Siti consigliati scelti: insieme, così non si aspetta uno alla volta.
            coroutineScope {
                c.sites.forEach { s -> launch { runLogged("Sito della prima configurazione non aggiunto") { container.news.addSuggested(s) } } }
            }
        }
    }

    // ---------------- Compleanni ----------------

    fun setBirthdaysEnabled(enabled: Boolean) {
        viewModelScope.launch { container.birthdays.setEnabled(enabled) }
    }

    private val _birthdayFileImporting = MutableStateFlow(false)
    /** Un file di compleanni si sta leggendo (barra di avanzamento nel pannello). */
    val birthdayFileImporting: StateFlow<Boolean> = _birthdayFileImporting.asStateFlow()

    /**
     * Importa compleanni da un file di testo e manda l'esito come evento ([DashboardEvent.BirthdaysImported]). Gira qui
     * e non nel pannello (consolidamento, capitolo 3): parte al ritorno dal selettore dei file e, con il blocco
     * dell'app, il pannello può uscire di scena proprio allora (metodo, «Lavoro lanciato dalla schermata al ritorno da
     * un'altra app»), con l'importazione annullata a metà e nessun messaggio. Cominciata, va fino in fondo.
     */
    fun importBirthdaysFromFile(uri: Uri) {
        viewModelScope.launch {
            _birthdayFileImporting.value = true
            val r = withContext(NonCancellable) {
                runLogged("Compleanni dal file non importati") {
                    val text = withContext(Dispatchers.IO) {
                        container.appContext.contentResolver.openInputStream(uri)?.use { s -> s.readBytes().toString(Charsets.UTF_8) }
                    } ?: error("cannot read")
                    val monthFirst = Locale.getDefault().country == "US"
                    val parsed = BirthdayTextParser.parse(text, monthFirst)
                    container.birthdays.import(parsed.birthdays, "FILE") to parsed.skipped.size
                }
            }
            _birthdayFileImporting.value = false
            _events.send(
                r.fold(
                    { (n, skipped) -> DashboardEvent.BirthdaysImported(n, skipped) },
                    { DashboardEvent.Message(Outcome(R.string.birthdays_import_failed)) },
                ),
            )
        }
    }

    /** Importa compleanni dagli eventi dei calendari scelti. */
    suspend fun importBirthdaysFromCalendars(ids: List<Long>): Result<Int> = runLogged("Compleanni dai calendari non importati") {
        container.birthdays.import(container.birthdays.fromCalendars(ids), "CALENDAR")
    }

    suspend fun phoneCalendars(): List<PhoneCalendar> =
        runLogged("Calendari del telefono non letti") { container.calendar.calendars() }.getOrDefault(emptyList())

    fun clearImportedBirthdays() {
        viewModelScope.launch { container.birthdays.clearImported() }
    }

    fun loadBirthdays() {
        viewModelScope.launch {
            val list = runLogged("Compleanni non letti") { container.birthdays.upcoming(day.value) }.getOrDefault(emptyList())
            edit { it.copy(birthdays = list) }
        }
    }

    /** Annulla «fatta» o l'eliminazione di una scadenza; [expenseId] = spesa registrata dall'abbonamento pagato. */
    fun undo(previous: DeadlineEntity, archiveId: Long = 0, expenseId: Long? = null) {
        viewModelScope.launch {
            container.deadlines.restore(previous, archiveId)
            // «Annulla» dopo «fatta» (solo lì c'è una riga dell'archivio): se era l'ultimo pagamento di una spesa
            // ricorrente con una fine, la spesa ricorrente finita torna attiva (BudgetAlerts.onDeadlineDone).
            if (archiveId > 0) container.money.reopenFinishedSubscription(previous.id, LocalDate.ofEpochDay(previous.dueEpochDay))
            if (expenseId != null) {
                container.money.delete(expenseId)
                // Anche l'avviso del budget che quella spesa aveva fatto partire (revisione, parte 3 punto 40).
                runLogged("Avvisi del budget non aggiornati") { BudgetAlerts.afterExpenseRemoved(container.appContext) }
            }
            syncCalendar()
        }
    }

    /** Aggiorna al ritorno nell'app se i dati hanno più di 30 minuti. */
    private fun refreshIfStale() {
        // All'avvio le città non sono ancora arrivate dalle impostazioni: aggiornando adesso il meteo risulterebbe
        // «non configurato» e quello salvato per il widget verrebbe cancellato. Ci pensa chi le riceve (in init).
        if (!citiesLoaded) return
        // Anche con l'orologio tornato indietro (ultimo aggiornamento «nel futuro»): revisione, punto 65.
        if (!CacheAge.fresh(lastRefreshMillis, System.currentTimeMillis(), 30 * 60_000L) && refreshJob?.isActive != true) {
            refreshWeather()
        }
    }

    suspend fun searchCities(query: String, language: String): List<SavedCity> =
        container.weather.searchCities(query, language)

    fun addCity(city: SavedCity) {
        viewModelScope.launch { container.cities.add(city) }
    }

    fun removeCity(weatherId: String) {
        viewModelScope.launch {
            if (weatherId == WeatherRepository.GPS_ID) {
                container.cities.setUseGps(false)
            } else {
                weatherId.removePrefix("city-").toLongOrNull()?.let { container.cities.remove(it) }
            }
        }
    }

    fun setUseGps(enabled: Boolean) {
        viewModelScope.launch { container.cities.setUseGps(enabled) }
    }

    /** Meteo dettagliato (48 ore, 7 giorni) per la scheda Meteo. */
    suspend fun weatherDetail(cityId: String): Result<WeatherDetail> =
        runCatching { container.weather.detail(cityId, _state.value.weather.savedCities) }

    /** Compleanni dei prossimi [days] giorni (la scheda Scadenze guarda più avanti di Oggi). */
    suspend fun birthdaysAhead(days: Int): List<Birthday> =
        runLogged("Compleanni non letti") { container.birthdays.upcoming(day.value, days) }.getOrDefault(emptyList())

    /** Tutto ciò in cui cerca la ricerca (letto una volta, poi si filtra in memoria a ogni lettera). */
    suspend fun searchData(): SearchData = withContext(Dispatchers.Default) {
        val s = _state.value
        SearchData(
            notes = runLogged("Ricerca: note non lette") { container.notes.notes.first() }.getOrDefault(emptyList()),
            deadlines = s.deadlines,
            done = s.deadlineArchive,
            todos = runLogged("Ricerca: cose da fare non lette") { container.todos.all() }.getOrDefault(emptyList()),
            habits = s.taskDefs,
            medicines = s.medicines,
            expenses = runLogged("Ricerca: spese non lette") { container.money.listBetween(LocalDate.of(2000, 1, 1), day.value.plusYears(5)) }.getOrDefault(emptyList()),
            expenseCategories = runLogged("Ricerca: categorie non lette") { container.money.allCategories.first().associate { c -> c.id to c.name } }.getOrDefault(emptyMap()),
            // Senza le notizie nascoste dalle parole (richiesta del 23/11/2026: «devono sparire»); i siti spenti restano come prima.
            news = runLogged("Ricerca: notizie non lette") { container.news.rawWithoutMuted() }.getOrDefault(emptyList()),
            birthdays = birthdaysAhead(366),
            moods = if (s.health.mood) s.moods else null,
        )
    }

    /** Cose da fare di un periodo (calendario). */
    fun todosBetween(from: LocalDate, to: LocalDate): Flow<List<Todo>> = container.todos.between(from, to)

    /** Abitudini di un periodo (calendario), anche quelle eliminate: per ogni giorno quante previste e quali fatte. */
    fun habitDaysBetween(from: LocalDate, to: LocalDate): Flow<Map<LocalDate, DayResult>> =
        combine(container.tasks.withDeleted, container.tasks.history) { all, history ->
            if (from.isAfter(to)) emptyMap() else TaskStats.between(all, history, from, to).associateBy { it.date }
        }.flowOn(Dispatchers.Default)

    /** Tutte le liste della spesa (il calendario le mette nel loro giorno). */
    val shoppingLists: Flow<List<ShoppingList>> get() = container.shopping.lists

    /** Colori delle categorie del calendario scelti dall'utente. */
    val calendarColors: Flow<Map<AgendaKind, Int>> get() = container.settings.calendarColors
    fun setCalendarColor(kind: AgendaKind, color: Int?) = viewModelScope.launch { container.settings.setCalendarColor(kind, color) }
    fun resetCalendarColors() = viewModelScope.launch { container.settings.resetCalendarColors() }

    // ---------------- Umore e ciclo ----------------

    /** Riepilogo della settimana, con il confronto sulle medicine (giorni con tutte le dosi prese o no). */
    fun moodWeek(s: DashboardUiState): WeekRecap {
        val ok = (0 until 30).map { s.today.minusDays(it.toLong()) }.mapNotNull { d ->
            val doses = MedicineStats.dosesOf(s.medicineHistory, s.intakes, d)
            if (doses.isEmpty()) null else d to doses.all { r -> r.intake != null }
        }.toMap()
        return MoodStats.week(s.moods, s.today, ok)
    }

    fun pickMood(level: Int) {
        // Il giorno che si vede nel riquadro: con `LocalDate.now()` a cavallo di mezzanotte si segnava un altro giorno.
        val today = _state.value.today
        viewModelScope.launch {
            val old = container.health.moodOn(today)
            container.health.saveMood(old?.copy(level = level) ?: Mood(today, level))
            MoodReminder.dismiss(container.appContext)
        }
    }

    // «Sono iniziate / finite oggi» del riquadro: il giorno che il riquadro mostra, come per l'umore (capitolo 5).
    fun startPeriod() { val today = _state.value.today; viewModelScope.launch { container.health.startPeriod(today) } }
    fun endPeriod() { val today = _state.value.today; viewModelScope.launch { container.health.endPeriod(today) } }

    // ---------------- Attività una tantum ----------------
    fun saveTodo(t: Todo) {
        viewModelScope.launch {
            val id = container.todos.save(t)
            container.todos.get(id)?.let { TodoAlarms.schedule(container.appContext, it) }
        }
    }

    fun toggleTodo(t: Todo) {
        // Fatta nel giorno della lista mostrata (`day`), come le abitudini e le dosi.
        val shownDay = day.value
        viewModelScope.launch { TodoActions.setDone(container.appContext, t.id, !t.done, shownDay) }
    }

    fun deleteTodo(t: Todo) {
        viewModelScope.launch {
            TodoAlarms.cancel(container.appContext, t.id)
            container.todos.delete(t.id)
        }
    }

    // ---------------- Attività ----------------
    fun toggleTask(id: Long) {
        val current = _state.value.tasks.firstOrNull { it.id == id } ?: return
        // Il giorno della lista mostrata (`day`), non `LocalDate.now()`: dopo mezzanotte si segnava il giorno sbagliato.
        val shownDay = day.value
        viewModelScope.launch { container.tasks.toggle(id, shownDay, done = !current.done) }
    }

    fun saveTask(t: TaskDef) {
        viewModelScope.launch { container.tasks.save(t) }
    }

    fun deleteTask(t: TaskDef) {
        viewModelScope.launch { container.tasks.delete(t.id) }
    }

    /** Sposta un'attività di una posizione (-1 = su, +1 = giù). */
    fun moveTask(id: Long, delta: Int) {
        val ids = _state.value.taskDefs.map { it.id }.toMutableList()
        val from = ids.indexOf(id)
        val to = from + delta
        if (from < 0 || to !in ids.indices) return
        ids.add(to, ids.removeAt(from))
        // Subito a schermo, poi nel database.
        edit { s -> s.copy(taskDefs = ids.mapNotNull { i -> s.taskDefs.firstOrNull { it.id == i } }) }
        viewModelScope.launch { container.tasks.reorder(ids) }
    }

    // ---------------- Medicine ----------------

    fun toggleDose(dose: Dose) {
        // Il giorno della lista mostrata (`day`): con `LocalDate.now()`, alle 00:05 la dose di ieri delle 23:30 si
        // segnava su oggi, che poi risultava già presa e non suonava.
        val today = day.value
        viewModelScope.launch {
            if (dose.taken) {
                container.medicines.unmarkTaken(dose.medicine.id, today, dose.time)
            } else {
                MedicineActions.markTaken(container.appContext, dose.medicine.id, today, dose.time)
            }
        }
    }

    // ---------------- Ordine delle sezioni (salvato nelle impostazioni) ----------------

    private fun saveOrder(transform: (OrderSettings) -> OrderSettings) {
        val next = transform(_state.value.orderSettings)
        edit { it.copy(orderSettings = next) } // subito a schermo
        viewModelScope.launch { container.settings.saveOrder(next) }
    }

    fun setOrderMode(mode: OrderMode) = saveOrder { it.copy(mode = mode) }

    fun moveSection(type: SectionType, delta: Int) = saveOrder { it.move(type, delta) }

    fun setSectionPriority(type: SectionType, p: SectionPriority) = saveOrder { it.withPriority(type, p) }

    fun setWeatherOnTop(on: Boolean) = saveOrder { it.copy(weatherOnTop = on) }

    private inline fun edit(crossinline block: (DashboardUiState) -> DashboardUiState) {
        _state.update { block(it).withSections(day.value, container.today.time()) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp
                DashboardViewModel(app.container)
            }
        }
    }
}
