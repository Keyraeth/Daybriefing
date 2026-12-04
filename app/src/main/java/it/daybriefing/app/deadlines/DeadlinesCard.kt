package it.daybriefing.app.deadlines

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.Pill
import it.daybriefing.app.dashboard.components.SectionCard
import it.daybriefing.app.dashboard.components.shortDate
import it.daybriefing.app.model.Birthday
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.DeadlineCategory
import it.daybriefing.app.ui.theme.StatusColors
import kotlinx.coroutines.delay
import java.time.LocalDate

// ---------------- Etichette e icone condivise ----------------

@StringRes
fun categoryLabel(c: DeadlineCategory): Int = when (c) {
    DeadlineCategory.CAR_TAX -> R.string.cat_car_tax
    DeadlineCategory.CAR_INSPECTION -> R.string.cat_car_inspection
    DeadlineCategory.INSURANCE -> R.string.cat_insurance
    DeadlineCategory.BILL -> R.string.cat_bill
    DeadlineCategory.SUBSCRIPTION -> R.string.cat_subscription
    DeadlineCategory.TAXES -> R.string.cat_taxes
    DeadlineCategory.OTHER -> R.string.cat_other
}

fun categoryIcon(c: DeadlineCategory): ImageVector = when (c) {
    DeadlineCategory.CAR_TAX -> Icons.Rounded.DirectionsCar
    DeadlineCategory.CAR_INSPECTION -> Icons.Rounded.CarRepair
    DeadlineCategory.INSURANCE -> Icons.Rounded.Shield
    DeadlineCategory.BILL -> Icons.Rounded.Receipt
    DeadlineCategory.SUBSCRIPTION -> Icons.Rounded.Autorenew
    DeadlineCategory.TAXES -> Icons.Rounded.AccountBalance
    DeadlineCategory.OTHER -> Icons.Rounded.Event
}

/** Ripetizioni proposte, in mesi (0 = una volta sola). */
val RepeatOptions = listOf(0, 1, 2, 3, 6, 12, 24)

@Composable
fun repeatLabel(months: Int): String = when (months) {
    0 -> stringResource(R.string.repeat_none)
    1 -> stringResource(R.string.repeat_monthly)
    12 -> stringResource(R.string.repeat_yearly)
    24 -> stringResource(R.string.repeat_2_years)
    else -> pluralStringResource(R.plurals.repeat_months, months, months)
}

/** Etichetta della ripetizione di una scadenza (mesi oppure giorni/settimane). */
@Composable
fun repeatLabel(d: Deadline): String = when {
    d.repeatMonths > 0 -> repeatLabel(d.repeatMonths)
    d.repeatDays > 0 && d.repeatDays % 7 == 0 -> repeatEveryWeeksLabel(d.repeatDays / 7)
    d.repeatDays > 0 -> repeatEveryDaysLabel(d.repeatDays)
    else -> stringResource(R.string.repeat_none)
}

@Composable
fun repeatEveryDaysLabel(n: Int): String = pluralStringResource(R.plurals.repeat_every_days, n, n)

@Composable
fun repeatEveryWeeksLabel(n: Int): String = pluralStringResource(R.plurals.repeat_every_weeks, n, n)

@Composable
private fun dueColor(daysLeft: Int): Color = when {
    daysLeft <= 0 -> StatusColors.AlertRed
    daysLeft == 1 -> StatusColors.Warning
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun dueLabel(daysLeft: Int): String = when {
    daysLeft < -1 -> pluralStringResource(R.plurals.due_overdue_days, -daysLeft, -daysLeft)
    daysLeft == -1 -> stringResource(R.string.due_overdue_yesterday)
    daysLeft == 0 -> stringResource(R.string.due_today)
    daysLeft == 1 -> stringResource(R.string.due_tomorrow)
    else -> pluralStringResource(R.plurals.due_in_days, daysLeft, daysLeft)
}

// ---------------- Card ----------------

/**
 * Scadenze nella finestra di avviso (più quelle scadute). Il cerchio a sinistra le segna come fatte;
 * toccando la riga si modifica. Se non c'è nulla di imminente, mostra la prossima in calendario.
 */
@Composable
fun DeadlinesCard(
    deadlines: List<Deadline>,
    next: Deadline?,
    today: LocalDate,
    onDone: (Deadline) -> Unit,
    onOpen: (Deadline) -> Unit,
    modifier: Modifier = Modifier,
    birthdays: List<Birthday> = emptyList(),
    onArchive: (() -> Unit)? = null,
) {
    SectionCard(
        title = stringResource(R.string.deadlines_title),
        icon = Icons.Rounded.Event,
        accent = MaterialTheme.colorScheme.tertiary,
        modifier = modifier,
        trailing = onArchive?.let { open ->
            {
                IconButton(onClick = open) {
                    Icon(Icons.Rounded.History, contentDescription = stringResource(R.string.deadline_archive))
                }
            }
        },
    ) {
        // I compleanni (dai contatti) prima: sono di oggi o di domani.
        birthdays.forEach { b -> key(b.name, b.month, b.day) { BirthdayRow(b, today) } }
        if (deadlines.isEmpty()) {
            if (birthdays.isEmpty()) {
                Text(
                    stringResource(R.string.deadlines_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (next != null) {
                Text(
                    stringResource(R.string.deadline_next, next.title, shortDate(next.dueDate)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onOpen(next) }
                        .padding(vertical = 4.dp),
                )
            }
        } else {
            deadlines.forEach { d ->
                key(d.id) { DeadlineRow(d, today, onDone, onOpen) }
            }
        }
    }
}

private val BirthdayColor = Color(0xFFD81B60)

@Composable
internal fun BirthdayRow(b: Birthday, today: LocalDate) {
    val days = b.daysUntil(today)
    val color = if (days == 0) BirthdayColor else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Cake, contentDescription = null, tint = BirthdayColor)
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.birthday_of, b.name), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            b.ageAtNext(today)?.let { age ->
                Text(
                    stringResource(R.string.birthday_age, age),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        // Nella scheda Scadenze i compleanni arrivano fino a 60 giorni: prima dicevano tutti «Domani».
        Pill(dueLabel(days), color)
    }
}

@Composable
internal fun DeadlineRow(d: Deadline, today: LocalDate, onDone: (Deadline) -> Unit, onOpen: (Deadline) -> Unit) {
    val days = d.daysLeft(today)
    val color = dueColor(days)
    // Si azzera se cambia la data (scadenza ricorrente spostata avanti).
    var checked by remember(d.id, d.dueDate) { mutableStateOf(false) }
    LaunchedEffect(checked) {
        if (checked) {
            delay(280) // il tempo di vedere la spunta prima che la riga sparisca
            onDone(d)
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable { onOpen(d) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { checked = true }, enabled = !checked) {
            AnimatedContent(
                targetState = checked,
                transitionSpec = {
                    (fadeIn() + scaleIn(spring(Spring.DampingRatioMediumBouncy), initialScale = 0.5f)) togetherWith fadeOut()
                },
                label = "deadlineCheck",
            ) { done ->
                Icon(
                    if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = stringResource(R.string.deadline_mark_done),
                    tint = if (done) StatusColors.Success else color,
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(d.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    categoryIcon(d.category),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    shortDate(d.dueDate) + if (d.isRecurring) " · " + repeatLabel(d) else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Pill(dueLabel(days), color)
    }
}
