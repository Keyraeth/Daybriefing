package it.daybriefing.app.dashboard.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.pluralStringResource
import it.daybriefing.app.backup.BackupAutoPartsDialog
import it.daybriefing.app.data.backup.BackupPart
import it.daybriefing.app.data.backup.BackupRetention
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.content.ContextCompat
import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.ui.platform.LocalContext
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.AppTab
import it.daybriefing.app.dashboard.BarTabsChooser
import it.daybriefing.app.dashboard.NavStyleChooser
import it.daybriefing.app.dashboard.VisibleTabsChooser
import it.daybriefing.app.data.settings.NavPrefs
import it.daybriefing.app.data.settings.NavStyle
import it.daybriefing.app.health.MedicineAccent
import it.daybriefing.app.model.enumOrNull
import it.daybriefing.app.security.AppLockSettings
import it.daybriefing.app.themes.AppIconChooser
import it.daybriefing.app.themes.ThemeSection
import it.daybriefing.app.news.SpeechVoiceSettings
import it.daybriefing.app.data.calendar.CalendarSettings
import it.daybriefing.app.data.calendar.PhoneCalendar
import it.daybriefing.app.data.settings.BackupDestination
import it.daybriefing.app.data.settings.BackupFrequency
import it.daybriefing.app.data.settings.BackupMode
import it.daybriefing.app.data.settings.BackupPrefs
import it.daybriefing.app.data.settings.MorningSettings
import it.daybriefing.app.data.settings.NewsPreview
import it.daybriefing.app.data.settings.ReadMode
import it.daybriefing.app.data.settings.ReadingPrefs
import it.daybriefing.app.data.settings.ReminderSettings
import it.daybriefing.app.model.AppearancePrefs
import it.daybriefing.app.model.Clock
import it.daybriefing.app.model.ClockFormat
import it.daybriefing.app.model.HeaderBanner
import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.TempUnit
import it.daybriefing.app.model.ThemeMode
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.ordering.OrderMode
import it.daybriefing.app.ordering.OrderSettings
import it.daybriefing.app.ordering.SectionPriority

/** Tutto ciò che le impostazioni mostrano. */
data class SettingsUi(
    val order: OrderSettings,
    val reminders: ReminderSettings,
    val morning: MorningSettings,
    val canNotify: Boolean,
    val canExactAlarms: Boolean,
    val liveUpdatesSupported: Boolean,
    val liveUpdates: Boolean,
    val birthdaysEnabled: Boolean,
    val calendar: CalendarSettings,
    val calendars: List<PhoneCalendar>,
    val backup: BackupPrefs,
    val appearance: AppearancePrefs,
    val reading: ReadingPrefs = ReadingPrefs(),
    val nav: NavPrefs = NavPrefs(),
    /** Schede disponibili (Umore e Ciclo solo se attivi). */
    val tabs: List<AppTab> = emptyList(),
)

/** Le azioni delle impostazioni (implementate dalla schermata principale). */
class SettingsActions(
    val onOrderMode: (OrderMode) -> Unit,
    val onSectionPriority: (SectionType, SectionPriority) -> Unit,
    val onWeatherOnTop: (Boolean) -> Unit,
    val onMoveSection: (SectionType, Int) -> Unit,
    val onMorningEnabled: (Boolean) -> Unit,
    val onMorningTime: (Int, Int) -> Unit,
    val onMorningPreview: () -> Unit,
    val onRemindersEnabled: (Boolean) -> Unit,
    val onReminderTime: (Int, Int) -> Unit,
    val onCheckNow: () -> Unit,
    val onAllowNotifications: () -> Unit,
    val onAllowExactAlarms: () -> Unit,
    val onLiveUpdates: (Boolean) -> Unit,
    val onBirthdays: (Boolean) -> Unit,
    val onCalendarSync: (Boolean) -> Unit,
    val onCalendarChosen: (Long) -> Unit,
    val onImportEvents: () -> Unit,
    val onExportBackup: () -> Unit,
    val onImportBackup: () -> Unit,
    val onAbout: () -> Unit,
    val onImportBirthdays: () -> Unit,
    val onLinkDrive: () -> Unit,
    val onUnlinkDrive: () -> Unit,
    val onRestoreDrive: () -> Unit,
    val onBackupMode: (BackupMode) -> Unit,
    val onBackupDestination: (BackupDestination) -> Unit,
    val onBackupFrequency: (BackupFrequency) -> Unit,
    val onBackupChooseFolder: () -> Unit,
    val onBackupParts: (Set<BackupPart>) -> Unit,
    val onBackupNow: () -> Unit,
    val onTheme: (ThemeMode) -> Unit,
    val onDynamicColor: (Boolean) -> Unit,
    val onTempUnit: (TempUnit) -> Unit,
    /** Ore a 12 o 24 (orologio a 12 ore, 25/11/2026). */
    val onClock: (ClockFormat) -> Unit = {},
    val onHeaderBanner: (HeaderBanner) -> Unit = {},
    val onHeaderBannerPhoto: (android.net.Uri) -> Unit = {},
    val onReadMode: (ReadMode) -> Unit = {},
    val onReaderImages: (Boolean) -> Unit = {},
    /** Nome delle medicine in «Ascolta il riepilogo» (25/11/2026). */
    val onSpeakMedicineNames: (Boolean) -> Unit = {},
    /** Voce (null = del telefono) e velocità della lettura ad alta voce (tappa 3, 25/11/2026). */
    val onSpeechVoice: (String?) -> Unit = {},
    val onSpeechRate: (Int) -> Unit = {},
    val onNewsPreview: (NewsPreview) -> Unit = {},
    val onNavStyle: (NavStyle) -> Unit = {},
    val onNavBarTabs: (List<AppTab>) -> Unit = {},
    val onNavHiddenTabs: (Set<AppTab>) -> Unit = {},
    /** Voci tolte dal menu «+» di 'Oggi'. */
    val onHiddenAddActions: (Set<AddAction>) -> Unit = {},
    val onSharing: () -> Unit = {},
    /** «Sostieni Daybriefing» (02/12/2026). */
    val onSupport: () -> Unit = {},
)

/**
 * Impostazioni: aspetto, navigazione, ordine delle sezioni, promemoria (buongiorno, scadenze e medicine), notizie,
 * lettura ad alta voce, compleanni e Google Calendar, condivisione, backup e blocco dell'app.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(ui: SettingsUi, a: SettingsActions, snackbar: SnackbarHostState, onDismiss: () -> Unit) {
    // Sezioni aperte e scorrimento stanno qui, fuori dal pannello: il contenuto di `AppSheet` è una finestra a parte e,
    // quando l'app si riblocca (anche tornando da un selettore), ripartiva da zero con tutto chiuso e in cima. Il blocco
    // conserva lo stato della schermata principale (`MainActivity`), di cui fa parte questo punto (30/11/2026).
    // Chiudendo il pannello si dimenticano: alla prossima apertura tutto chiuso (scelta dell'utente del 28/11/2026).
    val openGroups = rememberSaveable(stateSaver = listSaver<Set<Int>, Int>({ it.toList() }, { it.toSet() })) {
        mutableStateOf(emptySet())
    }
    val scroll = rememberScrollState()
    AppSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
      // I messaggi in basso dell'app (es. «Backup salvato») restavano sotto il pannello, che è una finestra a parte, e
      // non si vedevano (revisione, punto 28): con il pannello aperto si mostrano anche qui, sopra il suo contenuto.
      Box {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(scroll)
                .sheetPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)

            // ---- Sostieni Daybriefing: in cima, dov'era il Premium (scelta dell'utente del 02/12/2026) ----
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable(role = Role.Button, onClick = a.onSupport),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.VolunteerActivism, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.support_title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(
                            stringResource(R.string.support_settings_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }

            // Ogni sezione si apre e si chiude toccando il suo titolo, tutte chiuse a ogni apertura delle Impostazioni
            // (scelte dell'utente del 28/11/2026: `SettingsGroup`). Ordine deciso dall'utente il 30/11/2026: prima com'è
            // fatta l'app, poi cosa ti avvisa, poi notizie e voce, poi i collegamenti con l'esterno, infine i tuoi dati
            // e la sicurezza.
            SettingsGroup(openGroups, Icons.Rounded.Palette, R.string.settings_appearance, R.string.settings_appearance_desc) {
                AppearanceSection(ui.appearance, a)
            }
            HorizontalDivider()

            // ---- Navigazione tra le schede ----
            SettingsGroup(openGroups, Icons.Rounded.Explore, R.string.settings_navigation, R.string.settings_navigation_desc) {
                NavStyleChooser(ui.nav.style, a.onNavStyle)
                VisibleTabsChooser(
                    hidden = ui.nav.hiddenTabs.mapNotNull { AppTab.byName(it) }.toSet(),
                    onChange = a.onNavHiddenTabs,
                )
                AddActionsChooser(
                    hidden = ui.nav.hiddenAdd.mapNotNull { n -> enumOrNull<AddAction>(n) }.toSet(),
                    onChange = a.onHiddenAddActions,
                )
                if (ui.nav.style == NavStyle.BOTTOM_BAR) {
                    BarTabsChooser(
                        all = ui.tabs,
                        selected = ui.nav.barTabs.mapNotNull { AppTab.byName(it) },
                        onChange = a.onNavBarTabs,
                    )
                }
            }
            HorizontalDivider()

            SettingsGroup(openGroups, Icons.Rounded.SwapVert, R.string.order_title, R.string.settings_order_desc) {
                OrderSettingsSection(ui.order, a.onOrderMode, a.onSectionPriority, a.onWeatherOnTop, a.onMoveSection)
            }
            HorizontalDivider()

            // ---- Promemoria: buongiorno, scadenze e medicine (le medicine qui dal 30/11/2026) ----
            SettingsGroup(openGroups, Icons.Rounded.Notifications, R.string.settings_group_reminders, R.string.settings_group_reminders_desc) {
                if (!ui.canNotify && (ui.morning.enabled || ui.reminders.enabled)) NotificationsBlocked(a.onAllowNotifications)

                SwitchRow(Icons.Rounded.WbTwilight, R.string.settings_morning, R.string.settings_morning_desc, ui.morning.enabled, a.onMorningEnabled)
                AnimatedVisibility(ui.morning.enabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TimeButton(R.string.settings_reminder_time, ui.morning.hour, ui.morning.minute, a.onMorningTime)
                        TextButton(onClick = a.onMorningPreview, enabled = ui.canNotify) { Text(stringResource(R.string.settings_preview)) }
                    }
                }

                SwitchRow(Icons.Rounded.Event, R.string.settings_reminders, R.string.settings_reminders_desc, ui.reminders.enabled, a.onRemindersEnabled)
                AnimatedVisibility(ui.reminders.enabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TimeButton(R.string.settings_reminder_time, ui.reminders.hour, ui.reminders.minute, a.onReminderTime)
                        TextButton(onClick = a.onCheckNow, enabled = ui.canNotify) { Text(stringResource(R.string.settings_check_now)) }
                    }
                }
                // L'archivio delle scadenze non è un'impostazione: si apre dalla scheda Scadenze e da 'Oggi' (30/11/2026).
                ExactAlarmsRow(ui.canExactAlarms, a.onAllowExactAlarms)
                if (ui.liveUpdatesSupported) {
                    SwitchRow(Icons.Rounded.Timer, R.string.settings_live_updates, R.string.settings_live_updates_desc, ui.liveUpdates, a.onLiveUpdates)
                }
            }
            HorizontalDivider()

            SettingsGroup(openGroups, Icons.Rounded.Newspaper, R.string.settings_reading, R.string.settings_reading_desc) {
                ReadingChoice(ui.reading, a.onReadMode, a.onReaderImages, a.onNewsPreview)
            }
            HorizontalDivider()

            // ---- Lettura ad alta voce (25/11/2026) ----
            SettingsGroup(openGroups, Icons.Rounded.RecordVoiceOver, R.string.settings_speech, R.string.settings_speech_desc) {
                SwitchRow(Icons.Rounded.Medication, R.string.settings_speak_medicine_names, R.string.settings_speak_medicine_names_desc, ui.reading.speakMedicineNames, a.onSpeakMedicineNames)
                SpeechVoiceSettings(ui.reading, a.onSpeechVoice, a.onSpeechRate)
            }
            HorizontalDivider()

            // ---- Compleanni e Google Calendar (una sezione sola: scelta dell'utente del 28/11/2026) ----
            SettingsGroup(openGroups, Icons.Rounded.CalendarMonth, R.string.settings_group_calendar, R.string.settings_group_calendar_desc) {
                SwitchRow(Icons.Rounded.Cake, R.string.settings_birthdays, R.string.settings_birthdays_desc, ui.birthdaysEnabled, a.onBirthdays)
                OutlinedButton(onClick = a.onImportBirthdays, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Cake, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.birthdays_import_more))
                }

                SwitchRow(Icons.Rounded.CalendarMonth, R.string.settings_calendar, R.string.settings_calendar_desc, ui.calendar.syncEnabled, a.onCalendarSync)
                AnimatedVisibility(ui.calendar.syncEnabled) {
                    CalendarPicker(ui.calendars.filter { it.writable }, ui.calendar.calendarId, a.onCalendarChosen, onAskPermission = { a.onCalendarSync(true) })
                }
                OutlinedButton(onClick = a.onImportEvents, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Download, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.settings_calendar_import))
                }
            }
            HorizontalDivider()

            // ---- Condivisione tra persone ----
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable(role = Role.Button, onClick = a.onSharing)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Group, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.sharing_title), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.sharing_settings_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()

            // ---- Backup ----
            SettingsGroup(openGroups, Icons.Rounded.Backup, R.string.settings_backup, R.string.settings_group_backup_desc) {
                Text(
                    stringResource(R.string.settings_backup_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BackupOptions(ui.backup, a)
                val exportLabel = stringResource(R.string.settings_backup_export)
                val importLabel = stringResource(R.string.settings_backup_import)
                val longestWord = singleLineWidth((exportLabel + " " + importLabel).split(' '), MaterialTheme.typography.labelLarge)
                BoxWithConstraints {
                    // Affiancati se in ogni pulsante la parola più lunga ci sta intera (bordi interni 48 dp, icona e spazio
                    // 24 dp, 2 dp di margine); a capo tra due parole va bene, come sempre con il carattere normale. Con il
                    // carattere e la visualizzazione al massimo andavano a capo a metà parola («backu / p») e i pulsanti
                    // diventavano tondi (giro 14, revisione 127): allora uno sotto l'altro, larghi.
                    val sideBySide = (maxWidth - 12.dp) / 2 >= longestWord + 74.dp
                    val export: @Composable (Modifier) -> Unit = { m ->
                        OutlinedButton(onClick = a.onExportBackup, modifier = m) {
                            Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(exportLabel)
                        }
                    }
                    val restore: @Composable (Modifier) -> Unit = { m ->
                        OutlinedButton(onClick = a.onImportBackup, modifier = m) {
                            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(importLabel)
                        }
                    }
                    if (sideBySide) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        export(Modifier.weight(1f))
                        restore(Modifier.weight(1f))
                    } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        export(Modifier.fillMaxWidth())
                        restore(Modifier.fillMaxWidth())
                    }
                }
            }
            HorizontalDivider()

            // ---- Voci sole: una sezione con una sola voce non si apre, la voce sta direttamente qui, sotto tutte le
            // sezioni (regola dell'utente del 28/11/2026). Il blocco con il suo «Richiedi di nuovo dopo» è una voce.
            AppLockSettings()
            HorizontalDivider()

            // ---- Informazioni ----
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = a.onAbout)
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.about_title), style = MaterialTheme.typography.titleSmall)
            }
        }
        DismissibleSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
      }
    }
}

/**
 * Una sezione delle Impostazioni con la riga del titolo come quella di «Condivisione» (icona, titolo, frase breve):
 * toccandola si apre e si chiude lì sotto (scelte dell'utente del 28/11/2026: tutte chiuse a ogni apertura, con la
 * frase breve). Le sezioni aperte ([openGroups], per titolo) le tiene `SettingsSheet` fuori dal pannello, perché
 * restino aperte quando l'app si riblocca (anche tornando da un selettore: cartella del backup, foto del saluto).
 */
@Composable
private fun SettingsGroup(
    openGroups: MutableState<Set<Int>>,
    icon: ImageVector,
    title: Int,
    desc: Int,
    content: @Composable ColumnScope.() -> Unit,
) {
    val open = title in openGroups.value
    val name = stringResource(title)
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(if (open) R.string.section_collapse else R.string.section_expand, name),
                ) { openGroups.value = if (open) openGroups.value - title else openGroups.value + title }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall)
                Text(stringResource(desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
        }
    }
}

@Composable
fun SwitchRow(icon: ImageVector, title: Int, desc: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    // Tutta la riga accende/spegne (non solo l'interruttore): più comodo e più accessibile.
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Pulsante con l'orario; toccandolo si apre l'orologio. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeButton(label: Int, hour: Int, minute: Int, onTime: (Int, Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Rounded.Schedule, contentDescription = null)
        Spacer(Modifier.width(10.dp))
        Text(stringResource(label), modifier = Modifier.weight(1f))
        Text(hhmm(hour, minute), fontWeight = FontWeight.SemiBold)
    }
    if (open) {
        val state = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = !Clock.twelveHour)
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    onTime(state.hour, state.minute)
                    open = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(android.R.string.cancel)) } },
            text = { TimePicker(state = state) },
        )
    }
}

/** «Orari precisi per le medicine», nella sezione Promemoria. */
@Composable
private fun ExactAlarmsRow(canExactAlarms: Boolean, onAllow: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Alarm, contentDescription = null, tint = MedicineAccent)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.settings_exact_alarms), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(if (canExactAlarms) R.string.settings_exact_alarms_on else R.string.settings_exact_alarms_off),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!canExactAlarms) TextButton(onClick = onAllow) { Text(stringResource(R.string.settings_permission_allow)) }
    }
}

@Composable
private fun NotificationsBlocked(onAllow: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.NotificationsOff, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.settings_permission_missing),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onAllow) { Text(stringResource(R.string.settings_permission_allow)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalendarPicker(calendars: List<PhoneCalendar>, selected: Long?, onChoose: (Long) -> Unit, onAskPermission: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val current = calendars.firstOrNull { it.id == selected }
    val context = LocalContext.current
    // Permesso tolto dalle impostazioni del telefono con la sincronizzazione accesa: il tocco lo chiede di nuovo (e poi
    // rilegge i calendari). Prima si apriva «Nessun calendario modificabile sul telefono», come se non ce ne fossero
    // (collaudo giro 10, visto durante 16.7).
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { open ->
        val granted = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
            .all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        if (open && !granted) onAskPermission() else expanded = open
    }) {
        OutlinedTextField(
            value = current?.let { "${it.name} · ${it.account}" } ?: stringResource(R.string.settings_calendar_choose),
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.settings_calendar_which)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            // Campo da toccare, non da scrivere: senza fuoco. Su Android 8/9 il primo campo di testo prende il fuoco
            // da solo all'apertura e le Impostazioni scorrevano fino a qui invece di aprirsi in cima (collaudo 15.6).
            modifier = Modifier
                .fillMaxWidth()
                .focusProperties { canFocus = false }
                .menuAnchor(MenuAnchorType.PrimaryNotEditable),
            shape = MaterialTheme.shapes.medium,
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (calendars.isEmpty()) {
                DropdownMenuItem(text = { Text(stringResource(R.string.settings_calendar_none)) }, onClick = { expanded = false }, enabled = false)
            }
            calendars.forEach { cal ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(cal.name)
                            Text(cal.account, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    onClick = {
                        onChoose(cal.id)
                        expanded = false
                    },
                )
            }
        }
    }
}

/** Backup automatico: frequenza, cartella, medicine sì/no, esito dell'ultimo. Tutto deciso dall'utente. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackupOptions(b: BackupPrefs, a: SettingsActions) {
    val freqs = BackupFrequency.entries
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.backup_auto), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            freqs.forEach { f ->
                FilterChip(
                    selected = b.frequency == f,
                    onClick = {
                        a.onBackupFrequency(f)
                        // Attivandolo in automatico senza una destinazione, la si chiede subito.
                        if (f != BackupFrequency.OFF && b.mode == BackupMode.AUTO && !b.hasDestination) a.onBackupChooseFolder()
                    },
                    label = { Text(stringResource(backupFrequencyLabel(f))) },
                )
            }
        }
        if (b.frequency != BackupFrequency.OFF) {
            // Automatico o solo promemoria
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = b.mode == BackupMode.AUTO,
                    onClick = { a.onBackupMode(BackupMode.AUTO) },
                    label = { Text(stringResource(R.string.onb_backup_auto)) },
                )
                FilterChip(
                    selected = b.mode == BackupMode.REMIND,
                    onClick = { a.onBackupMode(BackupMode.REMIND) },
                    label = { Text(stringResource(R.string.onb_backup_remind)) },
                )
            }
            // Dove
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = b.destination == BackupDestination.FOLDER,
                    onClick = {
                        a.onBackupDestination(BackupDestination.FOLDER)
                        if (b.folderUri == null) a.onBackupChooseFolder()
                    },
                    label = { Text(stringResource(R.string.onb_backup_phone)) },
                    leadingIcon = { Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
                FilterChip(
                    selected = b.destination == BackupDestination.DRIVE,
                    onClick = {
                        if (b.driveAccount == null) a.onLinkDrive() else a.onBackupDestination(BackupDestination.DRIVE)
                    },
                    label = { Text("Google Drive") },
                    leadingIcon = { Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }
            if (b.destination == BackupDestination.FOLDER) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        b.folderUri?.let { folderName(it) } ?: stringResource(R.string.backup_no_folder),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = a.onBackupChooseFolder) { Text(stringResource(R.string.backup_choose_folder)) }
                }
            }
        }
        // Google Drive collegato (anche senza backup automatico, per ripristinare)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(
                b.driveAccount?.let { stringResource(R.string.onb_drive_linked, it) } ?: stringResource(R.string.onb_drive_desc),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            if (b.driveAccount == null) TextButton(onClick = a.onLinkDrive) { Text(stringResource(R.string.onb_drive_link)) }
            else TextButton(onClick = a.onUnlinkDrive) { Text(stringResource(R.string.onb_drive_unlink)) }
        }
        if (b.driveAccount != null) {
            OutlinedButton(onClick = a.onRestoreDrive, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.drive_restore))
            }
        }
        // Cosa salvare nel backup automatico (i dati di salute solo se l'utente li sceglie).
        var showParts by rememberSaveable { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Checklist, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.backup_auto_parts), style = MaterialTheme.typography.bodyLarge)
                Text(
                    pluralStringResource(
                        if (b.includeMedicines) R.plurals.backup_auto_parts_count_health else R.plurals.backup_auto_parts_count,
                        b.parts.size, b.parts.size, BackupPart.entries.size,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { showParts = true }) { Text(stringResource(R.string.backup_auto_parts_choose)) }
        }
        if (showParts) {
            BackupAutoPartsDialog(
                current = b.parts,
                onSave = { parts -> showParts = false; a.onBackupParts(parts) },
                onDismiss = { showParts = false },
            )
        }
        if (b.frequency != BackupFrequency.OFF && b.hasDestination) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        // Con Drive l'errore è di rete o del collegamento a Google, non di una cartella (collaudo giro 10,
                        // visto durante 18.12); il numero dei backup tenuti viene dalla regola vera (visto durante 18.6).
                        b.lastFailed -> stringResource(
                            if (b.destination == BackupDestination.DRIVE) R.string.backup_last_failed_drive else R.string.backup_last_failed,
                        )
                        b.lastAt != null -> pluralStringResource(
                            R.plurals.backup_last_at,
                            BackupRetention.MONTHS,
                            // Data di Android, ora da `hhmm` per la scelta 12/24 ore (orologio a 12 ore, 25/11/2026).
                            java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(b.lastAt)) + ", " +
                                hhmm(java.time.Instant.ofEpochMilli(b.lastAt).atZone(java.time.ZoneId.systemDefault()).toLocalTime()),
                            BackupRetention.RECENT,
                            BackupRetention.MONTHS,
                        )
                        else -> stringResource(R.string.backup_never)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (b.lastFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = a.onBackupNow) { Text(stringResource(R.string.backup_now)) }
            }
        }
    }
}
private fun backupFrequencyLabel(f: BackupFrequency) = when (f) {
    BackupFrequency.OFF -> R.string.backup_freq_off
    BackupFrequency.DAILY -> R.string.backup_freq_daily
    BackupFrequency.WEEKLY -> R.string.backup_freq_weekly
    BackupFrequency.MONTHLY -> R.string.backup_freq_monthly
}

/**
 * Nome leggibile della cartella da un URI del selettore ("primary:Documents/Backup" → "Documents/Backup"), per
 * Impostazioni e prima configurazione.
 */
internal fun folderName(uri: String): String =
    runCatching {
        android.provider.DocumentsContract.getTreeDocumentId(uri.toUri()).substringAfter(':').ifBlank { "/" }
    }.getOrDefault(uri)

/** Tema, colori dello sfondo e unità della temperatura. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceSection(p: AppearancePrefs, a: SettingsActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                ThemeMode.SYSTEM to R.string.theme_system,
                ThemeMode.LIGHT to R.string.theme_light,
                ThemeMode.DARK to R.string.theme_dark,
            ).forEach { (mode, label) ->
                FilterChip(selected = p.theme == mode, onClick = { a.onTheme(mode) }, label = { Text(stringResource(label)) })
            }
        }
        // Temi chiari e scuri (pronti, modificati o creati), colori del telefono, importa ed esporta.
        ThemeSection(p.dynamicColor, a.onDynamicColor)
        HeaderBannerChooser(p.banner, p.bannerPhoto, a.onHeaderBanner, a.onHeaderBannerPhoto)
        AppIconChooser()
        Text(stringResource(R.string.settings_temp_unit), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                TempUnit.AUTO to stringResource(R.string.temp_auto),
                TempUnit.CELSIUS to "°C",
                TempUnit.FAHRENHEIT to "°F",
            ).forEach { (unit, label) ->
                FilterChip(selected = p.tempUnit == unit, onClick = { a.onTempUnit(unit) }, label = { Text(label) })
            }
        }
        // Ore a 12 o 24: «Automatica» segue il telefono (scelte dell'utente del 24 e 25/11/2026).
        Text(stringResource(R.string.settings_clock), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                ClockFormat.AUTO to R.string.clock_auto,
                ClockFormat.H24 to R.string.clock_24,
                ClockFormat.H12 to R.string.clock_12,
            ).forEach { (format, label) ->
                FilterChip(selected = Clock.format == format, onClick = { a.onClock(format) }, label = { Text(stringResource(label)) })
            }
        }
    }
}

/** Come si aprono le notizie: solo testo o pagina completa, e le immagini nel testo. Usato anche nella configurazione. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReadingChoice(
    p: ReadingPrefs,
    onMode: (ReadMode) -> Unit,
    onImages: (Boolean) -> Unit,
    /** Anteprima nell'elenco delle notizie (solo nelle impostazioni). */
    onPreview: ((NewsPreview) -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (onPreview != null) {
            Text(stringResource(R.string.news_preview_title), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    NewsPreview.NONE to R.string.news_preview_none,
                    NewsPreview.TOP to R.string.news_preview_top,
                    NewsPreview.BOTTOM to R.string.news_preview_bottom,
                    NewsPreview.LEFT to R.string.news_preview_left,
                    NewsPreview.RIGHT to R.string.news_preview_right,
                ).forEach { (value, label) ->
                    FilterChip(selected = p.preview == value, onClick = { onPreview(value) }, label = { Text(stringResource(label)) })
                }
            }
            Text(stringResource(R.string.news_preview_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
        }
        listOf(
            Triple(ReadMode.TEXT, R.string.reading_text, R.string.reading_text_desc),
            Triple(ReadMode.FULL, R.string.reading_full, R.string.reading_full_desc),
        ).forEach { (mode, title, desc) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(role = Role.RadioButton) { onMode(mode) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = p.mode == mode, onClick = null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        AnimatedVisibility(p.mode == ReadMode.TEXT) {
            SwitchRow(Icons.Rounded.Image, R.string.reading_images, R.string.reading_images_desc, p.images, onImages)
        }
    }
}
