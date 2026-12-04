package it.daybriefing.app.dashboard

import androidx.compose.ui.res.pluralStringResource
import it.daybriefing.app.data.settings.ReadMode
import it.daybriefing.app.data.settings.ReadingPrefs
import it.daybriefing.app.dashboard.components.ReadingChoice
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.folderName
import it.daybriefing.app.dashboard.components.PrivacySheet
import it.daybriefing.app.dashboard.components.SwitchRow
import it.daybriefing.app.dashboard.components.TimeButton
import it.daybriefing.app.data.news.SuggestedSite
import it.daybriefing.app.data.news.Topic
import it.daybriefing.app.data.news.TopicCatalog
import it.daybriefing.app.data.news.TopicCategory
import it.daybriefing.app.data.news.SiteCatalog
import it.daybriefing.app.data.settings.BackupDestination
import it.daybriefing.app.data.settings.BackupFrequency
import it.daybriefing.app.data.settings.BackupMode
import it.daybriefing.app.data.settings.BackupPrefs
import it.daybriefing.app.data.settings.NavStyle
import it.daybriefing.app.model.SavedCity
import it.daybriefing.app.security.AppLockSettings
import it.daybriefing.app.themes.OnboardingThemePicker
import it.daybriefing.app.weather.CitySearchField
import kotlinx.coroutines.launch

/** Cosa l'utente sceglie nella prima configurazione, applicato tutto alla fine. */
data class OnboardingChoices(
    val morningEnabled: Boolean,
    val morningHour: Int,
    val morningMinute: Int,
    val remindersEnabled: Boolean,
    val tasks: List<String>,
    val topics: List<Topic>,
    val readMode: ReadMode = ReadMode.TEXT,
    val readerImages: Boolean = true,
    val navStyle: NavStyle = NavStyle.BOTTOM_BAR,
    /** Sezioni facoltative: diario dell'umore e calendario del ciclo. */
    val moodEnabled: Boolean = false,
    val cycleEnabled: Boolean = false,
    /** Siti consigliati scelti (seguiti come pagine). */
    val sites: List<SuggestedSite> = emptyList(),
)

/** Tutto ciò che la prima configurazione legge e fa (implementato dalla schermata principale). */
class OnboardingActions(
    val searchCities: suspend (query: String, language: String) -> List<SavedCity>,
    val onAddCity: (SavedCity) -> Unit,
    /** Trova il nome del luogo in cui si trova il telefono (null se non si riesce). */
    val locate: suspend () -> String?,
    val onEnableGps: () -> Unit,
    val onAddMedicine: () -> Unit,
    val onAskNotifications: () -> Unit,
    val onLinkDrive: () -> Unit,
    val onUnlinkDrive: () -> Unit,
    val onChooseBackupFolder: () -> Unit,
    val onBackupMode: (BackupMode) -> Unit,
    val onBackupFrequency: (BackupFrequency) -> Unit,
    val onBackupDestination: (BackupDestination) -> Unit,
    val onBackupIncludeMedicines: (Boolean) -> Unit,
    val onImportBirthdays: () -> Unit,
    val onFinish: (OnboardingChoices) -> Unit,
    /** Accesso con Google: ripristina l'ultimo backup da Drive e salta la configurazione. */
    val onRestoreDrive: () -> Unit,
    /** Ripristina da un file di backup e salta la configurazione. */
    val onRestoreFile: () -> Unit,
    /** Passa da chiaro a scuro (true = scuro). */
    val onDarkTheme: (Boolean) -> Unit,
)

/**
 * Prima configurazione: sette passi brevi, tutti saltabili (revisione approvata dall'utente il 30/11/2026).
 * Benvenuto → meteo → promemoria (buongiorno spenta di base) e compleanni → le tue giornate (abitudini, medicine,
 * umore e ciclo) → notizie → navigazione e tema → dati e backup.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    savedCities: List<SavedCity>,
    usingGps: Boolean,
    medicineNames: List<String>,
    backup: BackupPrefs,
    birthdaysImported: Int,
    darkTheme: Boolean,
    gpsPlaceName: String?,
    a: OnboardingActions,
    /** L'app usa i colori dello sfondo del telefono (Android 12+) invece di un tema. */
    dynamicColor: Boolean = false,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var morning by rememberSaveable { mutableStateOf(false) }
    var morningMinute by rememberSaveable { mutableIntStateOf(7 * 60 + 30) }
    var reminders by rememberSaveable { mutableStateOf(true) }
    var tasks by rememberSaveable { mutableStateOf(listOf<String>()) }
    var customTasks by rememberSaveable { mutableStateOf(listOf<String>()) }
    var topics by rememberSaveable { mutableStateOf(listOf<String>()) } // Topic.encode()
    var sites by rememberSaveable { mutableStateOf(listOf<String>()) } // indirizzi dei feed consigliati scelti
    var readMode by rememberSaveable { mutableStateOf(ReadMode.TEXT) }
    var readerImages by rememberSaveable { mutableStateOf(true) }
    var navStyle by rememberSaveable { mutableStateOf(NavStyle.BOTTOM_BAR) }
    var moodOn by rememberSaveable { mutableStateOf(false) }
    var cycleOn by rememberSaveable { mutableStateOf(false) }
    val last = 6

    fun next() {
        if (step == 2 && (morning || reminders)) a.onAskNotifications()
        if (step < last) step++ else a.onFinish(
            OnboardingChoices(morning, morningMinute / 60, morningMinute % 60, reminders, tasks, topics.map(Topic::decode),
                readMode, readerImages, navStyle, moodOn, cycleOn,
                SiteCatalog.all().filter { it.feedUrl in sites }.distinctBy { it.feedUrl }),
        )
    }

    // Il tasto/gesto "indietro" torna al passo precedente invece di chiudere l'app.
    BackHandler(enabled = step > 0) { step-- }

    var showPrivacy by rememberSaveable { mutableStateOf(false) }
    if (showPrivacy) PrivacySheet(onDismiss = { showPrivacy = false })

    Scaffold(
        bottomBar = {
            Column(Modifier.navigationBarsPadding()) {
                // Al benvenuto: l'informativa è a un tocco, prima di iniziare.
                if (step == 0) {
                    TextButton(onClick = { showPrivacy = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(
                            stringResource(R.string.onboarding_privacy_note) + " " + stringResource(R.string.about_privacy),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Indietro tra i passi (non tutti i telefoni hanno il gesto o il tasto "indietro").
                    if (step > 0) {
                        IconButton(onClick = { step-- }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                        repeat(last + 1) { i ->
                            Box(
                                Modifier
                                    .size(if (i == step) 10.dp else 8.dp)
                                    .clip(CircleShape)
                                    .background(if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                            )
                        }
                    }
                    if (step in 1 until last) {
                        TextButton(onClick = { step++ }) { Text(stringResource(R.string.onb_skip)) }
                    }
                    Button(onClick = ::next) {
                        Text(stringResource(if (step == 0) R.string.onb_start else if (step == last) R.string.onb_finish else R.string.onb_next))
                    }
                }
            }
        },
    ) { padding ->
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                (slideInHorizontally { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 3 } + fadeOut())
            },
            label = "onboarding",
            modifier = Modifier.padding(padding),
        ) { s ->
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Icona del passo e, sulla stessa riga, il tema chiaro/scuro (parte da quello del telefono).
                val (icon, title) = when (s) {
                    0 -> Icons.Rounded.WbTwilight to R.string.onb_welcome_title
                    1 -> Icons.Rounded.WbSunny to R.string.onb_weather_title
                    2 -> Icons.Rounded.NotificationsActive to R.string.onb_notif_title
                    3 -> Icons.Rounded.Checklist to R.string.onb_habits_title
                    4 -> Icons.Rounded.Newspaper to R.string.news_title
                    5 -> Icons.Rounded.Dashboard to R.string.nav_title
                    else -> Icons.Rounded.Lock to R.string.onb_privacy_title
                }
                StepHeader(icon, title, darkTheme) { a.onDarkTheme(!darkTheme) }
                when (s) {
                    0 -> WelcomeStep(a)
                    1 -> WeatherStep(savedCities, usingGps, gpsPlaceName, a)
                    2 -> {
                        Text(stringResource(R.string.onb_notif_text), style = MaterialTheme.typography.bodyLarge)
                        SwitchRow(Icons.Rounded.WbTwilight, R.string.settings_morning, R.string.settings_morning_desc, morning) { morning = it }
                        if (morning) {
                            TimeButton(R.string.settings_reminder_time, morningMinute / 60, morningMinute % 60) { h, m -> morningMinute = h * 60 + m }
                        }
                        SwitchRow(Icons.Rounded.Event, R.string.settings_reminders, R.string.settings_reminders_desc, reminders) { reminders = it }
                        // Compleanni: cose da ricordare, non dati (qui dal 30/11/2026, prima in «I tuoi dati»).
                        IconOutlinedButton(Icons.Rounded.Cake, R.string.birthdays_import_button, a.onImportBirthdays, Modifier.fillMaxWidth())
                        if (birthdaysImported > 0) {
                            Text(
                                stringResource(R.string.birthdays_imported_count, birthdaysImported),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        // Dove si cambia dopo, come negli altri passi (scelta dell'utente del 01/12/2026, R2 del giro 16).
                        Text(stringResource(R.string.onb_notif_later), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    3 -> HabitsStep(
                        tasks = tasks,
                        customTasks = customTasks,
                        onTasks = { tasks = it },
                        onAddCustom = { t ->
                            if (t !in customTasks) customTasks = customTasks + t
                            if (t !in tasks) tasks = tasks + t
                        },
                        medicineNames = medicineNames,
                        onAddMedicine = a.onAddMedicine,
                        moodOn = moodOn,
                        onMood = { on -> moodOn = on },
                        cycleOn = cycleOn,
                        onCycle = { on -> cycleOn = on },
                    )
                    4 -> NewsStep(
                        topics = topics,
                        onTopics = { topics = it },
                        sites = sites,
                        onSites = { sites = it },
                        reading = ReadingPrefs(readMode, readerImages),
                        onReadMode = { m -> readMode = m },
                        onReaderImages = { on -> readerImages = on },
                    )
                    5 -> {
                        Text(stringResource(R.string.nav_text), style = MaterialTheme.typography.bodyLarge)
                        NavStyleChooser(navStyle) { st -> navStyle = st }
                        Text(stringResource(R.string.nav_change_later), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        // Colori dell'app: 4 temi chiari e 4 scuri (gli altri nelle impostazioni).
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.onb_theme_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.onb_theme_text), style = MaterialTheme.typography.bodyMedium)
                        OnboardingThemePicker(dynamicColor = dynamicColor, onDarkTheme = a.onDarkTheme)
                    }
                    else -> DataStep(backup, a)
                }
            }
        }
    }
}

// ---------------- Passi ----------------

@Composable
private fun WelcomeStep(a: OnboardingActions) {
    Text(stringResource(R.string.onb_welcome_text), style = MaterialTheme.typography.bodyLarge)
    // Su due colonne: la schermata entra senza scorrere. Prima le schede, nell'ordine di `AppTab.ORDER` (scelta
    // dell'utente del 30/11/2026), poi ciò che sta solo in 'Oggi' e nei pannelli.
    val sections = listOf(
        Icons.Rounded.CalendarMonth to R.string.tab_calendar,
        Icons.Rounded.Checklist to R.string.section_tasks,
        Icons.Rounded.Event to R.string.deadlines_title,
        Icons.Rounded.EditNote to R.string.tab_notes,
        Icons.Rounded.Payments to R.string.tab_money,
        Icons.Rounded.WbSunny to R.string.weather_title,
        Icons.Rounded.Newspaper to R.string.news_title,
        Icons.Rounded.Medication to R.string.medicines_title,
        Icons.Rounded.Mood to R.string.onb_welcome_mood,
        Icons.Rounded.WaterDrop to R.string.onb_welcome_cycle,
        Icons.Rounded.ShoppingCart to R.string.shop_title,
        Icons.Rounded.Restaurant to R.string.section_diet,
        Icons.Rounded.LocalShipping to R.string.parcels_title,
        Icons.Rounded.Sell to R.string.prices_title,
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        sections.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { (icon, label) ->
                    // L'ultima, se è da sola, prende tutta la riga (non va a capo).
                    Row(if (pair.size == 2) Modifier.weight(1f) else Modifier, verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }

    // Chi ha già un backup salta tutta la configurazione.
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    Text(stringResource(R.string.onb_have_backup), style = MaterialTheme.typography.titleSmall)
    IconOutlinedButton(Icons.Rounded.AccountCircle, R.string.onb_sign_in_google, a.onRestoreDrive, Modifier.fillMaxWidth())
    IconOutlinedButton(Icons.Rounded.Restore, R.string.onb_restore_file, a.onRestoreFile, Modifier.fillMaxWidth())
}

@Composable
private fun IconOutlinedButton(icon: ImageVector, text: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(onClick = onClick, modifier = modifier) {
        Icon(icon, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(text))
    }
}


/**
 * Meteo: "Usa la mia posizione" chiede conferma del luogo trovato; "Cerca una città" diventa subito
 * il campo di ricerca con la tastiera aperta (senza aprire altri pannelli).
 */
@Composable
private fun WeatherStep(savedCities: List<SavedCity>, usingGps: Boolean, gpsPlaceName: String?, a: OnboardingActions) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var searching by rememberSaveable { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    // Luogo trovato da confermare; "" = posizione non trovata.
    var found by remember { mutableStateOf<String?>(null) }
    var confirmedPlace by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionDenied by remember { mutableStateOf(false) }

    fun openSearch() {
        searching = true
    }
    LaunchedEffect(searching) {
        if (searching) {
            runCatching { focus.requestFocus() }
            keyboard?.show()
        }
    }

    fun locate() {
        locating = true
        scope.launch {
            found = a.locate() ?: ""
            locating = false
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionDenied = !granted
        if (granted) locate()
    }

    Text(stringResource(R.string.onb_weather_text), style = MaterialTheme.typography.bodyLarge)

    // Posizione confermata dall'utente: il pulsante lo dice ("La tua posizione è stata aggiunta: Bologna").
    val gpsDone = usingGps && confirmedPlace != null
    FilledTonalButton(
        onClick = {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (granted) locate() else permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        },
        enabled = !locating && !gpsDone,
        modifier = Modifier.fillMaxWidth(),
    ) {
        when {
            locating -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            gpsDone -> Icon(Icons.Rounded.Check, contentDescription = null)
            else -> Icon(Icons.Rounded.MyLocation, contentDescription = null)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            when {
                locating -> stringResource(R.string.onb_locating)
                gpsDone -> stringResource(R.string.onb_location_added, confirmedPlace ?: "")
                else -> stringResource(R.string.add_city_use_location)
            },
        )
    }
    if (permissionDenied) {
        Text(
            stringResource(R.string.add_city_permission_denied),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }

    // "Cerca una città" diventa il campo di ricerca stesso.
    AnimatedContent(targetState = searching, label = "citySearch") { open ->
        if (!open) {
            IconOutlinedButton(Icons.Rounded.Search, R.string.add_city_search, ::openSearch, Modifier.fillMaxWidth())
        } else {
            CitySearchField(
                savedIds = savedCities.map { it.id }.toSet(),
                search = a.searchCities,
                onAdd = a.onAddCity,
                focusRequester = focus,
                clearAfterAdd = true,
            )
        }
    }

    // Anche la posizione conta come città aggiunta (prima, col suo nome).
    val gpsLabel = if (usingGps) {
        val place = confirmedPlace ?: gpsPlaceName
        if (place.isNullOrBlank()) stringResource(R.string.onb_your_location) else stringResource(R.string.onb_location_named, place)
    } else {
        null
    }
    val names = listOfNotNull(gpsLabel) + savedCities.map { it.name }
    if (names.isNotEmpty()) {
        Text(
            stringResource(R.string.onb_cities_added_list, names.size, names.joinToString(", ")),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }

    // Conferma del luogo trovato.
    found?.let { place ->
        AlertDialog(
            onDismissRequest = { found = null },
            icon = { Icon(Icons.Rounded.MyLocation, contentDescription = null) },
            title = { Text(stringResource(if (place.isNotBlank()) R.string.onb_location_confirm_title else R.string.onb_location_not_found)) },
            text = {
                Text(
                    if (place.isNotBlank()) stringResource(R.string.onb_location_confirm_text, place)
                    else stringResource(R.string.onb_location_not_found_text),
                )
            },
            confirmButton = {
                if (place.isNotBlank()) {
                    TextButton(onClick = {
                        a.onEnableGps()
                        confirmedPlace = place
                        found = null
                    }) { Text(stringResource(R.string.yes)) }
                } else {
                    TextButton(onClick = { found = null; openSearch() }) { Text(stringResource(R.string.add_city_search)) }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    // Non è il posto giusto: si cerca a mano; "Usa la mia posizione" resta disponibile.
                    found = null
                    openSearch()
                }) { Text(stringResource(if (place.isNotBlank()) R.string.no else android.R.string.cancel)) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HabitsStep(
    tasks: List<String>,
    customTasks: List<String>,
    onTasks: (List<String>) -> Unit,
    onAddCustom: (String) -> Unit,
    medicineNames: List<String>,
    onAddMedicine: () -> Unit,
    moodOn: Boolean,
    onMood: (Boolean) -> Unit,
    cycleOn: Boolean,
    onCycle: (Boolean) -> Unit,
) {
    var addingTask by remember { mutableStateOf(false) }

    Text(stringResource(R.string.onb_habits_tasks), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        (stringArrayResource(R.array.onb_task_suggestions).toList() + customTasks).forEach { t ->
            FilterChip(selected = t in tasks, onClick = { onTasks(if (t in tasks) tasks - t else tasks + t) }, label = { Text(t) })
        }
        // "+" per un'abitudine tutta propria.
        AssistChip(
            onClick = { addingTask = true },
            label = { Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.onb_habit_custom_title)) },
        )
    }

    Text(stringResource(R.string.onb_habits_medicines), style = MaterialTheme.typography.titleSmall)
    IconOutlinedButton(Icons.Rounded.Medication, R.string.onb_add_medicine, onAddMedicine)
    if (medicineNames.isNotEmpty()) {
        Text(
            stringResource(R.string.onb_medicines_added_list, medicineNames.size, medicineNames.joinToString(", ")),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }

    // Sezioni facoltative (dati di salute: restano sul telefono). Si attivano o nascondono anche dopo.
    Text(stringResource(R.string.onb_optional_title), style = MaterialTheme.typography.titleSmall)
    SwitchRow(Icons.Rounded.Mood, R.string.onb_mood_title, R.string.onb_mood_desc, moodOn, onMood)
    SwitchRow(Icons.Rounded.WaterDrop, R.string.onb_cycle_title, R.string.onb_cycle_desc, cycleOn, onCycle)
    Text(stringResource(R.string.onb_optional_later), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    if (addingTask) {
        var text by remember { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        AlertDialog(
            onDismissRequest = { addingTask = false },
            title = { Text(stringResource(R.string.onb_habit_custom_title)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.task_title_hint)) },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onAddCustom(text.trim())
                        addingTask = false
                    },
                    enabled = text.isNotBlank(),
                ) { Text(stringResource(R.string.onb_habit_add)) }
            },
            dismissButton = { TextButton(onClick = { addingTask = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

/** Notizie: argomenti, siti consigliati e modo di lettura (passo a sé dal 30/11/2026, scelta dell'utente). */
@Composable
private fun NewsStep(
    topics: List<String>,
    onTopics: (List<String>) -> Unit,
    sites: List<String>,
    onSites: (List<String>) -> Unit,
    reading: ReadingPrefs,
    onReadMode: (ReadMode) -> Unit,
    onReaderImages: (Boolean) -> Unit,
) {
    Text(stringResource(R.string.onb_habits_topics), style = MaterialTheme.typography.titleSmall)
    TopicPicker(topics, onTopics)
    SuggestedSitesPicker(topics, sites, onSites)

    Text(stringResource(R.string.onb_reading_title), style = MaterialTheme.typography.titleSmall)
    ReadingChoice(reading, onReadMode, onReaderImages)
    Text(stringResource(R.string.onb_reading_later), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
}

/**
 * Argomenti a due livelli: si sceglie un genere (es. Videogiochi) e si aprono i sottogeneri
 * (RPG, MMO, Couch co-op...). Si può seguire il genere intero, i sottogeneri, o entrambi.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopicPicker(selected: List<String>, onChange: (List<String>) -> Unit) {
    val categories = remember { TopicCatalog.categories() }
    // Un solo genere aperto alla volta: il suo menu prende il posto dei generi, gli altri scendono sotto.
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    fun toggle(t: Topic) {
        val k = t.encode()
        onChange(if (k in selected) selected - k else selected + k)
    }
    fun count(c: TopicCategory) =
        c.subtopics.count { s -> s.encode() in selected } + if (c.topic.encode() in selected) 1 else 0

    Text(
        stringResource(R.string.onb_topics_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // Il menu si apre nel punto del genere toccato: i generi prima restano sopra, quelli dopo scendono sotto.
    val openIndex = categories.indexOfFirst { c -> c.topic.title == open }
    val before = if (openIndex < 0) categories else categories.take(openIndex)
    val after = if (openIndex < 0) emptyList() else categories.drop(openIndex + 1)

    @Composable
    fun GenreChips(list: List<TopicCategory>) {
        if (list.isEmpty()) return
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            list.forEach { c ->
                val n = count(c)
                FilterChip(
                    selected = n > 0,
                    onClick = { open = c.topic.title },
                    label = { Text(if (n > 0) "${c.topic.title} · $n" else c.topic.title) },
                    trailingIcon = { Icon(Icons.Rounded.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }
        }
    }

    GenreChips(before)
    if (openIndex >= 0) {
        val c = categories[openIndex]
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.animateContentSize(),
        ) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Il genere aperto fa da intestazione del menu: toccandolo si richiude.
                FilterChip(
                    selected = true,
                    onClick = { open = null },
                    label = { Text(c.topic.title) },
                    trailingIcon = { Icon(Icons.Rounded.ExpandLess, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.semantics { heading() },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(
                        selected = c.topic.encode() in selected,
                        onClick = { toggle(c.topic) },
                        label = { Text(stringResource(R.string.onb_topic_all, c.topic.title)) },
                    )
                    c.subtopics.forEach { s ->
                        FilterChip(selected = s.encode() in selected, onClick = { toggle(s) }, label = { Text(s.title) })
                    }
                }
            }
        }
    }
    GenreChips(after)
}
/**
 * Siti consigliati per gli argomenti scelti: le notizie arrivano direttamente dal sito (complete, si leggono bene
 * nel lettore). Nessuno è scelto in partenza: si attivano con un tocco.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestedSitesPicker(topics: List<String>, selected: List<String>, onChange: (List<String>) -> Unit) {
    val list = remember(topics) {
        SiteCatalog.forTopics(topics.mapNotNull { TopicCatalog.keyOf(Topic.decode(it)) })
    }
    // Togliendo un argomento, i suoi siti scelti non restano scelti di nascosto.
    LaunchedEffect(list) {
        val urls = list.map { it.feedUrl }.toSet()
        if (selected.any { it !in urls }) onChange(selected.filter { it in urls })
    }
    if (list.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    val shown = if (expanded) list else list.take(12)
    Text(stringResource(R.string.onb_sites_title), style = MaterialTheme.typography.titleSmall)
    Text(
        stringResource(R.string.onb_sites_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        shown.forEach { s ->
            FilterChip(
                selected = s.feedUrl in selected,
                onClick = { onChange(if (s.feedUrl in selected) selected - s.feedUrl else selected + s.feedUrl) },
                label = { Text(s.name) },
            )
        }
        if (list.size > shown.size) {
            AssistChip(onClick = { expanded = true }, label = { Text((list.size - shown.size).let { more -> pluralStringResource(R.plurals.onb_sites_more, more, more) }) })
        }
    }
}

/** I tuoi dati: blocco dell'app, dove va il backup (telefono o Google Drive), se automatico o con promemoria. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DataStep(backup: BackupPrefs, a: OnboardingActions) {
    Text(stringResource(R.string.onb_privacy_text), style = MaterialTheme.typography.bodyLarge)

    // Blocco all'apertura (facoltativo): impronta, volto o PIN del telefono.
    Text(stringResource(R.string.onb_lock_title), style = MaterialTheme.typography.titleSmall)
    AppLockSettings()
    Text(stringResource(R.string.onb_lock_later), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    HorizontalDivider()

    // Google Drive (facoltativo)
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.onb_drive_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    backup.driveAccount?.let { stringResource(R.string.onb_drive_linked, it) } ?: stringResource(R.string.onb_drive_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (backup.driveAccount == null) {
                TextButton(onClick = a.onLinkDrive) { Text(stringResource(R.string.onb_drive_link)) }
            } else {
                TextButton(onClick = a.onUnlinkDrive) { Text(stringResource(R.string.onb_drive_unlink)) }
            }
        }
    }

    // Backup: nessuno, promemoria, automatico.
    Text(stringResource(R.string.onb_backup_title), style = MaterialTheme.typography.titleSmall)
    val off = backup.frequency == BackupFrequency.OFF
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BackupChoice(stringResource(R.string.onb_backup_none), off) { a.onBackupFrequency(BackupFrequency.OFF) }
        BackupChoice(stringResource(R.string.onb_backup_remind), !off && backup.mode == BackupMode.REMIND) {
            a.onBackupMode(BackupMode.REMIND)
            if (off) a.onBackupFrequency(BackupFrequency.WEEKLY)
        }
        BackupChoice(stringResource(R.string.onb_backup_auto), !off && backup.mode == BackupMode.AUTO) {
            a.onBackupMode(BackupMode.AUTO)
            if (off) a.onBackupFrequency(BackupFrequency.WEEKLY)
            // Automatico in locale: si sceglie subito la cartella.
            if (backup.driveAccount == null && backup.folderUri == null) a.onChooseBackupFolder()
        }
    }
    AnimatedVisibility(!off) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Dove
            Text(stringResource(R.string.onb_backup_where), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = backup.destination == BackupDestination.FOLDER,
                    onClick = {
                        a.onBackupDestination(BackupDestination.FOLDER)
                        if (backup.folderUri == null) a.onChooseBackupFolder()
                    },
                    label = { Text(stringResource(R.string.onb_backup_phone)) },
                    leadingIcon = { Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
                FilterChip(
                    selected = backup.destination == BackupDestination.DRIVE,
                    onClick = { if (backup.driveAccount == null) a.onLinkDrive() else a.onBackupDestination(BackupDestination.DRIVE) },
                    label = { Text("Google Drive") },
                    leadingIcon = { Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }
            if (backup.destination == BackupDestination.FOLDER) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        backup.folderUri?.let { folderName(it) } ?: stringResource(R.string.backup_no_folder),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = a.onChooseBackupFolder) { Text(stringResource(R.string.backup_choose_folder)) }
                }
            }
            // Ogni quanto
            Text(
                stringResource(if (backup.mode == BackupMode.REMIND) R.string.onb_backup_how_often_remind else R.string.onb_backup_how_often),
                style = MaterialTheme.typography.labelLarge,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    BackupFrequency.DAILY to R.string.backup_freq_daily,
                    BackupFrequency.WEEKLY to R.string.backup_freq_weekly,
                    BackupFrequency.MONTHLY to R.string.backup_freq_monthly,
                ).forEach { (f, label) ->
                    FilterChip(selected = backup.frequency == f, onClick = { a.onBackupFrequency(f) }, label = { Text(stringResource(label)) })
                }
            }
            SwitchRow(Icons.Rounded.Medication, R.string.backup_include_medicines, R.string.backup_include_medicines_desc, backup.includeMedicines, a.onBackupIncludeMedicines)
        }
    }
}

@Composable
private fun BackupChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun StepHeader(icon: ImageVector, title: Int, darkTheme: Boolean, onToggleTheme: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.weight(1f))
        // Spostato a destra di metà del margine del tasto: l'icona si allinea al bordo del testo.
        IconButton(onClick = onToggleTheme, modifier = Modifier.offset(x = 12.dp)) {
            Icon(
                if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                contentDescription = stringResource(if (darkTheme) R.string.theme_switch_light else R.string.theme_switch_dark),
            )
        }
    }
    Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
}
