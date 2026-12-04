package it.daybriefing.app.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.animation.animateContentSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.OnNewDay
import it.daybriefing.app.dashboard.components.SheetOrPage
import it.daybriefing.app.dashboard.components.WeekdayChips
import it.daybriefing.app.dashboard.components.WeekdayHeader
import it.daybriefing.app.dashboard.components.relativeDayLabel
import it.daybriefing.app.dashboard.components.sheetCloser
import it.daybriefing.app.dashboard.components.sheetPadding
import it.daybriefing.app.data.tasks.DayResult
import it.daybriefing.app.data.tasks.TaskStatsResult
import it.daybriefing.app.model.TaskDef
import it.daybriefing.app.ui.theme.StatusColors
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

// ---------------- Aggiungi / modifica ----------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskSheet(
    initial: TaskDef?,
    onSave: (TaskDef) -> Unit,
    onDelete: (TaskDef) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val close = sheetCloser(sheetState, onDismiss)
    var title by rememberSaveable { mutableStateOf(initial?.title ?: "") }
    var days by rememberSaveable { mutableStateOf(initial?.weekdays?.map { it.value }?.sorted() ?: emptyList()) }
    // Come per le medicine: «Tutti i giorni» oppure «Alcuni giorni», e lì si accendono solo i giorni voluti.
    var someDays by rememberSaveable { mutableStateOf(initial?.weekdays?.isNotEmpty() == true) }
    var confirmDelete by remember { mutableStateOf(false) }

    AppSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .sheetPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(if (initial == null) R.string.task_new else R.string.task_edit),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.task_title_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.medicine_frequency), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !someDays, onClick = { someDays = false }, label = { Text(stringResource(R.string.medicine_every_day)) })
                    FilterChip(selected = someDays, onClick = { someDays = true }, label = { Text(stringResource(R.string.medicine_some_days)) })
                }
                if (someDays) {
                    WeekdayChips(days = days, onChange = { days = it })
                    // Senza giorni "Salva" resta spento: si dice perché.
                    if (days.isEmpty()) Text(
                        stringResource(R.string.medicine_pick_day),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Button(
                onClick = {
                    onSave(
                        TaskDef(
                            id = initial?.id ?: 0L,
                            title = title.trim(),
                            // Tutti e 7 = tutti i giorni (insieme vuoto).
                            weekdays = if (!someDays || days.size == 7) emptySet() else days.map { DayOfWeek.of(it) }.toSet(),
                            createdOn = initial?.createdOn ?: LocalDate.now(),
                        ),
                    )
                    close()
                },
                enabled = title.isNotBlank() && (!someDays || days.isNotEmpty()),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.deadline_save)) }
            if (initial != null) {
                TextButton(
                    onClick = { confirmDelete = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.deadline_delete)) }
            }
        }
    }

    if (confirmDelete && initial != null) {
        ConfirmDialog(
            text = stringResource(R.string.habit_delete_confirm, initial.title),
            confirmLabel = stringResource(R.string.deadline_delete),
            onConfirm = {
                confirmDelete = false
                onDelete(initial)
                close()
            },
            onDismiss = { confirmDelete = false },
            destructive = true,
        )
    }
}

// ---------------- Vista analitica ----------------

/**
 * Andamento delle attività, in modo neutro: calendario delle ultime 8 settimane,
 * serie di giorni completi, percentuale per ogni attività. Da qui si gestiscono anche le attività.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskHistorySheet(
    stats: TaskStatsResult,
    defs: List<TaskDef>,
    onEdit: (TaskDef) -> Unit,
    onAdd: () -> Unit,
    onMove: (id: Long, delta: Int) -> Unit,
    onDismiss: () -> Unit,
    asPage: Boolean = false,
) {
    SheetOrPage(asPage, onDismiss, rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .sheetPadding(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(
                stringResource(R.string.tasks_history_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Metric("${stats.currentRun}", stringResource(R.string.stat_current_run), stringResource(R.string.stat_unit_days), Modifier.weight(1f))
                Metric("${stats.longestRun}", stringResource(R.string.stat_longest_run), stringResource(R.string.stat_unit_days), Modifier.weight(1f))
                Metric(
                    "${stats.completeLast30}/${stats.scheduledLast30}",
                    stringResource(R.string.stat_complete_days),
                    stringResource(R.string.stat_last30_sub),
                    Modifier.weight(1f),
                )
            }

            CalendarGrid(stats.days)

            // Per attività
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                defs.forEachIndexed { index, t ->
                    key(t.id) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.animateContentSize()) {
                            Column(Modifier.weight(1f)) {
                                Text(t.title, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    daysLabel(t) + " · " + stringResource(R.string.task_percent, stats.perTask[t.id] ?: 0),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (defs.size > 1) {
                                IconButton(onClick = { onMove(t.id, -1) }, enabled = index > 0) {
                                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.move_up_named, t.title))
                                }
                                IconButton(onClick = { onMove(t.id, +1) }, enabled = index < defs.lastIndex) {
                                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.move_down_named, t.title))
                                }
                            }
                            IconButton(onClick = { onEdit(t) }) {
                                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.task_edit_named, t.title))
                            }
                        }
                    }
                }
            }

            OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.tasks_add))
            }
        }
    }
}

@Composable
private fun daysLabel(t: TaskDef): String =
    if (t.weekdays.isEmpty()) stringResource(R.string.medicine_every_day)
    else t.weekdays.sorted().joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }

@Composable
internal fun Metric(value: String, label: String, sub: String, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium, modifier = modifier.semantics(mergeDescendants = true) {}) {
        Column(Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Calendario a settimane (lunedì → domenica), un quadrato per giorno. Toccando un giorno con abitudini previste si
 * vedono sotto i nomi: ✓ fatte, ✗ saltate (○ oggi, se non ancora fatte), anche quelle eliminate dopo.
 */
@Composable
private fun CalendarGrid(days: List<DayResult>) {
    if (days.isEmpty()) return
    val today = days.last().date
    val leading = days.first().date.dayOfWeek.value - 1
    val cells: List<DayResult?> = List(leading) { null } + days
    val empty = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    // Di base è scelto oggi (collaudo del 17/11/2026): il dettaglio si vede subito, senza frase d'aiuto.
    var selectedDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    // Mezzanotte con lo storico aperto: chi guardava oggi passa al giorno nuovo (scelta dell'utente del 24/11/2026).
    OnNewDay(today) { before, after -> if (selectedDay == before.toEpochDay()) selectedDay = after.toEpochDay() }
    val selected = days.firstOrNull { it.date.toEpochDay() == selectedDay }?.takeIf { it.scheduled > 0 }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        WeekdayHeader()
        cells.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (0 until 7).forEach { i ->
                    val d = week.getOrNull(i)
                    val color = when {
                        d == null || d.scheduled == 0 -> Color.Transparent
                        d.complete -> StatusColors.Success
                        d.done > 0 -> StatusColors.Success.copy(alpha = 0.4f)
                        else -> empty
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(30.dp) // compatto: 8 settimane stanno in poco spazio
                            .clip(MaterialTheme.shapes.extraSmall)
                            .background(color)
                            .then(
                                when {
                                    d != null && d == selected -> Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, MaterialTheme.shapes.extraSmall)
                                    d?.date == today -> Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraSmall)
                                    else -> Modifier
                                },
                            )
                            .then(
                                if (d != null && d.scheduled > 0) {
                                    Modifier.clickable { selectedDay = d.date.toEpochDay() }
                                } else {
                                    Modifier
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (d != null) {
                            Text(
                                "${d.date.dayOfMonth}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (d.complete) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        // Legenda
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 4.dp)) {
            LegendItem(StatusColors.Success, stringResource(R.string.legend_complete))
            LegendItem(StatusColors.Success.copy(alpha = 0.4f), stringResource(R.string.legend_partial))
            LegendItem(empty, stringResource(R.string.legend_none))
        }
        if (selected != null) {
            val missed = if (selected.date.isBefore(today)) "✗" else "○"
            Text(
                (listOf(relativeDayLabel(selected.date) +" · " + pluralStringResource(R.plurals.cal_habits, selected.scheduled, selected.done, selected.scheduled)) +
                    selected.doneTitles.map { "✓ $it" } + selected.notDoneTitles.map { "$missed $it" }).joinToString("\n"),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
internal fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(MaterialTheme.shapes.extraSmall).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
