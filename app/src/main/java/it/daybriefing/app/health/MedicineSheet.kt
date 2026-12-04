package it.daybriefing.app.health

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.WeekdayChips
import it.daybriefing.app.dashboard.components.sheetCloser
import it.daybriefing.app.dashboard.components.sheetPadding
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.model.Clock
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.model.minuteOfDayToTime
import it.daybriefing.app.model.toMinuteOfDay
import it.daybriefing.app.notifications.MedicineAlarms
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Pannello per aggiungere (initial = null) o modificare una medicina. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MedicineSheet(
    initial: Medicine?,
    onSave: (Medicine) -> Unit,
    onDelete: (Medicine) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val close = sheetCloser(sheetState, onDismiss)

    var name by rememberSaveable { mutableStateOf(initial?.name ?: "") }
    var dose by rememberSaveable { mutableStateOf(initial?.dose ?: "") }
    // Orari in minuti dalla mezzanotte (salvabili nello stato della schermata).
    var times by rememberSaveable { mutableStateOf(initial?.times?.map { it.toMinuteOfDay() } ?: listOf(8 * 60)) }
    // Giorni come numeri 1..7 (lunedì..domenica); vuoto = tutti i giorni.
    var days by rememberSaveable { mutableStateOf(initial?.weekdays?.map { it.value }?.sorted() ?: emptyList()) }
    var remind by rememberSaveable { mutableStateOf(initial?.remind ?: true) }
    var countPills by rememberSaveable { mutableStateOf(initial?.pillsLeft != null) }
    var pillsLeft by rememberSaveable { mutableStateOf(initial?.pillsLeft?.toString() ?: "") }
    var perDose by rememberSaveable { mutableIntStateOf(initial?.pillsPerDose ?: 1) }
    var showTimePicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    // Tipo: a orari o al bisogno.
    var asNeeded by rememberSaveable { mutableStateOf(initial?.asNeeded ?: false) }
    // "Ogni N ore" (0 = orari scelti a mano).
    var intervalHours by rememberSaveable { mutableIntStateOf(initial?.intervalHours ?: 0) }
    // Frequenza: 0 = ogni giorno, 1 = alcuni giorni della settimana, 2 = ogni N giorni.
    var freqMode by rememberSaveable {
        mutableIntStateOf(
            when {
                (initial?.everyDays ?: 1) > 1 -> 2
                initial?.weekdays?.isNotEmpty() == true -> 1
                else -> 0
            },
        )
    }
    var everyDays by rememberSaveable { mutableIntStateOf((initial?.everyDays ?: 2).coerceAtLeast(2)) }
    // Durata: senza fine oppure per un periodo (dal giorno di inizio per N giorni).
    var hasEnd by rememberSaveable { mutableStateOf(initial?.endDate != null) }
    var startEpoch by rememberSaveable { mutableLongStateOf((initial?.firstDay ?: LocalDate.now()).toEpochDay()) }
    var durationDays by rememberSaveable {
        mutableIntStateOf(
            initial?.endDate?.let { end -> (end.toEpochDay() - (initial.firstDay ?: end).toEpochDay()).toInt() + 1 } ?: 7,
        )
    }
    var showStartPicker by remember { mutableStateOf(false) }

    val pillsValid = !countPills || pillsLeft.toIntOrNull()?.let { it >= 0 } == true
    val canSave = name.isNotBlank() && (asNeeded || times.isNotEmpty()) && pillsValid && (freqMode != 1 || days.isNotEmpty())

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
                stringResource(if (initial == null) R.string.medicine_new else R.string.medicine_edit),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.medicine_name_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            )
            OutlinedTextField(
                value = dose,
                onValueChange = { dose = it },
                label = { Text(stringResource(R.string.medicine_dose_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            )

            // A orari o al bisogno
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !asNeeded, onClick = { asNeeded = false }, label = { Text(stringResource(R.string.medicine_type_scheduled)) })
                FilterChip(selected = asNeeded, onClick = { asNeeded = true }, label = { Text(stringResource(R.string.medicine_prn)) })
            }
            if (asNeeded) {
                Text(
                    stringResource(R.string.medicine_prn_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!asNeeded) {
                // Orari: a mano oppure "ogni N ore" a partire dal primo orario.
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.medicine_times), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 4, 6, 8, 12).forEach { h ->
                            FilterChip(
                                selected = intervalHours == h,
                                onClick = {
                                    intervalHours = h
                                    if (h > 0) {
                                        val first = times.minOrNull() ?: (8 * 60)
                                        times = (0 until 24 / h).map { (first + it * h * 60) % (24 * 60) }.sorted()
                                    }
                                },
                                label = { Text(if (h == 0) stringResource(R.string.medicine_times_free) else pluralStringResource(R.plurals.medicine_every_hours, h, h)) },
                            )
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        times.sorted().forEach { m ->
                            val label = hhmm(m / 60, m % 60)
                            InputChip(
                                selected = false,
                                onClick = { times = times - m; intervalHours = 0 },
                                label = { Text(label, fontWeight = FontWeight.SemiBold) },
                                trailingIcon = {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.medicine_remove_time, label),
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                            )
                        }
                        AssistChip(
                            onClick = { showTimePicker = true },
                            label = { Text(stringResource(R.string.medicine_add_time)) },
                            leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        )
                    }
                }

                // Quali giorni
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.medicine_frequency), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = freqMode == 0, onClick = { freqMode = 0 }, label = { Text(stringResource(R.string.medicine_every_day)) })
                        FilterChip(selected = freqMode == 1, onClick = { freqMode = 1 }, label = { Text(stringResource(R.string.medicine_some_days)) })
                        FilterChip(selected = freqMode == 2, onClick = { freqMode = 2 }, label = { Text(stringResource(R.string.medicine_every_n_days_chip)) })
                    }
                    when (freqMode) {
                        1 -> {
                            WeekdayChips(days = days, onChange = { days = it })
                            // Senza giorni "Salva" resta spento: si dice perché.
                            if (days.isEmpty()) Text(
                                stringResource(R.string.medicine_pick_day),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        2 -> Stepper(
                            label = if (everyDays == 2) stringResource(R.string.medicine_alternate_days) else pluralStringResource(R.plurals.medicine_every_n_days, everyDays, everyDays),
                            value = everyDays,
                            range = 2..30,
                            onChange = { everyDays = it },
                        )
                    }
                }
            }

            // Durata della terapia
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.medicine_duration), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !hasEnd, onClick = { hasEnd = false }, label = { Text(stringResource(R.string.medicine_no_end)) })
                    FilterChip(selected = hasEnd, onClick = { hasEnd = true }, label = { Text(stringResource(R.string.medicine_for_period)) })
                }
                if (hasEnd) {
                    val start = LocalDate.ofEpochDay(startEpoch)
                    val end = start.plusDays((durationDays - 1).toLong())
                    OutlinedButton(onClick = { showStartPicker = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.medicine_start_on, mediumDate(start)))
                    }
                    Stepper(
                        label = pluralStringResource(R.plurals.medicine_for_days, durationDays, durationDays, mediumDate(end)),
                        value = durationDays,
                        range = 1..365,
                        onChange = { durationDays = it },
                    )
                }
            }

            // Promemoria (non per le medicine al bisogno)
            if (!asNeeded) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.medicine_remind), style = MaterialTheme.typography.titleSmall)
                        // Quando arriva l'avviso (e, da Android 16, il conto alla rovescia di 30 minuti prima).
                        Text(
                            stringResource(
                                if (MedicineAlarms.liveUpdatesSupported()) R.string.medicine_remind_desc_live else R.string.medicine_remind_desc,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = remind, onCheckedChange = { remind = it })
                }
            }

            // Scorta
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.medicine_count_pills), style = MaterialTheme.typography.titleSmall)
                    Text(
                        pluralStringResource(R.plurals.medicine_count_pills_desc, Medicine.LOW_STOCK_DAYS, Medicine.LOW_STOCK_DAYS),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = countPills, onCheckedChange = { countPills = it })
            }
            if (countPills) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = pillsLeft,
                        onValueChange = { v -> pillsLeft = v.filter { it.isDigit() }.take(4) },
                        label = { Text(stringResource(R.string.medicine_pills_left)) },
                        singleLine = true,
                        isError = !pillsValid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        shape = MaterialTheme.shapes.medium,
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.medicine_pills_per_dose), style = MaterialTheme.typography.labelMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { perDose = (perDose - 1).coerceAtLeast(1) }, enabled = perDose > 1) {
                                Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.a11y_decrease))
                            }
                            Text("$perDose", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(28.dp), textAlign = TextAlign.Center)
                            IconButton(onClick = { perDose = (perDose + 1).coerceAtMost(20) }) {
                                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.a11y_increase))
                            }
                        }
                    }
                }
            }

            Button(
                onClick = {
                    val start = LocalDate.ofEpochDay(startEpoch)
                    onSave(
                        Medicine(
                            id = initial?.id ?: 0L,
                            name = name.trim(),
                            dose = dose.trim(),
                            times = if (asNeeded) emptyList() else times.distinct().sorted().map(::minuteOfDayToTime),
                            weekdays = if (freqMode == 1 && !asNeeded) days.map { DayOfWeek.of(it) }.toSet() else emptySet(),
                            pillsLeft = if (countPills) pillsLeft.toIntOrNull() else null,
                            pillsPerDose = perDose,
                            remind = remind && !asNeeded,
                            startDate = if (hasEnd) start else null,
                            endDate = if (hasEnd) start.plusDays((durationDays - 1).toLong()) else null,
                            everyDays = if (freqMode == 2 && !asNeeded) everyDays else 1,
                            intervalHours = if (asNeeded) 0 else intervalHours,
                            asNeeded = asNeeded,
                        ),
                    )
                    close()
                },
                enabled = canSave,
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

    if (showTimePicker) {
        val state = rememberTimePickerState(initialHour = 8, initialMinute = 0, is24Hour = !Clock.twelveHour)
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    times = (times + (state.hour * 60 + state.minute)).distinct().sorted()
                    intervalHours = 0 // aggiunto a mano: non è più "ogni N ore"
                    showTimePicker = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { showTimePicker = false }) { Text(stringResource(android.R.string.cancel)) } },
            text = { TimePicker(state = state) },
        )
    }

    if (showStartPicker) {
        val state = rememberDatePickerState(initialSelectedDateMillis = startEpoch * 86_400_000L)
        DatePickerDialog(
            onDismissRequest = { showStartPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { startEpoch = it / 86_400_000L }
                    showStartPicker = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { showStartPicker = false }) { Text(stringResource(android.R.string.cancel)) } },
        ) { DatePicker(state = state) }
    }

    if (confirmDelete && initial != null) {
        ConfirmDialog(
            text = stringResource(R.string.medicine_delete_confirm, initial.name),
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

@Composable
private fun Stepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        IconButton(onClick = { onChange((value - 1).coerceIn(range)) }, enabled = value > range.first) {
            Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.a11y_decrease))
        }
        Text("$value", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(36.dp), textAlign = TextAlign.Center)
        IconButton(onClick = { onChange((value + 1).coerceIn(range)) }, enabled = value < range.last) {
            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.a11y_increase))
        }
    }
}

private fun mediumDate(d: LocalDate): String = d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
