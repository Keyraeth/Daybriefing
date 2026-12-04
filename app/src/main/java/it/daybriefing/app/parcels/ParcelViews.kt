package it.daybriefing.app.parcels

import it.daybriefing.app.dashboard.components.LocalAppMessages
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import it.daybriefing.app.BuildConfig
import it.daybriefing.app.dashboard.components.LegalInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.SectionCard
import it.daybriefing.app.data.parcels.Carrier
import it.daybriefing.app.data.parcels.Carriers
import it.daybriefing.app.data.parcels.Parcel
import it.daybriefing.app.data.parcels.ParcelPlan
import it.daybriefing.app.data.parcels.ParcelPrefs
import it.daybriefing.app.data.parcels.ParcelStatus
import it.daybriefing.app.data.parcels.TrackEvent
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.money.CancelButton
import it.daybriefing.app.money.IconLabel
import it.daybriefing.app.money.MoneyCard
import it.daybriefing.app.money.MoneySheet
import it.daybriefing.app.money.NameDialog
import it.daybriefing.app.money.PasteButton
import it.daybriefing.app.money.SettingTile
import it.daybriefing.app.money.openLink
import it.daybriefing.app.notifications.ParcelAlerts
import it.daybriefing.app.prices.CheckFrequencyDialog
import it.daybriefing.app.prices.ago
import it.daybriefing.app.ui.theme.StatusColors
import kotlinx.coroutines.launch
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Richiesta da fuori della scheda: testo condiviso da un'altra app, oppure spedizione da aprire (dalla notifica). */
data class ParcelRequest(val text: String? = null, val openId: Long? = null)

/** Nome da mostrare: quello dato dall'utente, altrimenti il corriere (o il sito della pagina). */
private fun Parcel.name(): String = title.ifBlank { carrier?.name ?: customUrl?.let { host(it) } ?: number }

private fun host(url: String): String = runCatching { URI(url).host?.removePrefix("www.") }.getOrNull() ?: url

/** "UPS · 1Z999AA1…" (il numero, se c'è). Senza nome il corriere è già il titolo ([name]): non si ripete. */
private fun Parcel.subtitle(): String = listOfNotNull(
    (carrier?.name ?: customUrl?.let { host(it) }).takeIf { title.isNotBlank() },
    number.takeIf { it.isNotEmpty() },
).joinToString(" · ")

private fun statusIcon(s: ParcelStatus): ImageVector = when (s) {
    ParcelStatus.UNKNOWN -> Icons.AutoMirrored.Rounded.HelpOutline
    ParcelStatus.INFO -> Icons.Rounded.Inventory2
    ParcelStatus.TRANSIT -> Icons.Rounded.LocalShipping
    ParcelStatus.PICKUP -> Icons.Rounded.Storefront
    ParcelStatus.OUT_FOR_DELIVERY -> Icons.Rounded.DeliveryDining
    ParcelStatus.DELIVERED -> Icons.Rounded.CheckCircle
    ParcelStatus.PROBLEM -> Icons.Rounded.ReportProblem
}

@Composable
private fun statusColor(s: ParcelStatus): Color = when (s) {
    ParcelStatus.DELIVERED -> StatusColors.Success
    ParcelStatus.PROBLEM -> StatusColors.Warning
    ParcelStatus.OUT_FOR_DELIVERY, ParcelStatus.PICKUP -> MaterialTheme.colorScheme.primary
    // Tutti gli altri stati, anche quelli che si aggiungeranno: il colore neutro.
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun StatusBadge(s: ParcelStatus, size: androidx.compose.ui.unit.Dp) {
    val color = statusColor(s)
    Box(
        Modifier.size(size).clip(CircleShape).background(color.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(statusIcon(s), contentDescription = stringResource(ParcelAlerts.statusLabel(s)), tint = color, modifier = Modifier.size(size * 0.55f))
    }
}

/** Riquadro "Spedizioni" nella scheda Spese (le finestre sono in [ParcelDialogs], fuori dall'elenco). */
@Composable
fun ParcelsCard(vm: ParcelViewModel, offline: Boolean = false) {
    val parcels by vm.parcels.collectAsStateWithLifecycle()
    val ops by vm.ops.collectAsStateWithLifecycle()
    MoneyCard(
        title = stringResource(R.string.parcels_title),
        icon = Icons.Rounded.LocalShipping,
        offline = offline,
        trailing = {
            // «Ordini Amazon» sempre in alto nel riquadro (scelta dell'utente del 27/11/2026, giro 14, test 13.2): lo stato
            // degli ordini Amazon si vede solo nell'account; si apre «I miei ordini» del negozio del paese dell'utente.
            val context = LocalContext.current
            IconButton(onClick = { context.openLink(Carriers.amazonOrders("", vm.country)) }) {
                Icon(Icons.Rounded.ShoppingBag, contentDescription = stringResource(R.string.parcels_amazon_orders_icon))
            }
            if (!parcels.isNullOrEmpty()) {
                IconButton(onClick = { vm.showSettings(true) }) {
                    Icon(Icons.Rounded.Tune, contentDescription = stringResource(R.string.prices_settings))
                }
            }
        },
    ) {
        val list = remember(parcels) {
            val now = System.currentTimeMillis()
            parcels?.sortedWith(compareBy<Parcel> { !ParcelPlan.tracking(it.status, it.createdAt, now) }.thenByDescending { it.deliveredAt ?: it.createdAt })
        }
        if (list.isNullOrEmpty()) {
            Text(stringResource(R.string.parcels_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            list.forEach { p -> ParcelRow(p, refreshing = p.id in ops.refreshing) { vm.open(p.id) } }
        }
        FilledTonalButton(onClick = { vm.showAdd() }) { IconLabel(Icons.Rounded.Add, stringResource(R.string.parcels_add)) }
    }
}

/** Riquadro di Oggi: spedizioni in consegna oggi (o consegnate oggi); toccandone una si apre il dettaglio. */
@Composable
fun ParcelsTodayCard(parcels: List<Parcel>, onOpen: (id: Long) -> Unit, modifier: Modifier = Modifier) {
    SectionCard(title = stringResource(R.string.parcels_title), icon = Icons.Rounded.LocalShipping, modifier = modifier) {
        parcels.forEach { p -> ParcelRow(p, refreshing = false) { onOpen(p.id) } }
    }
}

@Composable
private fun ParcelRow(p: Parcel, refreshing: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusBadge(p.status, 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val latest = p.latest
            Text(
                when {
                    p.unreadable && p.carrier?.id == Carriers.AMAZON -> stringResource(R.string.parcels_amazon_short)
                    p.unreadable -> stringResource(R.string.parcels_unreadable_short)
                    latest != null -> latest.text
                    else -> stringResource(ParcelAlerts.statusLabel(p.status))
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (p.status == ParcelStatus.DELIVERED || p.status == ParcelStatus.PROBLEM) statusColor(p.status) else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = p.subtitle()
            val whenText = latest?.let { e -> e.at?.let { eventTime(it, e.hasTime) } }
            val priority = if (p.fast) stringResource(R.string.parcels_priority_short) else null
            Text(
                listOfNotNull(sub.ifEmpty { null }, priority, whenText).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (refreshing) {
            Spacer(Modifier.width(8.dp))
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        }
    }
}

/**
 * "13 nov · 09:12" (solo il giorno se la pagina non dice l'ora). L'ora da `hhmm`, così segue la scelta 12/24 ore
 * (orologio a 12 ore, 25/11/2026; prima «HH:mm» fisso).
 */
@Composable
private fun eventTime(at: Long, hasTime: Boolean): String {
    val fmt = remember { DateTimeFormatter.ofPattern("d MMM") }
    val t = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    return t.format(fmt) + if (hasTime) " · " + hhmm(t.toLocalTime()) else ""
}

/**
 * Finestre delle spedizioni: "Segui una spedizione" e il dettaglio. [request]: testo condiviso da un'altra app o
 * spedizione da aprire (dalla notifica).
 */
@Composable
fun ParcelDialogs(vm: ParcelViewModel, request: ParcelRequest?, onRequestHandled: () -> Unit) {
    val parcels by vm.parcels.collectAsStateWithLifecycle()
    val ops by vm.ops.collectAsStateWithLifecycle()
    LaunchedEffect(request, parcels != null) {
        if (request == null || parcels == null) return@LaunchedEffect
        request.text?.let { vm.showAdd(it) }
        request.openId?.let { vm.open(it) }
        onRequestHandled()
    }
    if (ops.showAdd) {
        AddParcelDialog(
            initial = ops.addText,
            country = vm.country,
            onAdd = vm::add,
            onDismiss = vm::closeAdd,
        )
    }
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    if (ops.showSettings) {
        CheckFrequencyDialog(
            priorityTitle = stringResource(R.string.parcels_settings_priority),
            fastChoices = ParcelPlan.FAST_CHOICES,
            fastMinutes = prefs.fastMinutes,
            onFastMinutes = vm::setFastMinutes,
            priorityNote = {},
            othersTitle = stringResource(R.string.parcels_settings_others),
            frequency = prefs.frequency,
            normalLabel = stringResource(R.string.parcels_freq_normal),
            oftenLabel = stringResource(R.string.parcels_freq_often),
            onFrequency = vm::setFrequency,
            allFastTitle = stringResource(R.string.parcels_all_fast),
            allFastDesc = stringResource(R.string.parcels_all_fast_desc),
            allFast = prefs.allFast,
            onAllFast = vm::setAllFast,
            dataNote = stringResource(R.string.parcels_data_note),
            onDismiss = { vm.showSettings(false) },
        )
    }
    ops.openId?.let { id ->
        val p = parcels?.firstOrNull { it.id == id }
        if (parcels != null && p == null) LaunchedEffect(id) { vm.open(null) }
        p?.let {
            ParcelSheet(
                p = it,
                allFast = prefs.allFast,
                prefs = prefs,
                onPriority = { on -> vm.setPriority(id, on) },
                country = vm.country,
                canRead = vm.canRead,
                refreshing = id in ops.refreshing,
                refreshFailed = ops.refreshFailed == id,
                onRefreshFailedShown = vm::refreshFailedShown,
                onRefresh = { vm.refresh(id) },
                onRename = { t -> vm.rename(id, t) },
                onCarrier = { c -> vm.setCarrier(id, c) },
                onDelete = { vm.delete(id) },
                onDismiss = { vm.open(null) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddParcelDialog(
    initial: String,
    country: String,
    onAdd: (number: String, carrierId: String?, link: String?, title: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var title by rememberSaveable { mutableStateOf("") }
    val found = remember(text) { Carriers.find(text, country) }
    // Corriere scelto: il più probabile, finché l'utente non ne sceglie un altro.
    var chosen by rememberSaveable(found?.number, found?.link) { mutableStateOf(found?.carriers?.firstOrNull()?.id) }
    var picking by remember { mutableStateOf(false) }
    val number = found?.number ?: Carriers.normalize(text).takeIf { it.length >= 6 && it.any(Char::isDigit) }.orEmpty()
    val linkCarrier = found?.link?.let { Carriers.fromLink(it) }
    // Il link si legge così com'è se è del corriere scelto (o di un corriere che non conosciamo).
    val link = found?.link?.takeIf { chosen == null || chosen == linkCarrier?.id }
    val canAdd = (number.isNotEmpty() && chosen != null) || link != null

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.LocalShipping, contentDescription = null) },
        title = { Text(stringResource(R.string.parcels_add)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.parcels_add_field)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    trailingIcon = { PasteButton(onPaste = { text = it }) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (text.isNotBlank()) {
                    Text(stringResource(R.string.parcels_carrier), style = MaterialTheme.typography.labelLarge)
                    val suggested = found?.carriers.orEmpty().take(4)
                    val chosenCarrier = Carriers.byId(chosen)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (suggested + listOfNotNull(chosenCarrier)).distinct().forEach { c ->
                            FilterChip(selected = chosen == c.id, onClick = { chosen = c.id }, label = { Text(c.name) })
                        }
                        AssistChip(onClick = { picking = true }, label = { Text(stringResource(R.string.parcels_other_carrier)) })
                    }
                    // Amazon (scelta dell'utente del 27/11/2026, giro 14, test 13.2): subito l'avviso che lo stato è solo
                    // nell'account, con «Apri i miei ordini Amazon»; per seguirlo lo stesso, il tasto piccolo in basso.
                    if (chosen == Carriers.AMAZON) {
                        val context = LocalContext.current
                        Text(stringResource(R.string.parcels_amazon_add_warning), style = MaterialTheme.typography.bodySmall)
                        Button(onClick = { context.openLink(Carriers.amazonOrders(number, country)) }) {
                            IconLabel(Icons.Rounded.ShoppingBag, stringResource(R.string.parcels_amazon_orders))
                        }
                    }
                    when {
                        link != null && linkCarrier == null ->
                            Text(stringResource(R.string.parcels_link_page, host(link)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        chosen == null && link == null ->
                            Text(stringResource(R.string.parcels_not_recognized), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.parcels_name)) },
                    placeholder = { Text(stringResource(R.string.parcels_name_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(number, chosen, link, title) }, enabled = canAdd) {
                Text(stringResource(if (chosen == Carriers.AMAZON) R.string.parcels_add_anyway else R.string.parcels_follow))
            }
        },
        dismissButton = { CancelButton(onDismiss) },
    )
    if (picking) {
        CarrierPicker(
            suggested = found?.carriers.orEmpty(),
            onPick = { chosen = it.id; picking = false },
            onDismiss = { picking = false },
        )
    }
}

/** Elenco di tutti i corrieri, con ricerca; in cima quelli proposti per il numero. */
@Composable
private fun CarrierPicker(suggested: List<Carrier>, onPick: (Carrier) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = remember(query) {
        val q = query.trim().lowercase()
        (suggested + Carriers.all.sortedBy { it.name.lowercase() }).distinct().filter { q.isEmpty() || q in it.name.lowercase() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.parcels_carrier)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.parcels_search_carrier)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown, key = { it.id }) { c ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.small)
                                .clickable(role = Role.Button) { onPick(c) }
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(c.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            if (c in suggested) Icon(Icons.Rounded.AutoAwesome, contentDescription = stringResource(R.string.parcels_suggested), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { CancelButton(onDismiss) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParcelSheet(
    p: Parcel,
    /** Con "Massima frequenza per ogni spedizione" l'interruttore della singola spedizione non serve. */
    allFast: Boolean,
    prefs: ParcelPrefs,
    onPriority: (Boolean) -> Unit,
    country: String,
    canRead: Boolean,
    refreshing: Boolean,
    refreshFailed: Boolean,
    onRefreshFailedShown: () -> Unit,
    onRefresh: () -> Unit,
    onRename: (String) -> Unit,
    onCarrier: (String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var renaming by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val now = System.currentTimeMillis()
    val tracking = ParcelPlan.tracking(p.status, p.createdAt, now)
    // Esiti come striscia in basso, anche dentro il pannello (scelta dell'utente del 24/11/2026, capitolo 3 del
    // consolidamento): «Aggiornamento non riuscito» prima era una riga rossa nel pannello, «Numero copiato» un Toast.
    val messages = LocalAppMessages.current
    LaunchedEffect(refreshFailed) {
        if (!refreshFailed) return@LaunchedEffect
        messages.show(context.getString(R.string.parcels_refresh_failed))
        onRefreshFailedShown()
    }

    MoneySheet(onDismiss = onDismiss, snackbar = messages.snackbar) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusBadge(p.status, 56.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(p.name(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    p.subtitle(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onRefresh, enabled = !refreshing) {
                Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.parcels_refresh))
            }
            if (p.number.isNotEmpty()) {
                IconButton(onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("plain text", p.number)))
                        messages.show(context.getString(R.string.parcels_copied))
                    }
                }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.parcels_copy_number))
                }
            }
        }

        // ---- Stato ----
        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(ParcelAlerts.statusLabel(p.status)), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                // Amazon: niente «Leggo la pagina del corriere…» (giro 14, test 13.2): la pagina si legge lo stesso in
                // sottofondo (per i pacchi Amazon Shipping funziona), ma la nota dice subito dove si vede lo stato.
                val amazonReading = refreshing && p.carrier?.id == Carriers.AMAZON && p.events.isEmpty()
                val note = when {
                    amazonReading -> stringResource(R.string.parcels_amazon_note)
                    refreshing -> stringResource(R.string.parcels_reading)
                    !canRead && p.carrier?.id != Carriers.CAINIAO && p.events.isEmpty() -> stringResource(R.string.parcels_old_webview)
                    // Ordini consegnati da Amazon: la pagina pubblica non li trova, lo stato è solo nell'account.
                    p.unreadable && p.carrier?.id == Carriers.AMAZON -> stringResource(R.string.parcels_amazon_note)
                    p.unreadable -> stringResource(R.string.parcels_unreadable)
                    p.status == ParcelStatus.DELIVERED -> stringResource(R.string.parcels_stopped_delivered)
                    !tracking -> pluralStringResource(R.plurals.parcels_stopped_old, ParcelPlan.MAX_DAYS.toInt(), ParcelPlan.MAX_DAYS)
                    else -> p.checkedAt?.let { stringResource(R.string.parcels_checked, ago(it)) + " · " + autoNote(p.fast, prefs) }
                }
                if (note != null) Text(note, style = MaterialTheme.typography.bodySmall)
                if (refreshing && !amazonReading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
            }
        }

        // ---- Spedizione prioritaria (solo finché la si segue) ----
        if (tracking) {
            SettingTile(
                icon = Icons.Rounded.Bolt,
                title = stringResource(R.string.parcels_priority),
                desc = if (allFast) stringResource(R.string.parcels_priority_all_on) else pluralStringResource(R.plurals.parcels_priority_desc, prefs.fastMinutes, prefs.fastMinutes),
            ) {
                Spacer(Modifier.width(8.dp))
                Switch(checked = p.fast, onCheckedChange = onPriority, enabled = !allFast)
            }
        }

        // ---- Passaggi ----
        if (p.events.isNotEmpty()) {
            Text(stringResource(R.string.parcels_history), style = MaterialTheme.typography.titleSmall)
            p.events.forEachIndexed { i, e -> EventRow(e, first = i == 0, last = i == p.events.lastIndex) }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val page = p.page(country)
            if (page != null) {
                Button(onClick = { context.openLink(page) }) { IconLabel(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.parcels_open)) }
            }
            // Stato non leggibile: email già scritta a noi con il corriere e il sito, MAI il numero della spedizione
            // (scelta dell'utente del 21/11/2026, «Più corrieri», docs/aree/spedizioni.md). Parte solo se la manda l'utente.
            // Amazon senza passaggi letti: «I miei ordini» nel browser o nell'app di Amazon dell'utente (scelta dell'utente
            // del 24/11/2026). Al posto di «Segnala questo corriere»: per Amazon il motivo si sa già.
            if (p.carrier?.id == Carriers.AMAZON && p.events.isEmpty()) {
                TextButton(onClick = { context.openLink(Carriers.amazonOrders(p.number, country)) }) {
                    IconLabel(Icons.Rounded.ShoppingBag, stringResource(R.string.parcels_amazon_orders))
                }
            }
            // Non con il browser del telefono troppo vecchio: lì il corriere non c'entra (stessa regola della nota sopra).
            if (p.unreadable && p.carrier?.id != Carriers.AMAZON && (canRead || p.carrier?.id == Carriers.CAINIAO)) {
                // Solo il dominio: Uri accetta anche i link incollati a mano con caratteri che URI rifiuta. Mai l'aiuto
                // host() del file, che per un link illeggibile restituisce il link intero (e quindi anche il numero).
                val host = page?.let { runCatching { Uri.parse(it).host?.removePrefix("www.") }.getOrNull() }.orEmpty()
                val carrierName = p.carrier?.name ?: host
                val subject = stringResource(R.string.parcels_report_subject)
                val body = stringResource(R.string.parcels_report_body, carrierName, host.ifEmpty { "—" }, BuildConfig.VERSION_NAME)
                TextButton(onClick = {
                    runCatching {
                        // Oggetto e testo anche nell'indirizzo: Gmail ignora gli extra con SENDTO (come «Scrivici»).
                        context.startActivity(
                            Intent(Intent.ACTION_SENDTO, "mailto:${LegalInfo.CONTACT}?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}".toUri())
                                .putExtra(Intent.EXTRA_SUBJECT, subject)
                                .putExtra(Intent.EXTRA_TEXT, body),
                        )
                    }
                }) { IconLabel(Icons.Rounded.Flag, stringResource(R.string.parcels_report)) }
            }
            TextButton(onClick = { renaming = true }) { IconLabel(Icons.Rounded.Edit, stringResource(R.string.parcels_rename)) }
            if (p.number.isNotEmpty()) {
                TextButton(onClick = { picking = true }) { IconLabel(Icons.Rounded.SwapHoriz, stringResource(R.string.parcels_change_carrier)) }
            }
            TextButton(onClick = { confirmDelete = true }) { IconLabel(Icons.Rounded.RemoveCircleOutline, stringResource(R.string.parcels_remove)) }
        }
    }

    if (renaming) {
        NameDialog(
            title = stringResource(R.string.parcels_rename),
            initial = p.title,
            label = stringResource(R.string.parcels_name),
            placeholder = stringResource(R.string.parcels_name_hint),
            onSave = { onRename(it); renaming = false },
            onDismiss = { renaming = false },
        )
    }
    if (picking) {
        CarrierPicker(
            suggested = remember(p.number) { Carriers.detect(p.number, country) },
            onPick = { c -> picking = false; if (c.id != p.carrier?.id || p.customUrl != null) onCarrier(c.id) },
            onDismiss = { picking = false },
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.parcels_remove_title),
            text = stringResource(R.string.parcels_remove_text),
            confirmLabel = stringResource(R.string.parcels_remove),
            onConfirm = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** "la controllo ogni 30 minuti / ogni ora / ogni 2 ore circa finché non arriva". */
@Composable
private fun autoNote(fast: Boolean, prefs: ParcelPrefs): String {
    val minutes = java.util.concurrent.TimeUnit.MILLISECONDS.toMinutes(ParcelPlan.interval(fast, prefs.fastMinutes, prefs.frequency)).toInt()
    return if (minutes < 60) pluralStringResource(R.plurals.parcels_auto_minutes, minutes, minutes)
    else pluralStringResource(R.plurals.parcels_auto_hours, minutes / 60, minutes / 60)
}

/** Un passaggio: pallino colorato, testo del corriere, giorno e ora. */
@Composable
private fun EventRow(e: TrackEvent, first: Boolean, last: Boolean) {
    val dot = if (first) statusColor(e.status) else MaterialTheme.colorScheme.outline
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(20.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            if (!last) Box(Modifier.padding(top = 14.dp).width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
            Box(Modifier.padding(top = 4.dp).size(10.dp).clip(CircleShape).background(dot))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(bottom = if (last) 0.dp else 12.dp)) {
            Text(
                e.text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (first) FontWeight.SemiBold else FontWeight.Normal,
            )
            e.at?.let { Text(eventTime(it, e.hasTime), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
