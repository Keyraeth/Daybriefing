package it.daybriefing.app.shopping

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.shopping.MatchKind
import it.daybriefing.app.data.shopping.ReceiptLine
import it.daybriefing.app.data.shopping.ShoppingList
import it.daybriefing.app.money.CancelButton
import it.daybriefing.app.money.MoneySheet
import it.daybriefing.app.money.SheetTitle
import it.daybriefing.app.ui.theme.StatusColors

/** Cosa fare di una riga dello scontrino. */
private sealed interface Choice {
    data class Item(val id: Long) : Choice
    data object Add : Choice
    data object Skip : Choice
}

/**
 * Compilazione guidata dallo scontrino: prima le domande sulle righe in dubbio ("a cosa corrisponde?"),
 * poi gli abbinamenti sicuri (modificabili), infine i prodotti che non erano in lista, da aggiungere o no.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReceiptReviewSheet(
    l: ShoppingList,
    r: ReceiptState.Review,
    currency: String,
    onApply: (prices: Map<Long, Long>, extras: List<ReceiptLine>) -> Unit,
    onDismiss: () -> Unit,
) {
    val matches = r.matches
    val choices = remember(r) {
        mutableStateMapOf<Int, Choice>().apply {
            matches.forEachIndexed { i, m ->
                when (m.kind) {
                    MatchKind.SURE -> put(i, Choice.Item(m.itemId!!))
                    MatchKind.EXTRA -> put(i, Choice.Add)
                    MatchKind.DOUBT -> Unit // risponde l'utente
                }
            }
        }
    }
    var picking by remember { mutableStateOf<Int?>(null) }
    val names = remember(l.items) { l.items.associate { it.id to it.name } }
    val doubts = matches.indices.filter { matches[it].kind == MatchKind.DOUBT }
    val sure = matches.indices.filter { matches[it].kind == MatchKind.SURE }
    val extras = matches.indices.filter { matches[it].kind == MatchKind.EXTRA }
    val unanswered = doubts.count { it !in choices }
    val read = matches.sumOf { it.line.cents }

    MoneySheet(onDismiss = onDismiss, fullHeight = true) {
        SheetTitle(stringResource(R.string.receipt_review_title))
        Text(
            pluralStringResource(R.plurals.receipt_read_n, matches.size, matches.size, Currencies.format(read, currency)),
            style = MaterialTheme.typography.bodyMedium,
        )
        r.totalCents?.let { total ->
            Text(stringResource(R.string.receipt_total, Currencies.format(total, currency)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (total != read) {
                Text(stringResource(R.string.receipt_total_differs), style = MaterialTheme.typography.bodySmall, color = StatusColors.Warning)
            }
        }

        // ---- Domande ----
        if (doubts.isNotEmpty()) {
            SectionTitle(stringResource(R.string.receipt_doubts))
            doubts.forEach { i ->
                val m = matches[i]
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LineText(m.line, currency)
                        Text(stringResource(R.string.receipt_what_is), style = MaterialTheme.typography.bodyMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            m.candidates.take(3).forEach { id ->
                                FilterChip(selected = choices[i] == Choice.Item(id), onClick = { choices[i] = Choice.Item(id) }, label = { Text(names[id].orEmpty()) })
                            }
                            val other = (choices[i] as? Choice.Item)?.id?.takeIf { it !in m.candidates.take(3) }
                            FilterChip(
                                selected = other != null,
                                onClick = { picking = i },
                                label = { Text(other?.let { names[it] } ?: stringResource(R.string.receipt_other_item)) },
                            )
                            FilterChip(selected = choices[i] == Choice.Add, onClick = { choices[i] = Choice.Add }, label = { Text(stringResource(R.string.receipt_add_new)) })
                            FilterChip(selected = choices[i] == Choice.Skip, onClick = { choices[i] = Choice.Skip }, label = { Text(stringResource(R.string.receipt_skip)) })
                        }
                    }
                }
            }
        }

        // ---- Abbinati ----
        if (sure.isNotEmpty()) {
            SectionTitle(stringResource(R.string.receipt_matched))
            sure.forEach { i -> MatchRow(matches[i].line, currency, choices[i], names) { picking = i } }
        }

        // ---- Non in lista ----
        if (extras.isNotEmpty()) {
            SectionTitle(stringResource(R.string.receipt_extras))
            Text(stringResource(R.string.receipt_extras_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            extras.forEach { i ->
                val c = choices[i]
                if (c is Choice.Item) {
                    MatchRow(matches[i].line, currency, c, names) { picking = i }
                } else {
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                            .toggleable(value = c == Choice.Add, role = Role.Checkbox) { on -> choices[i] = if (on) Choice.Add else Choice.Skip }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = c == Choice.Add, onCheckedChange = null, modifier = Modifier.padding(8.dp))
                        Box(Modifier.weight(1f)) { LineText(matches[i].line, currency) }
                        IconButton(onClick = { picking = i }) { Icon(Icons.Rounded.Link, contentDescription = stringResource(R.string.receipt_link_item)) }
                    }
                }
            }
        }

        if (unanswered > 0) {
            Text(pluralStringResource(R.plurals.receipt_unanswered, unanswered, unanswered), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Text(stringResource(R.string.receipt_apply_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(
            onClick = {
                val prices = mutableMapOf<Long, Long>()
                val add = mutableListOf<ReceiptLine>()
                matches.forEachIndexed { i, m ->
                    when (val c = choices[i]) {
                        is Choice.Item -> prices[c.id] = (prices[c.id] ?: 0L) + m.line.cents
                        Choice.Add -> add += m.line
                        else -> Unit
                    }
                }
                onApply(prices, add)
            },
            enabled = unanswered == 0,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.receipt_apply)) }
        TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(android.R.string.cancel)) }
    }

    picking?.let { i ->
        ItemChooser(
            line = matches[i].line,
            currency = currency,
            items = l.items.map { it.id to it.name },
            onPick = { c -> choices[i] = c; picking = null },
            onDismiss = { picking = null },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
}

/** «LATTE PS 1L» · 1,29 €, come scritto sullo scontrino. */
@Composable
private fun LineText(line: ReceiptLine, currency: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("«${line.text}»", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(8.dp))
        Text(Currencies.format(line.cents, currency), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MatchRow(line: ReceiptLine, currency: String, choice: Choice?, names: Map<Long, String>, onChange: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            LineText(line, currency)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(4.dp))
                Text(
                    when (choice) {
                        is Choice.Item -> names[choice.id].orEmpty()
                        Choice.Add -> stringResource(R.string.receipt_add_new)
                        else -> stringResource(R.string.receipt_skip)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.receipt_change), modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A quale articolo della lista corrisponde una riga (oppure aggiungerla come nuova o ignorarla). */
@Composable
private fun ItemChooser(line: ReceiptLine, currency: String, items: List<Pair<Long, String>>, onPick: (Choice) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.receipt_what_is)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LineText(line, currency)
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(items, key = { it.first }) { (id, name) -> ChoiceRow(name) { onPick(Choice.Item(id)) } }
                    item(key = "add") { ChoiceRow(stringResource(R.string.receipt_add_new), MaterialTheme.colorScheme.primary) { onPick(Choice.Add) } }
                    item(key = "skip") { ChoiceRow(stringResource(R.string.receipt_skip), MaterialTheme.colorScheme.onSurfaceVariant) { onPick(Choice.Skip) } }
                }
            }
        },
        confirmButton = {},
        dismissButton = { CancelButton(onDismiss) },
    )
}

@Composable
private fun ChoiceRow(text: String, color: Color = Color.Unspecified, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = color,
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 12.dp),
    )
}
