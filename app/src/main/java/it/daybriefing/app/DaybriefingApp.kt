package it.daybriefing.app

import it.daybriefing.app.data.news.NeuralVoiceStore
import android.app.Application
import android.content.Context
import it.daybriefing.app.model.Clock
import it.daybriefing.app.data.NetworkMonitor
import it.daybriefing.app.data.Today
import it.daybriefing.app.data.alerts.MeteoAlarmClient
import it.daybriefing.app.data.backup.AutoBackup
import it.daybriefing.app.data.backup.BackupManager
import it.daybriefing.app.data.birthdays.BirthdayRepository
import it.daybriefing.app.data.calendar.CalendarSync
import it.daybriefing.app.data.db.AppDatabase
import it.daybriefing.app.data.deadlines.DeadlineRepository
import it.daybriefing.app.data.diet.DietRepository
import it.daybriefing.app.data.health.HealthRepository
import it.daybriefing.app.data.location.LocationProvider
import it.daybriefing.app.data.medicines.MedicineRepository
import it.daybriefing.app.data.money.MoneyRepository
import it.daybriefing.app.data.news.NewsRepository
import it.daybriefing.app.data.notes.NotesRepository
import it.daybriefing.app.data.parcels.ParcelRepository
import it.daybriefing.app.data.prices.PriceRepository
import it.daybriefing.app.data.settings.SettingsRepository
import it.daybriefing.app.data.settings.settingsStore
import it.daybriefing.app.data.sharing.SharingRepository
import it.daybriefing.app.data.sharing.SharingSync
import it.daybriefing.app.data.sharing.SplitsRepository
import it.daybriefing.app.data.shopping.ShoppingRepository
import it.daybriefing.app.data.tasks.TaskRepository
import it.daybriefing.app.data.tasks.TodoRepository
import it.daybriefing.app.data.theme.ThemeRepository
import it.daybriefing.app.data.weather.CityRepository
import it.daybriefing.app.data.weather.EventWeatherRepository
import it.daybriefing.app.data.weather.OpenMeteoClient
import it.daybriefing.app.data.weather.WeatherDisk
import it.daybriefing.app.data.weather.WeatherRepository
import it.daybriefing.app.news.ReadAloudService
import it.daybriefing.app.notifications.BackgroundRefresh
import it.daybriefing.app.notifications.BudgetAlerts
import it.daybriefing.app.notifications.DeadlineReminders
import it.daybriefing.app.notifications.MedicineAlarms
import it.daybriefing.app.notifications.MedicineWatchNotifications
import it.daybriefing.app.notifications.MoodReminder
import it.daybriefing.app.notifications.MorningBrief
import it.daybriefing.app.notifications.NoteReminders
import it.daybriefing.app.notifications.NudgeNotifications
import it.daybriefing.app.notifications.ParcelAlerts
import it.daybriefing.app.notifications.PriceAlerts
import it.daybriefing.app.notifications.RainAlert
import it.daybriefing.app.notifications.Reschedule
import it.daybriefing.app.notifications.RescheduleCause
import it.daybriefing.app.notifications.TodoAlarms
import it.daybriefing.app.security.AppLockSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File

class DaybriefingApp : Application() {
    lateinit var container: AppContainer
        private set

    /** Per lavori brevi legati all'app (non a una schermata). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // Formato delle ore (12/24) letto subito: sveglie, promemoria e widget lo usano senza aspettare (`Clock`).
        Clock.init(this)
        container = AppContainer(this)
        val app = this
        DeadlineReminders.createChannel(app)
        MedicineAlarms.createChannel(app)
        MorningBrief.createChannel(app)
        TodoAlarms.createChannel(app)
        MoodReminder.createChannel(app)
        AutoBackup.createChannel(app)
        RainAlert.createChannel(app)
        BudgetAlerts.createChannel(app)
        NoteReminders.createChannel(app)
        NudgeNotifications.createChannel(app)
        MedicineWatchNotifications.createChannel(app)
        PriceAlerts.createChannel(app)
        ParcelAlerts.createChannel(app)
        ReadAloudService.createChannel(app)
        appScope.launch {
            // Sveglie (medicine, cose da fare, note, umore, prodotti prioritari), controlli di prezzi e spedizioni,
            // buongiorno e avvisi delle scadenze se attivi: riprogrammarli è innocuo e ripara sveglie perse. La stessa
            // funzione del riavvio del telefono e del ripristino; le differenze sono in `reschedulePlan`.
            Reschedule.after(app, RescheduleCause.APP_START)
            // Notizie, meteo e widget freschi anche senza aprire l'app.
            BackgroundRefresh.schedule(app)
            // Backup automatico: il lavoro gira ogni giorno ma scrive solo se l'utente l'ha attivato.
            AutoBackup.schedule(app)
            // Pioggia in arrivo: solo se l'utente l'ha attivata.
            if (container.settings.weatherExtras.first().rainAlert) RainAlert.schedule(app)
            // Condivisione: invio, segno di vita e pulizia in background (finisce subito se non si è in un gruppo).
            SharingSync.schedule(app)
        }
        // Condivisione: i dati delle sezioni scelte partono quando cambiano (solo se si è in un gruppo).
        container.sharingSync.start(appScope)
    }
}

/** Dipendenze dell'app, create una volta sola (più avanti potremo passare a Hilt). */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    /** La data di oggi dell'app, unica per schermate e ViewModel (`data/Today.kt`, capitolo 5 del consolidamento). */
    val today = Today()
    private val store = appContext.settingsStore
    val network = NetworkMonitor(appContext)
    private val json = Json { ignoreUnknownKeys = true }
    private val openMeteo = OpenMeteoClient(json)
    val location = LocationProvider(appContext)
    val cities = CityRepository(store, json)
    val settings = SettingsRepository(store)
    /** Voci naturali della lettura ad alta voce scaricate sul telefono (26/11/2026). */
    val neuralVoices by lazy { NeuralVoiceStore(appContext) }
    val weather = WeatherRepository(
        openMeteo, MeteoAlarmClient(json), location, settings, WeatherDisk(File(appContext.filesDir, "weather_cache"), json),
    )
    private val db = AppDatabase.create(context)
    val deadlines = DeadlineRepository(db.deadlines())
    val medicines = MedicineRepository(db)
    val tasks = TaskRepository(db)
    val todos = TodoRepository(db.todos())
    val money = MoneyRepository(db.money(), store)
    val health = HealthRepository(db.health(), store)
    val notes = NotesRepository(db, File(appContext.filesDir, "notes_audio"))
    val themes = ThemeRepository(store)
    val news = NewsRepository(db.news(), store = store)
    val birthdays by lazy { BirthdayRepository(appContext, store, db.birthdays()) }
    /** Accesso diretto al database: serve al backup (esporta/importa tutto). */
    val database: AppDatabase get() = db
    val calendar = CalendarSync(appContext, store, deadlines)
    val backup by lazy { BackupManager(appContext, this) }
    /** Meteo dei luoghi degli impegni del calendario (facoltativo). */
    val eventWeather by lazy { EventWeatherRepository(appContext, weather, openMeteo, store) }
    /** Blocco all'apertura: vive quanto il processo (un'app chiusa del tutto riparte bloccata). */
    val lockSession = AppLockSession()
    /** Condivisione tra persone (Firebase si avvia solo se la si usa). */
    val sharing by lazy { SharingRepository(appContext, network) }
    val sharingSync by lazy { SharingSync(this) }
    /** Spese in comune: liste separate, ognuna con le sue persone. */
    val splits by lazy { SplitsRepository(appContext, sharing) }
    /** Prodotti seguiti (Spese). */
    val prices by lazy { PriceRepository(appContext, db.prices(), store) }
    /** Spedizioni seguite (Spese). */
    val parcels by lazy { ParcelRepository(appContext, db.parcels(), store) }
    /** Liste della spesa e loro storico (Spese). */
    val shopping by lazy { ShoppingRepository(appContext, db) }
    /** Diete e alimenti (Spese › Lista della spesa). */
    val diets by lazy { DietRepository(db) }
}
