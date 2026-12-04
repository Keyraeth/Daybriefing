package it.daybriefing.app.money

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.data.money.Budget
import it.daybriefing.app.data.money.BudgetMath
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.money.MoneyParser
import it.daybriefing.app.data.money.Subscription
import it.daybriefing.app.data.money.SubscriptionEnd
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.shopping.DayPicker
import it.daybriefing.app.ui.theme.StatusColors
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Budget del mese: per ogni categoria con un budget, quanto è stato speso e quanto resta. */
@Composable
fun BudgetCard(s: MoneyUiState, onEdit: () -> Unit) {
    ElevatedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Savings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.budget_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = onEdit) { Text(stringResource(if (s.budgets.isEmpty()) R.string.budget_set else R.string.budget_edit)) }
            }
            if (s.budgets.isEmpty()) {
                Text(stringResource(R.string.budget_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Prima il totale, poi le categorie nell'ordine dell'utente.
            val ordered = listOfNotNull(s.budgets[0L]) + s.categories.mapNotNull { c -> s.budgets[c.id] }
            ordered.forEach { b ->
                val spent = BudgetMath.spent(s.expenses, b)
                val ratio = if (b.cents > 0) spent.toFloat() / b.cents else 0f
                val color = when {
                    ratio >= 1f -> StatusColors.AlertRed
                    ratio >= 0.8f -> StatusColors.AlertOrange
                    else -> StatusColors.Success
                }
                val name = if (b.categoryId == 0L) stringResource(R.string.budget_total) else s.category(b.categoryId)?.let { "${it.emoji} ${it.name}" } ?: return@forEach
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row {
                        Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(
                            Currencies.format(spent, b.currency) + " / " + Currencies.format(b.cents, b.currency),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (ratio >= 1f) StatusColors.AlertRed else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { ratio.coerceIn(0f, 1f) },
                        color = color,
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        drawStopIndicator = {},
                    )
                    val left = b.cents - spent
                    Text(
                        if (left >= 0) stringResource(R.string.budget_left, Currencies.format(left, b.currency))
                        else stringResource(R.string.budget_over, Currencies.format(-left, b.currency)),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (left >= 0) MaterialTheme.colorScheme.onSurfaceVariant else StatusColors.AlertRed,
                    )
                }
            }
        }
    }
}

/** Importi del budget per il totale e per ogni categoria (vuoto = nessun budget). */
@Composable
fun BudgetSheet(s: MoneyUiState, onSet: (Long, Long?, String) -> Unit, onDismiss: () -> Unit) {
    val ids = listOf(0L) + s.categories.map { it.id }
    val values = remember {
        mutableStateMapOf<Long, String>().apply { ids.forEach { put(it, s.budgets[it]?.cents?.let(::centsText).orEmpty()) } }
    }
    // Ogni budget ha la sua valuta (collaudo del 17/11/2026: prima solo la valuta più usata del mese, di solito €).
    val currencies = remember {
        mutableStateMapOf<Long, String>().apply { ids.forEach { put(it, s.budgets[it]?.currency ?: s.mainCurrency) } }
    }
    val choices = remember(s.prefs.symbols) { currencyChoices(s.prefs.symbols, *s.budgets.values.map { it.currency }.toTypedArray()) }
    MoneySheet(onDismiss = onDismiss, spacing = 10.dp, imePadding = true) {
        // Salva in alto: l'elenco delle categorie può essere lungo.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.budget_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Button(onClick = {
                values.forEach { (id, v) ->
                    val cents = MoneyParser.parseCents(v.trim())
                    val currency = currencies[id] ?: s.mainCurrency
                    if (cents != s.budgets[id]?.cents || (cents != null && s.budgets[id]?.currency != currency)) onSet(id, cents, currency)
                }
                onDismiss()
            }) { Text(stringResource(R.string.deadline_save)) }
        }
        Text(stringResource(R.string.budget_sheet_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        (listOf(0L to stringResource(R.string.budget_total)) + s.categories.map { it.id to "${it.emoji} ${it.name}" }).forEach { (id, name) ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = values[id].orEmpty(),
                    onValueChange = { v -> values[id] = v.amountChars(12) },
                    label = { Text(name) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                CurrencyButton(currencies[id] ?: s.mainCurrency, choices, onPick = { currencies[id] = it }, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** Abbonamenti: elenco con prossimo pagamento e totale al mese. */
@Composable
fun SubscriptionsCard(s: MoneyUiState, onAdd: () -> Unit, onOpen: (Subscription) -> Unit) {
    ElevatedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Autorenew, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.subs_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = onAdd) { IconLabel(Icons.Rounded.Add, stringResource(R.string.subs_add), gap = 4.dp) }
            }
            if (s.subscriptions.isEmpty()) {
                Text(stringResource(R.string.subs_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            val monthly = BudgetMath.monthlySubscriptions(s.subscriptions)
            Text(
                stringResource(R.string.subs_monthly, monthly.entries.joinToString(" + ") { (cur, c) -> Currencies.format(c, cur) }),
                style = MaterialTheme.typography.titleSmall,
            )
            s.subscriptions.forEach { sub ->
                val deadline = sub.deadlineId?.let { s.subscriptionDeadlines[it] }
                val next = deadline?.dueDate
                // Con una fine (mutuo, debito): quanto tempo e quanti soldi restano (scelta dell'utente del 23/11/2026).
                val left = remember(deadline, sub) {
                    if (deadline == null || sub.endDay == null) emptyList()
                    else SubscriptionEnd.payments(deadline.dueDate, sub.everyMonths, sub.endDay, deadline.monthDay)
                }
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(sub) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(sub.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            next?.let { stringResource(R.string.subs_next, it.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))) }
                                ?: stringResource(R.string.subs_no_reminder),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (left.isNotEmpty()) {
                            Text(
                                leftLabel(sub.cents, sub.currency, sub.everyMonths, left, sub.interestBp, startDay(sub.createdAt, left.first())),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Currencies.format(sub.cents, sub.currency), style = MaterialTheme.typography.titleSmall)
                        Text(everyLabel(sub.everyMonths), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun everyLabel(months: Int): String = when (months) {
    1 -> stringResource(R.string.subs_monthly_short)
    12 -> stringResource(R.string.subs_yearly_short)
    else -> pluralStringResource(R.plurals.subs_every_months, months, months)
}

/**
 * «Restano 5 anni · 5.000,00 € da pagare»: anni per le spese annuali, mesi per le altre (scelta dell'utente del
 * 23/11/2026); [payments] = pagamenti che restano, compreso il prossimo.
 */
@Composable
private fun leftLabel(cents: Long, currency: String, everyMonths: Int, payments: List<LocalDate>, interestBp: Int, start: LocalDate): String {
    val money = Currencies.format(SubscriptionEnd.remainingCents(cents, payments, interestBp, start), currency)
    return if (everyMonths == 12) {
        pluralStringResource(R.plurals.subs_left_years, payments.size, payments.size, money)
    } else {
        val months = payments.size * everyMonths.coerceAtLeast(1)
        pluralStringResource(R.plurals.subs_left_months, months, months, money)
    }
}

/** Inizio della spesa ricorrente (da qui si contano gli anni degli interessi); mai dopo il prossimo pagamento. */
private fun startDay(createdAt: Long, next: LocalDate): LocalDate {
    val created = if (createdAt > 0) Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault()).toLocalDate() else LocalDate.now()
    return minOf(created, next)
}

/**
 * Nuova spesa ricorrente o modifica: nome, importo, ogni quanto, prossimo pagamento, fine (data dell'ultimo pagamento
 * o numero di rate) con gli interessi, categoria, registrazione automatica.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubscriptionSheet(
    initial: Subscription?,
    initialDeadline: Deadline?,
    s: MoneyUiState,
    onSave: (Subscription, LocalDate) -> Unit,
    onDelete: (Subscription) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialNext = initialDeadline?.dueDate
    var name by rememberSaveable { mutableStateOf(initial?.name ?: "") }
    var amount by rememberSaveable { mutableStateOf(initial?.cents?.let(::centsText).orEmpty()) }
    var currency by rememberSaveable { mutableStateOf(initial?.currency ?: Currencies.currencyOf(s.prefs.symbols.first())) }
    var every by rememberSaveable { mutableIntStateOf(initial?.everyMonths ?: 1) }
    var next by rememberSaveable { mutableLongStateOf((initialNext ?: LocalDate.now().plusMonths(1).withDayOfMonth(1)).toEpochDay()) }
    // Fine (scelta dell'utente del 23/11/2026, tutte e due le possibilità): 0 = senza fine, 1 = data dell'ultimo
    // pagamento, 2 = numero di rate. Si salva sempre la data: riaprendo si vede la data.
    var endMode by rememberSaveable { mutableIntStateOf(if (initial?.endDay != null) 1 else 0) }
    var endDay by rememberSaveable { mutableLongStateOf(initial?.endDay?.toEpochDay() ?: -1L) }
    var countText by rememberSaveable { mutableStateOf("") }
    val decimalComma = remember { DecimalFormatSymbols.getInstance().decimalSeparator == ',' }
    var interest by rememberSaveable { mutableStateOf(SubscriptionEnd.interestText(initial?.interestBp ?: 0, decimalComma)) }
    var pickEnd by remember { mutableStateOf(false) }
    val nextDate = LocalDate.ofEpochDay(next)
    // Il giorno scelto della scadenza resta se la data non cambia (31 → 28 febbraio → 31 marzo), come al salvataggio.
    val monthDay = if (initialDeadline != null && initialDeadline.monthDay > 0 && initialDeadline.dueDate == nextDate) initialDeadline.monthDay else nextDate.dayOfMonth
    val count = countText.toIntOrNull()?.takeIf { it in 1..SubscriptionEnd.MAX_PAYMENTS }
    val end: LocalDate? = when (endMode) {
        1 -> endDay.takeIf { it >= 0 }?.let(LocalDate::ofEpochDay)
        2 -> count?.let { SubscriptionEnd.lastPayment(nextDate, every, it, monthDay) }
        else -> null
    }
    val endOk = endMode == 0 || (end != null && !end.isBefore(nextDate))
    val interestBp = SubscriptionEnd.parseInterest(interest)
    val interestOk = endMode == 0 || interestBp != null
    // Nuovo abbonamento: proposta la categoria "Abbonamenti" (🔁), se c'è.
    var categoryId by rememberSaveable { mutableStateOf(if (initial != null) initial.categoryId else s.categories.firstOrNull { c -> c.emoji == "🔁" }?.id) }
    var auto by rememberSaveable { mutableStateOf(initial?.autoRecord ?: true) }
    var pickDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val cents = MoneyParser.parseCents(amount.trim())

    MoneySheet(onDismiss = onDismiss, imePadding = true) {
        Text(stringResource(if (initial == null) R.string.subs_new else R.string.subs_edit), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, label = { Text(stringResource(R.string.subs_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = amount,
                onValueChange = { amount = it.amountChars(12) },
                label = { Text(stringResource(R.string.money_amount)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            // Come nel movimento: tutte le valute più diffuse, non solo quelle di Lettura automatica (collaudo del 17/11/2026).
            CurrencyButton(currency, remember(s.prefs.symbols) { currencyChoices(s.prefs.symbols, initial?.currency) }, onPick = { currency = it })
        }
        Text(stringResource(R.string.subs_every), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1, 2, 3, 6, 12).forEach { m -> FilterChip(selected = every == m, onClick = { every = m }, label = { Text(everyLabel(m)) }) }
        }
        OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.fillMaxWidth()) {
            IconLabel(Icons.Rounded.Event, stringResource(R.string.subs_next, LocalDate.ofEpochDay(next).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))), gap = 8.dp)
        }
        Text(stringResource(R.string.subs_end), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = endMode == 0, onClick = { endMode = 0 }, label = { Text(stringResource(R.string.subs_end_none)) })
            FilterChip(
                selected = endMode == 1,
                onClick = {
                    // Dalle rate si passa alla loro data (senza aprire il calendario); senza niente si apre il calendario
                    // con un anno dopo il prossimo pagamento.
                    if (endMode != 1 && end == null) pickEnd = true
                    endDay = (end ?: endDay.takeIf { it >= 0 }?.let(LocalDate::ofEpochDay) ?: nextDate.plusYears(1)).toEpochDay()
                    endMode = 1
                },
                label = { Text(stringResource(R.string.subs_end_date)) },
            )
            FilterChip(
                selected = endMode == 2,
                onClick = {
                    // Dalla data si passa alle rate che restano fino a lì.
                    if (endMode == 1 && end != null && !end.isBefore(nextDate)) {
                        countText = SubscriptionEnd.payments(nextDate, every, end, monthDay).size.toString()
                    }
                    endMode = 2
                },
                label = { Text(stringResource(R.string.subs_end_count)) },
            )
        }
        if (endMode == 1) {
            OutlinedButton(onClick = { pickEnd = true }, modifier = Modifier.fillMaxWidth()) {
                IconLabel(Icons.Rounded.EventBusy, stringResource(R.string.subs_last, (end ?: nextDate).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))), gap = 8.dp)
            }
        }
        if (endMode == 2) {
            OutlinedTextField(
                value = countText,
                onValueChange = { v -> countText = v.filter(Char::isDigit).take(4) },
                label = { Text(stringResource(R.string.subs_count_field)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                supportingText = end?.let { e -> { Text(stringResource(R.string.subs_last, e.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)))) } },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (endMode != 0) {
            OutlinedTextField(
                value = interest,
                onValueChange = { v -> interest = SubscriptionEnd.interestChars(v) },
                label = { Text(stringResource(R.string.subs_interest)) },
                singleLine = true,
                isError = interestBp == null,
                supportingText = { Text(stringResource(if (interestBp == null) R.string.subs_interest_invalid else R.string.subs_interest_desc)) },
                // La stessa tastiera dell'importo (richiesta dell'utente, giro 14, test 10.1, 27/11/2026): Gboard ha il «-»
                // per gli interessi negativi; prima era quella con le lettere, per le tastiere numeriche senza il meno.
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            val c = cents
            when {
                end != null && end.isBefore(nextDate) -> Text(stringResource(R.string.subs_end_before), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                end != null && c != null && c > 0 && interestBp != null -> {
                    val left = remember(nextDate, every, end, monthDay) { SubscriptionEnd.payments(nextDate, every, end, monthDay) }
                    Text(
                        leftLabel(c, currency, every, left, interestBp, startDay(initial?.createdAt ?: 0L, nextDate)),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
        }
        if (s.categories.isNotEmpty()) {
            Text(stringResource(R.string.money_category), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                s.categories.forEach { c ->
                    FilterChip(selected = categoryId == c.id, onClick = { categoryId = if (categoryId == c.id) null else c.id }, label = { Text("${c.emoji} ${c.name}") })
                }
            }
        }
        Row(Modifier.fillMaxWidth().clickable { auto = !auto }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.subs_auto), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.subs_auto_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = auto, onCheckedChange = { auto = it })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (initial != null) {
                OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.deadline_delete)) }
            }
            Button(
                onClick = {
                    val c = cents ?: return@Button
                    onSave(
                        // Data di inizio ed eventuale eliminazione restano (prima modificandolo l'inizio diventava oggi).
                        Subscription(
                            initial?.id ?: 0L, name.trim(), c, currency, categoryId, every, initial?.deadlineId, auto, initial?.createdAt ?: 0L, initial?.deletedAt,
                            endDay = end, interestBp = if (end != null) interestBp ?: 0 else 0,
                        ),
                        LocalDate.ofEpochDay(next),
                    )
                    onDismiss()
                },
                enabled = name.isNotBlank() && (cents ?: 0) > 0 && endOk && interestOk,
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.deadline_save)) }
        }
    }
    if (pickDate) {
        DayPicker(
            initial = LocalDate.ofEpochDay(next),
            onPick = { d -> next = d.toEpochDay(); pickDate = false },
            onClear = null,
            onDismiss = { pickDate = false },
        )
    }
    if (pickEnd) {
        DayPicker(
            initial = end ?: nextDate.plusYears(1),
            onPick = { d -> endDay = d.toEpochDay(); pickEnd = false },
            onClear = null,
            onDismiss = { pickEnd = false },
        )
    }
    if (confirmDelete && initial != null) {
        ConfirmDialog(
            text = stringResource(R.string.subs_delete_confirm, initial.name),
            confirmLabel = stringResource(R.string.deadline_delete),
            onConfirm = { confirmDelete = false; onDelete(initial); onDismiss() },
            onDismiss = { confirmDelete = false },
        )
    }
}
