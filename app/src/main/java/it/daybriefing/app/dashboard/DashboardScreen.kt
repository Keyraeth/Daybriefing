package it.daybriefing.app.dashboard

import it.daybriefing.app.backup.BackupExportDialog
import it.daybriefing.app.backup.BackupRestoreDialog
import it.daybriefing.app.backup.BackupViewModel
import it.daybriefing.app.backup.rememberBackupPickers
import it.daybriefing.app.backup.withMissingFiles
import it.daybriefing.app.backup.DriveBackupsDialog
import it.daybriefing.app.deadlines.BirthdayImportSheet
import it.daybriefing.app.deadlines.CalendarImportSheet
import it.daybriefing.app.deadlines.DeadlineArchiveSheet
import it.daybriefing.app.deadlines.DeadlineSheet
import it.daybriefing.app.health.CycleImportDialog
import it.daybriefing.app.health.CycleSheet
import it.daybriefing.app.health.HealthViewModel
import it.daybriefing.app.health.rememberCyclePickers
import it.daybriefing.app.health.MedicineHistorySheet
import it.daybriefing.app.health.MedicineSheet
import it.daybriefing.app.health.MoodSheet
import it.daybriefing.app.model.ThemeMode
import it.daybriefing.app.model.NewsItem
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.core.net.toUri
import android.widget.Toast
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.money.MoneyParser
import it.daybriefing.app.data.parcels.Carriers
import it.daybriefing.app.data.prices.ProductLinks
import it.daybriefing.app.data.settings.NavStyle
import it.daybriefing.app.money.ExpenseOpen
import it.daybriefing.app.money.ExpensePrefill
import it.daybriefing.app.money.MoneyScreen
import it.daybriefing.app.money.MoneyPage
import it.daybriefing.app.news.ArticleSheet
import it.daybriefing.app.news.FollowSourceSheet
import it.daybriefing.app.news.ManageSourcesSheet
import it.daybriefing.app.news.SuggestedSitesSheet
import it.daybriefing.app.notes.NotesScreen
import it.daybriefing.app.notes.NotesViewModel
import it.daybriefing.app.parcels.ParcelRequest
import it.daybriefing.app.parcels.ParcelViewModel
import it.daybriefing.app.prices.PriceViewModel
import it.daybriefing.app.sharing.NudgeListener
import it.daybriefing.app.sharing.PeerTodayScreen
import it.daybriefing.app.support.SupportSheet
import it.daybriefing.app.sharing.ProfileSwitchButton
import it.daybriefing.app.sharing.SharingSheet
import it.daybriefing.app.shopping.ShoppingDialogs
import it.daybriefing.app.shopping.ShoppingViewModel
import it.daybriefing.app.tasks.TaskHistorySheet
import it.daybriefing.app.tasks.TaskSheet
import it.daybriefing.app.tasks.TodoSheet
import it.daybriefing.app.ui.Outcome
import it.daybriefing.app.weather.AddCitySheet
import java.time.YearMonth
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.*
import it.daybriefing.app.themes.ThemeEditing
import it.daybriefing.app.dashboard.tabs.SectionTab
import it.daybriefing.app.dashboard.tabs.SectionTabActions
import androidx.compose.foundation.verticalScroll
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import it.daybriefing.app.data.calendar.CalendarEvent
import android.os.Build
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import it.daybriefing.app.data.deadlines.DoneResult
import it.daybriefing.app.notifications.DeadlineReminders
import it.daybriefing.app.notifications.MedicineAlarms
import kotlinx.coroutines.delay
import it.daybriefing.app.model.NewsSourceType
import it.daybriefing.app.ui.theme.isDark
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.data.search.SearchKind
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.merge
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    vm: DashboardViewModel = viewModel(factory = DashboardViewModel.Factory),
    shortcutAction: String? = null,
    onShortcutHandled: () -> Unit = {},
    /** Testo condiviso da un'altra app (Condividi → Daybriefing, o dal menu del testo selezionato). */
    sharedText: SharedText? = null,
    onSharedHandled: () -> Unit = {},
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val notesVm: NotesViewModel = viewModel(factory = NotesViewModel.Factory)
    // Backup, ripristino e Google Drive: il loro ViewModel (capitolo 8 del consolidamento); gli esiti arrivano nello
    // stesso raccoglitore degli eventi di 'Oggi' (in fondo, `merge`).
    val backupVm: BackupViewModel = viewModel(factory = BackupViewModel.Factory)
    // Medicine, umore e ciclo (salvataggi, importazione, resoconti): il loro ViewModel, eventi nello stesso raccoglitore.
    val healthVm: HealthViewModel = viewModel(factory = HealthViewModel.Factory)
    // Scelte delle Impostazioni che si salvano e basta (promemoria, aspetto, lettore, navigazione): il loro ViewModel.
    val settingsVm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)
    // Lista della spesa e dieta in Oggi: pannelli propri, separati da quelli della scheda Spese.
    val shoppingVm: ShoppingViewModel = viewModel(key = "today-shopping", factory = ShoppingViewModel.Factory)
    // Spedizioni e prodotti seguiti in Oggi: il dettaglio si apre qui, senza passare alla scheda Spese.
    val parcelsVm: ParcelViewModel = viewModel(key = "today-parcels", factory = ParcelViewModel.Factory)
    val pricesVm: PriceViewModel = viewModel(key = "today-prices", factory = PriceViewModel.Factory)
    var fabOpen by rememberSaveable { mutableStateOf(false) }
    /** Scheda aperta. */
    var tab by rememberSaveable { mutableStateOf(AppTab.TODAY) }
    // Richieste da fuori (condivisione, ricerca, widget, promemoria): nota da aprire, nuova spesa precompilata.
    var noteOpenRequest by remember { mutableStateOf<Long?>(null) }
    var expenseRequest by remember { mutableStateOf<ExpensePrefill?>(null) }
    /** Link di un prodotto condiviso da un'altra app: si segue il prezzo (scheda Spese). */
    var priceRequest by remember { mutableStateOf<String?>(null) }
    var parcelRequest by remember { mutableStateOf<ParcelRequest?>(null) }
    var moneyPageRequest by remember { mutableStateOf<MoneyPage?>(null) }
    var expenseOpenRequest by remember { mutableStateOf<ExpenseOpen?>(null) }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var shareFor by remember { mutableStateOf<SharedText?>(null) }
    var deadlinePrefill by rememberSaveable { mutableStateOf("") }
    var todoPrefill by rememberSaveable { mutableStateOf("") }
    /** Apre una scheda (dalla navigazione o da fuori: condivisione, ricerca, widget, promemoria), chiudendo il "+". */
    fun openTab(t: AppTab) {
        fabOpen = false
        tab = t
    }
    var showAddCity by rememberSaveable { mutableStateOf(false) }
    // Città che il riquadro del meteo mostra adesso (la scheda Meteo si apre su quella).
    var weatherShown by remember { mutableStateOf<String?>(null) }
    /** null = pannello chiuso, 0 = nuova scadenza, altrimenti l'id da modificare. */
    var deadlineSheetFor by rememberSaveable { mutableStateOf<Long?>(null) }

    var showSettings by rememberSaveable { mutableStateOf(false) }
    /** null = pannello chiuso, 0 = nuova medicina, altrimenti l'id da modificare. */
    var medicineSheetFor by rememberSaveable { mutableStateOf<Long?>(null) }
    /** null = pannello chiuso, 0 = nuova attività, altrimenti l'id da modificare. */
    var taskSheetFor by rememberSaveable { mutableStateOf<Long?>(null) }
    /** null = chiuso, 0 = nuova attività una tantum, altrimenti l'id. */
    var todoSheetFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var showMood by rememberSaveable { mutableStateOf(false) }
    var showCycle by rememberSaveable { mutableStateOf(false) }
    var showTaskHistory by rememberSaveable { mutableStateOf(false) }
    var showMedicineHistory by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var showSharing by rememberSaveable { mutableStateOf(false) }
    var showSupport by rememberSaveable { mutableStateOf(false) }
    /** Persona del gruppo di cui si sta guardando la giornata (null = la propria). */
    var viewingPeer by rememberSaveable { mutableStateOf<String?>(null) }
    var articleFor by remember { mutableStateOf<NewsItem?>(null) }
    var showArchive by rememberSaveable { mutableStateOf(false) }
    var showPrivacy by rememberSaveable { mutableStateOf(false) }
    /** Pannello "segui": "PAGE", "TOPIC" oppure null. */
    var followSheet by rememberSaveable { mutableStateOf<String?>(null) }
    var showManageSources by rememberSaveable { mutableStateOf(false) }
    var showSuggestedSites by rememberSaveable { mutableStateOf(false) }
    /** Motivo della richiesta di notifiche in corso: "deadline", "medicine" oppure null. */
    var notificationAsk by rememberSaveable { mutableStateOf<String?>(null) }
    val messages = LocalAppMessages.current
    val snackbar = messages.snackbar
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val seen = remember { mutableSetOf<Any>() }
    val context = LocalContext.current
    var canNotify by remember { mutableStateOf(DeadlineReminders.canNotify(context)) }
    var canExactAlarms by remember { mutableStateOf(MedicineAlarms.canBeExact(context)) }
    // Orologio della schermata, per "in ritardo" sulle dosi: si aggiorna ogni 30 secondi.
    // A mezzanotte fa passare 'Oggi' al giorno nuovo anche con l'app aperta (scelta dell'utente del 18/11/2026).
    val now by produceState(LocalTime.now()) {
        while (true) {
            delay(30_000)
            value = LocalTime.now()
            vm.checkDay()
        }
    }

    // Tornando nell'app: date ricalcolate (es. dopo mezzanotte), meteo aggiornato se vecchio,
    // e stato delle notifiche riletto (l'utente può averle cambiate dalle impostazioni di sistema).
    LifecycleResumeEffect(Unit) {
        vm.onResume()
        canNotify = DeadlineReminders.canNotify(context)
        canExactAlarms = MedicineAlarms.canBeExact(context)
        onPauseOrDispose { }
    }

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        canNotify = DeadlineReminders.canNotify(context)
    }
    fun say(text: String) = messages.show(text)

    // Compleanni: permesso "Contatti" chiesto solo quando l'utente attiva la funzione.
    val contactsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.setBirthdaysEnabled(granted)
        if (!granted) say(context.getString(R.string.contacts_permission_denied))
    }
    fun enableBirthdays(on: Boolean) {
        if (!on) vm.setBirthdaysEnabled(false)
        else if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) vm.setBirthdaysEnabled(true)
        else contactsPermission.launch(Manifest.permission.READ_CONTACTS)
    }

    // Google Calendar: lettura e scrittura del calendario, chieste insieme.
    var showCalendarImport by rememberSaveable { mutableStateOf(false) }
    var pendingCalendarAction by rememberSaveable { mutableStateOf<String?>(null) }
    fun openCalendarImport() {
        showCalendarImport = true
    }
    val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val granted = result.values.all { it }
        if (!granted) say(context.getString(R.string.calendar_permission_denied))
        else when (pendingCalendarAction) {
            "sync" -> vm.setCalendarSync(true)
            "import" -> openCalendarImport()
        }
        pendingCalendarAction = null
    }
    fun withCalendar(action: String, block: () -> Unit) {
        val perms = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        if (perms.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) block()
        else {
            pendingCalendarAction = action
            calendarPermission.launch(perms)
        }
    }

    // Gli esiti di backup e ripristino si mostrano anche con un Toast: si vede anche durante la prima configurazione.
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    // Backup: l'utente sceglie dove salvare / da dove leggere il file.
    // Lettura, scrittura, elenco di Drive e ripristino girano nel ViewModel, che manda gli esiti come eventi: con il
    // blocco dell'app, restando nel selettore più del tempo di blocco, questa schermata sparisce e torna dopo lo
    // sblocco, perdendo il suo `scope` e i suoi `remember` (17/11/2026). Per lo stesso motivo le scelte fatte prima
    // di aprire il selettore sono `rememberSaveable`.
    val pendingRestore by backupVm.pendingRestore.collectAsStateWithLifecycle()
    val driveChoices by backupVm.driveChoices.collectAsStateWithLifecycle()
    // Selettori del backup e del ciclo, con il consenso di Google Drive (`BackupPickers`, `CyclePickers`, capitolo 8):
    // chiamati sempre e qui, prima dei rami della schermata, così il risultato arriva anche se Android ha chiuso l'app
    // mentre si sceglieva il file.
    val backupPickers = rememberBackupPickers(backupVm)
    var showExportChoice by rememberSaveable { mutableStateOf(false) }
    // Ciclo da un'altra app: lettura e anteprima nel ViewModel, come il ripristino.
    val pendingCycleImport by healthVm.pendingCycleImport.collectAsStateWithLifecycle()
    val cyclePickers = rememberCyclePickers(healthVm)
    var showBirthdayImport by rememberSaveable { mutableStateOf(false) }
    val birthdayFileImporting by vm.birthdayFileImporting.collectAsStateWithLifecycle()

    fun openSystemNotificationSettings() {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }
    /** Da Android 13 serve il permesso; prima le notifiche sono attive salvo che l'utente le spenga dalle impostazioni. */
    fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!DeadlineReminders.canNotify(context)) {
            openSystemNotificationSettings()
        }
    }
    fun requestNotificationsIfOff() {
        if (!canNotify) requestNotificationPermission()
    }

    BackHandler(enabled = fabOpen) { fabOpen = false }
    // Da un'altra scheda, "indietro" riporta a Oggi (invece di chiudere l'app).
    BackHandler(enabled = !fabOpen && tab != AppTab.TODAY) { tab = AppTab.TODAY }

    /**
     * Chiude i pannelli da guardare (Impostazioni e i loro pannelli, ricerca, storici, lettore...) prima di una richiesta
     * da fuori che cambia scheda: prima la nota nuova dei pulsanti rapidi restava sotto le Impostazioni rimaste aperte
     * (collaudo 22.7). I pannelli dove si scrive (scadenza, medicina, attività, umore, ciclo, «Segui una pagina», e le
     * Impostazioni mentre si modifica un tema) restano aperti, per non perdere quello che c'è scritto: la scheda nuova
     * si vede chiudendoli.
     */
    fun closeViewPanels() {
        showSearch = false; showTaskHistory = false; showMedicineHistory = false
        if (!ThemeEditing.open) showSettings = false
        showAbout = false; showSharing = false; showSupport = false; showArchive = false; showPrivacy = false
        showManageSources = false; showSuggestedSites = false; articleFor = null; viewingPeer = null
    }

    // Scorciatoie dell'icona (tenendola premuta), widget, pulsanti rapidi, notifiche: aprono direttamente il pannello
    // giusto. Quale, lo decide la funzione pura `shortcutRoute` (con il suo test, `ShortcutActionsTest`); qui si apre.
    LaunchedEffect(shortcutAction, state.onboardingDone) {
        if (shortcutAction == null || state.onboardingDone != true) return@LaunchedEffect
        val route = shortcutRoute(shortcutAction)
        if (route.changesTab) closeViewPanels()
        when (val target = route.target) {
            ShortcutTarget.NewMedicine -> medicineSheetFor = 0L
            ShortcutTarget.NewDeadline -> deadlineSheetFor = 0L
            ShortcutTarget.NewTask -> taskSheetFor = 0L
            ShortcutTarget.Mood -> showMood = true
            ShortcutTarget.MedicineHistory -> showMedicineHistory = true
            ShortcutTarget.Money -> { openTab(AppTab.MONEY); moneyPageRequest = MoneyPage.MOVEMENTS }
            ShortcutTarget.Deadlines -> openTab(AppTab.DEADLINES)
            ShortcutTarget.Notes -> openTab(AppTab.NOTES)
            ShortcutTarget.NewExpense -> {
                openTab(AppTab.MONEY)
                expenseRequest = ExpensePrefill("", "")
            }
            ShortcutTarget.NewNote -> notesVm.create(null, null) { id ->
                openTab(AppTab.NOTES)
                noteOpenRequest = id
            }
            ShortcutTarget.Backup -> backupPickers.export(null, "daybriefing-${LocalDate.now()}.json")
            is ShortcutTarget.Note -> {
                openTab(AppTab.NOTES)
                noteOpenRequest = target.id
            }
            is ShortcutTarget.Parcel -> {
                openTab(AppTab.MONEY)
                parcelRequest = ParcelRequest(openId = target.id)
            }
            // Dal lettore nella tendina (giro 14, test 8.6): il riepilogo su 'Oggi', la notizia aperta sopra la scheda.
            ShortcutTarget.Today -> openTab(AppTab.TODAY)
            is ShortcutTarget.Article -> vm.openedArticle(target.link)?.let { item ->
                closeViewPanels()
                articleFor = item
            }
            null -> {}
        }
        onShortcutHandled()
    }
    LaunchedEffect(sharedText, state.onboardingDone) {
        if (sharedText == null || state.onboardingDone != true) return@LaunchedEffect
        shareFor = sharedText
        onSharedHandled()
    }

    if (state.onboardingDone == false) {
        OnboardingScreen(
            savedCities = state.weather.savedCities,
            usingGps = state.weather.useGps,
            medicineNames = state.medicines.map { it.name },
            backup = state.backup,
            birthdaysImported = state.importedBirthdays,
            darkTheme = state.appearance.theme.isDark(),
            gpsPlaceName = state.weather.cities.firstOrNull { c -> c.isGps }?.name,
            dynamicColor = state.appearance.dynamicColor,
            a = OnboardingActions(
                searchCities = vm::searchCities,
                onAddCity = vm::addCity,
                locate = vm::locatePlaceName,
                onEnableGps = { vm.setUseGps(true) },
                onAddMedicine = { medicineSheetFor = 0L },
                onAskNotifications = ::requestNotificationsIfOff,
                onLinkDrive = { backupPickers.linkDrive() },
                onUnlinkDrive = backupVm::unlinkDrive,
                onChooseBackupFolder = backupPickers::chooseFolder,
                onBackupMode = backupVm::setBackupMode,
                onBackupFrequency = backupVm::setBackupFrequency,
                onBackupDestination = backupVm::setBackupDestination,
                onBackupIncludeMedicines = backupVm::setBackupIncludeMedicines,
                onImportBirthdays = { showBirthdayImport = true },
                onFinish = vm::finishOnboarding,
                onRestoreDrive = { backupPickers.linkDrive(restore = true) },
                onRestoreFile = backupPickers::chooseToImport,
                onDarkTheme = { dark -> settingsVm.setTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT) },
            ),
        )
    } else if (state.onboardingDone == true) Box(Modifier.fillMaxSize()) {
        val navStyle = state.nav.style
        // Schede scelte dall'utente (all'inizio tutte, anche Umore e Ciclo non attivati), indipendenti dalla scheda Oggi.
        val tabs = remember(state.nav.hiddenTabs) { AppTab.visible(state.nav.hiddenTabs) }
        val barTabs = remember(state.nav.barTabs, tabs) {
            state.nav.barTabs.mapNotNull { AppTab.byName(it) }.filter { it in tabs }.ifEmpty { listOf(AppTab.TODAY) }
        }
        // Se la scheda aperta viene tolta dal menu si torna a Oggi.
        LaunchedEffect(tabs) { if (tab !in tabs) tab = AppTab.TODAY }
        val drawerState = rememberDrawerState(DrawerValue.Closed)
        // Registrato solo quando il menu si apre: così ha la precedenza anche su "indietro" di una nota aperta
        // (altrimenti si chiudeva la nota e il menu restava aperto).
        if (drawerState.isOpen) BackHandler { scope.launch { drawerState.close() } }
        var showMoreTabs by rememberSaveable { mutableStateOf(false) }
        // Pannelli della lista della spesa e della dieta aperti da Oggi o dal calendario.
        ShoppingDialogs(shoppingVm)

        // Contenuto di ogni scheda (lo stesso con qualunque stile di navigazione).
        val page: @Composable (AppTab, PaddingValues) -> Unit = { t, padding ->
            when (t) {
                AppTab.TODAY -> TodayPage(
                    padding = padding,
                    state = state,
                    vm = vm,
                    health = healthVm,
                    shoppingVm = shoppingVm,
                    parcelsVm = parcelsVm,
                    pricesVm = pricesVm,
                    listState = listState,
                    seen = seen,
                    scope = scope,
                    now = now,
                    a = TodayPageActions(
                        onAddCity = { showAddCity = true },
                        onShownCity = { weatherShown = it },
                        onOpenWeather = {
                            vm.weatherFocus.value = weatherShown
                            openTab(AppTab.WEATHER)
                        },
                        onOpenTracking = { openTab(AppTab.MONEY); moneyPageRequest = MoneyPage.TRACKING },
                        onOpenTab = ::openTab,
                        onOpenDeadline = { deadlineSheetFor = it.id },
                        onArchive = { showArchive = true },
                        onOpenMedicine = { medicineSheetFor = it.id },
                        onMedicineHistory = { showMedicineHistory = true },
                        onEditTask = { taskSheetFor = it },
                        onTaskHistory = { showTaskHistory = true },
                        onEditTodo = { t -> todoSheetFor = t.id },
                        onAddTodo = { todoSheetFor = 0L },
                        onOpenArticle = { item -> articleFor = item },
                        onManageSources = { showManageSources = true },
                        onMood = { showMood = true },
                        onCycle = { showCycle = true },
                        onOpenSupport = { showSupport = true },
                    ),
                )
                AppTab.NOTES -> NotesScreen(
                    contentPadding = padding,
                    openRequest = noteOpenRequest,
                    onOpenRequestHandled = { noteOpenRequest = null },
                    // Con «Schede in alto» la pagina può restare composta anche con un'altra scheda aperta.
                    shown = tab == AppTab.NOTES,
                )
                AppTab.MONEY -> MoneyScreen(
                    contentPadding = padding,
                    newRequest = expenseRequest,
                    onNewRequestHandled = { expenseRequest = null },
                    openRequest = expenseOpenRequest,
                    onOpenRequestHandled = { expenseOpenRequest = null },
                    priceRequest = priceRequest,
                    onPriceRequestHandled = { priceRequest = null },
                    parcelRequest = parcelRequest,
                    onParcelRequestHandled = { parcelRequest = null },
                    pageRequest = moneyPageRequest,
                    onPageRequestHandled = { moneyPageRequest = null },
                    offline = state.offline,
                )
                // Schede scritte una per una (prima un `else`, e una scheda nuova restava vuota senza errori): il
                // compilatore obbliga a dare un contenuto a ogni `AppTab`, qui o in `SectionTab`.
                AppTab.CALENDAR, AppTab.WEATHER, AppTab.DEADLINES, AppTab.MEDICINES, AppTab.TASKS, AppTab.NEWS,
                AppTab.MONTH, AppTab.MOOD, AppTab.CYCLE -> SectionTab(
                    tab = t,
                    padding = padding,
                    state = state,
                    vm = vm,
                    health = healthVm,
                    now = now,
                    a = SectionTabActions(
                        onAddCity = { showAddCity = true },
                        onOpenDeadline = { d -> deadlineSheetFor = d.id },
                        onAddDeadline = { deadlineSheetFor = 0L },
                        onOpenMedicine = { m -> medicineSheetFor = m.id },
                        onAddMedicine = { medicineSheetFor = 0L },
                        onEditTask = { id -> taskSheetFor = id },
                        onAddTask = { taskSheetFor = 0L },
                        onEditTodo = { td -> todoSheetFor = td.id },
                        onAddTodo = { todoSheetFor = 0L },
                        onOpenArticle = { item -> articleFor = item },
                        onFollow = { type -> followSheet = type.name },
                        onManageSources = { showManageSources = true },
                        onRequestNotifications = ::requestNotificationsIfOff,
                        onImportCycle = cyclePickers.chooseFile,
                        onExportCycle = cyclePickers.export,
                        onLeave = { tab = AppTab.TODAY },
                        onOpenTab = ::openTab,
                        onSuggestedSites = { showSuggestedSites = true },
                        onOpenShoppingList = shoppingVm::openList,
                    ),
                )
            }
        }
        val topBar: @Composable () -> Unit = {
            DashboardTopBar(
                state.orderSettings.mode, vm::setOrderMode,
                today = state.today,
                modifier = Modifier.appHeader(),
                onOpenSettings = { showSettings = true },
                onSearch = { showSearch = true },
                showOrder = tab == AppTab.TODAY,
                onMenu = if (navStyle == NavStyle.DRAWER) ({ scope.launch { drawerState.open() } }) else null,
                profile = { ProfileSwitchButton(viewing = null, onSwitch = { uid -> viewingPeer = uid }) },
            )
        }
        when (navStyle) {
            NavStyle.BOTTOM_BAR -> Scaffold(
                topBar = topBar,
                bottomBar = { AppBottomBar(barTabs, tab, ::openTab, onMore = { showMoreTabs = true }) },
                containerColor = MaterialTheme.colorScheme.background,
            ) { padding -> page(tab, padding) }
            NavStyle.TOP_TABS -> {
                // Numero di pagine, chiavi e contenuto leggono lo stesso stato. Prima il numero arrivava da `tabs` del
                // pager e le chiavi da `tabs` catturato nel contenuto dello Scaffold (composto dopo): rimettendo una
                // scheda il pager chiedeva la pagina 11 a una lista ancora di 11 e l'app si chiudeva (collaudo 15.10).
                val pagerTabs by rememberUpdatedState(tabs)
                val pagerState = rememberPagerState(initialPage = tabs.indexOf(tab).coerceAtLeast(0)) { pagerTabs.size }
                // Scheda toccata → la pagina scorre lì; pagina scorsa col dito → la scheda si aggiorna.
                LaunchedEffect(tab, tabs) {
                    val i = tabs.indexOf(tab)
                    if (i >= 0 && i != pagerState.currentPage) pagerState.animateScrollToPage(i)
                }
                // A ogni fine di scorrimento, non solo quando la pagina ferma cambia: toccata una scheda lontana e
                // riportata col dito la pagina di partenza mentre scorreva, `settledPage` restava uguale e la scheda
                // attiva restava quella toccata (si vedevano le Note ma «indietro» andava a 'Oggi'; revisione, punto 74).
                LaunchedEffect(pagerState, tabs) {
                    snapshotFlow { pagerState.isScrollInProgress to pagerState.settledPage }.collect { (scrolling, i) ->
                        if (!scrolling) tabs.getOrNull(i)?.let { t -> if (t != tab) openTab(t) }
                    }
                }
                Scaffold(
                    topBar = { Column { topBar(); AppTopTabs(tabs, tab, ::openTab) } },
                    containerColor = MaterialTheme.colorScheme.background,
                ) { padding ->
                    // Una scheda tolta da «Schede da mostrare» si apre lo stesso (da 'Oggi', dal «+», da una notifica):
                    // non è tra le pagine, quindi si mostra da sola, come con gli altri modi di navigare.
                    if (tab !in tabs) page(tab, padding)
                    else HorizontalPager(pagerState, key = { i -> pagerTabs.getOrNull(i)?.name ?: "page-$i" }) { i ->
                        pagerTabs.getOrNull(i)?.let { t -> page(t, padding) }
                    }
                }
            }
            NavStyle.DRAWER -> ModalNavigationDrawer(
                drawerState = drawerState,
                // Nelle Note si disegna col dito: lì il menu si apre solo con ☰, non scorrendo dal bordo.
                gesturesEnabled = tab != AppTab.NOTES || drawerState.isOpen,
                drawerContent = {
                    AppDrawerContent(
                        tabs, tab,
                        onSelect = { t -> openTab(t); scope.launch { drawerState.close() } },
                        onSettings = { scope.launch { drawerState.close() }; showSettings = true },
                    )
                },
            ) {
                Scaffold(topBar = topBar, containerColor = MaterialTheme.colorScheme.background) { padding -> page(tab, padding) }
            }
        }
        // Giornata di un'altra persona del gruppo: copre tutto, si torna alla propria con la freccia o "indietro".
        viewingPeer?.let { uid -> PeerTodayScreen(uid, onSwitch = { viewingPeer = it }) }
        // "Ricordaglielo" in arrivo dalle persone del gruppo: con l'app aperta si mostrano subito.
        NudgeListener()
        if (showMoreTabs) {
            MoreTabsSheet(
                tabs = tabs, current = tab,
                onSelect = { t -> showMoreTabs = false; openTab(t) },
                onCustomize = { showMoreTabs = false; showSettings = true },
                onDismiss = { showMoreTabs = false },
            )
        }
        // Come muoversi tra le schede, se non è ancora stato scelto: serve dopo «Ripristina backup» dalla prima
        // configurazione, che salta il passo della navigazione (e la navigazione non è nel backup).
        if (!state.nav.chosen) {
            var choice by remember { mutableStateOf(NavStyle.BOTTOM_BAR) }
            AlertDialog(
                onDismissRequest = {},
                title = { Text(stringResource(R.string.nav_new_title)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.nav_text), style = MaterialTheme.typography.bodyMedium)
                        NavStyleChooser(choice) { s -> choice = s }
                        Text(stringResource(R.string.nav_change_later), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                confirmButton = { TextButton(onClick = { settingsVm.setNavStyle(choice) }) { Text(stringResource(R.string.nav_new_ok)) } },
            )
        }
        val barSpace = if (navStyle == NavStyle.BOTTOM_BAR) 80.dp else 0.dp
        // Velo scuro dietro il menu del "+".
        val scrimAlpha by animateFloatAsState(if (fabOpen) 0.45f else 0f, tween(200), label = "scrim")
        if (scrimAlpha > 0f && tab == AppTab.TODAY) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = scrimAlpha }
                    .background(Color.Black)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { fabOpen = false },
            )
        }

        // Sopra il "+" (96 dp + margini), così il pulsante non copre "Annulla".
        DismissibleSnackbarHost(
            snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 124.dp + barSpace),
        )

        if (tab == AppTab.TODAY && viewingPeer == null) FabMenu(
            // Solo le voci scelte in Impostazioni › Navigazione (scelta dell'utente del 21/11/2026).
            actions = remember(state.nav.hiddenAdd) {
                AddAction.entries.filter { it.name !in state.nav.hiddenAdd }.ifEmpty { AddAction.entries }
            },
            expanded = fabOpen,
            onToggle = { fabOpen = !fabOpen },
            onAction = { action ->
                fabOpen = false
                when (action) {
                    AddAction.TASK -> taskSheetFor = 0L
                    AddAction.TODO -> todoSheetFor = 0L
                    // Come la scorciatoia «Nuova spesa»: scheda Spese con la spesa nuova già aperta (revisione, punto 91:
                    // prima apriva solo la scheda; scelta dell'utente del 24/11/2026).
                    AddAction.EXPENSE -> {
                        openTab(AppTab.MONEY)
                        expenseRequest = ExpensePrefill("", "")
                    }
                    AddAction.MOOD -> {
                        healthVm.setMoodEnabled(true)
                        showMood = true
                    }
                    AddAction.CYCLE -> {
                        healthVm.setCycleEnabled(true)
                        showCycle = true
                    }
                    AddAction.MEDICINE -> medicineSheetFor = 0L
                    AddAction.DEADLINE -> deadlineSheetFor = 0L
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(bottom = barSpace + 16.dp, end = 20.dp),
        )
    }

    // Le Impostazioni stanno prima dei pannelli che si aprono da loro (scelta del backup, archivio, compleanni, eventi,
    // Informazioni, Condivisione...). Dopo che l'app si è ribloccata o Android l'ha chiusa i pannelli si
    // riaprono da soli (`rememberSaveable`) nell'ordine di questo codice: prima le Impostazioni venivano dopo e finivano
    // sopra il pannello aperto da loro (revisione, punto 88).
    if (showSettings) {
        LaunchedEffect(Unit) { vm.loadPhoneCalendars() }
        fun askNotificationsIfNeeded(enabled: Boolean) {
            if (enabled && !canNotify && !state.reminders.permissionAsked) {
                settingsVm.markNotificationPermissionAsked()
                requestNotificationPermission()
            }
        }
        SettingsSheet(
            ui = SettingsUi(
                order = state.orderSettings,
                reminders = state.reminders,
                morning = state.morning,
                canNotify = canNotify,
                canExactAlarms = canExactAlarms,
                liveUpdatesSupported = MedicineAlarms.liveUpdatesSupported(),
                liveUpdates = state.liveUpdates,
                birthdaysEnabled = state.birthdaysEnabled,
                calendar = state.calendar,
                calendars = state.phoneCalendars,
                backup = state.backup,
                appearance = state.appearance,
                reading = state.reading,
                nav = state.nav,
                tabs = AppTab.visible(state.nav.hiddenTabs),
            ),
            a = SettingsActions(
                onOrderMode = vm::setOrderMode,
                onSectionPriority = vm::setSectionPriority,
                onWeatherOnTop = vm::setWeatherOnTop,
                onMoveSection = vm::moveSection,
                onMorningEnabled = { enabled ->
                    settingsVm.setMorningEnabled(enabled)
                    askNotificationsIfNeeded(enabled)
                },
                onMorningTime = settingsVm::setMorningTime,
                onMorningPreview = {
                    settingsVm.previewMorning()
                    say(context.getString(R.string.settings_check_now_done))
                },
                onRemindersEnabled = { enabled ->
                    settingsVm.setRemindersEnabled(enabled)
                    askNotificationsIfNeeded(enabled)
                },
                onReminderTime = settingsVm::setReminderTime,
                onCheckNow = {
                    settingsVm.checkRemindersNow()
                    say(context.getString(R.string.settings_check_now_done))
                },
                onAllowNotifications = {
                    if (!state.reminders.permissionAsked) {
                        settingsVm.markNotificationPermissionAsked()
                        requestNotificationPermission()
                    } else {
                        // Già chiesto: Android non mostra più la finestra, si passa dalle impostazioni di sistema.
                        openSystemNotificationSettings()
                    }
                },
                onAllowExactAlarms = {
                    // Il permesso esiste da Android 12; prima gli allarmi esatti sono sempre consentiti.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri()),
                        )
                    }
                },
                onLiveUpdates = settingsVm::setLiveUpdates,
                onBirthdays = ::enableBirthdays,
                onCalendarSync = { on -> if (on) withCalendar("sync") { vm.setCalendarSync(true) } else vm.setCalendarSync(false) },
                onCalendarChosen = vm::chooseCalendar,
                onImportEvents = { withCalendar("import") { openCalendarImport() } },
                onExportBackup = { showExportChoice = true },
                onImportBackup = backupPickers::chooseToImport,
                onAbout = { showAbout = true },
                onImportBirthdays = { showBirthdayImport = true },
                onLinkDrive = { backupPickers.linkDrive() },
                onUnlinkDrive = backupVm::unlinkDrive,
                onRestoreDrive = { backupPickers.linkDrive(restore = true) },
                onBackupMode = backupVm::setBackupMode,
                onBackupDestination = backupVm::setBackupDestination,
                onBackupFrequency = backupVm::setBackupFrequency,
                onBackupChooseFolder = backupPickers::chooseFolder,
                onBackupParts = backupVm::setBackupParts,
                onTheme = settingsVm::setTheme,
                onDynamicColor = settingsVm::setDynamicColor,
                onTempUnit = settingsVm::setTempUnit,
                onClock = settingsVm::setClock,
                onHeaderBanner = settingsVm::setHeaderBanner,
                onHeaderBannerPhoto = { uri -> settingsVm.setHeaderBannerPhoto(uri) { say(context.getString(R.string.banner_photo_failed)) } },
                onReadMode = settingsVm::setReadMode,
                onReaderImages = settingsVm::setReaderImages,
                onSpeakMedicineNames = settingsVm::setSpeakMedicineNames,
                onSpeechVoice = settingsVm::setSpeechVoice,
                onSpeechRate = settingsVm::setSpeechRate,
                onNewsPreview = settingsVm::setNewsPreview,
                onNavStyle = settingsVm::setNavStyle,
                onNavBarTabs = { list -> settingsVm.setNavBarTabs(list.map { t -> t.name }) },
                onNavHiddenTabs = { set -> settingsVm.setNavHiddenTabs(set.map { t -> t.name }.toSet()) },
                onHiddenAddActions = { set -> settingsVm.setHiddenAddActions(set.map { a -> a.name }.toSet()) },
                onSharing = { showSharing = true },
                onSupport = { showSupport = true },
                onBackupNow = {
                    backupVm.runBackupNow()
                    say(context.getString(R.string.backup_started))
                },
            ),
            snackbar = snackbar,
            onDismiss = { showSettings = false },
        )
    }
    if (showExportChoice) {
        BackupExportDialog(
            includeHealth = state.backup.includeMedicines,
            onExport = { parts ->
                showExportChoice = false
                backupPickers.export(parts, "daybriefing-backup-${LocalDate.now()}.json")
            },
            onDismiss = { showExportChoice = false },
        )
    }

    if (showAddCity) {
        AddCitySheet(
            useGps = state.weather.useGps,
            savedIds = state.weather.savedCities.map { it.id }.toSet(),
            search = vm::searchCities,
            onAdd = vm::addCity,
            onEnableGps = { vm.setUseGps(true) },
            onDismiss = { showAddCity = false },
        )
    }

    deadlineSheetFor?.let { id ->
        EditSheetFor(id, find = { i -> state.deadlines.firstOrNull { it.id == i } }, onGone = { deadlineSheetFor = null }) { initial ->
            DeadlineSheet(
                initial = initial,
                onSave = { d ->
                    vm.saveDeadline(d)
                    // Il permesso per le notifiche si chiede qui, quando serve davvero, e una volta sola.
                    if (state.reminders.enabled && !state.reminders.permissionAsked && !canNotify) {
                        notificationAsk = "deadline"
                    }
                },
                onDelete = vm::deleteDeadline,
                onDismiss = { deadlineSheetFor = null; deadlinePrefill = "" },
                prefillTitle = if (id == 0L) deadlinePrefill else "",
            )
        }
    }

    // Ricerca in tutta l'app: toccando un risultato si apre dove si trova.
    if (showSearch) {
        SearchSheet(
            load = vm::searchData,
            onOpen = { h ->
                showSearch = false
                when (h.kind) {
                    SearchKind.NOTE -> { openTab(AppTab.NOTES); noteOpenRequest = h.id }
                    SearchKind.DEADLINE -> deadlineSheetFor = h.id
                    SearchKind.DEADLINE_DONE, SearchKind.BIRTHDAY -> openTab(AppTab.DEADLINES)
                    SearchKind.TODO ->
                        if ((state.todos + state.undatedTodos + state.upcomingTodos).any { t -> t.id == h.id }) todoSheetFor = h.id else openTab(AppTab.CALENDAR)
                    SearchKind.HABIT -> taskSheetFor = h.id
                    SearchKind.MEDICINE -> medicineSheetFor = h.id
                    SearchKind.EXPENSE -> h.date?.let { d ->
                        openTab(AppTab.MONEY)
                        expenseOpenRequest = ExpenseOpen(YearMonth.from(d), h.id)
                    }
                    SearchKind.NEWS -> h.news?.let { n -> vm.markNewsRead(n); articleFor = n }
                    SearchKind.MOOD -> openTab(AppTab.MOOD)
                }
            },
            onDismiss = { showSearch = false },
        )
    }

    // Testo condiviso da un'altra app: si sceglie cosa diventa.
    shareFor?.let { shared ->
        val amount = remember(shared) {
            MoneyParser.find(shared.text, Currencies.popular.map { c -> c.symbol })?.let { a ->
                String.format(Locale.getDefault(), "%.2f %s", a.cents / 100.0, a.symbol)
            }
        }
        val link = remember(shared) { ProductLinks.find(shared.text) }
        val parcel = remember(shared) { Carriers.find(shared.text, Locale.getDefault().country.uppercase(), sure = true) }
        ShareSheet(
            shared = shared,
            amountLabel = amount,
            hasLink = link != null,
            hasParcel = parcel != null,
            onChoose = { target ->
                shareFor = null
                when (target) {
                    ShareTarget.NOTE -> notesVm.createWithText(shared.title, shared.text) { id ->
                        openTab(AppTab.NOTES)
                        noteOpenRequest = id
                    }
                    ShareTarget.DEADLINE -> { deadlinePrefill = shared.title; deadlineSheetFor = 0L }
                    ShareTarget.TODO -> { todoPrefill = shared.title; todoSheetFor = 0L }
                    ShareTarget.EXPENSE -> {
                        openTab(AppTab.MONEY)
                        expenseRequest = ExpensePrefill(shared.text, shared.title)
                    }
                    ShareTarget.PRICE -> {
                        openTab(AppTab.MONEY)
                        priceRequest = link
                    }
                    ShareTarget.PARCEL -> {
                        openTab(AppTab.MONEY)
                        parcelRequest = ParcelRequest(text = shared.text)
                    }
                }
            },
            onDismiss = { shareFor = null },
        )
    }

    medicineSheetFor?.let { id ->
        EditSheetFor(id, find = { i -> state.medicines.firstOrNull { it.id == i } }, onGone = { medicineSheetFor = null }) { initial ->
            MedicineSheet(
                initial = initial,
                onSave = { m ->
                    healthVm.saveMedicine(m)
                    if (m.remind && !state.reminders.permissionAsked && !canNotify) notificationAsk = "medicine"
                },
                onDelete = healthVm::deleteMedicine,
                onDismiss = { medicineSheetFor = null },
            )
        }
    }

    followSheet?.let { type ->
        val t = NewsSourceType.valueOf(type)
        FollowSourceSheet(
            type = t,
            follow = { if (t == NewsSourceType.TOPIC) vm.followTopic(it) else vm.followPage(it) },
            onFollowed = { s ->
                // state è quello di quando si è premuto "Segui": se c'era già, la fonte era già seguita.
                val already = state.newsSources.any { it.id == s.id }
                say(context.getString(if (already) R.string.news_already_followed else R.string.news_followed, s.title))
            },
            onDismiss = { followSheet = null },
        )
    }

    if (showManageSources) {
        ManageSourcesSheet(
            sources = state.newsSources,
            onRemove = vm::unfollow,
            onAddPage = { showManageSources = false; followSheet = NewsSourceType.PAGE.name },
            onAddTopic = { showManageSources = false; followSheet = NewsSourceType.TOPIC.name },
            onSuggested = { showManageSources = false; showSuggestedSites = true },
            onDismiss = { showManageSources = false },
        )
    }

    if (showSuggestedSites) {
        SuggestedSitesSheet(
            sources = state.newsSources,
            follow = vm::followSuggested,
            onUnfollow = vm::unfollow,
            onDismiss = { showSuggestedSites = false },
        )
    }

    if (showArchive) DeadlineArchiveSheet(state.deadlineArchive, onRemove = { vm.removeFromArchive(it.id) }, onDismiss = { showArchive = false })
    // Ogni articolo aperto (da Oggi, Notizie, ricerca, salvati, storico) entra nello storico.
    LaunchedEffect(articleFor) { articleFor?.let(vm::rememberNewsOpened) }
    articleFor?.let { item ->
        ArticleSheet(
            item = item,
            prefs = state.reading,
            darkTheme = state.appearance.theme.isDark(),
            onModeChange = settingsVm::setReadMode,
            onImagesChange = settingsVm::setReaderImages,
            onTextScaleChange = settingsVm::setReaderTextScale,
            onDismiss = { articleFor = null },
            saved = item.link in state.savedLinks,
            onToggleSave = { a -> vm.toggleSaved(item, a) },
            loadSaved = vm::savedText,
            // "Crea nota" dal testo selezionato: la nota si salva e l'articolo resta aperto.
            onCreateNote = { title, text ->
                notesVm.createWithText(title, text) { say(context.getString(R.string.reader_note_created)) }
            },
            // "Crea scadenza": si apre la scadenza nuova sopra l'articolo, con il testo scelto come titolo.
            onCreateDeadline = { text ->
                deadlinePrefill = text.trim().replace(Regex("\\s+"), " ").take(150)
                deadlineSheetFor = 0L
            },
        )
    }
    if (showBirthdayImport) {
        BirthdayImportSheet(
            contactsEnabled = state.birthdaysEnabled,
            imported = state.importedBirthdays,
            onEnableContacts = { enableBirthdays(true) },
            loadCalendars = vm::phoneCalendars,
            importCalendars = vm::importBirthdaysFromCalendars,
            importFile = vm::importBirthdaysFromFile,
            fileImporting = birthdayFileImporting,
            onClearImported = vm::clearImportedBirthdays,
            onDismiss = { showBirthdayImport = false },
        )
    }
    if (showAbout) AboutSheet(onOpenPrivacy = { showPrivacy = true }, onDismiss = { showAbout = false })
    if (showPrivacy) PrivacySheet(onDismiss = { showPrivacy = false })
    if (showSharing) SharingSheet(onDismiss = { showSharing = false })
    if (showSupport) SupportSheet(onDismiss = { showSupport = false })

    if (showMedicineHistory) {
        MedicineHistorySheet(
            medicines = state.medicineHistory,
            intakes = state.intakes,
            today = state.today,
            onToggle = healthVm::setIntake,
            onExport = healthVm::exportMedicineReport,
            onDismiss = { showMedicineHistory = false },
        )
    }

    if (showTaskHistory) {
        state.taskStats?.let { stats ->
            TaskHistorySheet(
                stats = stats,
                defs = state.taskDefs,
                onEdit = { taskSheetFor = it.id },
                onAdd = { taskSheetFor = 0L },
                onMove = vm::moveTask,
                onDismiss = { showTaskHistory = false },
            )
        }
    }

    // Legato al giorno come la scheda Umore (`SectionTabs`): aperto a cavallo della mezzanotte, il pannello ripartiva
    // con le scelte di ieri ancora dentro e le salvava come umore di oggi (capitolo 5 del consolidamento).
    if (showMood) key(state.today) {
        MoodSheet(
            date = state.today,
            today = state.moods[state.today],
            week = remember(state.moods, state.today, state.intakes, state.medicineHistory) { vm.moodWeek(state) },
            reminder = state.health.moodReminder,
            reminderMinute = state.health.moodMinute,
            onSave = healthVm::saveMood,
            onReminder = { on, minute ->
                healthVm.setMoodReminder(on, minute)
                if (on) requestNotificationsIfOff()
            },
            onHide = { healthVm.setMoodEnabled(false) },
            onDismiss = { showMood = false },
        )
    }
    if (showCycle) {
        state.cycle?.let { info ->
            CycleSheet(
                info = info,
                days = state.cycleDays,
                onSavePeriod = healthVm::savePeriod,
                onDeletePeriod = healthVm::deletePeriod,
                onSaveDay = healthVm::saveCycleDay,
                onHide = { healthVm.setCycleEnabled(false) },
                onDismiss = { showCycle = false },
                onImport = cyclePickers.chooseFile,
                onExport = cyclePickers.export,
                snackbar = snackbar,
            )
        }
    }

    todoSheetFor?.let { id ->
        EditSheetFor(id, find = { i -> (state.todos + state.undatedTodos + state.upcomingTodos).firstOrNull { it.id == i } }, onGone = { todoSheetFor = null }, keepLastSeen = true) { initial ->
            TodoSheet(
                initial = initial,
                onSave = { t ->
                    vm.saveTodo(t)
                    if (t.time != null && t.remind && !state.reminders.permissionAsked && !canNotify) notificationAsk = "todo"
                },
                onDelete = vm::deleteTodo,
                onDismiss = { todoSheetFor = null; todoPrefill = "" },
                prefillTitle = if (id == 0L) todoPrefill else "",
            )
        }
    }

    taskSheetFor?.let { id ->
        EditSheetFor(id, find = { i -> state.taskDefs.firstOrNull { it.id == i } }, onGone = { taskSheetFor = null }) { initial ->
            TaskSheet(
                initial = initial,
                onSave = vm::saveTask,
                onDelete = vm::deleteTask,
                onDismiss = { taskSheetFor = null },
            )
        }
    }

    notificationAsk?.let { reason ->
        val time = hhmm(state.reminders.hour, state.reminders.minute)
        fun answered() {
            notificationAsk = null
            settingsVm.markNotificationPermissionAsked()
        }
        AlertDialog(
            onDismissRequest = { notificationAsk = null },
            icon = { Icon(Icons.Rounded.NotificationsActive, contentDescription = null) },
            title = {
                Text(
                    stringResource(
                        when (reason) {
                            "medicine" -> R.string.notif_ask_medicine_title
                            "todo" -> R.string.notif_ask_todo_title
                            else -> R.string.notif_ask_title
                        },
                    ),
                )
            },
            text = {
                Text(
                    when (reason) {
                        "medicine" -> stringResource(R.string.notif_ask_medicine_text)
                        "todo" -> stringResource(R.string.notif_ask_todo_text)
                        else -> stringResource(R.string.notif_ask_text, time)
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    answered()
                    requestNotificationPermission()
                }) { Text(stringResource(R.string.notif_ask_yes)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    answered()
                    // Per le scadenze: avvisi spenti (si riattivano dalle impostazioni).
                    if (reason == "deadline") settingsVm.setRemindersEnabled(false)
                }) { Text(stringResource(R.string.notif_ask_no)) }
            },
        )
    }

    if (showCalendarImport) {
        // Gli eventi li carica il pannello quando compare, anche quando si riapre da solo (`rememberSaveable`) dopo che
        // l'app si è ribloccata o Android l'ha chiusa. Prima li caricava `openCalendarImport` in un `remember` della
        // schermata: riaprendosi così il pannello restava con la barra che gira per sempre (revisione, punto 101).
        var calendarEvents by remember { mutableStateOf<List<CalendarEvent>?>(null) }
        LaunchedEffect(Unit) { calendarEvents = vm.calendarEvents() }
        CalendarImportSheet(
            events = calendarEvents,
            onImport = { events ->
                vm.importEvents(events)
                showCalendarImport = false
                say(context.resources.getQuantityString(R.plurals.calendar_imported, events.size, events.size))
            },
            onDismiss = { showCalendarImport = false },
        )
    }

    driveChoices?.let { choices ->
        DriveBackupsDialog(
            files = choices.files,
            loadingId = choices.loadingId,
            onPick = { f -> backupVm.pickDriveBackup(f.id) },
            onDismiss = backupVm::dismissDriveChoices,
        )
    }

    pendingCycleImport?.let { pending ->
        CycleImportDialog(plan = pending.plan, onImport = healthVm::confirmCycleImport, onDismiss = healthVm::dismissCycleImport)
    }

    pendingRestore?.let { pending ->
        BackupRestoreDialog(
            file = pending.file,
            onDismiss = backupVm::dismissRestore,
            // Esito come Toast dalla prima pagina e da Drive, altrimenti nella snackbar (evento BackupMessage).
            onRestore = { parts -> backupVm.restoreBackup(parts, vm::refreshAfterRestore) },
        )
    }

    // Messaggi con "Annulla" dopo aver segnato come fatta o eliminato una scadenza, presa una medicina al bisogno,
    // salvata o ignorata una notizia. Un messaggio nuovo prende subito il posto di quello di prima (passando su
    // più notizie di fila non si aspettano 6 secondi per ognuna).
    // Un solo raccoglitore per gli eventi di tutti i ViewModel di 'Oggi' (`merge`): un canale letto da due raccoglitori
    // se li dividerebbe, e con due raccoglitori un messaggio non prenderebbe più il posto di quello dell'altro.
    LaunchedEffect(Unit) {
        merge(vm.events, backupVm.events, healthVm.events).collectLatest { ev ->
            val (message, undo) = when (ev) {
                // Esiti di backup e ripristino: senza «Annulla», oppure come Toast (prima configurazione, Drive).
                is DashboardEvent.BackupMessage -> {
                    val base = Outcome(ev.text, ev.args, ev.quantity).text(context.resources)
                    val text = withMissingFiles(context.resources, base, ev.missing)
                    if (ev.toast) {
                        toast(text)
                        return@collectLatest
                    }
                    text to null
                }
                // Esiti delle altre operazioni (resoconti, importazioni): sempre la striscia in basso, che si vede anche
                // nei pannelli da cui partono (`AppMessagesHost`).
                is DashboardEvent.Message -> ev.outcome.text(context.resources) to null
                is DashboardEvent.BirthdaysImported ->
                    (context.getString(R.string.birthdays_file_result, ev.count) +
                        if (ev.skipped > 0) " " + context.getString(R.string.birthdays_file_skipped, ev.skipped) else "") to null
                is DashboardEvent.NewsSaved ->
                    if (ev.alreadySaved) context.getString(R.string.news_swipe_already_saved) to { vm.unhideNews(ev.hiddenIds) }
                    else context.getString(R.string.news_swipe_saved) to { vm.unsaveNews(ev.link); vm.unhideNews(ev.hiddenIds) }
                is DashboardEvent.NewsHidden ->
                    context.getString(R.string.news_swipe_hidden) to { vm.unhideNews(ev.ids) }
                is DashboardEvent.AsNeededTaken ->
                    context.getString(R.string.medicine_prn_taken, ev.medicine.name, hhmm(ev.at.toLocalTime())) to
                        { healthVm.setIntake(ev.medicine.id, ev.at.toLocalDate(), ev.at.toLocalTime(), false) }
                is DashboardEvent.DeadlineDone -> {
                    val r = ev.result
                    val text = when (r) {
                        is DoneResult.Completed -> context.getString(R.string.deadline_done_snack, ev.title)
                        is DoneResult.Rescheduled -> context.getString(R.string.deadline_rescheduled_snack, ev.title, shortDate(r.next))
                    }
                    text to { vm.undo(r.previous, r.archiveId, ev.expenseId) }
                }
                is DashboardEvent.DeadlineDeleted ->
                    context.getString(R.string.deadline_deleted_snack, ev.title) to { vm.undo(ev.previous) }
            }
            // Con "Annulla" serve un po' di tempo per reagire (6 s); la X o una passata di lato lo tolgono prima.
            // Senza «Annulla» la stessa regola di `AppMessages.show`: senza nessuna striscia sullo schermo (prima
            // configurazione con il pannello dei compleanni già chiuso) il messaggio cade dopo 6 secondi invece di
            // comparire più tardi su 'Oggi' (consolidamento, capitolo 9).
            if (undo == null) {
                withTimeoutOrNull(6_000) { snackbar.showSnackbar(message, withDismissAction = true) }
                return@collectLatest
            }
            val result = withTimeoutOrNull(6_000) {
                snackbar.showSnackbar(
                    message = message,
                    actionLabel = context.getString(R.string.undo),
                    withDismissAction = true,
                    duration = SnackbarDuration.Indefinite,
                )
            }
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }
}

/**
 * Pannello di modifica: [id] 0 = nuovo elemento; se l'elemento non esiste più (es. eliminato altrove) si chiude.
 * [keepLastSeen]: l'elemento può uscire dalle liste di 'Oggi' senza essere eliminato (una cosa da fare fatta ieri, a
 * mezzanotte): si tiene l'ultima versione trovata, come l'editor delle spese (`editFor` in `MoneyScreen`). Prima il
 * pannello si chiudeva da solo perdendo le modifiche non salvate (revisione, punto 105).
 */
@Composable
private fun <T : Any> EditSheetFor(
    id: Long,
    find: (Long) -> T?,
    onGone: () -> Unit,
    keepLastSeen: Boolean = false,
    sheet: @Composable (T?) -> Unit,
) {
    val found = if (id == 0L) null else find(id)
    val lastSeen = remember(id) { mutableStateOf<T?>(null) }
    SideEffect { if (found != null) lastSeen.value = found }
    val initial = found ?: lastSeen.value.takeIf { keepLastSeen }
    if (id != 0L && initial == null) LaunchedEffect(id) { onGone() } else sheet(initial)
}

