package it.daybriefing.app.deadlines

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.SheetOrPage
import it.daybriefing.app.dashboard.components.monthLabel
import it.daybriefing.app.dashboard.components.sheetPadding
import it.daybriefing.app.dashboard.components.shortDate
import it.daybriefing.app.data.deadlines.DoneDeadline
import it.daybriefing.app.ui.theme.StatusColors
import java.time.YearMonth

/** Archivio delle scadenze fatte, raggruppate per mese di completamento. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeadlineArchiveSheet(items: List<DoneDeadline>, onRemove: (DoneDeadline) -> Unit, onDismiss: () -> Unit, asPage: Boolean = false) {
    SheetOrPage(asPage, onDismiss, rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .sheetPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.deadline_archive),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
            if (items.isEmpty()) {
                Text(
                    stringResource(R.string.deadline_archive_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items.groupBy { YearMonth.from(it.doneOn) }.forEach { (month, list) ->
                Text(
                    monthLabel(month),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp).semantics { heading() },
                )
                list.forEach { d ->
                    key(d.id) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(categoryIcon(d.category), contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(d.title, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    stringResource(R.string.deadline_archive_line, shortDate(d.dueDate), shortDate(d.doneOn)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = StatusColors.Success, modifier = Modifier.size(20.dp))
                            IconButton(onClick = { onRemove(d) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.deadline_archive_remove, d.title))
                            }
                        }
                    }
                }
            }
        }
    }
}
