package it.daybriefing.app.dashboard.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.AppTab
import it.daybriefing.app.dashboard.DashboardUiState
import it.daybriefing.app.dashboard.DashboardViewModel
import it.daybriefing.app.dashboard.components.LocalToday
import it.daybriefing.app.dashboard.components.OnNewDay
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.model.enumOrNull
import it.daybriefing.app.dashboard.components.longDayLabel
import it.daybriefing.app.dashboard.components.monthLabel
import it.daybriefing.app.data.agenda.Agenda
import it.daybriefing.app.data.agenda.AgendaDay
import it.daybriefing.app.data.agenda.AgendaInputs
import it.daybriefing.app.data.agenda.AgendaKind
import it.daybriefing.app.data.agenda.CycleMark
import it.daybriefing.app.data.health.moodFaces
import it.daybriefing.app.data.medicines.MedicineStats
import it.daybriefing.app.model.Birthday
import it.daybriefing.app.themes.ColorPicker
import it.daybriefing.app.ui.theme.StatusColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * Calendario unico: in un mese tutto insieme (scadenze, compleanni, cose da fare, medicine prese, abitudini,
 * umore e ciclo). Toccando un giorno si vede cosa contiene; toccando una voce si apre dove si modifica.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarTab(state: DashboardUiState, vm: DashboardViewModel, a: SectionTabActions) {
    val today = state.today
    var monthText by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    val month = YearMonth.parse(monthText)
    var selectedDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    val selected = LocalDate.ofEpochDay(selectedDay)
    var hidden by rememberSaveable { mutableStateOf(listOf<String>()) }
    // Cambiando mese si seleziona oggi (se è il mese corrente) o il primo giorno.
    fun goTo(m: YearMonth) {
        monthText = m.toString()
        selectedDay = (if (m == YearMonth.from(today)) today else m.atDay(1)).toEpochDay()
    }
    // Mezzanotte con la scheda aperta, o ritorno il giorno dopo: chi guardava oggi passa al giorno nuovo, anche a
    // fine mese; un altro giorno scelto resta (scelta dell'utente del 24/11/2026).
    OnNewDay(today) { before, after -> if (selectedDay == before.toEpochDay()) goTo(YearMonth.from(after)) }
    val kinds = AgendaKind.entries.filter { it.name !in hidden }.toSet()

    // Dati che il cruscotto non ha già: compleanni di tutto l'anno, cose da fare del mese, giorni delle medicine.
    val birthdays by produceState(emptyList<Birthday>(), state.birthdaysEnabled, state.importedBirthdays) { value = vm.birthdaysAhead(366) }
    val todos by remember(monthText) { vm.todosBetween(month.atDay(1), month.atEndOfMonth()) }.collectAsState(initial = emptyList())
    val doseDays by produceState(emptyMap(), state.medicineHistory, state.intakes, today) {
        value = withContext(Dispatchers.Default) { MedicineStats.compute(state.medicineHistory, state.intakes, today).days }
    }
    // Abitudini del mese mostrato fino a oggi (come le dosi), anche quelle eliminate. Prima venivano dalle statistiche
    // dello Storico, che coprono 56 giorni: nei mesi più vecchi c'erano le dosi ma non le abitudini.
    val habitDays by remember(monthText, today) {
        vm.habitDaysBetween(month.atDay(1), minOf(month.atEndOfMonth(), today))
    }.collectAsState(initial = emptyMap())
    val shopping by vm.shoppingLists.collectAsState(initial = emptyList())
    val custom by vm.calendarColors.collectAsState(initial = emptyMap())
    val colors = remember(custom) { AgendaKind.entries.associateWith { Color(custom[it] ?: it.defaultColor) } }
    var showColors by rememberSaveable { mutableStateOf(false) }
    val days = remember(monthText, state.deadlines, state.deadlineArchive, birthdays, todos, shopping, state.moods, state.cycle, doseDays, habitDays, kinds, state.health, today) {
        Agenda.month(
            month,
            AgendaInputs(
                deadlines = state.deadlines,
                done = state.deadlineArchive,
                birthdays = birthdays,
                todos = todos,
                moods = if (state.health.mood) state.moods else null,
                cycle = if (state.health.cycle) state.cycle else null,
                doseDays = doseDays,
                habitDays = habitDays,
                shopping = shopping,
            ),
            today,
            kinds,
        )
    }
    val available = AgendaKind.entries.filter { k ->
        (k != AgendaKind.MOOD || state.health.mood) && (k != AgendaKind.CYCLE || state.health.cycle) &&
            (k != AgendaKind.MEDICINES || state.medicines.isNotEmpty()) && (k != AgendaKind.HABITS || state.taskDefs.isNotEmpty())
    }

    val lines = days[selected]?.let { dayLines(it, today, colors) }.orEmpty()

    if (showColors) CalendarColorsDialog(colors, custom, onChange = vm::setCalendarColor, onReset = vm::resetCalendarColors) { showColors = false }

    LazyColumn(
        Modifier.fillMaxSize().widthIn(max = 680.dp),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 32.dp),
    ) {
        item(key = "head") {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { goTo(month.minusMonths(1)) }) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = stringResource(R.string.cal_prev))
                }
                Text(
                    monthLabel(month),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { goTo(month.plusMonths(1)) }) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = stringResource(R.string.cal_next))
                }
            }
            if (month != YearMonth.from(today) || selected != today) {
                TextButton(
                    onClick = { goTo(YearMonth.from(today)) },
                    modifier = Modifier.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally),
                ) { Text(stringResource(R.string.cal_go_today)) }
            }
        }
        item(key = "grid") {
            MonthGrid(month, days, today, selected, colors) { d -> selectedDay = d.toEpochDay() }
        }
        item(key = "filters") {
            FlowRow(
                Modifier.padding(top = 12.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                available.forEach { k ->
                    val on = k in kinds
                    FilterChip(
                        selected = on,
                        onClick = { hidden = if (on) hidden + k.name else hidden - k.name },
                        label = { Text(stringResource(kindLabel(k))) },
                        leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(colors.getValue(k))) },
                    )
                }
                AssistChip(
                    onClick = { showColors = true },
                    label = { Text(stringResource(R.string.cal_colors)) },
                    leadingIcon = { Icon(Icons.Rounded.Palette, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }
        }
        item(key = "dayTitle") {
            Text(
                longDayLabel(selected),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 12.dp, bottom = 6.dp, start = 4.dp),
            )
        }
        if (lines.isEmpty()) item(key = "empty") {
            Text(
                stringResource(R.string.cal_empty_day),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(4.dp),
            )
        }
        items(lines, key = { it.key }) { line ->
            DayLineRow(line) {
                when (val t = line.target) {
                    is LineTarget.Deadline -> a.onOpenDeadline(t.d)
                    is LineTarget.Todo -> a.onEditTodo(t.t)
                    is LineTarget.Tab -> a.onOpenTab(t.tab)
                    is LineTarget.Shopping -> a.onOpenShoppingList(t.listId)
                    null -> Unit
                }
            }
        }
    }
}

private sealed interface LineTarget {
    data class Deadline(val d: it.daybriefing.app.model.Deadline) : LineTarget
    data class Todo(val t: it.daybriefing.app.model.Todo) : LineTarget
    data class Tab(val tab: AppTab) : LineTarget
    data class Shopping(val listId: Long) : LineTarget
}

private data class DayLine(val key: String, val icon: ImageVector, val color: Color, val text: String, val done: Boolean = false, val target: LineTarget? = null)

@Composable
private fun dayLines(d: AgendaDay, today: LocalDate, colors: Map<AgendaKind, Color>): List<DayLine> {
    val out = mutableListOf<DayLine>()
    d.birthdays.forEach { b ->
        val age = b.year?.let { d.date.year - it }
        out += DayLine(
            "b${b.listKey}", Icons.Rounded.Cake, colors.getValue(AgendaKind.BIRTHDAYS),
            if (age != null && age > 0) stringResource(R.string.cal_birthday_age, b.name, age) else stringResource(R.string.cal_birthday, b.name),
        )
    }
    d.deadlines.forEach { dl ->
        val overdue = d.date.isBefore(today)
        out += DayLine("d${dl.id}${d.date}", Icons.Rounded.Event, if (overdue) StatusColors.AlertRed else colors.getValue(AgendaKind.DEADLINES), dl.title, target = LineTarget.Deadline(dl))
    }
    d.doneDeadlines.forEach { dd ->
        out += DayLine("dd${dd.id}", Icons.Rounded.EventAvailable, StatusColors.Success, stringResource(R.string.cal_deadline_done, dd.title), done = true)
    }
    d.todos.forEach { t ->
        val time = t.time?.let { " · " + hhmm(it) }.orEmpty()
        // Fatta in un giorno passato: il pannello di modifica non la trova (cerca tra quelle di oggi e future) e si
        // chiudeva subito, quindi niente freccia (scelta dell'utente del 18/11/2026), come le scadenze fatte.
        val opens = !(t.done && d.date.isBefore(today))
        out += DayLine("t${t.id}", if (t.done) Icons.Rounded.TaskAlt else Icons.Rounded.RadioButtonUnchecked, colors.getValue(AgendaKind.TODOS), t.title + time, done = t.done, target = if (opens) LineTarget.Todo(t) else null)
    }
    d.shopping.forEach { l ->
        val name = l.name.ifBlank { stringResource(R.string.shop_title) }
        val text = if (l.completed) stringResource(R.string.cal_shopping_done, name)
        else name + (if (l.items.isEmpty()) "" else " · ${l.boughtCount}/${l.items.size}")
        out += DayLine("s${l.id}", Icons.Rounded.ShoppingCart, colors.getValue(AgendaKind.TODOS), text, done = l.completed, target = LineTarget.Shopping(l.id))
    }
    d.doses?.takeIf { it.scheduled > 0 }?.let { dd ->
        val color = when {
            dd.complete -> StatusColors.Success
            dd.taken > 0 -> StatusColors.Warning
            d.date.isBefore(today) -> StatusColors.AlertRed
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        out += DayLine("doses", Icons.Rounded.Medication, color, pluralStringResource(R.plurals.cal_doses, dd.scheduled, dd.taken, dd.scheduled), target = LineTarget.Tab(AppTab.MEDICINES))
    }
    d.habits?.takeIf { it.scheduled > 0 }?.let { h ->
        // Quali abitudini, anche quelle eliminate dopo: ✓ fatta, ✗ saltata (○ = oggi o più avanti, non ancora fatta).
        val missed = if (d.date.isBefore(today)) "✗" else "○"
        val names = h.doneTitles.map { "✓ $it" } + h.notDoneTitles.map { "$missed $it" }
        out += DayLine(
            "habits", Icons.Rounded.Checklist, colors.getValue(AgendaKind.HABITS),
            (listOf(pluralStringResource(R.plurals.cal_habits, h.scheduled, h.done, h.scheduled)) + names).joinToString("\n"),
            target = LineTarget.Tab(AppTab.TASKS),
        )
    }
    d.mood?.let { m ->
        val face = moodFaces.getOrElse(m.level - 1) { "🙂" }
        out += DayLine("mood", Icons.Rounded.Mood, colors.getValue(AgendaKind.MOOD), "$face  " + (m.note.ifBlank { stringResource(R.string.mood_title) }), target = LineTarget.Tab(AppTab.MOOD))
    }
    val cycle = colors.getValue(AgendaKind.CYCLE)
    val cycleLine = when (d.cycle) {
        CycleMark.PERIOD -> Triple(Icons.Rounded.WaterDrop, cycle, R.string.cal_period)
        CycleMark.PREDICTED -> Triple(Icons.Rounded.WaterDrop, cycle.copy(alpha = 0.6f), R.string.cal_period_predicted)
        CycleMark.FERTILE -> Triple(Icons.Rounded.Spa, MaterialTheme.colorScheme.tertiary, R.string.cal_fertile)
        CycleMark.NONE -> null
    }
    cycleLine?.let { (icon, color, text) -> out += DayLine("cycle", icon, color, stringResource(text), target = LineTarget.Tab(AppTab.CYCLE)) }
    return out
}

@Composable
private fun DayLineRow(line: DayLine, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .then(if (line.target != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(line.icon, contentDescription = null, tint = line.color, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                line.text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (line.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (line.target != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MonthGrid(month: YearMonth, days: Map<LocalDate, AgendaDay>, today: LocalDate, selected: LocalDate, colors: Map<AgendaKind, Color>, onSelect: (LocalDate) -> Unit) {
    val locale = Locale.getDefault()
    val firstDow = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    val weekdays = remember(firstDow) { (0 until 7).map { firstDow.plus(it.toLong()) } }
    val first = month.atDay(1)
    val lead = ((first.dayOfWeek.value - firstDow.value) + 7) % 7
    val cells: List<LocalDate?> = List(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
    Column {
        Row(Modifier.fillMaxWidth()) {
            weekdays.forEach { dow: DayOfWeek ->
                Text(
                    dow.getDisplayName(TextStyle.SHORT, locale).take(3),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                (0 until 7).forEach { i ->
                    val date = week.getOrNull(i)
                    Box(Modifier.weight(1f).padding(2.dp)) {
                        if (date != null) DayCell(date, days[date], date == today, date == selected, colors) { onSelect(date) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(date: LocalDate, day: AgendaDay?, isToday: Boolean, isSelected: Boolean, colors: Map<AgendaKind, Color>, onClick: () -> Unit) {
    val period = day?.cycle
    val cycle = colors.getValue(AgendaKind.CYCLE)
    val bg = when {
        isSelected -> MaterialTheme.colorScheme.primaryContainer
        period == CycleMark.PERIOD -> cycle.copy(alpha = 0.30f)
        period == CycleMark.PREDICTED -> cycle.copy(alpha = 0.13f)
        period == CycleMark.FERTILE -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f)
        else -> Color.Transparent
    }
    // Il ciclo resta riconoscibile anche sul giorno selezionato o di oggi: una lineetta in basso.
    val cycleBar = when (period) {
        CycleMark.PERIOD -> cycle
        CycleMark.PREDICTED -> cycle.copy(alpha = 0.5f)
        CycleMark.FERTILE -> MaterialTheme.colorScheme.tertiary
        CycleMark.NONE, null -> null
    }
    // Ogni categoria ha il suo colore; per le medicine il pallino è pieno se tutte le dosi sono state prese,
    // tenue se ne manca qualcuna.
    val today = LocalToday.current
    val dots = buildList {
        day ?: return@buildList
        if (day.deadlines.isNotEmpty()) add(colors.getValue(AgendaKind.DEADLINES))
        if (day.birthdays.isNotEmpty()) add(colors.getValue(AgendaKind.BIRTHDAYS))
        if (day.todos.isNotEmpty() || day.shopping.isNotEmpty()) add(colors.getValue(AgendaKind.TODOS))
        day.doses?.takeIf { it.scheduled > 0 && !date.isAfter(today) }?.let { dd ->
            val c = colors.getValue(AgendaKind.MEDICINES)
            add(if (dd.complete) c else c.copy(alpha = 0.4f))
        }
        day.habits?.takeIf { it.scheduled > 0 && it.done > 0 }?.let { add(colors.getValue(AgendaKind.HABITS)) }
    }
    val desc = date.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault()))
    Column(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(MaterialTheme.shapes.small)
            .background(bg)
            .then(if (isToday) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = desc },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(
                date.dayOfMonth.toString(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.align(Alignment.Center),
            )
            day?.mood?.let { m ->
                Text(moodFaces.getOrElse(m.level - 1) { "" }, fontSize = 9.sp, modifier = Modifier.align(Alignment.TopEnd).padding(end = 2.dp))
            }
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(bottom = if (cycleBar != null) 3.dp else 6.dp)) {
            dots.take(5).forEach { c -> Box(Modifier.size(5.dp).clip(CircleShape).background(c)) }
        }
        cycleBar?.let { c -> Box(Modifier.padding(bottom = 3.dp).width(18.dp).height(3.dp).clip(CircleShape).background(c)) }
    }
}

private fun kindLabel(k: AgendaKind): Int = when (k) {
    AgendaKind.DEADLINES -> R.string.deadlines_title
    AgendaKind.BIRTHDAYS -> R.string.cal_kind_birthdays
    AgendaKind.TODOS -> R.string.cal_kind_todos
    AgendaKind.MEDICINES -> R.string.medicines_title
    AgendaKind.HABITS -> R.string.cal_kind_habits
    AgendaKind.MOOD -> R.string.mood_title
    AgendaKind.CYCLE -> R.string.cycle_title
}

/** Colori delle categorie: tocco su una categoria → tavolozza; "Colori di base" rimette tutto com'era. */
@Composable
private fun CalendarColorsDialog(
    colors: Map<AgendaKind, Color>,
    custom: Map<AgendaKind, Int>,
    onChange: (AgendaKind, Int?) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val kind = enumOrNull<AgendaKind>(editing)
    // Il colore si prova qui e si salva uscendo dalla tavolozza (non a ogni movimento dei cursori).
    var draft by rememberSaveable { mutableStateOf<Int?>(null) }
    fun commit() {
        val k = kind ?: return
        draft?.let { c -> onChange(k, if (c == k.defaultColor) null else c) }
        draft = null
        editing = null
    }
    AlertDialog(
        onDismissRequest = { commit(); onDismiss() },
        icon = { Icon(Icons.Rounded.Palette, contentDescription = null) },
        title = { Text(stringResource(if (kind != null) kindLabel(kind) else R.string.cal_colors)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (kind != null) {
                    ColorPicker(draft ?: custom[kind] ?: kind.defaultColor) { c -> draft = c }
                    TextButton(onClick = { draft = kind.defaultColor }) { Text(stringResource(R.string.cal_colors_default_one)) }
                } else AgendaKind.entries.forEach { k ->
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                            .clickable(role = Role.Button) { editing = k.name }
                            .padding(horizontal = 4.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(24.dp).clip(CircleShape).background(colors.getValue(k)))
                        Spacer(Modifier.width(14.dp))
                        Text(stringResource(kindLabel(k)), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {
            if (kind != null) TextButton(onClick = { commit() }) { Text(stringResource(R.string.cal_colors_done)) }
            else TextButton(onClick = onDismiss) { Text(stringResource(R.string.cal_colors_done)) }
        },
        dismissButton = {
            if (kind != null) TextButton(onClick = { draft = null; editing = null }) { Text(stringResource(android.R.string.cancel)) }
            else if (custom.isNotEmpty()) TextButton(onClick = onReset) { Text(stringResource(R.string.cal_colors_reset)) }
        },
    )
}
