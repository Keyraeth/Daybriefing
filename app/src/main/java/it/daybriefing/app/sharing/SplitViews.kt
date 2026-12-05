package it.daybriefing.app.sharing

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import it.daybriefing.app.dashboard.components.LocalAppMessages
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import it.daybriefing.app.R
import it.daybriefing.app.money.CancelButton
import it.daybriefing.app.money.IconLabel
import it.daybriefing.app.money.MoneyCard
import it.daybriefing.app.money.MoneySheet
import it.daybriefing.app.money.amountChars
import it.daybriefing.app.money.centsText
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.DialogResizesWithKeyboard
import it.daybriefing.app.data.ItalianAd
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.money.MoneyParser
import it.daybriefing.app.data.sharing.Debt
import it.daybriefing.app.data.sharing.ShareProblem
import it.daybriefing.app.data.sharing.SharingRepository
import it.daybriefing.app.data.sharing.SplitEntry
import it.daybriefing.app.data.sharing.SplitExpense
import it.daybriefing.app.data.sharing.SplitList
import it.daybriefing.app.data.sharing.SplitMath
import it.daybriefing.app.data.sharing.SplitMeta
import it.daybriefing.app.shopping.DayPicker
import it.daybriefing.app.ui.theme.StatusColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Etichetta negli elenchi e nelle scelte: "Marco (tu)", "Giulia", "Persona uscita". */
@Composable
private fun SplitList.labelOf(uid: String): String {
    val m = members.firstOrNull { it.uid == uid }
    return if (m?.me == true) stringResource(R.string.profile_me, m.name ?: "…") else nameOf(uid).firstUpper()
}

/** Prima lettera maiuscola: «persona uscita» all'inizio di una frase o di un nome (giro 14, test 12.x). */
private fun String.firstUpper() = replaceFirstChar { it.titlecase(Locale.getDefault()) }

/** Nome dentro una frase ("pagato da te", "Giulia ti deve..."); chi è uscito resta nei conti come "persona uscita". */
@Composable
private fun SplitList.nameOf(uid: String): String {
    val m = members.firstOrNull { it.uid == uid }
    return when {
        m?.me == true -> stringResource(R.string.split_you)
        m?.name != null -> m.name
        else -> stringResource(R.string.split_someone)
    }
}

/** Riquadro "Spese in comune" nella scheda Spese: le liste con il saldo, nuova lista, "Ho un codice". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SplitListsCard(vm: SplitsViewModel = viewModel(factory = SplitsViewModel.Factory)) {
    val lists by vm.lists.collectAsStateWithLifecycle()
    val myName by vm.myName.collectAsStateWithLifecycle()
    val ops by vm.ops.collectAsStateWithLifecycle()
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var showNew by rememberSaveable { mutableStateOf(false) }
    var showJoin by rememberSaveable { mutableStateOf(false) }

    MoneyCard(title = stringResource(R.string.split_title), icon = Icons.Rounded.Groups) {
        val l = lists
        if (l.isNullOrEmpty()) {
            Text(stringResource(R.string.split_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            // Aprendo una lista si toglie il messaggio di un'operazione di prima (es. «Ho un codice» con un codice già
            // usato): restava e compariva in cima alla lista, come se la lista avesse un problema (collaudo giro 10).
            l.forEach { list -> SplitListRow(list) { vm.clearProblem(); openId = list.id } }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { vm.clearProblem(); showNew = true }) { IconLabel(Icons.Rounded.Add, stringResource(R.string.split_new)) }
            OutlinedButton(onClick = { vm.clearProblem(); showJoin = true }) { IconLabel(Icons.Rounded.GroupAdd, stringResource(R.string.sharing_have_code)) }
        }
    }

    if (showNew) {
        NewSplitDialog(
            myName = myName.orEmpty(),
            busy = ops.busy,
            problem = ops.problem,
            onCreate = { meta, name -> vm.create(meta, name) { id -> showNew = false; openId = id } },
            onDismiss = { showNew = false },
        )
    }
    if (showJoin) {
        if (myName.isNullOrBlank()) {
            // Prima il nome: le altre persone della lista lo vedono.
            NameFirstDialog(onDone = vm::setName, onDismiss = { showJoin = false })
        } else {
            JoinDialog(
                busy = ops.busy,
                problem = ops.problem,
                // «Ho un codice» riconosce anche gli inviti dei gruppi della giornata (più gruppi, tutti gratis).
                onJoin = { code -> vm.join(code, "") { showJoin = false } },
                onDismiss = { showJoin = false },
                title = R.string.split_join_title,
            )
        }
    }
    openId?.let { id ->
        val list = lists?.firstOrNull { it.id == id }
        if (lists != null && list == null) LaunchedEffect(id) { openId = null } // uscito o tolto
        list?.let { SplitListSheet(it, vm, onDismiss = { openId = null }) }
    }
    ops.invite?.let { (invite, name) ->
        InviteDialog(
            invite,
            onDismiss = vm::closeInvite,
            text = pluralStringResource(R.plurals.split_invite_text, SharingRepository.INVITE_HOURS, SharingRepository.INVITE_HOURS),
            message = pluralStringResource(R.plurals.split_invite_message, SharingRepository.INVITE_HOURS, name, SharingRepository.INVITE_HOURS, invite.code()),
        )
    }
}

@Composable
private fun SplitListRow(list: SplitList, onClick: () -> Unit) {
    val me = list.me?.uid
    val currency = list.meta?.currency ?: "€"
    val mine = list.debts.filter { it.from == me || it.to == me }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(list.meta?.emoji ?: "💶", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.width(44.dp))
        Column(Modifier.weight(1f)) {
            Text(list.meta?.name ?: "…", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    mine.isEmpty() -> stringResource(R.string.split_even)
                    else -> mine.map { d -> debtLine(list, d, currency) }.joinToString(" · ")
                },
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    mine.isEmpty() -> MaterialTheme.colorScheme.onSurfaceVariant
                    mine.any { it.from == me } -> StatusColors.Expense
                    else -> StatusColors.Success
                },
            )
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "Giulia ti deve 23,40 €" / "Devi 15,00 € a Luca" / "Luca deve 5,00 € ad Anna". */
@Composable
private fun debtLine(list: SplitList, d: Debt, currency: String): String {
    val me = list.me?.uid
    val amount = Currencies.format(d.cents, currency)
    val line = when (me) {
        d.to -> stringResource(R.string.split_owes_you, list.nameOf(d.from), amount)
        d.from -> stringResource(R.string.split_you_owe, amount, list.nameOf(d.to))
        else -> stringResource(R.string.split_owes, list.nameOf(d.from), amount, list.nameOf(d.to))
    }
    return ItalianAd.text(LocalContext.current.resources, line, list.nameOf(d.to)).firstUpper()
}

/** Una lista: chi deve quanto a chi (con "Salda"), le spese, le persone, inviti e uscita. */
@Composable
private fun SplitListSheet(list: SplitList, vm: SplitsViewModel, onDismiss: () -> Unit) {
    val ops by vm.ops.collectAsStateWithLifecycle()
    val currency = list.meta?.currency ?: "€"
    var editing by remember { mutableStateOf<SplitExpense?>(null) }
    var adding by remember { mutableStateOf(false) }
    var settling by remember { mutableStateOf<Debt?>(null) }
    var confirmLeave by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf(false) }
    val dayFmt = remember { DateTimeFormatter.ofPattern("d MMM") }
    // Il problema di un'operazione sulla lista (nome, invito, uscita, togliere una persona) come striscia in basso,
    // anche dentro il pannello (scelta dell'utente del 24/11/2026, capitolo 3 del consolidamento; prima una riga rossa).
    val context = LocalContext.current
    val messages = LocalAppMessages.current
    LaunchedEffect(ops.problem) {
        val p = ops.problem ?: return@LaunchedEffect
        messages.show(context.getString(problemText(p)))
        vm.clearProblem()
    }

    MoneySheet(onDismiss = onDismiss, snackbar = messages.snackbar) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(list.meta?.emoji ?: "💶", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(list.meta?.name ?: "…", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    list.members.map { list.labelOf(it.uid) }.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (list.iAmOwner) IconButton(onClick = { renaming = true }) {
                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.split_rename))
            }
        }

        // ---- Conti ----
        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.split_balances), style = MaterialTheme.typography.labelLarge)
                val debts = list.debts
                if (debts.isEmpty()) {
                    Text(stringResource(R.string.split_even), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                debts.forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(debtLine(list, d, currency), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { settling = d }) { Text(stringResource(R.string.split_settle)) }
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { adding = true }, modifier = Modifier.weight(1f)) { IconLabel(Icons.Rounded.Add, stringResource(R.string.split_add)) }
            if (list.members.size < list.max) {
                OutlinedButton(onClick = { vm.invite(list) }, enabled = !ops.busy, modifier = Modifier.weight(1f)) {
                    IconLabel(Icons.Rounded.QrCode2, stringResource(R.string.sharing_invite))
                }
            }
        }
        if (list.members.size >= list.max) {
            Text(stringResource(R.string.split_full, list.max), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (ops.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        // ---- Spese ----
        HorizontalDivider()
        Text(stringResource(R.string.split_expenses), style = MaterialTheme.typography.titleSmall)
        if (list.expenses.isEmpty()) {
            Text(stringResource(R.string.split_no_expenses), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        list.expenses.forEach { e ->
            val mine = e.author == list.me?.uid
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .then(if (mine) Modifier.clickable(role = Role.Button) { editing = e } else Modifier)
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (e.entry.settlement) Icons.Rounded.Handshake else Icons.AutoMirrored.Rounded.ReceiptLong,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    if (e.entry.settlement) {
                        val to = e.entry.shares.keys.firstOrNull().orEmpty()
                        val me = list.me?.uid
                        Text(
                            when (me) {
                                e.entry.paidBy -> stringResource(R.string.split_settled_by_you, list.nameOf(to))
                                to -> stringResource(R.string.split_settled_to_you, list.nameOf(e.entry.paidBy))
                                else -> stringResource(R.string.split_settled_line, list.nameOf(e.entry.paidBy), list.nameOf(to))
                            }.firstUpper(),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    } else {
                        Text(e.entry.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val myShare = list.me?.uid?.let { e.entry.shares[it] } ?: 0
                    Text(
                        e.date.format(dayFmt) + " · " + stringResource(R.string.split_paid_by, list.nameOf(e.entry.paidBy)) +
                            if (!e.entry.settlement && myShare > 0) " · " + stringResource(R.string.split_your_share, Currencies.format(myShare, currency)) else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(Currencies.format(e.entry.cents, currency), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            }
        }

        // ---- Persone ----
        HorizontalDivider()
        Text(stringResource(R.string.split_people), style = MaterialTheme.typography.titleSmall)
        list.members.forEach { m ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    list.labelOf(m.uid) + if (m.owner) " · " + stringResource(R.string.split_creator) else "",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                if (list.iAmOwner && !m.me) TextButton(onClick = { confirmRemove = m.uid }) { Text(stringResource(R.string.sharing_remove)) }
            }
        }
        TextButton(
            onClick = { confirmLeave = true },
            enabled = !ops.busy,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) { IconLabel(Icons.AutoMirrored.Rounded.Logout, stringResource(R.string.split_leave), gap = 8.dp) }
    }

    if (adding || editing != null) {
        SplitExpenseSheet(
            list = list,
            existing = editing,
            onSave = { entry -> vm.save(list.id, editing?.id, entry); adding = false; editing = null },
            onDelete = editing?.let { e -> { vm.delete(list.id, e.id); editing = null } },
            onDismiss = { adding = false; editing = null },
        )
    }
    settling?.let { d ->
        val amount = Currencies.format(d.cents, currency)
        ConfirmDialog(
            icon = Icons.Rounded.Handshake,
            title = stringResource(R.string.split_settle_title),
            text = ItalianAd.text(
                LocalContext.current.resources,
                when (list.me?.uid) {
                    d.from -> stringResource(R.string.split_settle_text_you_gave, amount, list.nameOf(d.to))
                    d.to -> stringResource(R.string.split_settle_text_you_got, list.nameOf(d.from), amount)
                    else -> stringResource(R.string.split_settle_text, list.nameOf(d.from), amount, list.nameOf(d.to))
                },
                list.nameOf(d.to),
            ).firstUpper(),
            confirmLabel = stringResource(R.string.split_settle),
            onConfirm = {
                vm.save(list.id, null, SplitEntry("", d.cents, d.from, mapOf(d.to to d.cents), LocalDate.now().toEpochDay(), kind = "settle"))
                settling = null
            },
            onDismiss = { settling = null },
        )
    }
    if (confirmLeave) {
        val myBalance = list.me?.uid?.let { list.balances[it] } ?: 0
        val last = list.members.size == 1
        // Ultima persona con un conto aperto: tutti e due gli avvisi (scelta dell'utente del 21/11/2026, collaudo giro
        // 11, test 6.1). Prima il conto aperto nascondeva l'avviso che la lista e le sue spese vengono eliminate.
        val open = Currencies.format(kotlin.math.abs(myBalance), currency)
        ConfirmDialog(
            title = stringResource(R.string.split_leave_title),
            text = when {
                myBalance != 0L && last -> stringResource(R.string.split_leave_open_last, open)
                myBalance != 0L -> stringResource(R.string.split_leave_open, open)
                else -> stringResource(if (last) R.string.split_leave_last else R.string.split_leave_text)
            },
            confirmLabel = stringResource(R.string.split_leave),
            onConfirm = { confirmLeave = false; vm.leave(list.id, onDismiss) },
            onDismiss = { confirmLeave = false },
        )
    }
    confirmRemove?.let { uid ->
        ConfirmDialog(
            title = stringResource(R.string.split_remove_title, list.nameOf(uid)),
            text = stringResource(R.string.split_remove_text),
            confirmLabel = stringResource(R.string.sharing_remove),
            onConfirm = { vm.remove(list.id, uid); confirmRemove = null },
            onDismiss = { confirmRemove = null },
        )
    }
    if (renaming) {
        list.meta?.let { meta ->
            SplitMetaDialog(
                title = stringResource(R.string.split_rename),
                initial = meta,
                askName = false,
                myName = "",
                busy = ops.busy,
                problem = null,
                onSave = { m, _ -> vm.rename(list.id, m); renaming = false },
                onDismiss = { renaming = false },
            )
        }
    }
}

/** Nuova spesa o modifica: titolo, importo, chi ha pagato, tra chi si divide (in parti uguali), giorno. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SplitExpenseSheet(
    list: SplitList,
    existing: SplitExpense?,
    onSave: (SplitEntry) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val e = existing?.entry
    val currency = list.meta?.currency ?: "€"
    val me = list.me?.uid.orEmpty()
    var title by rememberSaveable { mutableStateOf(e?.title.orEmpty()) }
    var amount by rememberSaveable { mutableStateOf(e?.cents?.let(::centsText).orEmpty()) }
    var paidByChoice by rememberSaveable { mutableStateOf(e?.paidBy ?: me) }
    var chosen by rememberSaveable { mutableStateOf(e?.shares?.keys?.toList() ?: list.members.map { it.uid }) }
    // Chi è uscito ma compare in una spesa vecchia resta tra le scelte.
    val people = remember(list.members, e) { (list.members.map { it.uid } + e?.shares?.keys.orEmpty() + listOfNotNull(e?.paidBy)).distinct() }
    // Spesa nuova: finché chi scrive non cambia a mano la scelta, si divide tra tutte le persone della lista, anche chi
    // entra mentre la finestra è aperta (prima restava non selezionato: scelta dell'utente del 26/11/2026, revisione
    // 124). Una spesa che si modifica resta com'era. Chi esce mentre la finestra è aperta non conta più (revisione 126).
    var amongTouched by rememberSaveable { mutableStateOf(false) }
    val among = splitAmong(isNew = e == null, touched = amongTouched, members = list.members.map { it.uid }, chosen = chosen, people = people)
    val paidBy = shownPayer(paidByChoice, people)
    var day by rememberSaveable { mutableLongStateOf(e?.day ?: LocalDate.now().toEpochDay()) }
    var pickDay by remember { mutableStateOf(false) }
    val cents = MoneyParser.parseCents(amount)
    // Un saldo («Salda») non ha titolo: modificandolo resta un saldo.
    val valid = (title.isNotBlank() || e?.settlement == true) && cents != null && cents > 0 && among.isNotEmpty() && paidBy.isNotBlank()

    MoneySheet(onDismiss = onDismiss, imePadding = true) {
        Text(
            stringResource(if (existing == null) R.string.split_add else R.string.split_edit),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        OutlinedTextField(
            value = title,
            onValueChange = { title = it.take(80) },
            label = { Text(stringResource(R.string.split_what)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = amount,
            onValueChange = { amount = it.amountChars(14) },
            label = { Text(stringResource(R.string.split_amount)) },
            suffix = { Text(currency) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.split_who_paid), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            people.forEach { u -> FilterChip(selected = paidBy == u, onClick = { paidByChoice = u }, label = { Text(list.labelOf(u)) }) }
        }
        Text(stringResource(R.string.split_among), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            people.forEach { u ->
                FilterChip(
                    selected = u in among,
                    onClick = {
                        chosen = if (u in among) among - u else among + u
                        amongTouched = true
                    },
                    label = { Text(list.labelOf(u)) },
                    leadingIcon = if (u in among) ({ Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }) else null,
                )
            }
        }
        if (cents != null && cents > 0 && among.isNotEmpty()) {
            val each = SplitMath.equalShares(cents, among).values.first()
            Text(
                stringResource(R.string.split_each, Currencies.format(each, currency)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(onClick = { pickDay = true }, modifier = Modifier.fillMaxWidth()) {
            IconLabel(Icons.Rounded.CalendarMonth, LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)), gap = 8.dp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onDelete != null) {
                OutlinedButton(onClick = onDelete, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text(stringResource(R.string.split_delete))
                }
            }
            Spacer(Modifier.weight(1f))
            Button(
                enabled = valid,
                onClick = {
                    val total = cents ?: return@Button
                    // Ordine fisso (quello delle persone) così i centesimi che avanzano vanno sempre agli stessi.
                    val shares = SplitMath.equalShares(total, people.filter { it in among })
                    onSave(SplitEntry(title.trim(), total, paidBy, shares, day, kind = e?.kind ?: "expense"))
                },
            ) { Text(stringResource(R.string.split_save)) }
        }
    }
    if (pickDay) {
        DayPicker(
            initial = LocalDate.ofEpochDay(day),
            onPick = { d -> day = d.toEpochDay(); pickDay = false },
            onClear = null,
            onDismiss = { pickDay = false },
        )
    }
}

/**
 * Tra chi si divide la spesa: le persone della lista finché in una spesa nuova chi scrive non ha toccato la scelta
 * (revisione 124), altrimenti la scelta fatta; sempre solo tra le persone mostrate ([people]). Prima chi usciva dalla
 * lista con la finestra aperta spariva dalle scelte ma restava selezionato: «A testa» contava anche lui e, se era
 * l'unico, la spesa si salvava senza parti (revisione 126).
 */
internal fun splitAmong(isNew: Boolean, touched: Boolean, members: List<String>, chosen: List<String>, people: List<String>): List<String> =
    (if (isNew && !touched) members else chosen).filter { it in people }

/** Chi ha pagato, solo se è ancora tra le scelte; se è uscito non è scelto nessuno e «Salva» resta spento (revisione 126). */
internal fun shownPayer(choice: String, people: List<String>): String = choice.takeIf { it in people }.orEmpty()

private val splitEmojis = listOf("💶", "🏠", "🏖️", "🍕", "🛒", "🚗", "🎁", "✈️", "🎉", "👨‍👩‍👧")

@Composable
private fun NewSplitDialog(myName: String, busy: Boolean, problem: ShareProblem?, onCreate: (SplitMeta, String) -> Unit, onDismiss: () -> Unit) {
    SplitMetaDialog(
        title = stringResource(R.string.split_new),
        initial = SplitMeta("", "💶", Currencies.default()),
        askName = myName.isBlank(),
        myName = myName,
        busy = busy,
        problem = problem,
        onSave = onCreate,
        onDismiss = onDismiss,
    )
}

/** Nome, simbolo e valuta della lista; il mio nome se non l'ho ancora scritto. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SplitMetaDialog(
    title: String,
    initial: SplitMeta,
    askName: Boolean,
    myName: String,
    busy: Boolean,
    problem: ShareProblem?,
    onSave: (SplitMeta, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var emoji by rememberSaveable { mutableStateOf(initial.emoji) }
    var currency by rememberSaveable { mutableStateOf(initial.currency) }
    var me by rememberSaveable { mutableStateOf(myName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Con la tastiera aperta Android 8-9 spostava la finestra in su e «Salva» restava sotto la tastiera
                // (revisione, punto 76): come «Aggiungi articolo», la finestra si accorcia.
                DialogResizesWithKeyboard()
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text(stringResource(R.string.split_name)) },
                    placeholder = { Text(stringResource(R.string.split_name_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    shape = MaterialTheme.shapes.medium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    splitEmojis.forEach { e -> FilterChip(selected = emoji == e, onClick = { emoji = e }, label = { Text(e) }) }
                }
                Text(stringResource(R.string.split_currency), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (listOf(currency) + Currencies.popular.map { it.symbol }).distinct().forEach { s ->
                        FilterChip(selected = currency == s, onClick = { currency = s }, label = { Text(s) })
                    }
                }
                if (askName) {
                    OutlinedTextField(
                        value = me,
                        onValueChange = { me = it.take(40) },
                        label = { Text(stringResource(R.string.sharing_name)) },
                        supportingText = { Text(stringResource(R.string.sharing_name_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        shape = MaterialTheme.shapes.medium,
                    )
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                problem?.let { Text(stringResource(problemText(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(SplitMeta(name.trim(), emoji, currency), me.trim()) },
                enabled = name.isNotBlank() && (!askName || me.isNotBlank()) && !busy,
            ) { Text(stringResource(R.string.split_save)) }
        },
        dismissButton = { CancelButton(onDismiss) },
    )
}

/** Prima di entrare in una lista serve il nome (lo vedono le altre persone). */
@Composable
private fun NameFirstDialog(onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var me by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sharing_name)) },
        text = {
            OutlinedTextField(
                value = me,
                onValueChange = { me = it.take(40) },
                supportingText = { Text(stringResource(R.string.sharing_name_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                shape = MaterialTheme.shapes.medium,
            )
        },
        confirmButton = { TextButton(onClick = { onDone(me.trim()) }, enabled = me.isNotBlank()) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { CancelButton(onDismiss) },
    )
}
