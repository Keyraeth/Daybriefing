package it.daybriefing.app.dashboard.tabs

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.AppTab
import it.daybriefing.app.dashboard.DashboardUiState
import it.daybriefing.app.dashboard.DashboardViewModel
import it.daybriefing.app.health.HealthViewModel
import it.daybriefing.app.dashboard.components.*
import it.daybriefing.app.deadlines.BirthdayRow
import it.daybriefing.app.deadlines.DeadlineArchiveSheet
import it.daybriefing.app.deadlines.DeadlineRow
import it.daybriefing.app.health.CycleSheet
import it.daybriefing.app.health.MedicineAccent
import it.daybriefing.app.health.MedicineHistorySheet
import it.daybriefing.app.health.MedicinesCard
import it.daybriefing.app.health.MoodSheet
import it.daybriefing.app.health.therapyProgress
import it.daybriefing.app.model.Birthday
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.model.NewsItem
import it.daybriefing.app.model.NewsSourceType
import it.daybriefing.app.model.Todo
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.news.NewsTab
import it.daybriefing.app.tasks.TaskHistorySheet
import it.daybriefing.app.tasks.TasksCard
import it.daybriefing.app.ui.theme.StatusColors
import it.daybriefing.app.weather.WeatherTab
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

/** Cosa le schede delle sezioni chiedono alla schermata principale (che ha i pannelli di modifica). */
class SectionTabActions(
    val onAddCity: () -> Unit,
    val onOpenDeadline: (Deadline) -> Unit,
    val onAddDeadline: () -> Unit,
    val onOpenMedicine: (Medicine) -> Unit,
    val onAddMedicine: () -> Unit,
    val onEditTask: (Long) -> Unit,
    val onAddTask: () -> Unit,
    val onEditTodo: (Todo) -> Unit,
    val onAddTodo: () -> Unit,
    val onOpenArticle: (NewsItem) -> Unit,
    val onFollow: (NewsSourceType) -> Unit,
    val onManageSources: () -> Unit,
    val onRequestNotifications: () -> Unit,
    /** Apre il selettore del file del ciclo da importare. */
    val onImportCycle: () -> Unit,
    /** Resoconto del ciclo per il medico (mesi, PDF o CSV, con rapporti). */
    val onExportCycle: (months: Int, pdf: Boolean, withIntimacy: Boolean) -> Unit,
    /** Torna a Oggi (es. dopo aver nascosto la sezione). */
    val onLeave: () -> Unit,
    /** Apre un'altra scheda (es. dal calendario alle medicine). */
    val onOpenTab: (AppTab) -> Unit = {},
    /** Apre i siti consigliati per argomento. */
    val onSuggestedSites: () -> Unit = {},
    /** Apre una lista della spesa (dal calendario). */
    val onOpenShoppingList: (Long) -> Unit = {},
)

/** La scheda dettagliata di una sezione, sotto l'intestazione e sopra l'eventuale barra in basso. */
@Composable
fun SectionTab(tab: AppTab, padding: PaddingValues, state: DashboardUiState, vm: DashboardViewModel, health: HealthViewModel, now: LocalTime, a: SectionTabActions) {
    Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())) {
        when (tab) {
            AppTab.WEATHER -> WeatherTab(
                weather = state.weather,
                offline = state.offline,
                focusCityId = vm.weatherFocus.collectAsState().value,
                onFocusUsed = { vm.weatherFocus.value = null },
                loadDetail = vm::weatherDetail,
                onAddCity = a.onAddCity,
                onRemoveCity = vm::removeCity,
                onRefresh = vm::refreshWeather,
                loadAir = vm::airQuality,
                extras = state.weatherExtras,
                events = state.eventWeather,
                onAllergies = vm::setAllergies,
                onRainAlert = { on -> vm.setRainAlert(on); if (on) a.onRequestNotifications() },
                onEventWeather = vm::setEventWeather,
            )
            AppTab.CALENDAR -> CalendarTab(state, vm, a)
            AppTab.MONTH -> MonthTab()
            AppTab.DEADLINES -> DeadlinesTab(state, vm, a)
            AppTab.MEDICINES -> MedicinesTab(state, vm, health, now, a)
            AppTab.TASKS -> TasksTab(state, vm, a)
            AppTab.NEWS -> NewsTab(onOpen = a.onOpenArticle, onFollow = a.onFollow, onManageSources = a.onManageSources, onSuggested = a.onSuggestedSites, onSave = vm::swipeSaveNews, onIgnore = vm::hideNews, offline = state.offline, refreshing = state.newsLoading, onRefresh = vm::refreshNews)
            // Legata al giorno: la scheda resta in memoria (soprattutto con «Schede in alto») e il giorno dopo
            // riproponeva faccina, motivi e nota di ieri, salvandoli da sola come umore di oggi.
            AppTab.MOOD -> key(state.today) {
                MoodSheet(
                    date = state.today,
                    today = state.moods[state.today],
                    week = remember(state.moods, state.today, state.intakes, state.medicineHistory) { vm.moodWeek(state) },
                    reminder = state.health.moodReminder,
                    reminderMinute = state.health.moodMinute,
                    onSave = health::saveMood,
                    onReminder = { on, minute -> health.setMoodReminder(on, minute); if (on) a.onRequestNotifications() },
                    onHide = { health.setMoodEnabled(false) },
                    onDismiss = a.onLeave,
                    asPage = true,
                    allMoods = state.moods,
                )
            }
            AppTab.CYCLE -> state.cycle?.let { info ->
                CycleSheet(
                    info = info,
                    days = state.cycleDays,
                    onSavePeriod = health::savePeriod,
                    onDeletePeriod = health::deletePeriod,
                    onSaveDay = health::saveCycleDay,
                    onHide = { health.setCycleEnabled(false) },
                    onDismiss = a.onLeave,
                    onImport = a.onImportCycle,
                    onExport = a.onExportCycle,
                    asPage = true,
                )
            }
            // Queste le disegna `page()` in `DashboardScreen`. Scritte una per una (prima un `else`): una scheda
            // nuova non compila finché non ha il suo contenuto.
            AppTab.TODAY, AppTab.NOTES, AppTab.MONEY -> Unit
        }
    }
}

/** Due viste nella stessa scheda (es. Oggi / Storico). */
@Composable
private fun TwoViews(first: String, second: String, selected: Int, onSelect: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        SegmentedButton(selected = selected == 0, onClick = { onSelect(0) }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text(first) }
        SegmentedButton(selected = selected == 1, onClick = { onSelect(1) }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text(second) }
    }
}

@Composable
private fun BoxScope.AddFab(label: String, onClick: () -> Unit) {
    ExtendedFloatingActionButton(
        onClick = onClick,
        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
        text = { Text(label) },
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 16.dp),
    )
}

@Composable
private fun GroupTitle(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = color, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
}

/** Riquadro a tutta larghezza delle schede. */
@Composable
internal fun TabCard(content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(), content = content)
}

/** Riquadro con icona e titolo in alto, poi il contenuto distanziato di [spacing]. */
@Composable
internal fun TitledCard(icon: ImageVector, title: String, spacing: Dp = 6.dp, content: @Composable ColumnScope.() -> Unit) {
    TabCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(spacing)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

/** Riga "non c'è niente" al posto di un elenco vuoto. */
@Composable
internal fun EmptyText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp))
}

// ---------------- Scadenze ----------------

@Composable
private fun DeadlinesTab(state: DashboardUiState, vm: DashboardViewModel, a: SectionTabActions) {
    var view by rememberSaveable { mutableIntStateOf(0) }
    val today = state.today
    // Compleanni dei prossimi 60 giorni (nel cruscotto solo oggi e domani).
    val birthdays by produceState(emptyList<Birthday>(), state.birthdaysEnabled, state.importedBirthdays, today) { value = vm.birthdaysAhead(60) }
    Column(Modifier.fillMaxSize()) {
        TwoViews(stringResource(R.string.tab_upcoming), stringResource(R.string.tab_archive), view) { view = it }
        if (view == 1) {
            DeadlineArchiveSheet(state.deadlineArchive, onRemove = { vm.removeFromArchive(it.id) }, onDismiss = { view = 0 }, asPage = true)
            return@Column
        }
        Box(Modifier.fillMaxSize()) {
            val groups = remember(state.deadlines, today) {
                val sorted = state.deadlines.sortedBy { it.dueDate }
                listOf(
                    R.string.dl_group_overdue to sorted.filter { it.daysLeft(today) < 0 },
                    R.string.dl_group_week to sorted.filter { it.daysLeft(today) in 0..7 },
                    R.string.dl_group_month to sorted.filter { it.daysLeft(today) in 8..31 },
                    R.string.dl_group_later to sorted.filter { it.daysLeft(today) > 31 },
                ).filter { it.second.isNotEmpty() }
            }
            LazyColumn(
                Modifier.fillMaxSize().widthIn(max = 680.dp).align(Alignment.TopCenter),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            ) {
                if (groups.isEmpty() && birthdays.isEmpty()) item { EmptyText(stringResource(R.string.dl_tab_empty)) }
                groups.forEach { (title, list) ->
                    item(key = "g$title") { GroupTitle(stringResource(title), if (title == R.string.dl_group_overdue) StatusColors.AlertRed else MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(list, key = { "d${it.id}" }) { d -> DeadlineRow(d, today, vm::markDeadlineDone, a.onOpenDeadline) }
                }
                if (birthdays.isNotEmpty()) {
                    item(key = "bdays") { GroupTitle(stringResource(R.string.dl_group_birthdays)) }
                    items(birthdays, key = { "b${it.listKey}" }) { b -> BirthdayRow(b, today) }
                }
            }
            AddFab(stringResource(R.string.add_deadline), a.onAddDeadline)
        }
    }
}

// ---------------- Medicine ----------------

@Composable
private fun MedicinesTab(state: DashboardUiState, vm: DashboardViewModel, health: HealthViewModel, now: LocalTime, a: SectionTabActions) {
    var view by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        TwoViews(stringResource(R.string.todo_today), stringResource(R.string.tab_history), view) { view = it }
        if (view == 1) {
            MedicineHistorySheet(state.medicineHistory, state.intakes, state.today, onToggle = health::setIntake, onExport = health::exportMedicineReport, onDismiss = { view = 0 }, asPage = true)
            return@Column
        }
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.medicines.isNotEmpty()) {
                    MedicinesCard(
                        doses = state.doses,
                        medicines = state.medicines,
                        now = now,
                        onToggle = vm::toggleDose,
                        onOpen = a.onOpenMedicine,
                        onHistory = { view = 1 },
                        asNeededToday = remember(state.intakes, state.today) { state.asNeededToday },
                        onTakeAsNeeded = health::takeAsNeeded,
                    )
                    GroupTitle(stringResource(R.string.med_tab_all))
                } else {
                    EmptyText(stringResource(R.string.med_tab_empty))
                }
                state.medicines.forEach { m -> MedicineDetailCard(m, state.today) { a.onOpenMedicine(m) } }
            }
            AddFab(stringResource(R.string.add_medicine), a.onAddMedicine)
        }
    }
}

/** Una medicina con tutto il suo schema: orari, giorni, durata della terapia e scorta. */
@Composable
private fun MedicineDetailCard(m: Medicine, today: LocalDate, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Medication, contentDescription = null, tint = MedicineAccent)
                Spacer(Modifier.width(10.dp))
                Text(m.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (m.isFinished(today)) Pill(stringResource(R.string.med_finished), MaterialTheme.colorScheme.outline)
            }
            if (m.dose.isNotBlank()) Text(m.dose, style = MaterialTheme.typography.bodyMedium)
            Text(
                if (m.asNeeded) stringResource(R.string.med_as_needed) else m.times.joinToString("  ") { hhmm(it) },
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
            )
            val days = when {
                m.asNeeded -> null
                m.everyDays > 1 -> pluralStringResource(R.plurals.med_every_n_days, m.everyDays, m.everyDays)
                m.weekdays.isEmpty() -> stringResource(R.string.medicine_every_day)
                else -> m.weekdays.sorted().joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
            }
            listOfNotNull(days, therapyProgress(m)).forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            m.pillsLeft?.let { left ->
                Text(
                    pluralStringResource(R.plurals.med_stock, left, left).let { pills -> m.daysOfStock()?.let { d -> stringResource(R.string.med_stock_days, pills, pluralStringResource(R.plurals.med_stock_about_days, d, d)) } ?: pills },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (m.lowStock) StatusColors.Warning else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (m.lowStock) FontWeight.SemiBold else null,
                )
            }
        }
    }
}

// ---------------- Attività ----------------

@Composable
private fun TasksTab(state: DashboardUiState, vm: DashboardViewModel, a: SectionTabActions) {
    var view by rememberSaveable { mutableIntStateOf(0) }
    var addMenu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TwoViews(stringResource(R.string.todo_today), stringResource(R.string.tasks_history), view) { view = it }
        if (view == 1) {
            state.taskStats?.let { stats ->
                TaskHistorySheet(stats, state.taskDefs, onEdit = { a.onEditTask(it.id) }, onAdd = a.onAddTask, onMove = vm::moveTask, onDismiss = { view = 0 }, asPage = true)
            }
            return@Column
        }
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TasksCard(
                    tasks = state.tasks,
                    currentRun = state.taskStats?.currentRun ?: 0,
                    onToggle = vm::toggleTask,
                    onEdit = a.onEditTask,
                    onHistory = { view = 1 },
                    todos = state.todos,
                    undated = state.undatedTodos,
                    upcoming = emptyList(),
                    onToggleTodo = vm::toggleTodo,
                    onEditTodo = a.onEditTodo,
                    onAddTodo = a.onAddTodo,
                )
                if (state.upcomingTodos.isNotEmpty()) {
                    GroupTitle(stringResource(R.string.todo_upcoming_title))
                    state.upcomingTodos.forEach { t ->
                        ListItem(
                            headlineContent = { Text(t.title) },
                            supportingContent = {
                                Text(shortDate(t.day, state.today) + (t.time?.let { " · " + hhmm(it) } ?: ""))
                            },
                            leadingContent = { Icon(Icons.Rounded.Schedule, contentDescription = null) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                            trailingContent = { IconButton(onClick = { a.onEditTodo(t) }) { Icon(Icons.Rounded.Edit, stringResource(R.string.todo_edit)) } },
                        )
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 16.dp)) {
                ExtendedFloatingActionButton(onClick = { addMenu = true }, icon = { Icon(Icons.Rounded.Add, null) }, text = { Text(stringResource(R.string.money_add)) })
                DropdownMenu(addMenu, { addMenu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.add_todo)) }, leadingIcon = { Icon(Icons.Rounded.AddTask, null) }, onClick = { addMenu = false; a.onAddTodo() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.add_task)) }, leadingIcon = { Icon(Icons.Rounded.Checklist, null) }, onClick = { addMenu = false; a.onAddTask() })
                }
            }
        }
    }
}
