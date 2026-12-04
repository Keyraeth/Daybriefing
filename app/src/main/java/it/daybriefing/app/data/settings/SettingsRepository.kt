package it.daybriefing.app.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import it.daybriefing.app.data.agenda.AgendaKind
import it.daybriefing.app.data.backup.BackupPart
import it.daybriefing.app.data.support.InvitePrefs
import it.daybriefing.app.data.weather.Pollen
import it.daybriefing.app.model.AppearancePrefs
import it.daybriefing.app.model.CityWeather
import it.daybriefing.app.model.HeaderBanner
import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.TempUnit
import it.daybriefing.app.model.ThemeMode
import it.daybriefing.app.model.enumOrNull
import it.daybriefing.app.ordering.OrderMode
import it.daybriefing.app.ordering.OrderSettings
import it.daybriefing.app.ordering.OrderSettingsCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate

data class ReminderSettings(
    val enabled: Boolean = true,
    /** Minuti dalla mezzanotte (540 = 09:00). */
    val minuteOfDay: Int = 9 * 60,
    /** Abbiamo già chiesto il permesso per le notifiche? (lo chiediamo una volta sola, al momento giusto) */
    val permissionAsked: Boolean = false,
) {
    val hour: Int get() = minuteOfDay / 60
    val minute: Int get() = minuteOfDay % 60
}

/** Impostazioni dell'app (sul telefono, in DataStore). */
class SettingsRepository(private val store: DataStore<Preferences>) {

    private val enabledKey = booleanPreferencesKey("reminders_enabled")
    private val minuteKey = intPreferencesKey("reminders_minute_of_day")
    private val askedKey = booleanPreferencesKey("notifications_permission_asked")
    private val lastRunKey = longPreferencesKey("reminders_last_run_epoch_day")

    val reminders: Flow<ReminderSettings> = store.data.map {
        ReminderSettings(
            enabled = it[enabledKey] ?: true,
            minuteOfDay = it[minuteKey] ?: (9 * 60),
            permissionAsked = it[askedKey] ?: false,
        )
    }

    suspend fun current(): ReminderSettings = reminders.first()

    // ---------------- Ordine delle sezioni ----------------

    private val orderModeKey = stringPreferencesKey("order_mode")
    private val manualOrderKey = stringPreferencesKey("order_manual")
    private val weightsKey = stringPreferencesKey("order_weights")
    private val weatherOnTopKey = booleanPreferencesKey("order_weather_on_top")

    val order: Flow<OrderSettings> = store.data.map { p ->
        OrderSettings(
            mode = enumOrNull<OrderMode>(p[orderModeKey]) ?: OrderMode.DYNAMIC,
            manualOrder = OrderSettingsCodec.decodeOrder(p[manualOrderKey]),
            weights = OrderSettingsCodec.decodeWeights(p[weightsKey]),
            weatherOnTop = p[weatherOnTopKey] ?: true,
        )
    }

    suspend fun saveOrder(s: OrderSettings) = store.edit {
        it[orderModeKey] = s.mode.name
        it[manualOrderKey] = OrderSettingsCodec.encodeOrder(s.manualOrder)
        it[weightsKey] = OrderSettingsCodec.encodeWeights(s.weights)
        it[weatherOnTopKey] = s.weatherOnTop
    }

    suspend fun setRemindersEnabled(enabled: Boolean) = store.edit { it[enabledKey] = enabled }
    suspend fun setReminderTime(minuteOfDay: Int) = store.edit { it[minuteKey] = minuteOfDay }
    suspend fun setPermissionAsked() = store.edit { it[askedKey] = true }

    /** Giorno (epochDay) dell'ultimo controllo eseguito: evita doppi avvisi nello stesso giorno. */
    suspend fun lastReminderRun(): Long? = store.data.first()[lastRunKey]
    suspend fun setLastReminderRun(epochDay: Long) = store.edit { it[lastRunKey] = epochDay }

    // ---------------- Notifica del buongiorno (spenta di base) ----------------

    private val morningEnabledKey = booleanPreferencesKey("morning_enabled")
    private val morningMinuteKey = intPreferencesKey("morning_minute_of_day")
    private val morningLastRunKey = longPreferencesKey("morning_last_run_epoch_day")

    val morning: Flow<MorningSettings> = store.data.map {
        MorningSettings(enabled = it[morningEnabledKey] ?: false, minuteOfDay = it[morningMinuteKey] ?: (7 * 60 + 30))
    }

    suspend fun morningNow(): MorningSettings = morning.first()
    suspend fun setMorningEnabled(enabled: Boolean) = store.edit { it[morningEnabledKey] = enabled }
    suspend fun setMorningTime(minuteOfDay: Int) = store.edit { it[morningMinuteKey] = minuteOfDay }
    suspend fun morningLastRun(): Long? = store.data.first()[morningLastRunKey]
    suspend fun setMorningLastRun(epochDay: Long) = store.edit { it[morningLastRunKey] = epochDay }

    // ---------------- Prima configurazione e Live Updates ----------------

    private val onboardingDoneKey = booleanPreferencesKey("onboarding_done")
    private val liveUpdatesKey = booleanPreferencesKey("live_updates_enabled")

    val onboardingDone: Flow<Boolean> = store.data.map { it[onboardingDoneKey] ?: false }
    suspend fun setOnboardingDone() = store.edit { it[onboardingDoneKey] = true }

    /** Conto alla rovescia prima delle dosi (Android 16). Attivo di base dove disponibile. */
    val liveUpdates: Flow<Boolean> = store.data.map { it[liveUpdatesKey] ?: true }
    suspend fun setLiveUpdates(on: Boolean) = store.edit { it[liveUpdatesKey] = on }

    // ---------------- Inviti in 'Oggi': recensione (Play) e donazione (GitHub), 02/12/2026 ----------------

    private val reviewInviteDoneKey = booleanPreferencesKey("invite_review_done")
    private val donateInviteDismissedKey = longPreferencesKey("invite_donate_dismissed_day")

    val invites: Flow<InvitePrefs> = store.data.map {
        InvitePrefs(reviewDone = it[reviewInviteDoneKey] ?: false, donateDismissedDay = it[donateInviteDismissedKey])
    }
    suspend fun setReviewInviteDone() = store.edit { it[reviewInviteDoneKey] = true }
    suspend fun setDonateInviteDismissed(epochDay: Long) = store.edit { it[donateInviteDismissedKey] = epochDay }

    // ---------------- Ultima posizione GPS (per il meteo in background) ----------------

    private val lastGpsKey = stringPreferencesKey("last_gps_place")

    /**
     * In background non chiediamo la posizione (servirebbe un permesso in più):
     * il riepilogo del mattino usa l'ultima posizione vista con l'app aperta.
     */
    suspend fun lastGps(): LastGps? =
        store.data.first()[lastGpsKey]?.let { runCatching { json.decodeFromString(LastGps.serializer(), it) }.getOrNull() }

    suspend fun saveLastGps(g: LastGps) = store.edit { it[lastGpsKey] = json.encodeToString(LastGps.serializer(), g) }

    // ---------------- Backup (deciso dall'utente) ----------------

    private val backupFreqKey = stringPreferencesKey("backup_frequency")
    private val backupFolderKey = stringPreferencesKey("backup_folder_uri")
    private val backupMedsKey = booleanPreferencesKey("backup_include_medicines")
    private val backupLastKey = longPreferencesKey("backup_last_at")
    private val backupFailedKey = booleanPreferencesKey("backup_last_failed")
    private val backupModeKey = stringPreferencesKey("backup_mode")
    private val backupDestKey = stringPreferencesKey("backup_destination")
    private val driveAccountKey = stringPreferencesKey("backup_drive_account")
    private val backupRemindedKey = longPreferencesKey("backup_last_reminded_at")
    /** Parti del backup automatico scelte dall'utente; assente = tutto, la salute solo con [backupMedsKey]. */
    private val backupPartsKey = stringSetPreferencesKey("backup_parts")

    private fun Preferences.backupParts(): Set<BackupPart> =
        this[backupPartsKey]?.mapNotNull { enumOrNull<BackupPart>(it) }?.toSet()
            ?: BackupPart.full(this[backupMedsKey] ?: false)

    val backup: Flow<BackupPrefs> = store.data.map { p ->
        BackupPrefs(
            frequency = enumOrNull<BackupFrequency>(p[backupFreqKey]) ?: BackupFrequency.OFF,
            folderUri = p[backupFolderKey],
            parts = p.backupParts(),
            lastAt = p[backupLastKey],
            lastFailed = p[backupFailedKey] ?: false,
            mode = enumOrNull<BackupMode>(p[backupModeKey]) ?: BackupMode.AUTO,
            destination = enumOrNull<BackupDestination>(p[backupDestKey]) ?: BackupDestination.FOLDER,
            driveAccount = p[driveAccountKey],
            lastRemindedAt = p[backupRemindedKey],
        )
    }

    suspend fun setBackupMode(m: BackupMode) = store.edit { it[backupModeKey] = m.name }
    suspend fun setBackupDestination(d: BackupDestination) = store.edit { it[backupDestKey] = d.name }
    suspend fun setDriveAccount(email: String?) = store.edit { if (email == null) it.remove(driveAccountKey) else it[driveAccountKey] = email }
    suspend fun setBackupReminded(at: Long) = store.edit { it[backupRemindedKey] = at }

    suspend fun backupNow(): BackupPrefs = backup.first()
    suspend fun setBackupFrequency(f: BackupFrequency) = store.edit { it[backupFreqKey] = f.name }
    suspend fun setBackupFolder(uri: String) = store.edit { it[backupFolderKey] = uri }
    /** Dati di salute sì/no (prima configurazione): accende o spegne le loro parti, il resto della scelta resta. */
    suspend fun setBackupIncludeMedicines(on: Boolean) = store.edit { p ->
        val health = BackupPart.entries.filter { it.health }
        val others = p.backupParts().filterNot { it.health }
        p[backupMedsKey] = on
        if (p.contains(backupPartsKey)) p[backupPartsKey] = (others + if (on) health else emptyList()).map { it.name }.toSet()
    }

    /** Parti del backup automatico (almeno una). */
    suspend fun setBackupParts(parts: Set<BackupPart>) = store.edit { p ->
        if (parts.isNotEmpty()) {
            p[backupPartsKey] = parts.map { it.name }.toSet()
            p[backupMedsKey] = parts.any { it.health }
        }
    }
    suspend fun setBackupResult(at: Long, failed: Boolean) = store.edit {
        if (!failed) it[backupLastKey] = at
        it[backupFailedKey] = failed
    }

    // ---------------- Lettura delle notizie ----------------

    private val readModeKey = stringPreferencesKey("news_read_mode")
    private val readerImagesKey = booleanPreferencesKey("news_reader_images")
    private val readerTextScaleKey = intPreferencesKey("news_reader_text_scale")

    private val newsPreviewKey = stringPreferencesKey("news_preview")
    private val speakMedicineNamesKey = booleanPreferencesKey("speak_medicine_names")
    private val speechVoiceKey = stringPreferencesKey("speech_voice")
    private val speechRateKey = intPreferencesKey("speech_rate")

    val reading: Flow<ReadingPrefs> = store.data.map { p ->
        ReadingPrefs(
            mode = enumOrNull<ReadMode>(p[readModeKey]) ?: ReadMode.TEXT,
            images = p[readerImagesKey] ?: true,
            textScale = p[readerTextScaleKey] ?: 100,
            preview = enumOrNull<NewsPreview>(p[newsPreviewKey]) ?: NewsPreview.TOP,
            speakMedicineNames = p[speakMedicineNamesKey] ?: false,
            speechVoice = p[speechVoiceKey],
            speechRate = p[speechRateKey]?.coerceIn(SPEECH_RATE_MIN, SPEECH_RATE_MAX),
        )
    }
    /** null = voce del telefono. */
    suspend fun setSpeechVoice(key: String?) = store.edit { if (key == null) it.remove(speechVoiceKey) else it[speechVoiceKey] = key }
    suspend fun setSpeechRate(percent: Int) = store.edit { it[speechRateKey] = percent.coerceIn(SPEECH_RATE_MIN, SPEECH_RATE_MAX) }
    suspend fun setNewsPreview(p: NewsPreview) = store.edit { it[newsPreviewKey] = p.name }
    suspend fun setReadMode(m: ReadMode) = store.edit { it[readModeKey] = m.name }
    suspend fun setReaderImages(on: Boolean) = store.edit { it[readerImagesKey] = on }
    suspend fun setSpeakMedicineNames(on: Boolean) = store.edit { it[speakMedicineNamesKey] = on }
    suspend fun setReaderTextScale(percent: Int) = store.edit { it[readerTextScaleKey] = percent.coerceIn(80, 160) }

    // ---------------- Sezioni compresse ----------------

    private val collapsedKey = stringPreferencesKey("collapsed_sections")

    /** Sezioni che l'utente ha compresso alla sola intestazione. */
    val collapsedSections: Flow<Set<SectionType>> = store.data.map { p ->
        p[collapsedKey].orEmpty().split(',').mapNotNull { n -> enumOrNull<SectionType>(n) }.toSet()
    }

    suspend fun toggleCollapsed(type: SectionType) = store.edit { p ->
        val now = p[collapsedKey].orEmpty().split(',').filter { s -> s.isNotBlank() }.toMutableSet()
        if (!now.add(type.name)) now.remove(type.name)
        p[collapsedKey] = now.joinToString(",")
    }

    // ---------------- Colori del calendario ----------------

    private val calendarColorsKey = stringPreferencesKey("calendar_colors")

    /** Colori scelti dall'utente per le categorie del calendario ("DEADLINES=-12345,..."); le altre usano il colore di base. */
    val calendarColors: Flow<Map<AgendaKind, Int>> = store.data.map { p -> parseCalendarColors(p[calendarColorsKey]) }

    /** [color] null = torna al colore di base. */
    suspend fun setCalendarColor(kind: AgendaKind, color: Int?) = store.edit { p ->
        val now = parseCalendarColors(p[calendarColorsKey]).toMutableMap()
        if (color == null) now.remove(kind) else now[kind] = color
        p[calendarColorsKey] = now.entries.joinToString(",") { (k, c) -> "${k.name}=$c" }
    }

    suspend fun resetCalendarColors() = store.edit { it.remove(calendarColorsKey) }

    private fun parseCalendarColors(s: String?): Map<AgendaKind, Int> =
        s.orEmpty().split(',').mapNotNull { e ->
            val (name, value) = e.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
            val kind = enumOrNull<AgendaKind>(name) ?: return@mapNotNull null
            value.toIntOrNull()?.let { kind to it }
        }.toMap()

    // ---------------- Aspetto ----------------

    private val themeKey = stringPreferencesKey("appearance_theme")
    private val dynamicKey = booleanPreferencesKey("appearance_dynamic_color")
    private val tempUnitKey = stringPreferencesKey("appearance_temp_unit")
    private val bannerKey = stringPreferencesKey("appearance_header_banner")
    private val bannerPhotoKey = stringPreferencesKey("appearance_header_banner_photo")

    val appearance: Flow<AppearancePrefs> = store.data.map { p ->
        AppearancePrefs(
            theme = enumOrNull<ThemeMode>(p[themeKey]) ?: ThemeMode.SYSTEM,
            dynamicColor = p[dynamicKey] ?: true,
            tempUnit = enumOrNull<TempUnit>(p[tempUnitKey]) ?: TempUnit.AUTO,
            banner = enumOrNull<HeaderBanner>(p[bannerKey]) ?: HeaderBanner.NONE,
            bannerPhoto = p[bannerPhotoKey],
        )
    }
    suspend fun appearanceNow() = appearance.first()
    suspend fun setTheme(t: ThemeMode) = store.edit { it[themeKey] = t.name }
    suspend fun setDynamicColor(on: Boolean) = store.edit { it[dynamicKey] = on }
    suspend fun setTempUnit(u: TempUnit) = store.edit { it[tempUnitKey] = u.name }

    /** Sfondo del saluto; [photo] = nuova foto ([BannerPhoto]), null = si tiene quella che c'è. */
    suspend fun setHeaderBanner(b: HeaderBanner, photo: String? = null) = store.edit {
        it[bannerKey] = b.name
        if (photo != null) it[bannerPhotoKey] = photo
    }

    // ---------------- Navigazione tra le schede ----------------

    private val navStyleKey = stringPreferencesKey("nav_style")
    private val navBarKey = stringPreferencesKey("nav_bar_tabs")
    private val navChosenKey = booleanPreferencesKey("nav_chosen")
    private val navHiddenKey = stringSetPreferencesKey("nav_hidden_tabs")
    private val fabHiddenKey = stringSetPreferencesKey("fab_hidden_actions")

    /** Come ci si muove tra le schede delle sezioni (scelto nella configurazione, modificabile nelle impostazioni). */
    val navigation: Flow<NavPrefs> = store.data.map { p ->
        NavPrefs(
            style = enumOrNull<NavStyle>(p[navStyleKey]) ?: NavStyle.BOTTOM_BAR,
            barTabs = p[navBarKey]?.split(',')?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() } ?: NavPrefs.DEFAULT_BAR,
            chosen = p[navChosenKey] ?: false,
            hiddenTabs = p[navHiddenKey] ?: emptySet(),
            hiddenAdd = p[fabHiddenKey] ?: emptySet(),
        )
    }

    suspend fun setNavHiddenTabs(names: Set<String>) = store.edit { it[navHiddenKey] = names }
    suspend fun setHiddenAddActions(names: Set<String>) = store.edit { it[fabHiddenKey] = names }

    suspend fun setNavStyle(s: NavStyle) = store.edit { it[navStyleKey] = s.name; it[navChosenKey] = true }
    suspend fun setNavBarTabs(names: List<String>) = store.edit { it[navBarKey] = names.distinct().take(NavPrefs.MAX_BAR).joinToString(",") }

    // ---------------- Meteo: pollini, pioggia in arrivo, meteo degli impegni ----------------

    private val allergiesKey = stringSetPreferencesKey("pollen_allergies")
    private val rainAlertKey = booleanPreferencesKey("rain_alert_enabled")
    private val rainAlertLastKey = longPreferencesKey("rain_alert_last_at")
    private val eventWeatherKey = booleanPreferencesKey("event_weather_enabled")

    val weatherExtras: Flow<WeatherExtras> = store.data.map { p ->
        WeatherExtras(
            allergies = p[allergiesKey].orEmpty().mapNotNull { n -> enumOrNull<Pollen>(n) }.toSet(),
            rainAlert = p[rainAlertKey] ?: false,
            eventWeather = p[eventWeatherKey] ?: false,
        )
    }
    suspend fun setAllergies(set: Set<Pollen>) = store.edit { it[allergiesKey] = set.map { p -> p.name }.toSet() }
    suspend fun setRainAlert(on: Boolean) = store.edit { it[rainAlertKey] = on }
    suspend fun setEventWeather(on: Boolean) = store.edit { it[eventWeatherKey] = on }
    suspend fun rainAlertLast(): Long = store.data.first()[rainAlertLastKey] ?: 0L
    suspend fun setRainAlertLast(at: Long) = store.edit { it[rainAlertLastKey] = at }

    // ---------------- Blocco dell'app all'apertura ----------------

    private val lockKey = booleanPreferencesKey("app_lock_enabled")
    private val lockAfterKey = intPreferencesKey("app_lock_after_minutes")

    val appLock: Flow<AppLockPrefs> = store.data.map { p -> AppLockPrefs(p[lockKey] ?: false, p[lockAfterKey] ?: 1) }
    suspend fun setAppLock(on: Boolean) = store.edit { it[lockKey] = on }
    suspend fun setAppLockAfter(minutes: Int) = store.edit { it[lockAfterKey] = minutes }

    // ---------------- Riepilogo meteo per il widget ----------------

    private val weatherSnapshotKey = stringPreferencesKey("widget_weather_snapshot")
    private val json = Json { ignoreUnknownKeys = true }

    /** Il widget non scarica il meteo da solo: mostra l'ultimo dato ricevuto dall'app. */
    val weatherSnapshotFlow: Flow<WeatherSnapshot?> = store.data.map { p ->
        p[weatherSnapshotKey]?.let { runCatching { json.decodeFromString(WeatherSnapshot.serializer(), it) }.getOrNull() }
    }

    suspend fun weatherSnapshot(): WeatherSnapshot? = weatherSnapshotFlow.first()

    suspend fun saveWeatherSnapshot(s: WeatherSnapshot?) = store.edit {
        if (s == null) it.remove(weatherSnapshotKey) else it[weatherSnapshotKey] = json.encodeToString(WeatherSnapshot.serializer(), s)
    }
}

/** Ogni quanto fare il backup automatico (OFF = solo a mano). */
enum class BackupFrequency(val days: Long) { OFF(0), DAILY(1), WEEKLY(7), MONTHLY(30) }

data class BackupPrefs(
    val frequency: BackupFrequency = BackupFrequency.OFF,
    /** Cartella scelta dall'utente (Storage Access Framework), con permesso persistente. */
    val folderUri: String? = null,
    /** Parti salvate dal backup automatico. Quelle di salute solo se l'utente le sceglie. */
    val parts: Set<BackupPart> = BackupPart.full(includeHealth = false),
    val lastAt: Long? = null,
    val lastFailed: Boolean = false,
    /** Automatico oppure solo un promemoria per farlo a mano. */
    val mode: BackupMode = BackupMode.AUTO,
    /** Dove va il backup: cartella del telefono oppure Google Drive. */
    val destination: BackupDestination = BackupDestination.FOLDER,
    /** Account Google collegato (solo per mostrarlo); null = non collegato. */
    val driveAccount: String? = null,
    val lastRemindedAt: Long? = null,
) {
    /** Ci sono dati di salute nel backup automatico? */
    val includeMedicines: Boolean get() = parts.any { it.health }

    /** C'è un posto dove salvare? */
    val hasDestination: Boolean
        get() = when (destination) {
            BackupDestination.FOLDER -> folderUri != null
            BackupDestination.DRIVE -> driveAccount != null
        }

    private fun elapsed(since: Long?, now: Long) =
        since == null || now - since >= frequency.days * 86_400_000L - 2 * 3_600_000L // 2 h di tolleranza

    /** Il backup automatico è da fare adesso? */
    fun isDue(now: Long): Boolean =
        frequency != BackupFrequency.OFF && mode == BackupMode.AUTO && hasDestination && elapsed(lastAt, now)

    /** È il momento di ricordare all'utente di fare il backup? */
    fun isReminderDue(now: Long): Boolean =
        frequency != BackupFrequency.OFF && mode == BackupMode.REMIND && elapsed(lastAt, now) && elapsed(lastRemindedAt, now)
}

enum class BackupMode { AUTO, REMIND }

/** Come aprire le notizie: solo testo (modalità lettura) o pagina completa, sempre dentro l'app. */
enum class ReadMode { TEXT, FULL }

/**
 * Immagine di anteprima nell'elenco delle notizie: nessuna, piccola a destra (come Google News) o a sinistra, grande
 * sopra il titolo (predefinita) o sotto. Il nome è salvato: valori nuovi in fondo, mai rinominare.
 */
enum class NewsPreview { NONE, RIGHT, TOP, LEFT, BOTTOM }

data class ReadingPrefs(
    val mode: ReadMode = ReadMode.TEXT,
    /** Immagini dell'articolo nella modalità solo testo. */
    val images: Boolean = true,
    /** Dimensione del testo in modalità lettura (percentuale). */
    val textScale: Int = 100,
    /** Immagine di anteprima nell'elenco delle notizie. */
    val preview: NewsPreview = NewsPreview.TOP,
    /**
     * «Ascolta il riepilogo» dice il nome delle medicine (Impostazioni › Lettura ad alta voce). Spento di base, perché
     * chi è vicino sente (scelta dell'utente del 25/11/2026). Non va nel backup, come le altre scelte della lettura.
     */
    val speakMedicineNames: Boolean = false,
    /**
     * Voce scelta per la lettura ad alta voce («motore|voce», `SpeechVoices.key`); null = voce del telefono. Con la
     * velocità [speechRate] (percentuale, 50-200; null = quella del telefono): per tutti dal 02/12/2026 (prima solo con
     * Premium), `SpeechVoice.of`. Non vanno nel backup: le voci sono quelle di questo telefono.
     */
    val speechVoice: String? = null,
    val speechRate: Int? = null,
)

/** Velocità della voce: da metà al doppio (cursore delle Impostazioni, scelta dell'utente del 25/11/2026). */
const val SPEECH_RATE_MIN = 50
const val SPEECH_RATE_MAX = 200
enum class BackupDestination { FOLDER, DRIVE }

/** Tre modi di muoversi tra le schede: barra in basso + "Altro", schede scorrevoli in alto, menu laterale. */
enum class NavStyle { BOTTOM_BAR, TOP_TABS, DRAWER }

data class NavPrefs(
    val style: NavStyle = NavStyle.BOTTOM_BAR,
    /** Schede fisse nella barra in basso (nomi di AppTab), le altre sono in "Altro". */
    val barTabs: List<String> = DEFAULT_BAR,
    /** L'utente ha già scelto come muoversi (prima configurazione, o la finestra in 'Oggi' dopo un ripristino). */
    val chosen: Boolean = false,
    /** Schede tolte dalla navigazione ("Altro", schede in alto, menu laterale). Indipendente dalla scheda Oggi. */
    val hiddenTabs: Set<String> = emptySet(),
    /**
     * Voci tolte dal menu «+» di 'Oggi' (nomi di `AddAction`, salvati: mai rinominarli). Si salvano quelle tolte, non
     * quelle scelte: all'inizio ci sono tutte (scelta dell'utente del 24/11/2026) e una voce nuova compare da sola.
     */
    val hiddenAdd: Set<String> = emptySet(),
) {
    companion object {
        const val MAX_BAR = 4
        /**
         * Barra in basso di partenza (scelta dell'utente del 30/11/2026; prima Oggi, Meteo, Notizie, Note, che però
         * stanno già in cima a 'Oggi'). Nell'ordine sullo schermo (`AppTab.ORDER`), che la barra segue sempre.
         */
        val DEFAULT_BAR = listOf("TODAY", "CALENDAR", "NOTES", "MONEY")
    }
}

/** Extra del meteo scelti dall'utente. Le allergie restano sul telefono (non vanno nel backup né altrove). */
data class WeatherExtras(
    val allergies: Set<Pollen> = emptySet(),
    /** Avviso "pioggia in arrivo" (controllo ogni 15 minuti, spento di base). */
    val rainAlert: Boolean = false,
    /** Meteo dei luoghi degli impegni del calendario del telefono (spento di base). */
    val eventWeather: Boolean = false,
)

/** Blocco all'apertura: si chiede impronta/volto/PIN del telefono quando si apre l'app. */
data class AppLockPrefs(
    val enabled: Boolean = false,
    /** Dopo quanti minuti in background si richiede di nuovo lo sblocco. */
    val afterMinutes: Int = 1,
)

data class MorningSettings(val enabled: Boolean = false, val minuteOfDay: Int = 7 * 60 + 30) {
    val hour: Int get() = minuteOfDay / 60
    val minute: Int get() = minuteOfDay % 60
}

@Serializable
data class LastGps(
    val latitude: Double,
    val longitude: Double,
    val name: String?,
    val region: String?,
    val countryCode: String?,
    /** Nomi per riconoscere il posto nelle allerte (anche nella lingua locale). */
    val areaNames: List<String> = emptyList(),
    val broadNames: List<String> = emptyList(),
)

/** Riepilogo della città per widget e notifica del mattino. */
fun CityWeather.toSnapshot(): WeatherSnapshot = WeatherSnapshot(
    city = name,
    isGps = isGps,
    kind = kind.name,
    isNight = isNight,
    temp = tempNow,
    rainHour = firstRainHour(),
    rainingNow = rainingNow(),
    alert = alert.name,
    epochDay = LocalDate.now().toEpochDay(),
    updatedAt = System.currentTimeMillis(),
)

/** Il minimo indispensabile del meteo della prima città, per il widget. */
@Serializable
data class WeatherSnapshot(
    val city: String,
    val isGps: Boolean,
    val kind: String,
    val isNight: Boolean,
    val temp: Int,
    val rainHour: Int?,
    val rainingNow: Boolean,
    /** Livello di allerta di oggi (NONE, YELLOW, ORANGE, RED). */
    val alert: String,
    /** Giorno (epochDay) a cui si riferiscono pioggia e allerta. */
    val epochDay: Long,
    val updatedAt: Long,
)
