package it.daybriefing.app.deadlines

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.AppMessagesHost
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.LocalAppMessages
import it.daybriefing.app.dashboard.components.sheetPadding
import it.daybriefing.app.data.calendar.PhoneCalendar
import kotlinx.coroutines.launch

/**
 * Importa compleanni da tre fonti: rubrica del telefono (letta al volo), Google Calendar (o altri
 * calendari del telefono) e un file di testo ("Mario Rossi 01/12/2000", "Mario Rossi primo dicembre duemila"...).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BirthdayImportSheet(
    contactsEnabled: Boolean,
    imported: Int,
    onEnableContacts: () -> Unit,
    loadCalendars: suspend () -> List<PhoneCalendar>,
    importCalendars: suspend (List<Long>) -> Result<Int>,
    /** Il file scelto si importa nel ViewModel, che manda l'esito come striscia in basso (capitolo 3 del consolidamento). */
    importFile: (android.net.Uri) -> Unit,
    /** Un file si sta importando. */
    fileImporting: Boolean,
    onClearImported: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    var calendars by remember { mutableStateOf<List<PhoneCalendar>?>(null) }
    var chosen by remember { mutableStateOf(setOf<Long>()) }
    var busy by remember { mutableStateOf(false) }

    fun showCalendars() {
        scope.launch {
            val list = loadCalendars()
            calendars = list
            // Il calendario dei compleanni di Google è proposto già selezionato.
            chosen = list.filter { c -> listOf("compleann", "birthday", "#contacts").any { c.name.contains(it, ignoreCase = true) } }.map { it.id }.toSet()
        }
    }
    val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) showCalendars() else messages.show(context.getString(R.string.calendar_permission_denied))
    }
    // Al ritorno dal selettore il pannello può non esserci più (blocco dell'app): l'importazione gira nel ViewModel.
    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFile(uri)
    }

    AppSheet(onDismissRequest = onDismiss) {
      Box {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .sheetPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.birthdays_import_more), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.birthdays_import_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SourceRow(
                Icons.Rounded.Contacts,
                stringResource(R.string.birthdays_from_contacts),
                stringResource(if (contactsEnabled) R.string.birthdays_contacts_on else R.string.birthdays_contacts_desc),
                enabled = !contactsEnabled,
                onClick = onEnableContacts,
            )
            SourceRow(
                Icons.Rounded.CalendarMonth,
                stringResource(R.string.birthdays_from_calendar),
                stringResource(R.string.birthdays_calendar_desc),
                onClick = {
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
                    if (granted) showCalendars() else calendarPermission.launch(Manifest.permission.READ_CALENDAR)
                },
            )
            calendars?.let { list ->
                if (list.isEmpty()) {
                    Text(stringResource(R.string.birthdays_no_calendars), style = MaterialTheme.typography.bodySmall)
                } else {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
                        Column(Modifier.padding(8.dp)) {
                            list.forEach { c ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .toggleable(c.id in chosen, role = Role.Checkbox) { on -> chosen = if (on) chosen + c.id else chosen - c.id }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(checked = c.id in chosen, onCheckedChange = null)
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(c.name, style = MaterialTheme.typography.bodyLarge)
                                        Text(c.account, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            Button(
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        importCalendars(chosen.toList()).fold(
                                            onSuccess = { n -> context.getString(R.string.birthdays_calendar_result, n) },
                                            onFailure = { context.getString(R.string.birthdays_import_failed) },
                                        ).let(messages::show)
                                        busy = false
                                        calendars = null
                                    }
                                },
                                enabled = chosen.isNotEmpty() && !busy,
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            ) { Text(stringResource(R.string.birthdays_import_selected)) }
                        }
                    }
                }
            }
            SourceRow(
                Icons.Rounded.Description,
                stringResource(R.string.birthdays_from_file),
                stringResource(R.string.birthdays_file_desc),
                onClick = { fileLauncher.launch(arrayOf("text/plain", "text/*")) },
            )

            if (busy || fileImporting) LinearProgressIndicator(Modifier.fillMaxWidth())

            if (imported > 0) {
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.birthdays_imported_count, imported),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onClearImported,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text(stringResource(R.string.birthdays_clear)) }
                }
            }
        }
        // Gli esiti (importati, non riuscito, permesso negato) come striscia in basso anche qui: il pannello copre quella
        // di 'Oggi' e si apre anche dalla prima configurazione, che non ne ha una.
        AppMessagesHost(Modifier.align(Alignment.BottomCenter))
      }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourceRow(icon: ImageVector, title: String, desc: String, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            if (!enabled) Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}
