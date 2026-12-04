package it.daybriefing.app.deadlines

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.sheetCloser
import it.daybriefing.app.dashboard.components.sheetPadding
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.DeadlineCategory
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Pannello per creare (initial = null) o modificare una scadenza. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DeadlineSheet(
    initial: Deadline?,
    onSave: (Deadline) -> Unit,
    onDelete: (Deadline) -> Unit,
    onDismiss: () -> Unit,
    /** Titolo proposto per una scadenza nuova (es. testo condiviso da un'altra app). */
    prefillTitle: String = "",
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val close = sheetCloser(sheetState, onDismiss)

    var title by rememberSaveable { mutableStateOf(initial?.title ?: prefillTitle) }
    var epochDay by rememberSaveable { mutableLongStateOf((initial?.dueDate ?: LocalDate.now().plusDays(7)).toEpochDay()) }
    var notify by rememberSaveable { mutableIntStateOf(initial?.notifyDaysBefore ?: 3) }
    var repeat by rememberSaveable { mutableIntStateOf(initial?.repeatMonths ?: 0) }
    // Ripetizione libera: ogni N giorni o settimane (in giorni). 0 = non usata.
    var repeatDays by rememberSaveable { mutableIntStateOf(initial?.repeatDays ?: 0) }
    var customUnitWeeks by rememberSaveable { mutableStateOf((initial?.repeatDays ?: 0) % 7 == 0) }
    var category by rememberSaveable { mutableStateOf((initial?.category ?: DeadlineCategory.OTHER).name) }
    var showDatePicker by remember { mutableStateOf(false) }

    // Se il titolo è ancora quello di un modello, scegliendo un altro modello lo sostituiamo.
    val templateTitles = DeadlineCategory.entries.map { stringResource(categoryLabel(it)) }

    AppSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .sheetPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(if (initial == null) R.string.deadline_new else R.string.deadline_edit),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            // Modelli
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DeadlineCategory.entries.forEach { c ->
                    val label = stringResource(categoryLabel(c))
                    FilterChip(
                        selected = category == c.name,
                        onClick = {
                            category = c.name
                            if (c != DeadlineCategory.OTHER && (title.isBlank() || title in templateTitles)) title = label
                            repeat = c.repeatMonths
                            repeatDays = 0
                            notify = c.notifyDaysBefore
                        },
                        label = { Text(label) },
                        leadingIcon = { Icon(categoryIcon(c), contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.deadline_title_hint)) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
            )

            // Data
            val date = LocalDate.ofEpochDay(epochDay)
            OutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.CalendarMonth, contentDescription = null)
                Spacer(Modifier.width(10.dp))
                Text(
                    date.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.getDefault()))
                        .replaceFirstChar { it.titlecase(Locale.getDefault()) },
                    modifier = Modifier.weight(1f),
                )
            }

            // Anticipo
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.deadline_notify_label), style = MaterialTheme.typography.titleSmall)
                    Text(
                        when (notify) {
                            0 -> stringResource(R.string.deadline_notify_same_day)
                            1 -> stringResource(R.string.deadline_notify_one_day)
                            else -> pluralStringResource(R.plurals.deadline_notify_days, notify, notify)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                NumberStepper(
                    value = notify,
                    onMinus = { notify = (notify - 1).coerceAtLeast(0) },
                    onPlus = { notify = (notify + 1).coerceAtMost(60) },
                    minusEnabled = notify > 0,
                    plusEnabled = notify < 60,
                )
            }

            // Ripetizione
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.deadline_repeat), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    RepeatOptions.forEach { m ->
                        FilterChip(selected = repeatDays == 0 && repeat == m, onClick = { repeat = m; repeatDays = 0 }, label = { Text(repeatLabel(m)) })
                    }
                    FilterChip(
                        selected = repeatDays > 0,
                        onClick = { repeat = 0; if (repeatDays == 0) { repeatDays = 7; customUnitWeeks = true } },
                        label = { Text(stringResource(R.string.repeat_custom)) },
                    )
                }
                if (repeatDays > 0) {
                    // "Ogni [N] giorni/settimane"
                    val n = if (customUnitWeeks) repeatDays / 7 else repeatDays
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (customUnitWeeks) repeatEveryWeeksLabel(n) else repeatEveryDaysLabel(n),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        NumberStepper(
                            value = n,
                            onMinus = { val v = (n - 1).coerceAtLeast(1); repeatDays = if (customUnitWeeks) v * 7 else v },
                            onPlus = { val v = (n + 1).coerceAtMost(if (customUnitWeeks) 52 else 365); repeatDays = if (customUnitWeeks) v * 7 else v },
                            minusEnabled = n > 1,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !customUnitWeeks, onClick = { customUnitWeeks = false }, label = { Text(stringResource(R.string.repeat_unit_days)) })
                        FilterChip(selected = customUnitWeeks, onClick = { customUnitWeeks = true; repeatDays = ((repeatDays + 6) / 7).coerceAtLeast(1) * 7 }, label = { Text(stringResource(R.string.repeat_unit_weeks)) })
                    }
                }
            }

            Button(
                onClick = {
                    onSave(
                        Deadline(
                            id = initial?.id ?: 0L,
                            title = title.trim(),
                            dueDate = date,
                            notifyDaysBefore = notify,
                            repeatMonths = if (repeatDays > 0) 0 else repeat,
                            category = DeadlineCategory.valueOf(category),
                            repeatDays = repeatDays,
                        ),
                    )
                    close()
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.deadline_save)) }

            if (initial != null) {
                TextButton(
                    onClick = {
                        onDelete(initial)
                        close()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.deadline_delete)) }
            }
        }
    }

    if (showDatePicker) {
        // Il DatePicker lavora in millisecondi UTC: convertiamo con UTC per non sbagliare giorno.
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = LocalDate.ofEpochDay(epochDay).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let {
                        epochDay = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                    }
                    showDatePicker = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        ) { DatePicker(state = pickerState) }
    }
}

/** "−  N  +" in fondo a una riga: i due pulsanti con il numero in mezzo. */
@Composable
private fun NumberStepper(value: Int, onMinus: () -> Unit, onPlus: () -> Unit, minusEnabled: Boolean, plusEnabled: Boolean = true) {
    FilledTonalIconButton(onClick = onMinus, enabled = minusEnabled) {
        Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.a11y_decrease))
    }
    Text("$value", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(36.dp), textAlign = TextAlign.Center)
    FilledTonalIconButton(onClick = onPlus, enabled = plusEnabled) {
        Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.a11y_increase))
    }
}
