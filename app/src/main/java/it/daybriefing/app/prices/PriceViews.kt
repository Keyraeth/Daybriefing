package it.daybriefing.app.prices

import androidx.compose.ui.res.pluralStringResource
import it.daybriefing.app.dashboard.components.LocalAppMessages
import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.SectionCard
import it.daybriefing.app.money.CancelButton
import it.daybriefing.app.money.IconLabel
import it.daybriefing.app.money.MoneyCard
import it.daybriefing.app.money.MoneySheet
import it.daybriefing.app.money.PasteButton
import it.daybriefing.app.money.SettingTile
import it.daybriefing.app.money.centsText
import it.daybriefing.app.money.openLink
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.prices.AddResult
import it.daybriefing.app.data.prices.PriceFrequency
import it.daybriefing.app.data.prices.PriceItem
import it.daybriefing.app.data.prices.PricePlan
import it.daybriefing.app.data.prices.PricePrefs
import it.daybriefing.app.data.prices.ProductLinks
import it.daybriefing.app.data.prices.PriceText
import it.daybriefing.app.ui.theme.StatusColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Riquadro "Prodotti seguiti" nella scheda Spese (le finestre sono in [PriceDialogs], fuori dall'elenco). */
@Composable
fun PriceWatchCard(vm: PriceViewModel, offline: Boolean = false) {
    val items by vm.items.collectAsStateWithLifecycle()
    val ops by vm.ops.collectAsStateWithLifecycle()

    val n = items?.size ?: 0
    MoneyCard(
        title = stringResource(R.string.prices_title),
        icon = Icons.Rounded.Sell,
        offline = offline,
        trailing = {
            if (n > 0) {
                IconButton(onClick = { vm.showSettings(true) }) {
                    Icon(Icons.Rounded.Tune, contentDescription = stringResource(R.string.prices_settings))
                }
            }
        },
    ) {
        val list = items
        if (list.isNullOrEmpty()) {
            Text(stringResource(R.string.prices_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            list.forEach { item -> PriceRow(item, refreshing = item.id in ops.refreshing) { vm.open(item.id) } }
            // Dati mobili con prodotti prioritari: solo un avviso, la frequenza la sceglie l'utente.
            val metered by vm.metered.collectAsStateWithLifecycle()
            val prefs by vm.prefs.collectAsStateWithLifecycle()
            val fastCount = list.count { it.fast }
            if (metered && fastCount > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { vm.showSettings(true) },
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.SignalCellularAlt, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            stringResource(R.string.prices_metered_banner, PricePlan.megabytesPerDay(fastCount, prefs.fastMinutes)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }
        }
        FilledTonalButton(onClick = { vm.showAdd() }) { IconLabel(Icons.Rounded.Add, stringResource(R.string.prices_add)) }
    }
}

/** Riquadro di Oggi: prodotti seguiti con il prezzo sotto la soglia "Avvisami"; toccandone uno si apre il dettaglio. */
@Composable
fun PricesTodayCard(items: List<PriceItem>, onOpen: (id: Long) -> Unit, modifier: Modifier = Modifier) {
    SectionCard(title = stringResource(R.string.prices_title), icon = Icons.Rounded.Sell, modifier = modifier) {
        items.forEach { item -> PriceRow(item, refreshing = false) { onOpen(item.id) } }
    }
}

/**
 * Finestre dei prodotti seguiti: "Segui un prezzo" e il dettaglio di un articolo. [addRequest]: link condiviso da
 * un'altra app (es. dall'app di Amazon), che si inizia subito a leggere.
 */
@Composable
fun PriceDialogs(vm: PriceViewModel, addRequest: String?, onAddRequestHandled: () -> Unit) {
    val items by vm.items.collectAsStateWithLifecycle()
    val ops by vm.ops.collectAsStateWithLifecycle()
    LaunchedEffect(addRequest) {
        if (addRequest != null) {
            vm.showAdd(addRequest)
            vm.add()
            onAddRequestHandled()
        }
    }
    if (ops.showAdd) {
        AddPriceDialog(
            text = ops.addText,
            onText = vm::setAddText,
            busy = ops.adding,
            result = ops.addResult,
            onAdd = vm::add,
            onDismiss = vm::closeAdd,
        )
    }
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    if (ops.showSettings) {
        val metered by vm.metered.collectAsStateWithLifecycle()
        PriceSettingsDialog(
            prefs,
            fastCount = items.orEmpty().count { it.fast },
            metered = metered,
            onFrequency = vm::setFrequency,
            onFastMinutes = vm::setFastMinutes,
            onAllFast = vm::setAllFast,
            onDismiss = { vm.showSettings(false) },
        )
    }
    ops.dataWarning?.let { mb ->
        AlertDialog(
            onDismissRequest = vm::closeDataWarning,
            icon = { Icon(Icons.Rounded.SignalCellularAlt, contentDescription = null) },
            title = { Text(stringResource(R.string.prices_metered_title)) },
            text = { Text(stringResource(R.string.prices_metered_text, mb)) },
            confirmButton = { TextButton(onClick = vm::closeDataWarning) { Text(stringResource(R.string.prices_metered_ok)) } },
        )
    }
    ops.openId?.let { id ->
        val item = items?.firstOrNull { it.id == id }
        if (items != null && item == null) LaunchedEffect(id) { vm.open(null) }
        item?.let {
            PriceItemSheet(
                item = it,
                allFast = prefs.allFast,
                fastMinutes = prefs.fastMinutes,
                onPriority = { on -> vm.setPriority(id, on) },
                refreshing = id in ops.refreshing,
                refreshFailed = ops.refreshFailed == id,
                onRefreshFailedShown = vm::refreshFailedShown,
                onRefresh = { vm.refresh(id) },
                onTarget = { cents -> vm.setTarget(id, cents) },
                onDelete = { vm.delete(id) },
                onDismiss = { vm.open(null) },
            )
        }
    }
}

@Composable
private fun PriceThumb(url: String?, size: androidx.compose.ui.unit.Dp) {
    val context = LocalContext.current
    Box(
        Modifier.size(size).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Sell, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(size / 2))
        if (url != null) {
            coil.compose.AsyncImage(
                model = coil.request.ImageRequest.Builder(context).data(url).crossfade(true).build(),
                contentDescription = null,
                // Le foto dei prodotti hanno spesso il fondo bianco: si vedono intere.
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.White),
            )
        }
    }
}

@Composable
private fun PriceRow(item: PriceItem, refreshing: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PriceThumb(item.image, 52.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                statusLine(item),
                style = MaterialTheme.typography.bodySmall,
                color = if (item.targetReached) StatusColors.Success else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            if (refreshing) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Text(
                    item.cents?.let { Currencies.format(it, item.currency) } ?: "—",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            item.change?.takeIf { it != 0L }?.let { ch -> ChangeLabel(ch, item.currency) }
        }
    }
}

/** "↓ 10,00 €" in verde se è sceso, "↑" in rosso se è salito (rispetto al prezzo precedente). */
@Composable
private fun ChangeLabel(change: Long, currency: String) {
    val down = change < 0
    val color = if (down) StatusColors.Success else StatusColors.Expense
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (down) Icons.AutoMirrored.Rounded.TrendingDown else Icons.AutoMirrored.Rounded.TrendingUp,
            contentDescription = stringResource(if (down) R.string.prices_went_down else R.string.prices_went_up),
            tint = color,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(2.dp))
        Text(Currencies.format(kotlin.math.abs(change), currency), style = MaterialTheme.typography.labelSmall, color = color)
    }
}

/** "Amazon · 2 ore fa", "Sotto i 50,00 €", "Esaurito", "Non riesco a leggere il prezzo". */
@Composable
private fun statusLine(item: PriceItem): String {
    val parts = mutableListOf(item.store)
    if (item.fast) parts += stringResource(R.string.prices_priority_short)
    when {
        item.failures >= 3 -> parts += stringResource(R.string.prices_failing)
        !item.available -> parts += stringResource(R.string.prices_unavailable)
        item.targetReached -> parts += stringResource(R.string.prices_below, Currencies.format(item.target!!, item.currency))
        else -> item.checkedAt?.let { parts += ago(it) }
    }
    return parts.joinToString(" · ")
}

/** "adesso", "5 minuti fa", "2 ore fa" (anche per le spedizioni). */
@Composable
internal fun ago(ms: Long): String {
    val now = System.currentTimeMillis()
    return if (now - ms < DateUtils.MINUTE_IN_MILLIS) stringResource(R.string.prices_just_now)
    else DateUtils.getRelativeTimeSpanString(ms, now, DateUtils.MINUTE_IN_MILLIS).toString()
}

@Composable
private fun AddPriceDialog(
    text: String,
    onText: (String) -> Unit,
    busy: Boolean,
    result: AddResult?,
    onAdd: () -> Unit,
    onDismiss: () -> Unit,
) {
    val blocked = result == AddResult.Blocked || remember(text) { ProductLinks.find(text)?.let(ProductLinks::blocked) == true }
    // Si può sempre chiudere, anche mentre legge il prezzo: la lettura si ferma (vedi PriceViewModel.closeAdd).
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Sell, contentDescription = null) },
        title = { Text(stringResource(R.string.prices_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.prices_add_hint), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = text,
                    onValueChange = onText,
                    label = { Text(stringResource(R.string.prices_link)) },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    trailingIcon = { PasteButton(onPaste = onText, enabled = !busy) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.prices_reading), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (blocked) {
                    Text(stringResource(R.string.prices_blocked_store), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } else if (result == AddResult.NoPrice) {
                    Text(stringResource(R.string.prices_no_price), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onAdd, enabled = !busy && !blocked && text.isNotBlank()) { Text(stringResource(R.string.prices_follow)) }
        },
        dismissButton = { CancelButton(onDismiss) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PriceItemSheet(
    item: PriceItem,
    /** Con "Massima frequenza per ogni prodotto" l'interruttore del singolo prodotto non serve. */
    allFast: Boolean,
    fastMinutes: Int,
    onPriority: (Boolean) -> Unit,
    refreshing: Boolean,
    refreshFailed: Boolean,
    onRefreshFailedShown: () -> Unit,
    onRefresh: () -> Unit,
    onTarget: (Long?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var editTarget by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val dayFmt = remember { DateTimeFormatter.ofPattern("d MMM") }
    fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().format(dayFmt)
    // «Aggiornamento non riuscito» come striscia in basso, anche dentro il pannello (prima una riga rossa; scelta
    // dell'utente del 24/11/2026, capitolo 3 del consolidamento).
    val messages = LocalAppMessages.current
    LaunchedEffect(refreshFailed) {
        if (!refreshFailed) return@LaunchedEffect
        messages.show(context.getString(R.string.prices_refresh_failed))
        onRefreshFailedShown()
    }

    MoneySheet(onDismiss = onDismiss, snackbar = messages.snackbar) {
        Row(verticalAlignment = Alignment.Top) {
            PriceThumb(item.image, 96.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 4, overflow = TextOverflow.Ellipsis)
                Text(item.store, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // ---- Prezzo ----
        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.cents?.let { Currencies.format(it, item.currency) } ?: "—",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    item.change?.takeIf { it != 0L }?.let { ChangeLabel(it, item.currency) }
                }
                Text(
                    when {
                        !item.available -> stringResource(R.string.prices_unavailable)
                        item.failures >= 3 -> stringResource(R.string.prices_failing_desc)
                        else -> item.checkedAt?.let {
                            stringResource(R.string.prices_checked, ago(it))
                        } ?: ""
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                val low = item.lowest
                val high = item.highest
                if (low != null && high != null && item.points.size >= 2) {
                    Text(
                        stringResource(R.string.prices_low_high, Currencies.format(low.cents, item.currency), day(low.at), Currencies.format(high.cents, item.currency), day(high.at)),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        // Il grafico c'è da subito: con un solo prezzo è una linea piatta dal primo giorno a oggi.
        if (item.points.isNotEmpty()) {
            PriceChart(item, Modifier.fillMaxWidth().height(140.dp))
            Row {
                Text(day(item.points.first().at), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.prices_today), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Text(stringResource(R.string.prices_history_soon), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // ---- Prodotto prioritario ----
        SettingTile(
            icon = Icons.Rounded.Bolt,
            title = stringResource(R.string.prices_priority),
            desc = when {
                allFast -> stringResource(R.string.prices_priority_all_on)
                else -> pluralStringResource(R.plurals.prices_priority_desc, fastMinutes, fastMinutes)
            },
        ) {
            Spacer(Modifier.width(8.dp))
            Switch(checked = item.fast, onCheckedChange = onPriority, enabled = !allFast)
        }

        // ---- Avviso ----
        SettingTile(
            icon = Icons.Rounded.NotificationsActive,
            title = stringResource(R.string.prices_alert),
            desc = item.target?.let { stringResource(R.string.prices_alert_below, Currencies.format(it, item.currency)) }
                ?: stringResource(R.string.prices_alert_any),
            modifier = Modifier.clickable(role = Role.Button) { editTarget = true },
        ) {
            Icon(Icons.Rounded.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { context.openLink(item.url) }) { IconLabel(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.prices_open)) }
            OutlinedButton(onClick = onRefresh, enabled = !refreshing) {
                if (refreshing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.prices_refresh))
            }
            TextButton(onClick = { confirmDelete = true }) { IconLabel(Icons.Rounded.RemoveCircleOutline, stringResource(R.string.prices_remove)) }
        }
    }

    if (editTarget) {
        TargetDialog(
            current = item.target,
            currency = item.currency,
            onSave = { onTarget(it); editTarget = false },
            onDismiss = { editTarget = false },
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.prices_remove_title),
            text = stringResource(R.string.prices_remove_text),
            confirmLabel = stringResource(R.string.prices_remove),
            onConfirm = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false },
        )
    }
}

/**
 * "Ogni quanto controllare": Normale (8 ore) o Spesso (2 ore) per i prodotti non prioritari, oppure
 * "Massima frequenza per ogni prodotto" (tutti come i prioritari).
 */
@Composable
private fun PriceSettingsDialog(
    prefs: PricePrefs,
    /** Prodotti controllati come prioritari adesso (per la stima dei dati). */
    fastCount: Int,
    metered: Boolean,
    onFrequency: (PriceFrequency) -> Unit,
    onFastMinutes: (Int) -> Unit,
    onAllFast: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    CheckFrequencyDialog(
        priorityTitle = stringResource(R.string.prices_settings_priority),
        fastChoices = PricePlan.FAST_CHOICES,
        fastMinutes = prefs.fastMinutes,
        onFastMinutes = onFastMinutes,
        priorityNote = {
            if (fastCount > 0) {
                Text(
                    pluralStringResource(R.plurals.prices_data_estimate, fastCount, fastCount, PricePlan.megabytesPerDay(fastCount, prefs.fastMinutes)),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (metered) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (metered) {
                Text(stringResource(R.string.prices_metered_now), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        },
        othersTitle = stringResource(R.string.prices_settings_others),
        frequency = prefs.frequency,
        normalLabel = stringResource(R.string.prices_freq_normal),
        oftenLabel = stringResource(R.string.prices_freq_often),
        onFrequency = onFrequency,
        allFastTitle = stringResource(R.string.prices_all_fast),
        allFastDesc = stringResource(R.string.prices_all_fast_desc),
        allFast = prefs.allFast,
        onAllFast = onAllFast,
        dataNote = stringResource(R.string.prices_data_note),
        onDismiss = onDismiss,
    )
}

/**
 * "Ogni quanto controllare", uguale per prodotti seguiti e spedizioni: minuti dei prioritari, frequenza degli altri
 * (Normale/Spesso) e "Massima frequenza" per tutti.
 */
@Composable
internal fun CheckFrequencyDialog(
    priorityTitle: String,
    fastChoices: List<Int>,
    fastMinutes: Int,
    onFastMinutes: (Int) -> Unit,
    priorityNote: @Composable () -> Unit,
    othersTitle: String,
    frequency: PriceFrequency,
    normalLabel: String,
    oftenLabel: String,
    onFrequency: (PriceFrequency) -> Unit,
    allFastTitle: String,
    allFastDesc: String,
    allFast: Boolean,
    onAllFast: (Boolean) -> Unit,
    dataNote: String,
    onDismiss: () -> Unit,
) {
    @Composable
    fun Choice(selected: Boolean, label: String, enabled: Boolean = true, onClick: () -> Unit) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = null, enabled = enabled, modifier = Modifier.padding(8.dp))
            Text(label, style = MaterialTheme.typography.bodyLarge)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
        title = { Text(stringResource(R.string.prices_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // ---- Prioritari ----
                Text(priorityTitle, style = MaterialTheme.typography.labelLarge)
                fastChoices.forEach { m ->
                    Choice(fastMinutes == m, pluralStringResource(R.plurals.prices_every_minutes, m, m)) { onFastMinutes(m) }
                }
                priorityNote()
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(othersTitle, style = MaterialTheme.typography.labelLarge)
                Choice(frequency == PriceFrequency.NORMAL, normalLabel, enabled = !allFast) { onFrequency(PriceFrequency.NORMAL) }
                Choice(frequency == PriceFrequency.OFTEN, oftenLabel, enabled = !allFast) { onFrequency(PriceFrequency.OFTEN) }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(allFastTitle, style = MaterialTheme.typography.titleSmall)
                        Text(allFastDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = allFast, onCheckedChange = onAllFast)
                }
                Spacer(Modifier.height(4.dp))
                Text(dataNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.prices_done)) } },
    )
}

/** "Avvisami sotto i … €" (vuoto = a ogni ribasso). */
@Composable
private fun TargetDialog(current: Long?, currency: String, onSave: (Long?) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(current?.let(::centsText).orEmpty()) }
    val cents = PriceText.number(text, dotDecimal = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.prices_alert)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.prices_alert_explain), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.prices_alert_field)) },
                    suffix = { Text(currency) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(cents) }, enabled = text.isBlank() || cents != null) { Text(stringResource(R.string.prices_save)) } },
        dismissButton = {
            Row {
                if (current != null) TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.prices_alert_any_short)) }
                CancelButton(onDismiss)
            }
        },
    )
}

/** Andamento del prezzo: a gradini (il prezzo resta lo stesso fino al cambio), fino a oggi; la soglia tratteggiata. */
@Composable
private fun PriceChart(item: PriceItem, modifier: Modifier) {
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val targetColor = StatusColors.Success
    val points = item.points
    Canvas(modifier) {
        val start = points.first().at
        val end = maxOf(System.currentTimeMillis(), points.last().at + 1)
        val values = points.map { it.cents } + listOfNotNull(item.target)
        val lo = values.min()
        val hi = values.max()
        val span = (hi - lo).coerceAtLeast(1)
        val pad = 8.dp.toPx()
        fun x(t: Long) = (t - start).toFloat() / (end - start).toFloat() * size.width
        fun y(c: Long) = pad + (1f - (c - lo).toFloat() / span.toFloat()) * (size.height - 2 * pad)
        // Linee di riferimento: minimo e massimo.
        drawLine(grid, Offset(0f, y(hi)), Offset(size.width, y(hi)), strokeWidth = 1.dp.toPx())
        drawLine(grid, Offset(0f, y(lo)), Offset(size.width, y(lo)), strokeWidth = 1.dp.toPx())
        item.target?.let { t ->
            drawLine(
                targetColor, Offset(0f, y(t)), Offset(size.width, y(t)), strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
            )
        }
        val path = Path()
        points.forEachIndexed { i, p ->
            if (i == 0) path.moveTo(x(p.at), y(p.cents))
            else {
                path.lineTo(x(p.at), y(points[i - 1].cents))
                path.lineTo(x(p.at), y(p.cents))
            }
        }
        path.lineTo(size.width, y(points.last().cents))
        drawPath(path, line, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        points.forEach { p -> drawCircle(line, radius = 3.5.dp.toPx(), center = Offset(x(p.at), y(p.cents))) }
    }
}
