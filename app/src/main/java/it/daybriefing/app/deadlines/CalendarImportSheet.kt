package it.daybriefing.app.deadlines

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.sheetPadding
import it.daybriefing.app.dashboard.components.shortDate
import it.daybriefing.app.data.calendar.CalendarEvent

/** Scelta degli eventi del calendario da trasformare in scadenze. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarImportSheet(
    events: List<CalendarEvent>?,
    onImport: (List<CalendarEvent>) -> Unit,
    onDismiss: () -> Unit,
) {
    var chosen by remember { mutableStateOf(setOf<Long>()) }
    AppSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().sheetPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.calendar_import_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.calendar_import_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when {
                events == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                events.isEmpty() -> Text(stringResource(R.string.calendar_import_empty), style = MaterialTheme.typography.bodyMedium)
                else -> LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(events, key = { it.id }) { e ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { chosen = if (e.id in chosen) chosen - e.id else chosen + e.id }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = e.id in chosen, onCheckedChange = null)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(e.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    shortDate(e.date) + if (e.calendarName.isNotBlank()) " · ${e.calendarName}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            Button(
                onClick = { onImport(events.orEmpty().filter { it.id in chosen }) },
                enabled = chosen.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.calendar_import_button, chosen.size)) }
        }
    }
}
