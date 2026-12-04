package it.daybriefing.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.MainActivity
import it.daybriefing.app.R
import it.daybriefing.app.data.money.Budget
import it.daybriefing.app.data.money.BudgetMath
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.money.Expense
import it.daybriefing.app.data.money.MoneyRepository
import it.daybriefing.app.data.notes.Note
import it.daybriefing.app.model.Deadline
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.YearMonth

/** Apre l'app su una scheda o un elemento (come le scorciatoie dell'icona). */
private fun open(context: Context, what: String): Action =
    actionStartActivity(Intent(context, MainActivity::class.java).setAction(MainActivity.SHORTCUT_PREFIX + what))

@Composable
private fun WidgetFrame(title: String, onClick: Action, trailing: String? = null, content: @Composable () -> Unit) {
    Column(widgetFrameModifier().clickable(onClick)) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 15.sp, color = GlanceTheme.colors.onSurface), modifier = GlanceModifier.defaultWeight())
            trailing?.let { Text(it, style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurfaceVariant)) }
        }
        Spacer(GlanceModifier.height(8.dp))
        content()
    }
}

// ---------------- Spese del mese ----------------

class MoneyWidget : GlanceAppWidget() {
    @OptIn(ExperimentalCoroutinesApi::class)
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val c = (context.applicationContext as DaybriefingApp).container
        WidgetUpdates.refreshDay()
        // Il mese da `WidgetUpdates.day`, come il giorno degli altri widget (revisione, punto 64): letto una volta sola,
        // con la sessione ancora aperta il primo del mese restava quello prima.
        val flow = WidgetUpdates.day.map { YearMonth.from(it) }.distinctUntilChanged().flatMapLatest { month ->
            combine(c.money.month(month), c.money.budgets) { list, budgets -> list to budgets }
        }
        val initial = flow.first()
        provideContent {
            val data by remember { flow }.collectAsState(initial)
            GlanceTheme { MoneyContent(data.first, data.second) }
        }
    }
}

class MoneyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MoneyWidget()
}

@Composable
private fun MoneyContent(expenses: List<Expense>, budgets: Map<Long, Budget>) {
    val ctx = LocalContext.current
    val totals = MoneyRepository.totals(expenses)
    val main = totals.firstOrNull()
    WidgetFrame(ctx.getString(R.string.widget_money_title), open(ctx, "money")) {
        if (main == null) {
            Text(ctx.getString(R.string.money_empty_month), style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurfaceVariant))
            return@WidgetFrame
        }
        Text(Currencies.format(main.spent, main.currency), style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 24.sp, color = GlanceTheme.colors.onSurface))
        budgets[0L]?.takeIf { it.currency == main.currency }?.let { b ->
            val spent = BudgetMath.spent(expenses, b)
            val ratio = if (b.cents > 0) spent.toFloat() / b.cents else 0f
            Spacer(GlanceModifier.height(6.dp))
            LinearProgressIndicator(
                progress = ratio.coerceIn(0f, 1f),
                color = ColorProvider(if (ratio >= 1f) Red else if (ratio >= 0.8f) Orange else Green),
                backgroundColor = GlanceTheme.colors.surfaceVariant,
                modifier = GlanceModifier.fillMaxWidth().height(6.dp),
            )
            Spacer(GlanceModifier.height(4.dp))
            Text(
                ctx.getString(R.string.widget_money_budget, Currencies.format(b.cents, b.currency)),
                style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.onSurfaceVariant),
            )
        }
    }
}

// ---------------- Prossime scadenze ----------------

class DeadlinesWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val c = (context.applicationContext as DaybriefingApp).container
        WidgetUpdates.refreshDay()
        // Con il giorno da `WidgetUpdates.day` (revisione, punto 64): con la sessione ancora aperta dopo un cambio di
        // data i giorni mancanti restavano quelli di ieri.
        val flow = combine(c.deadlines.active, WidgetUpdates.day) { list, day -> list to day }
        val initial = flow.first()
        provideContent {
            val (list, day) = remember { flow }.collectAsState(initial).value
            GlanceTheme { DeadlinesContent(list, day) }
        }
    }
}

class DeadlinesWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DeadlinesWidget()
}

@Composable
private fun DeadlinesContent(all: List<Deadline>, today: LocalDate) {
    val ctx = LocalContext.current
    val next = all.sortedBy { it.dueDate }.take(4)
    WidgetFrame(ctx.getString(R.string.deadlines_title), open(ctx, "deadlines")) {
        if (next.isEmpty()) {
            // Testo solo per il widget, che non ha il pulsante in basso della scheda: il tocco apre la scheda
            // Scadenze (scelta dell'utente del 20/11/2026, collaudo giro 10, test 22.4).
            Text(ctx.getString(R.string.widget_deadlines_empty), style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurfaceVariant))
            return@WidgetFrame
        }
        next.forEach { d ->
            val left = d.daysLeft(today)
            Row(GlanceModifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(d.title, maxLines = 1, style = TextStyle(fontSize = 14.sp, color = GlanceTheme.colors.onSurface), modifier = GlanceModifier.defaultWeight())
                Text(
                    when {
                        left < 0 -> ctx.getString(R.string.widget_overdue)
                        left == 0 -> ctx.getString(R.string.todo_today)
                        left == 1 -> ctx.getString(R.string.events_tomorrow)
                        else -> ctx.resources.getQuantityString(R.plurals.widget_in_days, left, left)
                    },
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = if (left <= 1) FontWeight.Bold else FontWeight.Normal,
                        color = if (left < 0) ColorProvider(Red) else GlanceTheme.colors.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}

// ---------------- Nota fissata ----------------

class PinnedNoteWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val c = (context.applicationContext as DaybriefingApp).container
        val initial = c.notes.notes.first()
        provideContent {
            val notes by remember { c.notes.notes }.collectAsState(initial)
            GlanceTheme { PinnedContent(pinnedNote(notes)) }
        }
    }
}

/** La nota che il widget mostra: la fissata modificata per ultima. */
fun pinnedNote(notes: List<Note>): Note? = notes.filter { it.pinned }.maxByOrNull { it.updatedAt }

class PinnedNoteWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PinnedNoteWidget()
}

@Composable
private fun PinnedContent(n: Note?) {
    val ctx = LocalContext.current
    if (n == null) {
        WidgetFrame(ctx.getString(R.string.widget_note_title), open(ctx, "notes")) {
            Text(ctx.getString(R.string.widget_note_none), style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurfaceVariant))
        }
        return
    }
    WidgetFrame(n.title.ifBlank { ctx.getString(R.string.note_untitled) }, open(ctx, "note:${n.id}")) {
        if (n.description.isNotBlank()) Text(n.description, maxLines = 2, style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurfaceVariant))
        n.checklist.take(6).forEach { item ->
            Text((if (item.done) "☑ " else "☐ ") + item.text, maxLines = 1, style = TextStyle(fontSize = 14.sp, color = GlanceTheme.colors.onSurface))
        }
        if (n.plain.isNotBlank()) Text(n.plain, maxLines = 6, style = TextStyle(fontSize = 14.sp, color = GlanceTheme.colors.onSurface))
    }
}
