package it.daybriefing.app.money

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import it.daybriefing.app.R
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.money.MoneyParser
import it.daybriefing.app.dashboard.components.sheetPadding
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.DismissibleSnackbarHost
import kotlinx.coroutines.launch
import java.text.DecimalFormatSymbols
import java.util.Locale

// Pezzi d'interfaccia comuni ai riquadri e ai pannelli della scheda Spese.

/**
 * Valute da proporre: quelle scelte in Lettura automatica (i codici come la loro valuta: «Fr.» → «CHF»), le più
 * diffuse (€, $, £, ¥, ₹, ₿) e quelle già usate ([extra]).
 */
internal fun currencyChoices(symbols: List<String>, vararg extra: String?): List<String> =
    (Currencies.currenciesOf(symbols) + Currencies.popular.map { c -> c.symbol } + extra.filterNotNull()).distinct()

/**
 * Tasto con il simbolo della valuta: toccandolo si apre l'elenco [choices] con il nome accanto. Lo stesso nel
 * movimento, nell'abbonamento e nel budget (collaudo del 17/11/2026).
 */
@Composable
internal fun CurrencyButton(currency: String, choices: List<String>, onPick: (String) -> Unit, modifier: Modifier = Modifier, big: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    val style = if (big) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = if (big) Modifier.height(56.dp) else Modifier) {
            Text(currency, style = style)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { sym ->
                val name = Currencies.all.firstOrNull { c -> c.symbol == sym }?.name()
                DropdownMenuItem(
                    text = { Text(listOfNotNull(sym, name).joinToString("  "), style = MaterialTheme.typography.titleMedium) },
                    onClick = { onPick(sym); open = false },
                )
            }
        }
    }
}

/**
 * Riquadro della scheda Spese: icona, titolo (intestazione per TalkBack), [trailing] a destra e sotto il contenuto.
 * [offline] = sotto il titolo, in grigio, «Sei offline» (per i riquadri che si aggiornano da internet).
 */
@Composable
internal fun MoneyCard(
    title: String,
    icon: ImageVector,
    trailing: @Composable RowScope.() -> Unit = {},
    offline: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    ElevatedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (offline) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.offline_short), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                trailing()
            }
            content()
        }
    }
}

/**
 * Pannello dal basso (aperto del tutto) con il contenuto in [SheetColumn]. [snackbar]: messaggi in basso mostrati
 * dentro il pannello (es. «Annulla»), che è una finestra a parte e coprirebbe quelli della schermata.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MoneySheet(
    onDismiss: () -> Unit,
    spacing: Dp = 12.dp,
    fullHeight: Boolean = false,
    imePadding: Boolean = false,
    snackbar: SnackbarHostState? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    AppSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        if (snackbar == null) SheetColumn(spacing, fullHeight, imePadding, content)
        else Box {
            SheetColumn(spacing, fullHeight, imePadding, content)
            DismissibleSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Colonna che scorre dentro un pannello, con i margini dei pannelli della scheda Spese ([fullHeight]: occupa tutta l'altezza). */
@Composable
internal fun SheetColumn(spacing: Dp, fullHeight: Boolean = false, imePadding: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (fullHeight) Modifier.fillMaxHeight() else Modifier)
            .verticalScroll(rememberScrollState())
            .sheetPadding()
            .then(if (imePadding) Modifier.imePadding() else Modifier),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

/** Titolo di un pannello (intestazione per TalkBack). */
@Composable
internal fun SheetTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = modifier.semantics { heading() })
}

/** Contenuto di un pulsante: icona piccola e testo. */
@Composable
internal fun IconLabel(icon: ImageVector, text: String, gap: Dp = 6.dp) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(gap))
    Text(text)
}

@Composable
internal fun CancelButton(onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(stringResource(android.R.string.cancel)) }
}

/** Finestra per dare un nome (spedizione, lista della spesa): "Salva" lo passa a [onSave]. */
@Composable
internal fun NameDialog(title: String, initial: String, label: String, placeholder: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(label) },
                placeholder = { Text(placeholder) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(name) }) { Text(stringResource(R.string.prices_save)) } },
        dismissButton = { CancelButton(onDismiss) },
    )
}

/** Riga con icona, titolo, spiegazione e [trailing] (interruttore, matita) su fondo leggero. */
@Composable
internal fun SettingTile(icon: ImageVector, title: String, desc: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().then(modifier),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing()
        }
    }
}

/** Pulsante ⋮ con il suo menu; ogni voce riceve `close` per chiuderlo. */
@Composable
internal fun MoreMenu(content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.weather_more)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) { content { open = false } }
    }
}

@Composable
internal fun MenuItem(text: String, icon: ImageVector, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    DropdownMenuItem(
        text = { Text(text) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        trailingIcon = trailing,
        onClick = onClick,
    )
}

/** Icona "Incolla" di un campo: passa a [onPaste] il testo degli appunti. */
@Composable
internal fun PasteButton(onPaste: (String) -> Unit, enabled: Boolean = true) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    IconButton(
        onClick = {
            scope.launch {
                clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.let(onPaste)
            }
        },
        enabled = enabled,
    ) {
        Icon(Icons.Rounded.ContentPaste, contentDescription = stringResource(R.string.prices_paste))
    }
}

/** Apre il link (browser o app del sito); se nessuna app lo apre, non succede niente. */
internal fun Context.openLink(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
}

/**
 * Importo da mettere in un campo: 1234 → "12,34" (virgola se la lingua la usa, altrimenti punto). Sempre cifre
 * latine: con la lingua araba o persiana il formato della lingua dava "١٢٫٣٤", il separatore non era riconosciuto e
 * riaprendo la spesa l'importo diventava 100 volte più grande (revisione, parte 3 punto 38).
 */
internal fun centsText(cents: Long, locale: Locale = Locale.getDefault()): String {
    val text = String.format(Locale.ROOT, "%.2f", cents / 100.0)
    return if (DecimalFormatSymbols.getInstance(locale).decimalSeparator == ',') text.replace('.', ',') else text
}

/**
 * Solo cifre, virgola, punto e «٫» (separatore dei decimali arabo e persiano), al massimo [max] caratteri (campi degli
 * importi). Il «٫» si toglieva e «12٫34» diventava 1234 (revisione, parte 3 punto 55).
 */
internal fun String.amountChars(max: Int): String = filter { it.isDigit() || it == ',' || it == '.' || it == MoneyParser.ARABIC_DECIMAL }.take(max)
