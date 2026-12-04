package it.daybriefing.app.dashboard.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.LocalToday
import it.daybriefing.app.dashboard.components.monthLabel
import it.daybriefing.app.data.health.moodFaceFor
import it.daybriefing.app.data.health.moodFaces
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.report.MonthLink
import it.daybriefing.app.ui.theme.StatusColors
import java.time.YearMonth

/** "Il tuo mese": umore, spese, abitudini, medicine, scadenze e note insieme, e i legami tra loro. Solo numeri. */
@Composable
fun MonthTab(vm: MonthReportViewModel = viewModel(factory = MonthReportViewModel.Factory)) {
    val r by vm.report.collectAsStateWithLifecycle()
    val month by vm.month.collectAsStateWithLifecycle()
    LazyColumn(
        Modifier.fillMaxSize().widthIn(max = 680.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "head") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.shift(-1) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.cal_prev)) }
                Text(
                    monthLabel(month),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { vm.shift(1) }, enabled = month.isBefore(YearMonth.from(LocalToday.current))) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.cal_next))
                }
            }
            Text(stringResource(R.string.month_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val rep = r
        if (rep == null) {
            item(key = "loading") { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            return@LazyColumn
        }
        if (rep.moodDays > 0) item(key = "mood") {
            TitledCard(Icons.Rounded.Mood, stringResource(R.string.mood_title)) {
                Text(stringResource(R.string.month_mood_avg, moodFaceFor(rep.moodAvg ?: 3.0), rep.moodAvg ?: 0.0, rep.moodDays))
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    rep.moodCounts.forEachIndexed { i, n ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(moodFaces[i], style = MaterialTheme.typography.titleLarge)
                            Text("$n", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        item(key = "money") {
            TitledCard(Icons.Rounded.Payments, stringResource(R.string.tab_money)) {
                Text(stringResource(R.string.month_spent, Currencies.format(rep.spent, rep.currency)), style = MaterialTheme.typography.titleMedium)
                if (rep.prevSpent > 0) {
                    val diff = (rep.spent - rep.prevSpent) * 100 / rep.prevSpent
                    Text(
                        stringResource(if (diff >= 0) R.string.month_vs_prev_more else R.string.month_vs_prev_less, kotlin.math.abs(diff), Currencies.format(rep.prevSpent, rep.currency)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (rep.income > 0) Text(stringResource(R.string.month_income, Currencies.format(rep.income, rep.currency)), style = MaterialTheme.typography.bodySmall, color = StatusColors.Success)
                // Le spese in altre valute, ognuna col suo totale (non si sommano), come nella scheda Spese.
                if (rep.otherSpent.isNotEmpty()) Text(
                    stringResource(R.string.month_other_currencies, rep.otherSpent.joinToString(" · ") { (cur, cents) -> Currencies.format(cents, cur) }),
                    style = MaterialTheme.typography.bodySmall,
                )
                // Sotto, le categorie di ogni altra valuta («$: 🍝 Ristoranti $30,00 · 🚌 Trasporti $10,00»), scelta del 21/11/2026.
                val uncategorized = stringResource(R.string.money_uncategorized)
                rep.otherSpent.forEach { (cur, _) ->
                    val cats = rep.otherTop[cur].orEmpty()
                    if (cats.isNotEmpty()) Text(
                        stringResource(R.string.month_other_currency_categories, cur, cats.joinToString(" · ") { (name, cents) -> "${name ?: uncategorized} ${Currencies.format(cents, cur)}" }),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                rep.topCategories.forEach { (name, cents) ->
                    Row { Text(name ?: stringResource(R.string.money_uncategorized), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text(Currencies.format(cents, rep.currency), style = MaterialTheme.typography.bodyMedium) }
                }
                if (rep.subscriptionsMonthly > 0) Text(stringResource(R.string.subs_monthly, Currencies.format(rep.subscriptionsMonthly, rep.currency)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (rep.habitDays > 0 || rep.dosesScheduled > 0) item(key = "habits") {
            TitledCard(Icons.Rounded.Checklist, stringResource(R.string.month_routine)) {
                if (rep.habitDays > 0) Bar(stringResource(R.string.month_habits, rep.habitCompleteDays, rep.habitDays), rep.habitCompleteDays.toFloat() / rep.habitDays)
                if (rep.dosesScheduled > 0) Bar(stringResource(R.string.month_doses, rep.dosesTaken, rep.dosesScheduled), rep.dosesTaken.toFloat() / rep.dosesScheduled)
            }
        }
        item(key = "other") {
            TitledCard(Icons.Rounded.EventAvailable, stringResource(R.string.month_other)) {
                Text(stringResource(R.string.month_deadlines_done, rep.deadlinesDone), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.month_notes, rep.notesCreated), style = MaterialTheme.typography.bodyMedium)
            }
        }
        item(key = "links") {
            TitledCard(Icons.Rounded.Insights, stringResource(R.string.month_links)) {
                if (rep.links.isEmpty()) {
                    Text(stringResource(R.string.month_links_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                rep.links.forEach { l ->
                    val text = when (l) {
                        is MonthLink.SpendByMood -> stringResource(R.string.month_link_spend, Currencies.format(l.lowAvg, l.currency), Currencies.format(l.goodAvg, l.currency))
                        is MonthLink.MoodByHabits -> stringResource(R.string.month_link_habits, l.withAll, l.without)
                        is MonthLink.MoodByMedicines -> stringResource(R.string.month_link_meds, l.withAll, l.without)
                    }
                    Text("• $text", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun Bar(label: String, ratio: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            Box(Modifier.fillMaxWidth(ratio.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.primary))
        }
    }
}
