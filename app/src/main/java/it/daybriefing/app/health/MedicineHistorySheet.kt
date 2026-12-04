package it.daybriefing.app.health

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.AppMessagesHost
import it.daybriefing.app.dashboard.components.OnNewDay
import it.daybriefing.app.dashboard.components.SheetOrPage
import it.daybriefing.app.dashboard.components.WeekdayHeader
import it.daybriefing.app.dashboard.components.monthCells
import it.daybriefing.app.dashboard.components.monthLabel
import it.daybriefing.app.dashboard.components.sheetPadding
import it.daybriefing.app.dashboard.components.shortDate
import it.daybriefing.app.data.Today
import it.daybriefing.app.data.medicines.DoseDay
import it.daybriefing.app.data.medicines.DoseRecord
import it.daybriefing.app.data.medicines.MedicinePlan
import it.daybriefing.app.data.medicines.MedicineStats
import it.daybriefing.app.model.Intake
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.tasks.LegendItem
import it.daybriefing.app.tasks.Metric
import it.daybriefing.app.ui.theme.StatusColors
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Storico dettagliato delle dosi: filtro per medicina, calendario mensile,
 * totali (assunzioni, giorni riusciti, giorni persi, serie) e dettaglio del giorno toccato.
 * Dal dettaglio si può anche correggere una dose dimenticata.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MedicineHistorySheet(
    medicines: List<Medicine>,
    intakes: List<Intake>,
    today: LocalDate,
    onToggle: (medicineId: Long, date: LocalDate, time: LocalTime, taken: Boolean) -> Unit,
    /** Resoconto per il medico nel file scelto: giorni (0 = tutto), medicina (null = tutte), PDF o CSV. */
    onExport: (uri: Uri, days: Int, medicineId: Long?, pdf: Boolean) -> Unit,
    onDismiss: () -> Unit,
    /** True = pagina della scheda Medicine invece del pannello. */
    asPage: Boolean = false,
) {
    // null = tutte le medicine.
    var filter by rememberSaveable { mutableStateOf<Long?>(null) }
    if (filter != null && medicines.none { it.id == filter }) filter = null
    val selectedMeds = remember(medicines, filter) { if (filter == null) medicines else medicines.filter { it.id == filter } }
    val stats = remember(selectedMeds, intakes, today) { MedicineStats.compute(selectedMeds, intakes, today) }

    var monthEpoch by rememberSaveable { mutableIntStateOf(YearMonth.from(today).let { it.year * 12 + it.monthValue - 1 }) }
    val month = YearMonth.of(monthEpoch / 12, monthEpoch % 12 + 1)
    var selectedEpochDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    val selected = LocalDate.ofEpochDay(selectedEpochDay)
    // Mezzanotte con lo storico aperto: il giorno scelto, se era oggi, passa al nuovo; il mese, se era il corrente,
    // passa al nuovo (a fine mese). Un altro giorno o mese scelto resta (scelta dell'utente del 24/11/2026, «passano
    // da soli» come 'Oggi'). Le frecce cambiano solo il mese: il giorno scelto può essere oggi mentre si guarda ottobre.
    OnNewDay(today) { before, after ->
        if (selectedEpochDay == before.toEpochDay()) selectedEpochDay = after.toEpochDay()
        val shown = YearMonth.of(monthEpoch / 12, monthEpoch % 12 + 1)
        Today.followingMonth(shown, before, after).let { monthEpoch = it.year * 12 + it.monthValue - 1 }
    }
    val firstMonth = stats.firstDay?.let { YearMonth.from(it) } ?: YearMonth.from(today)

    // Esportazione per il medico (rispetta il filtro scelto). La scrittura gira nel ViewModel ([onExport]): con il blocco
    // dell'app la schermata può uscire di scena al ritorno dal selettore (revisione, punto 80). Le scelte fatte prima
    // del selettore sono `rememberSaveable`.
    var showExport by remember { mutableStateOf(false) }
    var exportDays by rememberSaveable { mutableIntStateOf(30) }
    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) onExport(uri, exportDays, filter, true)
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) onExport(uri, exportDays, filter, false)
    }

    SheetOrPage(asPage, onDismiss, rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
      Box {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .sheetPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.medicines_history_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )

            if (medicines.size > 1) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text(stringResource(R.string.medicines_filter_all)) })
                    medicines.forEach { m ->
                        val label = when {
                            // Periodo chiuso da un cambio di piano: «nome · inizio – fine» (scelta dell'utente del 17/11/2026).
                            m.endedAt != null && MedicinePlan.isReplaced(m, medicines) ->
                                "${m.name} · ${shortDate((m.addedAt ?: m.endedAt).toLocalDate(), today)} – ${shortDate(m.endedAt.toLocalDate(), today)}"
                            m.deleted -> stringResource(R.string.medicine_deleted_name, m.name)
                            else -> m.name
                        }
                        FilterChip(selected = filter == m.id, onClick = { filter = m.id }, label = { Text(label) })
                    }
                }
            }

            // Totali
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Metric("${stats.totalIntakes}", stringResource(R.string.stat_intakes), stringResource(R.string.stat_intakes_sub), Modifier.weight(1f))
                Metric("${stats.successDays}", stringResource(R.string.stat_success_days), stringResource(R.string.stat_success_sub), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Metric("${stats.missedDays}", stringResource(R.string.stat_missed_days), stringResource(R.string.stat_missed_sub), Modifier.weight(1f))
                Metric(
                    "${stats.currentRun}",
                    stringResource(R.string.stat_consecutive),
                    stringResource(R.string.stat_record, stats.longestRun),
                    Modifier.weight(1f),
                )
            }

            // Mese
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { monthEpoch-- }, enabled = month > firstMonth) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = stringResource(R.string.month_previous))
                }
                Text(
                    monthLabel(month),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                IconButton(onClick = { monthEpoch++ }, enabled = month < YearMonth.from(today)) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = stringResource(R.string.month_next))
                }
            }
            AnimatedContent(
                targetState = month,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally { it / 4 * dir } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 * dir } + fadeOut())
                },
                label = "month",
            ) { m ->
                MonthGrid(m, stats.days, today, selected, onSelect = { selectedEpochDay = it.toEpochDay() })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                LegendItem(StatusColors.Success, stringResource(R.string.legend_doses_all))
                LegendItem(StatusColors.Success.copy(alpha = 0.4f), stringResource(R.string.legend_partial))
                LegendItem(StatusColors.AlertRed.copy(alpha = 0.55f), stringResource(R.string.legend_missed))
            }

            // Dettaglio del giorno
            HorizontalDivider()
            DayDetail(selected, today, MedicineStats.dosesOf(selectedMeds, intakes, selected), onToggle)

            HorizontalDivider()
            OutlinedButton(onClick = { showExport = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.report_export))
            }
        }
        // Esito del resoconto come striscia in basso anche nel pannello, che copre quella di 'Oggi' (fino al 24/11/2026
        // era un Toast). Nella scheda Medicine si vede già quella dell'app.
        if (!asPage) AppMessagesHost(Modifier.align(Alignment.BottomCenter))
      }
    }

    // Il nome del file dice cosa contiene, non il nome dell'app (collaudo del 17/11/2026).
    val medicineFile = stringResource(R.string.report_file_medicine)
    if (showExport) {
        ExportReportDialog(
            hasFilter = filter != null,
            onExport = { days, pdf ->
                exportDays = days
                showExport = false
                val name = medicineFile.format(today.toString())
                if (pdf) pdfLauncher.launch("$name.pdf") else csvLauncher.launch("$name.csv")
            },
            onDismiss = { showExport = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExportReportDialog(hasFilter: Boolean, onExport: (days: Int, pdf: Boolean) -> Unit, onDismiss: () -> Unit) {
    var days by rememberSaveable { mutableIntStateOf(30) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.report_export)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(if (hasFilter) R.string.report_desc_filtered else R.string.report_desc),
                    style = MaterialTheme.typography.bodyMedium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 90, 0).forEach { d ->
                        FilterChip(
                            selected = days == d,
                            onClick = { days = d },
                            label = { Text(if (d == 0) stringResource(R.string.report_all) else pluralStringResource(R.plurals.report_last_days, d, d)) },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onExport(days, true) }) { Text("PDF") } },
        dismissButton = { TextButton(onClick = { onExport(days, false) }) { Text(stringResource(R.string.report_csv)) } },
    )
}

@Composable
private fun MonthGrid(
    month: YearMonth,
    days: Map<LocalDate, DoseDay>,
    today: LocalDate,
    selected: LocalDate,
    onSelect: (LocalDate) -> Unit,
) {
    val empty = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    val dateFmt = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG) }
    val descComplete = stringResource(R.string.legend_doses_all)
    val descPartial = stringResource(R.string.legend_partial)
    val descMissed = stringResource(R.string.legend_missed)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        WeekdayHeader()
        monthCells(month).chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (0 until 7).forEach { i ->
                    val date = week.getOrNull(i)
                    if (date == null) {
                        Spacer(Modifier.weight(1f).height(38.dp))
                        return@forEach
                    }
                    val d = days[date]
                    val past = date.isBefore(today)
                    val status = when {
                        d == null || d.scheduled == 0 -> null
                        d.complete -> descComplete
                        d.taken > 0 -> descPartial
                        past -> descMissed
                        else -> null
                    }
                    val color = when {
                        d == null || d.scheduled == 0 -> Color.Transparent
                        d.complete -> StatusColors.Success
                        d.taken > 0 -> StatusColors.Success.copy(alpha = 0.4f)
                        past -> StatusColors.AlertRed.copy(alpha = 0.55f)
                        else -> empty
                    }
                    val isSel = date == selected
                    Box(
                        Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(color)
                            .then(
                                when {
                                    isSel -> Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, MaterialTheme.shapes.small)
                                    date == today -> Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small)
                                    else -> Modifier
                                },
                            )
                            .clickable(enabled = !date.isAfter(today)) { onSelect(date) }
                            .semantics {
                                contentDescription = listOfNotNull(date.format(dateFmt), status).joinToString(", ")
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "${date.dayOfMonth}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSel || date == today) FontWeight.Bold else null,
                            color = when {
                                d?.complete == true || (d != null && d.scheduled > 0 && d.taken == 0 && past) -> Color.White
                                date.isAfter(today) -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DayDetail(
    date: LocalDate,
    today: LocalDate,
    doses: List<DoseRecord>,
    onToggle: (Long, LocalDate, LocalTime, Boolean) -> Unit,
) {
    val title = when (date) {
        today -> stringResource(R.string.today)
        today.minusDays(1) -> stringResource(R.string.yesterday)
        else -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)).replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
        if (doses.isEmpty()) {
            Text(
                stringResource(R.string.medicines_history_no_doses),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val nowTime = LocalTime.now()
        doses.forEach { r ->
            val taken = r.intake != null
            val pending = !taken && date == today && !nowTime.isAfter(r.time.plusMinutes(30))
            val (icon, tint, label) = when {
                taken -> {
                    val at = r.intake!!.takenAt.atZone(ZoneId.systemDefault())
                    Triple(
                        Icons.Rounded.CheckCircle,
                        StatusColors.Success,
                        // Segnata in un altro giorno (correzione dallo storico): l'orario non avrebbe senso.
                        if (at.toLocalDate() == date) stringResource(R.string.dose_taken_at, hhmm(at.toLocalTime()))
                        else stringResource(R.string.dose_marked_later),
                    )
                }
                pending -> Triple(Icons.Rounded.Schedule, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.dose_pending))
                else -> Triple(Icons.Rounded.Cancel, StatusColors.AlertRed, stringResource(R.string.dose_missed))
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                    Text("${hhmm(r.time)} · ${r.medicine.name}", style = MaterialTheme.typography.bodyLarge)
                    Text(label, style = MaterialTheme.typography.bodySmall, color = tint)
                }
                TextButton(onClick = { onToggle(r.medicine.id, date, r.time, !taken) }) {
                    Text(stringResource(if (taken) R.string.dose_undo else R.string.dose_mark_taken))
                }
            }
        }
    }
}
