package it.daybriefing.app.health

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle as ComposeTextStyle
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.DismissibleSnackbarHost
import it.daybriefing.app.dashboard.components.LocalToday
import it.daybriefing.app.dashboard.components.OnNewDay
import it.daybriefing.app.dashboard.components.SectionCard
import it.daybriefing.app.dashboard.components.SheetOrPage
import it.daybriefing.app.dashboard.components.SwitchRow
import it.daybriefing.app.dashboard.components.TimeButton
import it.daybriefing.app.dashboard.components.WeekdayHeader
import it.daybriefing.app.dashboard.components.monthCells
import it.daybriefing.app.dashboard.components.monthLabel
import it.daybriefing.app.dashboard.components.sheetCloser
import it.daybriefing.app.dashboard.components.sheetPadding
import it.daybriefing.app.data.Today
import it.daybriefing.app.data.health.CycleDay
import it.daybriefing.app.data.health.CycleImportPlan
import it.daybriefing.app.data.health.CycleReport
import it.daybriefing.app.data.sharing.CycleDiaryShare
import androidx.compose.ui.platform.LocalContext
import it.daybriefing.app.data.health.CycleInfo
import it.daybriefing.app.data.health.CycleMood
import it.daybriefing.app.data.health.CycleSymptom
import it.daybriefing.app.data.health.SymptomGroup
import it.daybriefing.app.data.health.formatTemperature
import it.daybriefing.app.data.health.parseTemperature
import it.daybriefing.app.data.health.temperatureChars
import it.daybriefing.app.data.health.Mood
import it.daybriefing.app.data.health.MoodFactor
import it.daybriefing.app.data.health.Period
import it.daybriefing.app.data.health.WeekRecap
import it.daybriefing.app.data.health.moodFaceFor
import it.daybriefing.app.data.health.moodFaces
import it.daybriefing.app.tasks.LegendItem
import it.daybriefing.app.tasks.Metric
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.YearMonth
import androidx.compose.ui.semantics.Role
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

private val MoodAccent = Color(0xFFF2A900)
private val CycleAccent = Color(0xFFD9467A)
private val FertileColor = Color(0xFF26A69A)
private val LutealColor = Color(0xFF8E7CC3)

@Composable
private fun moodLabel(level: Int): String = stringResource(
    when (level) {
        1 -> R.string.mood_1
        2 -> R.string.mood_2
        3 -> R.string.mood_3
        4 -> R.string.mood_4
        else -> R.string.mood_5
    },
)

@Composable
private fun moodFactorLabel(f: MoodFactor): String = stringResource(
    when (f) {
        MoodFactor.SLEEP -> R.string.factor_sleep
        MoodFactor.WORK -> R.string.factor_work
        MoodFactor.FAMILY -> R.string.factor_family
        MoodFactor.FRIENDS -> R.string.factor_friends
        MoodFactor.HEALTH -> R.string.factor_health
        MoodFactor.SPORT -> R.string.factor_sport
        MoodFactor.WEATHER -> R.string.factor_weather
        MoodFactor.MONEY -> R.string.factor_money
        MoodFactor.FOOD -> R.string.factor_food
        MoodFactor.RELAX -> R.string.factor_relax
        MoodFactor.LOVE -> R.string.factor_love
        MoodFactor.STUDY -> R.string.factor_study
    },
)

/** Riga delle 5 facce: toccandone una si registra l'umore di oggi. */
@Composable
fun MoodFaces(selected: Int?, onPick: (Int) -> Unit, size: Int = 44) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        moodFaces.forEachIndexed { i, face ->
            val level = i + 1
            val label = moodLabel(level)
            Box(
                Modifier
                    .size((size + 12).dp)
                    .clip(CircleShape)
                    .background(if (selected == level) MoodAccent.copy(alpha = 0.25f) else Color.Transparent)
                    .clickable(onClickLabel = label) { onPick(level) }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) { Text(face, fontSize = size.sp * 0.62f) }
        }
    }
}

// ---------------- Card dell'umore ----------------

@Composable
fun MoodCard(today: Mood?, week: WeekRecap, onPick: (Int) -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    SectionCard(
        title = stringResource(R.string.mood_title),
        icon = Icons.Rounded.Mood,
        accent = MoodAccent,
        modifier = modifier,
        trailing = {
            IconButton(onClick = onOpen) { Icon(Icons.Rounded.Insights, contentDescription = stringResource(R.string.mood_recap)) }
        },
    ) {
        if (today == null) {
            Text(stringResource(R.string.mood_question), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(8.dp))
            MoodFaces(null, onPick)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(onClick = onOpen)) {
                Text(moodFaces[today.level - 1], fontSize = 34.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.mood_today, moodLabel(today.level)), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (today.factors.isNotEmpty()) {
                        Text(today.factors.joinToString("  ") { it.emoji }, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            WeekStrip(week)
        }
    }
}

/** Gli ultimi 7 giorni: una faccina (o un puntino) per giorno. */
@Composable
private fun WeekStrip(week: WeekRecap) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        week.days.forEach { (d, m) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(m?.let { moodFaces[it.level - 1] } ?: "·", fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------------- Pannello dell'umore: oggi + riepilogo settimanale ----------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MoodSheet(
    /** Il giorno di cui si segna l'umore: quello che si vede in 'Oggi' (`DashboardUiState.today`). */
    date: LocalDate,
    today: Mood?,
    week: WeekRecap,
    reminder: Boolean,
    reminderMinute: Int,
    onSave: (Mood) -> Unit,
    onReminder: (Boolean, Int) -> Unit,
    onHide: () -> Unit,
    onDismiss: () -> Unit,
    asPage: Boolean = false,
    /** Tutti i giorni segnati: nella scheda Umore si mostra anche il calendario del mese. */
    allMoods: Map<LocalDate, Mood> = emptyMap(),
) {
    // [date] è il giorno che si vede: prima qui `LocalDate.now()`, che a cavallo della mezzanotte salvava le scelte
    // fatte per ieri come umore di oggi. Chi apre il pannello lo lega al giorno con `key(date)` (capitolo 5).
    var level by rememberSaveable { mutableStateOf(today?.level) }
    var factors by rememberSaveable { mutableStateOf<List<String>>(today?.factors?.map { it.name } ?: emptyList()) }
    var note by rememberSaveable { mutableStateOf(today?.note ?: "") }
    fun save() { level?.let { onSave(Mood(date, it, note, factors.mapNotNull { n -> MoodFactor.entries.firstOrNull { f -> f.name == n } }.toSet())) } }
    // Come pagina la nota si salva da sola poco dopo l'ultima modifica.
    LaunchedEffect(note) { if (asPage && level != null) { delay(700); save() } }
    // Come pannello la nota si salvava solo chiudendolo o toccando faccina e motivi: legato al giorno (`key`), al giorno
    // nuovo il pannello si ricrea e la nota scritta per ieri andava persa. All'uscita si salva sul suo giorno ([date]).
    if (!asPage) DisposableEffect(Unit) { onDispose { save() } }
    SheetOrPage(asPage, { save(); onDismiss() }, rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).sheetPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(stringResource(R.string.mood_question), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            MoodFaces(level, { level = it; save() }, size = 48)
            AnimatedVisibility(level != null) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.mood_factors), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MoodFactor.entries.forEach { f ->
                            val on = f.name in factors
                            FilterChip(selected = on, onClick = { factors = if (on) factors - f.name else factors + f.name; save() }, label = { Text("${f.emoji} ${moodFactorLabel(f)}") })
                        }
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it.take(300) },
                        label = { Text(stringResource(R.string.mood_note)) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        minLines = 2,
                    )
                }
            }

            HorizontalDivider()
            Text(stringResource(R.string.mood_recap), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            WeekStrip(week)
            Recap(week)
            if (asPage) MoodMonth(allMoods)

            HorizontalDivider()
            SwitchRow(Icons.Rounded.NotificationsActive, R.string.mood_reminder, R.string.mood_reminder_desc, reminder) { onReminder(it, reminderMinute) }
            if (reminder) TimeButton(R.string.settings_reminder_time, reminderMinute / 60, reminderMinute % 60) { h, m -> onReminder(true, h * 60 + m) }
            Text(stringResource(R.string.health_private), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onHide(); onDismiss() }) { Text(stringResource(R.string.section_hide)) }
        }
    }
}

@Composable
private fun Recap(w: WeekRecap) {
    val names = MoodFactor.entries.associateWith { moodFactorLabel(it).lowercase(Locale.getDefault()) }
    val avg = w.average
    if (avg == null) {
        Text(stringResource(R.string.mood_recap_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Text(stringResource(R.string.mood_recap_avg, moodFaceFor(avg), oneDecimal(avg)), style = MaterialTheme.typography.bodyLarge)
    w.previousAverage?.let { prev ->
        val diff = avg - prev
        Text(
            stringResource(
                when {
                    diff > 0.3 -> R.string.mood_recap_better
                    diff < -0.3 -> R.string.mood_recap_worse
                    else -> R.string.mood_recap_same
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (w.goodFactors.isNotEmpty()) {
        Text(stringResource(R.string.mood_recap_good, w.goodFactors.joinToString(", ") { "${it.emoji} ${names[it]}" }), style = MaterialTheme.typography.bodyMedium)
    }
    if (w.badFactors.isNotEmpty()) {
        Text(stringResource(R.string.mood_recap_bad, w.badFactors.joinToString(", ") { "${it.emoji} ${names[it]}" }), style = MaterialTheme.typography.bodyMedium)
    }
    if (w.withMedicines != null && w.missedMedicines != null) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
            Text(
                stringResource(R.string.mood_recap_medicines, oneDecimal(w.withMedicines), oneDecimal(w.missedMedicines)),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}


// ---------------- Ciclo ----------------

@Composable
fun CycleCard(
    info: CycleInfo,
    onStart: () -> Unit,
    onEnd: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    /** Giornata di un'altra persona: niente «Sono iniziate / finite oggi», solo il calendario da guardare. */
    readOnly: Boolean = false,
    /** Riga del diario di oggi (solo nella giornata di un'altra persona che lo condivide). */
    diaryToday: String? = null,
) {
    val today = LocalToday.current
    SectionCard(
        title = stringResource(R.string.cycle_title),
        icon = Icons.Rounded.WaterDrop,
        accent = CycleAccent,
        modifier = modifier,
        trailing = {
            IconButton(onClick = onOpen) { Icon(Icons.Rounded.CalendarMonth, contentDescription = stringResource(R.string.cycle_calendar)) }
        },
    ) {
        val day = info.dayOfCycle
        val toNext = info.daysToNext(today)
        Text(
            when {
                day == null -> stringResource(R.string.cycle_empty)
                info.inPeriod -> stringResource(R.string.cycle_in_period, day)
                toNext != null && toNext < 0 -> pluralStringResource(R.plurals.cycle_late, -toNext, -toNext)
                toNext == 0 -> stringResource(R.string.cycle_expected_today)
                else -> (toNext ?: 0).let { n -> pluralStringResource(R.plurals.cycle_day, n, day, n) }
            },
            style = MaterialTheme.typography.bodyLarge,
        )
        val fs = info.fertileStart
        val fe = info.fertileEnd
        if (fs != null && fe != null && !today.isBefore(fs) && !today.isAfter(fe)) {
            Text(stringResource(R.string.cycle_fertile_now), style = MaterialTheme.typography.bodySmall, color = FertileColor)
        } else if (today in remember(info) { info.lutealDays(1) }) {
            Text(stringResource(R.string.cycle_luteal_now), style = MaterialTheme.typography.bodySmall, color = LutealColor)
        }
        diaryToday?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp)) }
        if (!readOnly) {
            Spacer(Modifier.height(8.dp))
            if (info.inPeriod) {
                OutlinedButton(onClick = onEnd) { Text(stringResource(R.string.cycle_end_today)) }
            } else {
                FilledTonalButton(onClick = onStart) { Text(stringResource(R.string.cycle_start_today)) }
            }
        }
    }
}

/** Calendario del ciclo: giorni registrati, previsti e finestra fertile stimata; toccando un giorno lo si modifica. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CycleSheet(
    info: CycleInfo,
    /** Diario del ciclo per giorno (23/11/2026). */
    days: Map<LocalDate, CycleDay>,
    onSavePeriod: (Period) -> Unit,
    onDeletePeriod: (Long) -> Unit,
    onSaveDay: (CycleDay) -> Unit,
    onHide: () -> Unit,
    onDismiss: () -> Unit,
    /** Apre il selettore del file da importare (il selettore sta nella schermata principale, l'esito nel ViewModel). */
    onImport: () -> Unit,
    /** Resoconto per il medico: mesi (0 = tutto), PDF o CSV, con rapporti; poi il selettore dove salvarlo. */
    onExport: (months: Int, pdf: Boolean, withIntimacy: Boolean) -> Unit,
    asPage: Boolean = false,
    /**
     * Messaggi dell'app (esito dell'importazione): da pannello, che è una finestra a parte e copre quelli di 'Oggi',
     * si mostrano anche qui, come nelle Impostazioni (revisione, punto 28). Nella scheda si vedono già.
     */
    snackbar: SnackbarHostState? = null,
    /**
     * Calendario di un'altra persona (Condivisione, 23/11/2026): solo da guardare, niente pulsanti né modifiche;
     * toccando un giorno se ne legge il diario. [peerDiary]: quanto del diario mostra quella persona (null = niente).
     */
    readOnly: Boolean = false,
    peerDiary: CycleDiaryShare? = null,
) {
    val today = LocalToday.current
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    // Fine mese con il calendario aperto: chi guardava il mese corrente passa al nuovo (scelta dell'utente del
    // 24/11/2026); un altro mese scelto resta.
    OnNewDay(today) { before, after -> month = Today.followingMonth(month, before, after) }
    var picked by remember { mutableStateOf<LocalDate?>(null) }
    var showExport by remember { mutableStateOf(false) }
    val logged = remember(info, today) { info.loggedDays(today) }
    val predicted = remember(info, logged) { info.predictedDays() - logged }
    val fertile = remember(info) { info.fertileDays() }
    val luteal = remember(info) { info.lutealDays() }
    SheetOrPage(asPage, onDismiss, rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
      Box {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).sheetPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.cycle_calendar), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            MonthSwitcher(month, { month = it }, MaterialTheme.typography.titleMedium)
            // Griglia lunedì → domenica
            WeekdayHeader(spacing = 0.dp)
            monthCells(month).chunked(7).forEach { week ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (0 until 7).forEach { i ->
                        val d = week.getOrNull(i)
                        val bg = when {
                            d == null -> Color.Transparent
                            d in logged -> CycleAccent
                            d in predicted -> CycleAccent.copy(alpha = 0.25f)
                            d in fertile -> FertileColor.copy(alpha = 0.22f)
                            d in luteal -> LutealColor.copy(alpha = 0.22f)
                            else -> Color.Transparent
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(CircleShape)
                                .background(bg)
                                .then(if (d == today) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                                .then(if (d != null) Modifier.clickable { picked = d } else Modifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (d != null) {
                                Text(
                                    "${d.dayOfMonth}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (d in logged) Color.White else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (d == info.ovulation) FontWeight.Bold else null,
                                )
                                // Puntino: c'è qualcosa nel diario di questo giorno.
                                if (d in days) {
                                    Box(
                                        Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = 5.dp)
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(if (d in logged) Color.White else CycleAccent),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // Quattro voci: vanno a capo sugli schermi stretti.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LegendItem(CycleAccent, stringResource(R.string.cycle_legend_logged))
                LegendItem(CycleAccent.copy(alpha = 0.25f), stringResource(R.string.cycle_legend_predicted))
                LegendItem(FertileColor.copy(alpha = 0.22f), stringResource(R.string.cycle_legend_fertile))
                LegendItem(LutealColor.copy(alpha = 0.22f), stringResource(R.string.cycle_legend_luteal))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Metric("${info.avgCycle}", stringResource(R.string.cycle_avg_length), stringResource(R.string.cycle_unit_days), Modifier.weight(1f))
                Metric("${info.avgPeriod}", stringResource(R.string.cycle_avg_period), stringResource(R.string.cycle_unit_days), Modifier.weight(1f))
                Metric(
                    info.nextStart?.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())) ?: "—",
                    stringResource(R.string.cycle_next),
                    stringResource(R.string.cycle_estimate),
                    Modifier.weight(1f),
                )
            }
            Text(stringResource(R.string.cycle_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          // Calendario di un'altra persona: niente riga sulla propria privacy, esportazione, importazione e «Nascondi».
          if (!readOnly) {
            Text(stringResource(R.string.health_private), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { showExport = true }) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.report_export))
            }
            OutlinedButton(onClick = onImport) {
                Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.cycle_import))
            }
            Text(stringResource(R.string.cycle_import_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onHide(); onDismiss() }) { Text(stringResource(R.string.section_hide)) }
          }
        }
        if (!asPage && snackbar != null) DismissibleSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
      }
    }

    if (showExport) {
        CycleExportDialog(
            onExport = { months, pdf, intimacy -> showExport = false; onExport(months, pdf, intimacy) },
            onDismiss = { showExport = false },
        )
    }

    picked?.let { d ->
        if (d.isAfter(today)) {
            // Giorno futuro: solo le stime, niente diario (come prima).
            AlertDialog(
                onDismissRequest = { picked = null },
                title = { Text(d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))) },
                text = { Text(stringResource(R.string.cycle_future_day)) },
                confirmButton = { TextButton(onClick = { picked = null }) { Text(stringResource(android.R.string.ok)) } },
            )
        } else if (readOnly) {
            // Diario di un'altra persona: si legge e basta.
            val res = LocalContext.current.resources
            val text = days[d]?.let { remember(it) { CycleReport.dayText(it, cycleReportLabels(res, d, d, CycleReport.Summary(0, null, null, null, null))) } }
            AlertDialog(
                onDismissRequest = { picked = null },
                title = { Text(d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))) },
                text = {
                    Text(
                        text ?: stringResource(
                            when {
                                peerDiary == null -> R.string.cycle_peer_diary_not_shared
                                peerDiary == CycleDiaryShare.TODAY && d != today -> R.string.cycle_peer_today_only
                                else -> R.string.cycle_peer_no_diary
                            },
                        ),
                    )
                },
                confirmButton = { TextButton(onClick = { picked = null }) { Text(stringResource(android.R.string.ok)) } },
            )
        } else {
            // Legato al giorno: aprendo un altro giorno il pannello riparte dai dati di quello.
            key(d) {
                CycleDaySheet(
                    date = d,
                    info = info,
                    initial = days[d] ?: CycleDay(d),
                    onSavePeriod = onSavePeriod,
                    onDeletePeriod = onDeletePeriod,
                    onSave = onSaveDay,
                    onDismiss = { picked = null },
                )
            }
        }
    }
}

/**
 * Diario di un giorno del ciclo (23/11/2026, disegno approvato dall'utente): in cima inizio, fine o eliminazione delle
 * mestruazioni (subito, come prima), poi flusso, sintomi con intensità, stato d'animo, temperatura, rapporti e nota,
 * che si salvano con «Salva».
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CycleDaySheet(
    date: LocalDate,
    info: CycleInfo,
    initial: CycleDay,
    onSavePeriod: (Period) -> Unit,
    onDeletePeriod: (Long) -> Unit,
    onSave: (CycleDay) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val close = sheetCloser(sheetState, onDismiss)
    var flow by remember { mutableIntStateOf(initial.flow) }
    var symptoms by remember { mutableStateOf(initial.symptoms) }
    var moods by remember { mutableStateOf(initial.moods) }
    var temperature by remember { mutableStateOf(initial.temperature?.let { formatTemperature(it) }.orEmpty()) }
    var temperatureError by remember { mutableStateOf(false) }
    var sex by remember { mutableIntStateOf(initial.sex) }
    var protectedSex by remember { mutableStateOf(initial.protectedSex) }
    var orgasm by remember { mutableStateOf(initial.orgasm) }
    var masturbation by remember { mutableStateOf(initial.masturbation) }
    var note by remember { mutableStateOf(initial.note) }
    val containing = info.periods.firstOrNull { p -> !date.isBefore(p.start) && !date.isAfter(p.end ?: p.start.plusDays(info.avgPeriod - 1L)) }
    val previous = info.periods.lastOrNull { !it.start.isAfter(date) }
    AppSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).sheetPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            previous?.let { p ->
                Text(
                    stringResource(R.string.cycle_day_of, ChronoUnit.DAYS.between(p.start, date).toInt() + 1),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Mestruazioni: le stesse azioni della finestra di prima, applicate subito.
            if (containing != null) {
                Text(stringResource(R.string.cycle_inside_period), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Sempre tutte e tre, allo stesso posto, spente quando non servono: il pannello resta aperto e, se
            // sparissero, un secondo tocco su «Inizio» finirebbe su «Fine», che prende il suo posto (revisione della
            // tappa 3).
            val canEnd = previous != null && ChronoUnit.DAYS.between(previous.start, date) < 12
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(
                    onClick = { onSavePeriod(Period(0, date, null)) },
                    enabled = containing == null,
                    label = { Text(stringResource(R.string.cycle_set_start)) },
                )
                AssistChip(
                    onClick = { previous?.let { onSavePeriod(it.copy(end = date)) } },
                    enabled = canEnd,
                    label = { Text(stringResource(R.string.cycle_set_end)) },
                )
                AssistChip(
                    onClick = { containing?.let { onDeletePeriod(it.id) } },
                    enabled = containing != null,
                    label = { Text(stringResource(R.string.cycle_delete)) },
                    colors = AssistChipDefaults.assistChipColors(labelColor = MaterialTheme.colorScheme.error),
                )
            }
            HorizontalDivider()
            CycleSectionTitle(stringResource(R.string.cycle_flow))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(R.string.cycle_flow_1, R.string.cycle_flow_2, R.string.cycle_flow_3, R.string.cycle_flow_4).forEachIndexed { i, res ->
                    val level = i + 1
                    FilterChip(selected = flow == level, onClick = { flow = if (flow == level) 0 else level }, label = { Text(stringResource(res)) })
                }
            }
            CycleSectionTitle(stringResource(R.string.cycle_symptoms))
            Text(stringResource(R.string.cycle_symptoms_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SymptomGroup.entries.forEach { group ->
                Text(stringResource(symptomGroupLabel(group)), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CycleSymptom.entries.filter { it.group == group }.forEach { s ->
                        val level = symptoms[s] ?: 0
                        // Ogni tocco alza l'intensità di uno; dopo ++++ il sintomo si toglie.
                        FilterChip(
                            selected = level > 0,
                            onClick = { symptoms = if (level >= 4) symptoms - s else symptoms + (s to level + 1) },
                            label = { Text(stringResource(symptomLabel(s)) + if (level > 0) " " + "+".repeat(level) else "") },
                        )
                    }
                }
            }
            CycleSectionTitle(stringResource(R.string.cycle_moods))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CycleMood.entries.forEach { m ->
                    val on = m in moods
                    FilterChip(selected = on, onClick = { moods = if (on) moods - m else moods + m }, label = { Text(stringResource(cycleMoodLabel(m))) })
                }
            }
            // Solo cifre e separatore: mai un numero letto da testo libero (metodo, «Testo scritto dall'utente trattato
            // come numero»). Una temperatura scritta male si segnala e non si salva il giorno finché non si corregge:
            // prima spariva senza avviso, cancellando anche quella importata (revisione della tappa 3).
            val badTemperature = temperature.isNotBlank() && parseTemperature(temperature) == null
            OutlinedTextField(
                value = temperature,
                onValueChange = { v -> temperature = v.temperatureChars(); temperatureError = false },
                label = { Text(stringResource(R.string.cycle_temperature)) },
                singleLine = true,
                isError = temperatureError && badTemperature,
                supportingText = if (temperatureError && badTemperature) {
                    { Text(stringResource(R.string.cycle_temperature_invalid)) }
                } else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                // Tutta la larghezza: «Temperatura del corpo (°C)» (giro 15, 27/11/2026) in 220 dp rischiava di tagliarsi.
                modifier = Modifier.fillMaxWidth(),
            )
            CycleSectionTitle(stringResource(R.string.cycle_sex))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.cycle_sex_times), modifier = Modifier.weight(1f))
                IconButton(onClick = { sex = (sex - 1).coerceAtLeast(0) }) {
                    Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.cycle_sex_less))
                }
                Text("$sex", style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { sex = (sex + 1).coerceAtMost(20) }) {
                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.cycle_sex_more))
                }
            }
            if (sex > 0) {
                YesNoRow(stringResource(R.string.cycle_sex_protected), protectedSex) { protectedSex = it }
                YesNoRow(stringResource(R.string.cycle_sex_orgasm), orgasm) { orgasm = it }
            }
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Checkbox) { masturbation = !masturbation },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = masturbation, onCheckedChange = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.cycle_masturbation))
            }
            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(500) },
                label = { Text(stringResource(R.string.cycle_note)) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text(stringResource(android.R.string.cancel)) }
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    if (temperature.isNotBlank() && parseTemperature(temperature) == null) {
                        temperatureError = true
                        return@Button
                    }
                    onSave(
                        CycleDay(
                            date = date,
                            flow = flow,
                            symptoms = symptoms,
                            moods = moods,
                            temperature = parseTemperature(temperature),
                            sex = sex,
                            // Senza rapporti, profilattico e orgasmo non hanno senso: non si salvano.
                            protectedSex = if (sex > 0) protectedSex else null,
                            orgasm = if (sex > 0) orgasm else null,
                            masturbation = masturbation,
                            note = note,
                        ),
                    )
                    close()
                }) { Text(stringResource(R.string.cycle_save)) }
            }
        }
    }
}

@Composable
private fun CycleSectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
}

/** Sì / No con la possibilità di non dire niente (toccando di nuovo quello scelto). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun YesNoRow(label: String, value: Boolean?, onChange: (Boolean?) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, modifier = Modifier.width(110.dp))
        FilterChip(selected = value == true, onClick = { onChange(if (value == true) null else true) }, label = { Text(stringResource(R.string.cycle_yes)) })
        FilterChip(selected = value == false, onClick = { onChange(if (value == false) null else false) }, label = { Text(stringResource(R.string.cycle_no)) })
    }
}

private fun symptomGroupLabel(g: SymptomGroup): Int = when (g) {
    SymptomGroup.BODY -> R.string.cycle_group_body
    SymptomGroup.MIND -> R.string.cycle_group_mind
    SymptomGroup.MUCUS -> R.string.cycle_group_mucus
}

internal fun symptomLabel(s: CycleSymptom): Int = when (s) {
    CycleSymptom.CRAMPS -> R.string.cycle_sym_cramps
    CycleSymptom.ACNE -> R.string.cycle_sym_acne
    CycleSymptom.ANXIETY -> R.string.cycle_sym_anxiety
    CycleSymptom.CONSTIPATION -> R.string.cycle_sym_constipation
    CycleSymptom.BACKACHE -> R.string.cycle_sym_backache
    CycleSymptom.BODY_ACHE -> R.string.cycle_sym_body_ache
    CycleSymptom.TENDER_BREASTS -> R.string.cycle_sym_tender_breasts
    CycleSymptom.BREAST_PAIN -> R.string.cycle_sym_breast_pain
    CycleSymptom.CHILLS -> R.string.cycle_sym_chills
    CycleSymptom.CONFUSION -> R.string.cycle_sym_confusion
    CycleSymptom.SPASMS -> R.string.cycle_sym_spasms
    CycleSymptom.RESTLESSNESS -> R.string.cycle_sym_restlessness
    CycleSymptom.DIARRHEA -> R.string.cycle_sym_diarrhea
    CycleSymptom.DIZZINESS -> R.string.cycle_sym_dizziness
    CycleSymptom.FATIGUE -> R.string.cycle_sym_fatigue
    CycleSymptom.BLOATING -> R.string.cycle_sym_bloating
    CycleSymptom.HEADACHE -> R.string.cycle_sym_headache
    CycleSymptom.INSOMNIA -> R.string.cycle_sym_insomnia
    CycleSymptom.IRRITABILITY -> R.string.cycle_sym_irritability
    CycleSymptom.ITCHING -> R.string.cycle_sym_itching
    CycleSymptom.MOOD_SWINGS -> R.string.cycle_sym_mood_swings
    CycleSymptom.MUSCLE_PAIN -> R.string.cycle_sym_muscle_pain
    CycleSymptom.STIFF_NECK -> R.string.cycle_sym_stiff_neck
    CycleSymptom.TYPICAL -> R.string.cycle_sym_typical
    CycleSymptom.NAUSEA -> R.string.cycle_sym_nausea
    CycleSymptom.SHOULDER_PAIN -> R.string.cycle_sym_shoulder_pain
    CycleSymptom.TENSION -> R.string.cycle_sym_tension
    CycleSymptom.POOR_CONCENTRATION -> R.string.cycle_sym_poor_concentration
    CycleSymptom.PELVIC_PAIN -> R.string.cycle_sym_pelvic_pain
    CycleSymptom.LOWER_BACK_PAIN -> R.string.cycle_sym_lower_back_pain
    CycleSymptom.MUCUS_DRY -> R.string.cycle_sym_mucus_dry
    CycleSymptom.MUCUS_STICKY -> R.string.cycle_sym_mucus_sticky
    CycleSymptom.MUCUS_CREAMY -> R.string.cycle_sym_mucus_creamy
    CycleSymptom.MUCUS_WATERY -> R.string.cycle_sym_mucus_watery
    CycleSymptom.MUCUS_EGG_WHITE -> R.string.cycle_sym_mucus_egg_white
}

internal fun cycleMoodLabel(m: CycleMood): Int = when (m) {
    CycleMood.ANGRY -> R.string.cycle_mood_angry
    CycleMood.ANXIOUS -> R.string.cycle_mood_anxious
    CycleMood.MELANCHOLIC -> R.string.cycle_mood_melancholic
    CycleMood.DEPRESSED -> R.string.cycle_mood_depressed
    CycleMood.EXHAUSTED -> R.string.cycle_mood_exhausted
    CycleMood.SAD -> R.string.cycle_mood_sad
    CycleMood.IN_LOVE -> R.string.cycle_mood_in_love
    CycleMood.HAPPY -> R.string.cycle_mood_happy
    CycleMood.DAZED -> R.string.cycle_mood_dazed
    CycleMood.SLEEPY -> R.string.cycle_mood_sleepy
}

/**
 * Resoconto del ciclo per il medico (23/11/2026), come quello delle Medicine: periodo, PDF o CSV. Rapporti e
 * masturbazione entrano solo se l'utente lo sceglie (spenti di base: il resoconto si dà ad altri).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CycleExportDialog(onExport: (months: Int, pdf: Boolean, withIntimacy: Boolean) -> Unit, onDismiss: () -> Unit) {
    var months by rememberSaveable { mutableIntStateOf(12) }
    var intimacy by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.report_export)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.cycle_report_desc), style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(6, 12, 0).forEach { m ->
                        FilterChip(
                            selected = months == m,
                            onClick = { months = m },
                            label = { Text(if (m == 0) stringResource(R.string.report_all) else pluralStringResource(R.plurals.cycle_report_months, m, m)) },
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Checkbox) { intimacy = !intimacy },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = intimacy, onCheckedChange = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.cycle_report_intimacy))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onExport(months, true, intimacy) }) { Text("PDF") } },
        dismissButton = { TextButton(onClick = { onExport(months, false, intimacy) }) { Text(stringResource(R.string.report_csv)) } },
    )
}

/** Anteprima dell'importazione del ciclo: cosa c'è nel file e cosa si aggiunge, prima di salvare. */
@Composable
fun CycleImportDialog(plan: CycleImportPlan, onImport: () -> Unit, onDismiss: () -> Unit) {
    val fmt = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cycle_import_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (plan.first != null && plan.last != null) {
                    Text(stringResource(R.string.cycle_import_in_file, plan.first.format(fmt), plan.last.format(fmt)))
                }
                Text("• " + stringResource(R.string.cycle_import_periods, plan.periodsInFile))
                Text("• " + stringResource(R.string.cycle_import_days, plan.daysInFile))
                Spacer(Modifier.height(4.dp))
                if (plan.isEmpty) {
                    Text(stringResource(R.string.cycle_import_nothing), fontWeight = FontWeight.SemiBold)
                } else {
                    Text(stringResource(R.string.cycle_import_to_add), fontWeight = FontWeight.SemiBold)
                    Text("• " + stringResource(R.string.cycle_import_periods, plan.periods.size))
                    Text("• " + stringResource(R.string.cycle_import_days, plan.days.size))
                    Text(stringResource(R.string.cycle_import_keep), style = MaterialTheme.typography.bodySmall)
                }
                if (plan.unknownItems > 0) {
                    Text(
                        stringResource(R.string.cycle_import_unknown, plan.unknownItems),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (plan.isEmpty) TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) }
            else TextButton(onClick = onImport) { Text(stringResource(R.string.cycle_import_confirm)) }
        },
        dismissButton = {
            if (!plan.isEmpty) TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

/** Calendario del mese con la faccina di ogni giorno segnato (si scorre tra i mesi); toccando un giorno se ne vede la nota. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoodMonth(moods: Map<LocalDate, Mood>) {
    val today = LocalToday.current
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var shown by remember { mutableStateOf<Mood?>(null) }
    shown?.let { m ->
        AlertDialog(
            onDismissRequest = { shown = null },
            title = { Text(m.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${moodFaces[m.level - 1]}  ${moodLabel(m.level)}", style = MaterialTheme.typography.titleMedium)
                    if (m.factors.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            m.factors.sortedBy { it.ordinal }.forEach { f -> AssistChip(onClick = {}, label = { Text("${f.emoji} ${moodFactorLabel(f)}") }) }
                        }
                    }
                    Text(
                        m.note.ifBlank { stringResource(R.string.mood_day_no_note) },
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (m.note.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { shown = null }) { Text(stringResource(R.string.fab_close)) } },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        MonthSwitcher(
            month,
            { month = it },
            MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            canGoNext = month.isBefore(YearMonth.from(today)),
        )
        WeekdayHeader(spacing = 0.dp)
        monthCells(month).chunked(7).forEach { week ->
            Row {
                (0 until 7).forEach { i ->
                    val d = week.getOrNull(i)
                    val m = d?.let { moods[it] }
                    Column(
                        Modifier.weight(1f).clip(MaterialTheme.shapes.small)
                            .then(if (m != null) Modifier.clickable(role = Role.Button) { shown = m } else Modifier)
                            .padding(vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (d != null) {
                            Text("${d.dayOfMonth}", style = MaterialTheme.typography.labelSmall,
                                color = if (d == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (d == today) FontWeight.Bold else null)
                            Text(moods[d]?.let { moodFaces[it.level - 1] } ?: "·", fontSize = 18.sp)
                        }
                    }
                }
            }
        }
    }
}

/** Riga "‹ Novembre 2026 ›" dei calendari del mese. */
@Composable
private fun MonthSwitcher(
    month: YearMonth,
    onChange: (YearMonth) -> Unit,
    titleStyle: ComposeTextStyle,
    fontWeight: FontWeight? = null,
    canGoNext: Boolean = true,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onChange(month.minusMonths(1)) }) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = stringResource(R.string.money_prev_month))
        }
        Text(
            monthLabel(month),
            style = titleStyle,
            fontWeight = fontWeight,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { onChange(month.plusMonths(1)) }, enabled = canGoNext) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = stringResource(R.string.money_next_month))
        }
    }
}

/** Media con una cifra decimale ("3,4"). */
private fun oneDecimal(v: Double): String = String.format(Locale.getDefault(), "%.1f", v)