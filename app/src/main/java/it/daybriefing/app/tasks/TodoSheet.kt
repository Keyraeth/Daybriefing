package it.daybriefing.app.tasks

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.LocalToday
import it.daybriefing.app.dashboard.components.SwitchRow
import it.daybriefing.app.dashboard.components.sheetCloser
import it.daybriefing.app.dashboard.components.sheetPadding
import it.daybriefing.app.model.Todo
import it.daybriefing.app.model.Clock
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.model.minuteOfDayToTime
import it.daybriefing.app.model.toMinuteOfDay
import java.time.LocalTime

/**
 * Nuova cosa da fare per oggi o domani (con orario facoltativo e promemoria a quell'ora) oppure senza data.
 * Quelle con la data, se non fatte, passano da sole al giorno dopo; quelle senza data restano lì finché non si fanno.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TodoSheet(
    initial: Todo?,
    onSave: (Todo) -> Unit,
    onDelete: (Todo) -> Unit,
    onDismiss: () -> Unit,
    /** Titolo proposto per una cosa da fare nuova (es. testo condiviso da un'altra app). */
    prefillTitle: String = "",
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val close = sheetCloser(sheetState, onDismiss)
    // La data dell'app, come la lista: con l'orologio, nel mezzo minuto dopo mezzanotte prima che 'Oggi' cambi giorno,
    // «Oggi» finiva sul giorno nuovo e la cosa non compariva nella lista mostrata (revisione, punto 102).
    val today = LocalToday.current
    var title by rememberSaveable { mutableStateOf(initial?.title ?: prefillTitle) }
    // 0 = oggi, 1 = domani, 2 = senza data.
    var whenMode by rememberSaveable {
        mutableIntStateOf(if (initial?.undated == true) 2 else if (initial?.day?.isAfter(today) == true) 1 else 0)
    }
    var minute by rememberSaveable { mutableStateOf(initial?.time?.toMinuteOfDay()) }
    var remind by rememberSaveable { mutableStateOf(initial?.remind ?: true) }
    var pickTime by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (initial == null) runCatching { focus.requestFocus() } }

    AppSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .sheetPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                stringResource(if (initial == null) R.string.todo_new else R.string.todo_edit),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.todo_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.task_title_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                shape = MaterialTheme.shapes.medium,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = whenMode == 0, onClick = { whenMode = 0 }, label = { Text(stringResource(R.string.todo_today)) })
                FilterChip(selected = whenMode == 1, onClick = { whenMode = 1 }, label = { Text(stringResource(R.string.todo_tomorrow)) })
                FilterChip(selected = whenMode == 2, onClick = { whenMode = 2 }, label = { Text(stringResource(R.string.todo_undated)) })
            }
            // Senza data non c'è un orario (né il promemoria).
            if (whenMode != 2) Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { pickTime = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        minute?.let { hhmm(it / 60, it % 60) } ?: stringResource(R.string.todo_add_time),
                        fontWeight = if (minute != null) FontWeight.SemiBold else null,
                    )
                }
                if (minute != null) {
                    IconButton(onClick = { minute = null }) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.todo_remove_time))
                    }
                }
            }
            AnimatedVisibility(minute != null && whenMode != 2) {
                SwitchRow(Icons.Rounded.NotificationsActive, R.string.todo_remind, R.string.todo_remind_desc, remind) { remind = it }
            }
            Button(
                onClick = {
                    onSave(
                        Todo(
                            id = initial?.id ?: 0L,
                            title = title.trim(),
                            // Un'attività rimasta indietro resta col suo giorno, a meno che non la si sposti a domani.
                            day = when {
                                whenMode == 1 -> today.plusDays(1)
                                whenMode == 2 -> if (initial?.undated == true) initial.day else today
                                initial != null && !initial.undated && initial.day.isBefore(today) -> initial.day
                                else -> today
                            },
                            time = if (whenMode == 2) null else minute?.let(::minuteOfDayToTime),
                            remind = remind,
                            done = initial?.done ?: false,
                            undated = whenMode == 2,
                        ),
                    )
                    close()
                },
                enabled = title.isNotBlank(),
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

    if (pickTime) {
        val now = LocalTime.now().plusHours(1)
        val state = rememberTimePickerState(
            initialHour = minute?.div(60) ?: now.hour,
            initialMinute = minute?.rem(60) ?: 0,
            is24Hour = !Clock.twelveHour,
        )
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = {
                TextButton(onClick = {
                    minute = state.hour * 60 + state.minute
                    pickTime = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text(stringResource(android.R.string.cancel)) } },
            text = { TimePicker(state = state) },
        )
    }

    if (confirmDelete && initial != null) {
        ConfirmDialog(
            text = stringResource(R.string.task_delete_confirm, initial.title),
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
