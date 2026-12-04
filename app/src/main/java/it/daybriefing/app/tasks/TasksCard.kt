package it.daybriefing.app.tasks

import android.view.HapticFeedbackConstants
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.LocalSectionCollapse
import it.daybriefing.app.dashboard.components.LocalToday
import it.daybriefing.app.dashboard.components.SectionHeader
import it.daybriefing.app.dashboard.components.expandWhenCollapsed
import it.daybriefing.app.dashboard.components.openSectionOnClick
import it.daybriefing.app.model.DailyTask
import it.daybriefing.app.model.Todo
import it.daybriefing.app.model.hhmm
import androidx.compose.material.icons.rounded.Add
import it.daybriefing.app.ui.theme.StatusColors
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Attività giornaliere. Quando sono tutte spuntate la card si comprime in una riga
 * con un grande check verde; toccandola si può riaprire.
 */
@Composable
fun TasksCard(
    tasks: List<DailyTask>,
    currentRun: Int,
    onToggle: (Long) -> Unit,
    onEdit: (Long) -> Unit,
    onHistory: () -> Unit,
    modifier: Modifier = Modifier,
    todos: List<Todo> = emptyList(),
    upcoming: List<Todo> = emptyList(),
    onToggleTodo: (Todo) -> Unit = {},
    onEditTodo: (Todo) -> Unit = {},
    /** null = senza il pulsante "Aggiungi" (giornata di un'altra persona, solo da guardare). */
    onAddTodo: (() -> Unit)? = {},
    /**
     * Giornata di un'altra persona: le righe non si spuntano e accanto a quelle ancora da fare c'è "Ricordaglielo".
     * [RemindActions.sent]: chiavi ("todo-ID"/"task-ID") a cui il promemoria è appena partito.
     */
    remind: RemindActions? = null,
    /** Cose da fare senza data: gruppo «Quando puoi», non contano nel «fatte» di oggi. */
    undated: List<Todo> = emptyList(),
) {
    val total = tasks.size + todos.size
    val done = tasks.count { it.done } + todos.count { it.done }
    val allDone = total > 0 && done == total
    var reopened by remember { mutableStateOf(false) }

    // Vibrazione di conferma solo nel momento in cui si completa l'ultima attività.
    val view = LocalView.current
    var wasAllDone by remember { mutableStateOf(allDone) }
    LaunchedEffect(allDone) {
        if (allDone && !wasAllDone) {
            view.performHapticFeedback(
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
                else HapticFeedbackConstants.VIRTUAL_KEY,
            )
            reopened = false
        }
        wasAllDone = allDone
    }

    val collapsed = LocalSectionCollapse.current?.collapsed == true
    ElevatedCard(modifier.fillMaxWidth().animateContentSize().ignoreSideSwipes(), shape = MaterialTheme.shapes.large) {
        // Sezione compressa dall'utente: solo l'intestazione.
        if (collapsed) {
            Column(Modifier.expandWhenCollapsed(stringResource(R.string.tasks_title)).padding(20.dp)) {
                TasksHeader(done, total, onHistory = null)
            }
            return@ElevatedCard
        }
        AnimatedContent(
            targetState = allDone && !reopened,
            transitionSpec = {
                (fadeIn(tween(220, delayMillis = 90)) + scaleIn(tween(220, delayMillis = 90), initialScale = 0.94f))
                    .togetherWith(fadeOut(tween(90)))
                    .using(SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow) })
            },
            label = "tasksCollapse",
        ) { compact ->
            if (compact) {
                CompletedRow(total = total, currentRun = currentRun, onExpand = { reopened = true }, onHistory = onHistory.takeIf { remind == null })
            } else {
                FullTaskList(tasks, done, allDone, onToggle, onEdit, onHistory, onCollapse = { reopened = false }, todos, upcoming, onToggleTodo, onEditTodo, onAddTodo, remind, undated)
            }
        }
    }
}

/**
 * Le passate di lato sul riquadro non fanno niente, come nel Meteo (scelta dell'utente del 26/11/2026, revisione 93).
 * In Compose un tocco o una pressione lunga si annullano solo se qualcuno «prende» il movimento del dito: nessuno
 * prendeva una passata di lato (la lista di 'Oggi' scorre in verticale), quindi una veloce segnava fatta la riga, una
 * lenta apriva la modifica e una fuori dalle righe apriva la scheda Attività. Qui il movimento di lato oltre la soglia
 * di Android si prende, così tocchi e pressioni lunghe del riquadro si annullano. Si guarda nel giro finale (Final),
 * dopo chi sta sopra: se la passata l'hanno già presa le schede scorrevoli («Schede in alto»), resta a loro.
 */
private fun Modifier.ignoreSideSwipes(): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            // Il tocco iniziale lo prendono già le righe (è normale): conta solo il movimento.
            if (change.changedToDownIgnoreConsumed()) continue
            if (change.isConsumed) break
            if (abs(change.position.x - down.position.x) > viewConfiguration.touchSlop) {
                change.consume()
                break
            }
        }
    }
}

@Composable
private fun CompletedRow(total: Int, currentRun: Int, onExpand: () -> Unit, onHistory: (() -> Unit)?) {
    val pop = remember { Animatable(0.4f) }
    LaunchedEffect(Unit) {
        pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onExpand)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(56.dp)
                .scale(pop.value)
                .clip(CircleShape)
                .background(StatusColors.Success),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.tasks_all_done),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.tasks_progress, total, total) +
                    if (currentRun > 1) " · " + pluralStringResource(R.plurals.tasks_run_days, currentRun, currentRun) else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (onHistory != null) IconButton(onClick = onHistory) {
            Icon(Icons.Rounded.Insights, contentDescription = stringResource(R.string.tasks_history))
        }
    }
}

@Composable
private fun FullTaskList(
    tasks: List<DailyTask>,
    done: Int,
    allDone: Boolean,
    onToggle: (Long) -> Unit,
    onEdit: (Long) -> Unit,
    onHistory: () -> Unit,
    onCollapse: () -> Unit,
    todos: List<Todo>,
    upcoming: List<Todo>,
    onToggleTodo: (Todo) -> Unit,
    onEditTodo: (Todo) -> Unit,
    onAddTodo: (() -> Unit)?,
    remind: RemindActions?,
    undated: List<Todo>,
) {
    val total = tasks.size + todos.size
    val progress by animateFloatAsState(
        targetValue = if (total == 0) 0f else done.toFloat() / total,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "tasksProgress",
    )
    // Toccando la card (dove non c'è un pulsante proprio) si apre la scheda Attività.
    Column(Modifier.openSectionOnClick(stringResource(R.string.tasks_title)).padding(20.dp)) {
        TasksHeader(done, total, onHistory.takeIf { remind == null })
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape),
            color = StatusColors.Success,
            trackColor = StatusColors.Success.copy(alpha = 0.15f),
            drawStopIndicator = {},
        )
        Spacer(Modifier.height(8.dp))
        if (total == 0) {
            Text(
                stringResource(R.string.tasks_none_today),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Prima le cose da fare oggi (con orario), poi le abitudini.
        if (todos.isNotEmpty() && tasks.isNotEmpty()) SubLabel(stringResource(R.string.todo_group))
        todos.forEach { t ->
            key("todo-${t.id}") {
                if (remind == null) TodoRow(t, onToggleTodo, onEditTodo)
                else RemindRow(t.title, t.done, "todo-${t.id}" in remind.sent, remind.busy) { remind.onTodo(t) }
            }
        }
        if (todos.isNotEmpty() && tasks.isNotEmpty()) SubLabel(stringResource(R.string.habits_group))
        tasks.forEach { task ->
            key(task.id) {
                if (remind == null) TaskRow(task, onToggle, onEdit)
                else RemindRow(task.title, task.done, "task-${task.id}" in remind.sent, remind.busy) { remind.onTask(task) }
            }
        }
        if (undated.isNotEmpty() && remind == null) {
            SubLabel(stringResource(R.string.todo_undated_group))
            undated.forEach { t -> key("todo-${t.id}") { TodoRow(t, onToggleTodo, onEditTodo) } }
        }
        if (upcoming.isNotEmpty()) {
            Text(
                stringResource(R.string.todo_upcoming, upcoming.joinToString(", ") { it.title }),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        // Come si modifica: non si vede da nessuna parte, quindi si scrive.
        if (remind == null && total + undated.size > 0) Text(
            stringResource(R.string.tasks_long_press_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        if (onAddTodo != null) TextButton(onClick = onAddTodo) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.todo_add_inline))
        }
        if (allDone) {
            TextButton(onClick = onCollapse, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.tasks_hide))
            }
        }
    }
}

/** Intestazione della sezione con "fatte/totali" e, se c'è [onHistory], il pulsante dello storico. */
@Composable
private fun TasksHeader(done: Int, total: Int, onHistory: (() -> Unit)?) {
    SectionHeader(
        title = stringResource(R.string.tasks_title),
        icon = Icons.Rounded.Checklist,
        accent = StatusColors.Success,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (total > 0) {
                    Text(
                        stringResource(R.string.tasks_progress, done, total),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (onHistory != null) IconButton(onClick = onHistory) {
                    Icon(Icons.Rounded.Insights, contentDescription = stringResource(R.string.tasks_history))
                }
            }
        },
    )
}

/** Casella delle righe: verde quando è fatta; il tocco lo gestisce la riga. */
@Composable
private fun DoneCheckbox(checked: Boolean) {
    Checkbox(
        checked = checked,
        onCheckedChange = null,
        modifier = Modifier.padding(12.dp),
        colors = CheckboxDefaults.colors(checkedColor = StatusColors.Success),
    )
}

/** Tocco = fatta/non fatta; pressione lunga = modifica. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TaskRow(task: DailyTask, onToggle: (Long) -> Unit, onEdit: (Long) -> Unit) {
    val textColor by animateColorAsState(
        if (task.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        label = "taskText",
    )
    // Un solo elemento per TalkBack: "Bere acqua, casella, selezionata" + azione "Modifica" sulla pressione lunga.
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .combinedClickable(
                role = Role.Checkbox,
                onLongClickLabel = stringResource(R.string.task_edit),
                onClick = { onToggle(task.id) },
                onLongClick = { onEdit(task.id) },
            )
            .semantics { toggleableState = ToggleableState(task.done) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DoneCheckbox(task.done)
        Text(
            task.title,
            style = MaterialTheme.typography.bodyLarge,
            color = textColor,
            textDecoration = if (task.done) TextDecoration.LineThrough else TextDecoration.None,
        )
    }
}

/** "Ricordaglielo" sulle attività di un'altra persona: chi le guarda non può spuntarle, solo ricordargliele. */
class RemindActions(
    val onTodo: (Todo) -> Unit,
    val onTask: (DailyTask) -> Unit,
    /** Promemoria appena partiti (per qualche minuto non si rimandano). */
    val sent: Set<String> = emptySet(),
    val busy: Boolean = false,
)

/** Riga di un'altra persona: la casella solo da guardare e, se non è ancora fatta, la campanella. */
@Composable
private fun RemindRow(title: String, done: Boolean, sent: Boolean, busy: Boolean, onRemind: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        DoneCheckbox(done)
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None,
            modifier = Modifier.weight(1f),
        )
        if (!done) {
            val label = stringResource(if (sent) R.string.remind_sent else R.string.remind_action, title)
            IconButton(onClick = onRemind, enabled = !sent && !busy, modifier = Modifier.semantics { contentDescription = label }) {
                Icon(
                    if (sent) Icons.Rounded.Check else Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = if (sent) StatusColors.Success else MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun SubLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
    )
}

/** Attività una tantum: orario a destra (rosso se passato), "da ieri" se è rimasta indietro. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TodoRow(t: Todo, onToggle: (Todo) -> Unit, onEdit: (Todo) -> Unit) {
    val today = LocalToday.current
    val late = t.isLate(today, LocalTime.now())
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .combinedClickable(
                role = Role.Checkbox,
                onLongClickLabel = stringResource(R.string.todo_edit),
                onClick = { onToggle(t) },
                onLongClick = { onEdit(t) },
            )
            .semantics { toggleableState = ToggleableState(t.done) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DoneCheckbox(t.done)
        Column(Modifier.weight(1f)) {
            Text(
                t.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (t.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                textDecoration = if (t.done) TextDecoration.LineThrough else TextDecoration.None,
            )
            if (t.carriedOver(today)) {
                val days = ChronoUnit.DAYS.between(t.day, today).toInt()
                Text(
                    if (days == 1) stringResource(R.string.todo_from_yesterday) else pluralStringResource(R.plurals.todo_from_days, days, days),
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusColors.Warning,
                )
            }
        }
        t.time?.let { time ->
            Text(
                hhmm(time),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = when {
                    t.done -> MaterialTheme.colorScheme.onSurfaceVariant
                    late -> StatusColors.AlertRed
                    else -> MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.padding(end = 8.dp),
            )
        }
    }
}