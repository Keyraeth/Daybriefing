package it.daybriefing.app.money

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.LocalToday
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.sheetCloser
import it.daybriefing.app.dashboard.components.onLongPressBefore
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.money.Expense
import it.daybriefing.app.data.money.ExpenseCategory
import it.daybriefing.app.data.money.InstalledApp
import it.daybriefing.app.data.money.MoneyApps
import it.daybriefing.app.data.money.MoneyListenerService
import it.daybriefing.app.data.money.MoneyParser
import it.daybriefing.app.data.money.MoneyRepository.Companion.CATEGORY_COLORS
import it.daybriefing.app.model.Clock
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.model.minuteOfDayToTime
import it.daybriefing.app.shopping.DayPicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

// ---------------- Spesa: nuova / modifica ----------------

/** Spesa nuova proposta da un testo: si cerca l'importo nel testo, la descrizione è già scritta. */
data class ExpensePrefill(val text: String, val note: String)

/** Spesa esistente da aprire (es. dalla ricerca): si va al suo mese e si apre. */
data class ExpenseOpen(val month: YearMonth, val id: Long)

/**
 * Data proposta per una spesa nuova. Nel mese corrente: il giorno che si vede in 'Oggi' ([today], la data dell'app)
 * con l'ora vera; nel mezzo minuto dopo mezzanotte, prima che 'Oggi' passi al giorno nuovo, si proponeva il giorno
 * dell'orologio e la spesa compariva per qualche secondo in «In arrivo» (scelta dell'utente del 26/11/2026, «Il giorno
 * di 'Oggi'», revisione punto 114; come cose da fare, dosi e umore). Il mese corrente si decide anche lui con la data
 * dell'app, come la scheda (revisione, punto 102). In un altro mese: l'ultimo giorno di quel mese alle 12:00.
 */
internal fun newExpenseAt(month: YearMonth, today: LocalDate, now: LocalDateTime): LocalDateTime =
    if (month == YearMonth.from(today)) today.atTime(now.toLocalTime()) else month.atEndOfMonth().atTime(12, 0)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExpenseSheet(
    initial: Expense?,
    categories: List<ExpenseCategory>,
    symbols: List<String>,
    month: YearMonth,
    onSave: (Expense) -> Unit,
    onDelete: (Expense) -> Unit,
    onSaveCategory: (ExpenseCategory, (Long) -> Unit) -> Unit,
    /** Elimina la categoria; la funzione passata riceve dove sono finiti i suoi movimenti (null = da assegnare). */
    onDeleteCategory: (Long, (Long?) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    /** Nuova spesa da un testo (condiviso): importo e simbolo trovati nel testo, descrizione proposta. */
    prefill: ExpensePrefill? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val close = sheetCloser(sheetState, onDismiss)
    // Le valute più diffuse ci sono sempre, anche senza averle scelte in Lettura automatica (collaudo del 17/11/2026).
    val choices = remember(symbols, initial) { currencyChoices(symbols, initial?.currency) }
    // Nel testo si cercano anche i codici scelti («Fr.», «PLN»), che diventano la loro valuta.
    val found = remember(prefill, choices) { prefill?.let { p -> MoneyParser.find(p.text, symbols + choices) } }
    var amount by rememberSaveable { mutableStateOf((initial?.cents ?: found?.cents)?.let(::centsText).orEmpty()) }
    var currency by rememberSaveable { mutableStateOf(initial?.currency ?: found?.symbol ?: choices.first()) }
    var income by rememberSaveable { mutableStateOf(initial?.income ?: (prefill?.let { MoneyParser.looksLikeIncome(it.text) } ?: false)) }
    var categoryId by rememberSaveable { mutableStateOf(initial?.categoryId) }
    // Categoria scelta eliminata mentre l'editor è aperto senza che `onDeleteCategory` lo avvisi (domanda «riassegnarli?»
    // ripresa dopo che Android aveva chiuso l'app): si segue la spesa salvata, i cui movimenti sono stati spostati
    // (null per una spesa nuova). Prima «Salva» la rimetteva nella categoria eliminata (revisione, parte 3 punto 41).
    // Quando l'eliminazione parte da questo editor ([deleting]) ci pensa `onDeleteCategory`, che sa dove sono finiti.
    var deleting by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(categories, initial?.categoryId) {
        if (categories.isNotEmpty() && categoryId != null && categoryId != deleting && categories.none { it.id == categoryId }) {
            categoryId = initial?.categoryId
        }
    }
    var note by rememberSaveable { mutableStateOf(initial?.note ?: prefill?.note ?: "") }
    val defaultAt = newExpenseAt(month, LocalToday.current, LocalDateTime.now())
    var epochDay by rememberSaveable { mutableLongStateOf((initial?.at ?: defaultAt).toLocalDate().toEpochDay()) }
    var minute by rememberSaveable { mutableIntStateOf((initial?.at ?: defaultAt).let { it.hour * 60 + it.minute }) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var newCategory by remember { mutableStateOf(false) }
    var editCategory by remember { mutableStateOf<ExpenseCategory?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val cents = MoneyParser.parseCents(amount.trim())

    AppSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        SheetColumn(spacing = 14.dp, imePadding = true) {
            Text(
                stringResource(if (initial == null) R.string.money_new else R.string.money_edit),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            initial?.sourceApp?.let {
                Text(stringResource(R.string.money_from_app, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(selected = !income, onClick = { income = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) {
                    Text(stringResource(R.string.money_expense))
                }
                SegmentedButton(selected = income, onClick = { income = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) {
                    Text(stringResource(R.string.money_income))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it.amountChars(14) },
                    label = { Text(stringResource(R.string.money_amount)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    textStyle = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.medium,
                )
                CurrencyButton(currency, choices, onPick = { currency = it })
            }
            if (!income) {
                Text(stringResource(R.string.money_category), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    categories.forEach { c ->
                        // Tenendo premuto si modifica o si elimina (come in Lettura automatica).
                        FilterChip(
                            selected = categoryId == c.id,
                            onClick = { categoryId = if (categoryId == c.id) null else c.id },
                            label = { Text("${c.emoji} ${c.name}") },
                            modifier = Modifier.onLongPressBefore(c) { editCategory = c },
                        )
                    }
                    AssistChip(onClick = { newCategory = true }, label = { Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.money_category_new)) })
                }
                Text(stringResource(R.string.money_category_hold), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(120) },
                label = { Text(stringResource(R.string.money_note)) },
                // Va a capo: una nota lunga si legge tutta (fino a 120 caratteri).
                minLines = 1,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.CalendarMonth, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)))
                }
                OutlinedButton(onClick = { pickTime = true }) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(hhmm(minute / 60, minute % 60))
                }
            }
            Button(
                onClick = {
                    onSave(
                        Expense(
                            id = initial?.id ?: 0L,
                            cents = cents ?: 0,
                            currency = currency,
                            income = income,
                            categoryId = if (income) null else categoryId,
                            note = note,
                            sourceApp = initial?.sourceApp,
                            at = LocalDate.ofEpochDay(epochDay).atTime(minuteOfDayToTime(minute)),
                            auto = initial?.auto ?: false,
                        ),
                    )
                    close()
                },
                enabled = cents != null && cents > 0,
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

    if (pickDate) {
        DayPicker(
            initial = LocalDate.ofEpochDay(epochDay),
            onPick = { d -> epochDay = d.toEpochDay(); pickDate = false },
            onClear = null,
            onDismiss = { pickDate = false },
        )
    }
    if (pickTime) {
        val state = rememberTimePickerState(initialHour = minute / 60, initialMinute = minute % 60, is24Hour = !Clock.twelveHour)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = { TextButton(onClick = { minute = state.hour * 60 + state.minute; pickTime = false }) { Text(stringResource(android.R.string.ok)) } },
            dismissButton = { CancelButton { pickTime = false } },
            text = { TimePicker(state = state) },
        )
    }
    if (newCategory) {
        CategoryDialog(initial = null, onSave = { c -> onSaveCategory(c) { id -> categoryId = id } }, onDelete = null, onDismiss = { newCategory = false })
    }
    editCategory?.let { c ->
        CategoryDialog(
            initial = c,
            onSave = { edited -> onSaveCategory(edited) {} },
            // Eliminata: i suoi movimenti diventano «Da assegnare» o vanno in un'altra categoria; questa spesa li segue.
            onDelete = {
                deleting = c.id
                onDeleteCategory(c.id) { to -> if (categoryId == c.id) categoryId = to; deleting = null }
            },
            onDismiss = { editCategory = null },
        )
    }
    if (confirmDelete && initial != null) {
        ConfirmDialog(
            text = stringResource(R.string.money_delete_confirm),
            confirmLabel = stringResource(R.string.deadline_delete),
            destructive = true,
            onConfirm = { confirmDelete = false; onDelete(initial); close() },
            onDismiss = { confirmDelete = false },
        )
    }
}

// ---------------- Categoria ----------------

private val emojiChoices = listOf(
    "🛒", "🍽️", "☕", "🚗", "⛽", "🚆", "🏠", "💡", "📱", "💊", "🏥", "🎬", "🎮", "📚", "🛍️", "👕",
    "🎁", "✈️", "🏖️", "🐾", "👶", "🏋️", "💇", "🔁", "🧾", "🍺", "🎵", "🧸", "🛠️", "💼", "🎓", "❤️",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryDialog(initial: ExpenseCategory?, onSave: (ExpenseCategory) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var emoji by remember { mutableStateOf(initial?.emoji ?: emojiChoices.first()) }
    var color by remember { mutableIntStateOf(initial?.color ?: CATEGORY_COLORS.first()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.money_category_new else R.string.money_category_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it.take(30) }, label = { Text(stringResource(R.string.money_category_name)) }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    emojiChoices.forEach { e ->
                        Box(
                            Modifier.size(40.dp).clip(CircleShape)
                                .background(if (e == emoji) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .clickable { emoji = e },
                            contentAlignment = Alignment.Center,
                        ) { Text(e, fontSize = 20.sp) }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CATEGORY_COLORS.forEach { c ->
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).background(Color(c))
                                .then(if (c == color) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                .clickable { color = c },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(ExpenseCategory(initial?.id ?: 0, name.trim(), emoji, color)); onDismiss() }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.deadline_save))
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = { onDelete(); onDismiss() }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                        Text(stringResource(R.string.deadline_delete))
                    }
                }
                CancelButton(onDismiss)
            }
        },
    )
}

/**
 * Categoria eliminata con molti movimenti: prima la domanda «vuoi riassegnarli tutti a un'altra categoria?», poi
 * (con Sì) la scelta tra le categorie, anche nuove. No o indietro = restano «Da assegnare».
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryReassignDialog(
    r: CategoryReassign,
    categories: List<ExpenseCategory>,
    onSaveCategory: (ExpenseCategory, (Long) -> Unit) -> Unit,
    onAnswer: (Long?) -> Unit,
) {
    var pick by remember(r) { mutableStateOf(false) }
    var newCategory by remember(r) { mutableStateOf(false) }
    // Un tocco fuori non risponde «No» per sbaglio: si risponde coi tasti (indietro = No).
    val props = androidx.compose.ui.window.DialogProperties(dismissOnClickOutside = false)
    if (!pick) {
        AlertDialog(
            onDismissRequest = { onAnswer(null) },
            properties = props,
            text = { Text(pluralStringResource(R.plurals.money_reassign_ask, r.count, r.count, r.name)) },
            confirmButton = { TextButton(onClick = { pick = true }) { Text(stringResource(R.string.money_reassign_yes)) } },
            dismissButton = { TextButton(onClick = { onAnswer(null) }) { Text(stringResource(R.string.money_reassign_no)) } },
        )
    } else {
        AlertDialog(
            onDismissRequest = { pick = false },
            properties = props,
            title = { Text(pluralStringResource(R.plurals.money_reassign_pick, r.count, r.count)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        categories.filter { it.id != r.id }.forEach { c ->
                            FilterChip(selected = false, onClick = { onAnswer(c.id) }, label = { Text("${c.emoji} ${c.name}") })
                        }
                        AssistChip(onClick = { newCategory = true }, label = { Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.money_category_new)) })
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { pick = false }) { Text(stringResource(R.string.money_reassign_back)) } },
        )
    }
    if (newCategory) {
        // La categoria nuova riceve subito tutti i movimenti.
        CategoryDialog(initial = null, onSave = { c -> onSaveCategory(c) { id -> onAnswer(id) } }, onDelete = null, onDismiss = { newCategory = false })
    }
}

// ---------------- Lettura automatica: spiegazione, app, simboli, categorie ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoneySettingsSheet(
    state: MoneyUiState,
    onApps: (Set<String>) -> Unit,
    onSymbols: (List<String>) -> Unit,
    onSaveCategory: (ExpenseCategory) -> Unit,
    onDeleteCategory: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var pickApps by remember { mutableStateOf(false) }
    var editCategory by remember { mutableStateOf<ExpenseCategory?>(null) }
    var addCategory by remember { mutableStateOf(false) }
    MoneySheet(onDismiss = onDismiss, spacing = 14.dp) {
        Text(stringResource(R.string.money_auto_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.money_auto_explain), style = MaterialTheme.typography.bodyMedium)

        // 1. Permesso di sistema
        Surface(
            color = if (state.listenerOn && !state.listenerStopped) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
            shape = MaterialTheme.shapes.medium,
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(
                        when {
                            state.listenerStopped -> R.string.money_auto_stopped_title
                            state.listenerOn -> R.string.money_access_on
                            else -> R.string.money_access_off
                        },
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                // Accesso concesso ma lettura ferma (Android 8 dopo un aggiornamento): solo il riavvio la sblocca.
                if (state.listenerStopped) Text(stringResource(R.string.money_auto_stopped_desc), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { runCatching { context.startActivity(MoneyListenerService.settingsIntent(context)) } }) {
                    Text(stringResource(if (state.listenerOn) R.string.money_access_manage else R.string.money_access_grant))
                }
                if (!state.listenerOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    // App installata da file: Android blocca l'accesso finché non si consentono le "impostazioni con limitazioni".
                    Text(stringResource(R.string.money_access_restricted), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ("package:" + context.packageName).toUri()))
                        }
                    }) { Text(stringResource(R.string.money_access_app_info)) }
                }
            }
        }

        // 2. App da leggere
        Text(stringResource(R.string.money_apps), style = MaterialTheme.typography.titleSmall)
        val labels = remember(state.prefs.apps) { state.prefs.apps.map { MoneyApps.label(context, it) }.sorted() }
        Text(
            if (labels.isEmpty()) stringResource(R.string.money_apps_none) else labels.joinToString(", "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { pickApps = true }) {
            Icon(Icons.Rounded.Apps, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.money_apps_choose))
        }

        // 3. Simboli di valuta
        Text(stringResource(R.string.money_symbols), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.money_symbols_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SymbolPicker(state.prefs.symbols, onSymbols)

        // 4. Categorie
        Text(stringResource(R.string.money_categories), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            state.categories.forEach { c -> AssistChip(onClick = { editCategory = c }, label = { Text("${c.emoji} ${c.name}") }) }
            AssistChip(onClick = { addCategory = true }, label = { Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.money_category_new)) })
        }
    }
    if (pickApps) AppPickerSheet(state.prefs.apps, onApps, onDismiss = { pickApps = false })
    editCategory?.let { c ->
        CategoryDialog(c, onSave = onSaveCategory, onDelete = { onDeleteCategory(c.id) }, onDismiss = { editCategory = null })
    }
    if (addCategory) CategoryDialog(null, onSave = onSaveCategory, onDelete = null, onDismiss = { addCategory = false })
}

/**
 * Simboli scelti (con la ×), i più diffusi da toccare subito, la ricerca nell'elenco completo e,
 * se un simbolo non c'è, "Aggiungi «X»" (un solo carattere).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SymbolPicker(selected: List<String>, onChange: (List<String>) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val locale = Locale.getDefault()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        selected.forEach { s ->
            InputChip(
                selected = true,
                onClick = { if (selected.size > 1) onChange(selected - s) },
                label = { Text(s, style = MaterialTheme.typography.titleMedium) },
                trailingIcon = if (selected.size > 1) ({ Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.money_symbol_remove, s), modifier = Modifier.size(16.dp)) }) else null,
            )
        }
    }
    Text(stringResource(R.string.money_symbols_popular), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Currencies.popular.filter { it.symbol !in selected }.forEach { c ->
            SuggestionChip(onClick = { onChange(selected + c.symbol) }, label = { Text("${c.symbol}  ${c.name(locale)}") })
        }
    }
    OutlinedTextField(
        value = query,
        onValueChange = { query = it.take(30) },
        label = { Text(stringResource(R.string.money_symbols_search)) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
    )
    if (query.isNotBlank()) {
        val q = query.trim()
        val found = Currencies.all.filter { c ->
            // Anche i codici di lettere («chf», «PLN»): maiuscole indifferenti.
            c.symbol.equals(q, ignoreCase = true) || c.nameIt.contains(q, ignoreCase = true) || c.nameEn.contains(q, ignoreCase = true)
        }
        found.take(8).forEach { c ->
            val already = c.symbol in selected
            ListItem(
                headlineContent = { Text(c.name(locale)) },
                leadingContent = { Text(c.symbol, style = MaterialTheme.typography.titleLarge) },
                trailingContent = { if (already) Icon(Icons.Rounded.Check, contentDescription = null) },
                modifier = Modifier.clip(MaterialTheme.shapes.small).clickable(enabled = !already) { onChange(selected + c.symbol); query = "" },
            )
        }
        // Un simbolo che non è in elenco: si aggiunge così com'è (un carattere solo).
        val codePoints = q.codePointCount(0, q.length)
        if (found.none { it.symbol.equals(q, ignoreCase = true) } && q !in selected) {
            if (codePoints == 1 && !q[0].isLetterOrDigit()) {
                TextButton(onClick = { onChange(selected + q); query = "" }) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.money_symbol_add, q))
                }
            } else if (found.isEmpty()) {
                // Chi cerca il nome di una valuta che non c'è non deve leggere un errore: «Nessuna valuta trovata»
                // e poi come aggiungere un simbolo (scelta dell'utente del 20/11/2026, collaudo giro 10, test 8.4).
                Text(stringResource(R.string.money_symbol_one_char), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Elenco delle app installate (prima banche e pagamenti), con ricerca e caselle. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppPickerSheet(selected: Set<String>, onChange: (Set<String>) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.Default) { MoneyApps.installed(context) } }
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by remember { mutableStateOf(selected) }
    AppSheet(onDismissRequest = { onChange(chosen); onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 20.dp)) {
            Text(stringResource(R.string.money_apps_choose), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.money_apps_search)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            )
            Spacer(Modifier.height(8.dp))
            val list = apps
            if (list == null) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                val shown = list.filter { query.isBlank() || it.label.contains(query, ignoreCase = true) }
                LazyColumn(Modifier.weight(1f)) {
                    items(shown, key = { it.packageName }) { app ->
                        val on = app.packageName in chosen
                        ListItem(
                            headlineContent = { Text(app.label) },
                            supportingContent = if (app.suggested) ({ Text(stringResource(R.string.money_apps_suggested)) }) else null,
                            leadingContent = {
                                val bmp = remember(app.packageName) { runCatching { app.icon?.toBitmap(96, 96)?.asImageBitmap() }.getOrNull() }
                                if (bmp != null) Image(bmp, contentDescription = null, modifier = Modifier.size(40.dp))
                                else Icon(Icons.Rounded.Android, contentDescription = null, modifier = Modifier.size(40.dp))
                            },
                            trailingContent = { Checkbox(checked = on, onCheckedChange = null) },
                            modifier = Modifier.clickable { chosen = if (on) chosen - app.packageName else chosen + app.packageName },
                        )
                    }
                }
            }
            Button(onClick = { onChange(chosen); onDismiss() }, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Text(stringResource(R.string.money_apps_done, chosen.size))
            }
        }
    }
}
