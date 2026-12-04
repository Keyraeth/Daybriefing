package it.daybriefing.app.shopping

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.common.BitMatrix
import it.daybriefing.app.data.Failures
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.LocalToday
import it.daybriefing.app.data.shopping.LoyaltyBarcode
import it.daybriefing.app.data.shopping.LoyaltyCard
import it.daybriefing.app.data.shopping.LoyaltyMath
import it.daybriefing.app.data.shopping.OrderedCards
import it.daybriefing.app.data.shopping.ShoppingList
import it.daybriefing.app.money.CancelButton
import it.daybriefing.app.money.IconLabel
import it.daybriefing.app.money.MenuItem
import it.daybriefing.app.money.MoneyCard
import it.daybriefing.app.money.MoneySheet
import it.daybriefing.app.money.MoreMenu
import it.daybriefing.app.money.SheetTitle
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.io.File
import java.time.ZoneId

/** Carte mostrate nel riquadro della scheda Spese; le altre nel pannello "Tutte". */
private const val CARDS_IN_CARD = 3

/** Carte in ordine: prima quelle dei negozi delle spese di oggi. */
@Composable
private fun rememberOrderedCards(cards: List<LoyaltyCard>, lists: List<ShoppingList>?): OrderedCards {
    // Con il giorno tra le chiavi: prima la data restava quella del primo calcolo e dopo mezzanotte in cima restava la
    // carta della spesa di ieri finché non cambiavano carte o liste (capitolo 5).
    val today = LocalToday.current
    return remember(cards, lists, today) { LoyaltyMath.ordered(cards, lists.orEmpty(), today, ZoneId.systemDefault()) }
}

// ---------------- Riquadro nella scheda Spese ----------------

/** Riquadro "Carte fedeltà": in cima la carta del negozio della spesa di oggi. */
@Composable
fun LoyaltyCardsCard(vm: ShoppingViewModel) {
    val cards by vm.cards.collectAsStateWithLifecycle()
    val lists by vm.lists.collectAsStateWithLifecycle()
    val ordered = rememberOrderedCards(cards, lists)
    MoneyCard(
        title = stringResource(R.string.loyalty_title),
        icon = Icons.Rounded.CardMembership,
        trailing = {
            if (cards.size > CARDS_IN_CARD) {
                TextButton(onClick = { vm.showCards(true) }) { Text(stringResource(R.string.loyalty_all, cards.size)) }
            }
        },
    ) {
        if (cards.isEmpty()) {
            Text(stringResource(R.string.loyalty_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ordered.cards.take(CARDS_IN_CARD).forEach { card ->
            key(card.key) { LoyaltyRow(card, card.key in ordered.forToday, vm::photoFile) { vm.openCard(card.key) } }
        }
        FilledTonalButton(onClick = { vm.editCard(0L) }) { IconLabel(Icons.Rounded.Add, stringResource(R.string.loyalty_add)) }
    }
}

/** Nome di chi ha condiviso la carta con me. */
@Composable
private fun ownerName(card: LoyaltyCard) = card.ownerName ?: stringResource(R.string.sharing_no_name)

/**
 * Riga di una carta: foto del fronte (o icona), negozio, "Condivisa da" (se di un'altra persona) e numero;
 * [forToday] = serve per la spesa di oggi.
 */
@Composable
internal fun LoyaltyRow(card: LoyaltyCard, forToday: Boolean, photoFile: (String) -> File, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val front = card.frontPhoto
        if (front != null) {
            coil.compose.AsyncImage(
                model = photoFile(front),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(width = 56.dp, height = 36.dp).clip(MaterialTheme.shapes.small),
            )
        } else {
            Box(
                Modifier.size(width = 56.dp, height = 36.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.CardMembership, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(card.store, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (forToday) {
                Text(stringResource(R.string.loyalty_for_today), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
            if (!card.mine) {
                Text(stringResource(R.string.loyalty_shared_by, ownerName(card)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
            if (card.number.isNotBlank()) {
                Text(card.number, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------------- Collegamento dalla lista della spesa ----------------

/**
 * Negozio della lista e, sotto, la sua carta fedeltà (un tocco mostra il codice) o il pulsante per aggiungerla.
 * Sta in cima alla lista, così alla cassa la carta è a portata di mano.
 */
@Composable
internal fun ListStoreAndCard(vm: ShoppingViewModel, l: ShoppingList) {
    val cards by vm.cards.collectAsStateWithLifecycle()
    val stores by vm.stores.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Storefront, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            if (l.store.isBlank()) stringResource(R.string.shop_no_store) else stringResource(R.string.shop_store_at, l.store),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { picking = true }) { Text(stringResource(if (l.store.isBlank()) R.string.shop_choose_store else R.string.shop_change_day)) }
    }
    if (l.store.isNotBlank()) {
        val card = remember(cards, l.store) { LoyaltyMath.cardFor(l.store, cards) }
        if (card != null) {
            CardChip(card) { vm.openCard(card.key) }
        } else {
            OutlinedButton(onClick = { vm.editCard(0L, l.store) }) {
                Icon(Icons.Rounded.CardMembership, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.loyalty_add_for, l.store), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (picking) {
        StoreDialog(initial = l.store, stores = stores, onSave = { vm.setStore(l.id, it) }, onDismiss = { picking = false })
    }
}

/** Carta fedeltà da aprire con un tocco (lista della spesa, riquadro di Oggi). */
@Composable
internal fun CardChip(card: LoyaltyCard, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.CardMembership, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.loyalty_of_store, card.store), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (card.mine) stringResource(R.string.loyalty_tap_to_show) else stringResource(R.string.loyalty_shared_by, ownerName(card)),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Icon(if (card.format != null) Icons.Rounded.QrCode2 else Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
        }
    }
}

/** Scelta del negozio di una lista: si scrive o si sceglie tra quelli già usati (un tocco lo salva). */
@Composable
private fun StoreDialog(initial: String, stores: List<String>, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var store by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Storefront, contentDescription = null) },
        title = { Text(stringResource(R.string.shop_store)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StorePicker(store, { store = it }, stores, onPick = { onSave(it); onDismiss() }, initial = initial)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(store); onDismiss() }) { Text(stringResource(R.string.prices_save)) } },
        dismissButton = {
            Row {
                if (initial.isNotBlank()) TextButton(onClick = { onSave(""); onDismiss() }) { Text(stringResource(R.string.shop_store_clear)) }
                CancelButton(onDismiss)
            }
        },
    )
}

/**
 * Campo del negozio con, sotto, i negozi già usati che corrispondono a quanto scritto. Con [initial] (il negozio che
 * la lista ha già) e il campo non ancora toccato si vedono tutti gli altri negozi: prima il nome già scritto li
 * filtrava e la riga spariva (scelta dell'utente del 20/11/2026, collaudo giro 10, test 12.6).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorePicker(value: String, onValueChange: (String) -> Unit, stores: List<String>, onPick: (String) -> Unit, initial: String? = null) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(stringResource(R.string.shop_store)) },
        placeholder = { Text(stringResource(R.string.shop_store_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        modifier = Modifier.fillMaxWidth(),
    )
    val typed = LoyaltyMath.storeKey(value)
    val untouched = initial != null && typed == LoyaltyMath.storeKey(initial)
    val shown = remember(stores, typed, untouched) {
        stores.filter { s -> LoyaltyMath.storeKey(s).let { k -> k != typed && (untouched || k.contains(typed)) } }.take(12)
    }
    if (shown.isNotEmpty()) {
        Text(stringResource(R.string.shop_store_previous), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            shown.forEach { s -> SuggestionChip(onClick = { onPick(s) }, label = { Text(s) }) }
        }
    }
}

// ---------------- Finestre ----------------

/** Pannello con tutte le carte, carta aperta e finestra di modifica (una sopra l'altra). */
@Composable
internal fun LoyaltyDialogs(vm: ShoppingViewModel) {
    val ops by vm.ops.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val lists by vm.lists.collectAsStateWithLifecycle()
    val stores by vm.stores.collectAsStateWithLifecycle()

    if (ops.showCards) {
        val ordered = rememberOrderedCards(cards, lists)
        AllCardsSheet(vm, ordered, onDismiss = { vm.showCards(false) })
    }
    ops.openCardKey?.let { key ->
        // Una carta nuova arriva dal database un attimo dopo: si aspetta senza chiudere.
        cards.firstOrNull { it.key == key }?.let { card ->
            LoyaltyCardSheet(
                card, vm::photoFile, onDismiss = { vm.openCard(null) },
                onEdit = { vm.editCard(card.id) }, onDelete = { vm.deleteCard(card.id) },
            )
        }
    }
    ops.editCardId?.let { id ->
        val initial = if (id == 0L) null else cards.firstOrNull { it.id == id }
        if (id != 0L && initial == null) {
            LaunchedEffect(id) { vm.editCard(null) }
        } else {
            CardDialog(vm, initial, ops.newCardStore, stores, onDismiss = { vm.editCard(null) })
        }
    }
}

@Composable
private fun AllCardsSheet(vm: ShoppingViewModel, ordered: OrderedCards, onDismiss: () -> Unit) {
    MoneySheet(onDismiss = onDismiss, spacing = 4.dp, fullHeight = true) {
        SheetTitle(stringResource(R.string.loyalty_title))
        if (ordered.cards.isEmpty()) {
            Text(stringResource(R.string.loyalty_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ordered.cards.forEach { card ->
            key(card.key) { LoyaltyRow(card, card.key in ordered.forToday, vm::photoFile) { vm.openCard(card.key) } }
        }
        Spacer(Modifier.height(8.dp))
        FilledTonalButton(onClick = { vm.editCard(0L) }) { IconLabel(Icons.Rounded.Add, stringResource(R.string.loyalty_add)) }
    }
}

/**
 * Carta aperta: codice grande su fondo bianco, luminosità al massimo, foto e nota. Modifica ed eliminazione solo per
 * le mie carte; quelle condivise da altri (anche nella loro giornata) si possono solo mostrare.
 */
@Composable
internal fun LoyaltyCardSheet(
    card: LoyaltyCard,
    photoFile: (String) -> File,
    onDismiss: () -> Unit,
    onEdit: () -> Unit = {},
    onDelete: () -> Unit = {},
) {
    var confirmDelete by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<String?>(null) }
    MoneySheet(onDismiss = onDismiss, spacing = 14.dp, fullHeight = true) {
        FullBrightness()
        Row(verticalAlignment = Alignment.CenterVertically) {
            SheetTitle(card.store, Modifier.weight(1f))
            if (card.mine) MoreMenu { close ->
                MenuItem(stringResource(R.string.loyalty_edit), Icons.Rounded.Edit, onClick = { close(); onEdit() })
                MenuItem(stringResource(R.string.loyalty_delete), Icons.Rounded.Delete, onClick = { close(); confirmDelete = true })
            }
        }
        if (!card.mine) {
            Text(stringResource(R.string.loyalty_shared_info, ownerName(card)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (card.number.isNotBlank()) {
            // Il codice va letto dalla cassa: sempre nero su bianco, qualunque sia il tema.
            Surface(color = Color.White, contentColor = Color.Black, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BarcodeImage(card.number, card.format, barHeight = 120.dp)
                    Text(card.number, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center)
                }
            }
            Text(
                stringResource(if (card.format != null) R.string.loyalty_brightness else R.string.loyalty_no_code),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (card.frontPhoto != null || card.backPhoto != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(card.frontPhoto to R.string.loyalty_front, card.backPhoto to R.string.loyalty_back).forEach { (photo, label) ->
                    if (photo != null) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
                            coil.compose.AsyncImage(
                                model = photoFile(photo),
                                contentDescription = stringResource(R.string.shop_photo_view),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().aspectRatio(1.586f).clip(MaterialTheme.shapes.medium)
                                    .clickable(role = Role.Image) { viewing = photo },
                            )
                        }
                    }
                }
            }
        }
        if (card.note.isNotBlank()) Text(card.note, style = MaterialTheme.typography.bodyMedium)
        if (card.number.isBlank() && card.frontPhoto == null && card.backPhoto == null) {
            Text(stringResource(R.string.loyalty_empty_card), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (card.mine) OutlinedButton(onClick = onEdit) { Text(stringResource(R.string.loyalty_edit)) }
        }
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.loyalty_delete_title),
            text = stringResource(R.string.loyalty_delete_text, card.store),
            confirmLabel = stringResource(R.string.shop_delete),
            onConfirm = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false },
        )
    }
    viewing?.let { name -> PhotoViewer(photoFile(name)) { viewing = null } }
}

/** Carta nuova o da modificare: solo il negozio è obbligatorio; numero letto dal codice a barre o scritto a mano. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardDialog(vm: ShoppingViewModel, initial: LoyaltyCard?, newStore: String, stores: List<String>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var store by rememberSaveable { mutableStateOf(initial?.store ?: newStore) }
    var number by rememberSaveable { mutableStateOf(initial?.number.orEmpty()) }
    // Di base un codice a barre: è quello di quasi tutte le carte fedeltà.
    var format by rememberSaveable { mutableStateOf(if (initial == null) LoyaltyBarcode.BARCODE else initial.format) }
    var front by rememberSaveable { mutableStateOf(initial?.frontPhoto) }
    var back by rememberSaveable { mutableStateOf(initial?.backPhoto) }
    var note by rememberSaveable { mutableStateOf(initial?.note.orEmpty()) }
    var loading by remember { mutableStateOf(false) }
    var scanUnavailable by remember { mutableStateOf(false) }
    val encodable = remember(number, format) { LoyaltyBarcode.encode(number, format) != null }
    val invalid = number.isNotBlank() && format != null && !encodable
    val canSave = store.isNotBlank() && !invalid && !loading

    /** Foto nuova (non della carta salvata): se la si toglie o si annulla, si cancella. */
    fun dropNew(photo: String?) {
        photo?.takeIf { it != initial?.frontPhoto && it != initial?.backPhoto }?.let(vm::discardPhoto)
    }
    // Foto scelta per un lato: quella sostituita (se nuova) si scarta.
    val frontPicker = rememberPhotoImport(vm, onBusy = { loading = it }) { n -> dropNew(front); front = n }
    val backPicker = rememberPhotoImport(vm, onBusy = { loading = it }) { n -> dropNew(back); back = n }
    fun cancel() {
        dropNew(front)
        dropNew(back)
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = ::cancel,
        title = { Text(stringResource(if (initial == null) R.string.loyalty_add else R.string.loyalty_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StorePicker(store, { store = it }, stores, onPick = { store = it })
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            runCatching { GmsBarcodeScanning.getClient(context).startScan().await() }
                                .onSuccess { b ->
                                    val text = b.rawValue.orEmpty().trim()
                                    if (text.isNotEmpty()) {
                                        number = text
                                        format = zxingFormat(b.format) ?: LoyaltyBarcode.BARCODE
                                    }
                                    scanUnavailable = false
                                }
                                .onFailure { e ->
                                    // Annullato dall'utente: niente messaggio. Modulo non disponibile: si scrive a mano.
                                    // Chiuso con X o indietro lo scanner annulla il suo compito: `await()` lancia una
                                    // CancellationException, che prima diventava «scanner non disponibile» (collaudo 13.3).
                                    // Chiuso con «indietro», lo scanner di Google finisce invece con «Failed to scan
                                    // code» e il codice INTERNAL (collaudo giro 11, test 10.1, letto sull'Android 16).
                                    val canceled = e is kotlinx.coroutines.CancellationException ||
                                        (e as? com.google.mlkit.common.MlKitException)?.errorCode in
                                        setOf(com.google.mlkit.common.MlKitException.CODE_SCANNER_CANCELLED, com.google.mlkit.common.MlKitException.INTERNAL)
                                    if (!canceled) {
                                        Failures.log("Scanner delle carte non disponibile (codice ${(e as? com.google.mlkit.common.MlKitException)?.errorCode})", e)
                                        scanUnavailable = true
                                    }
                                }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { IconLabel(Icons.Rounded.QrCodeScanner, stringResource(R.string.loyalty_scan), gap = 8.dp) }
                if (scanUnavailable) {
                    Text(stringResource(R.string.loyalty_scan_unavailable), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(
                    value = number,
                    onValueChange = { number = it },
                    label = { Text(stringResource(R.string.loyalty_number)) },
                    singleLine = true,
                    isError = invalid,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.loyalty_code_type), style = MaterialTheme.typography.labelLarge)
                val square = LoyaltyBarcode.isSquare(format)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = format != null && !square, onClick = { if (format == null || square || invalid) format = LoyaltyBarcode.BARCODE }, label = { Text(stringResource(R.string.loyalty_code_barcode)) })
                    FilterChip(selected = square, onClick = { if (!square) format = LoyaltyBarcode.QR }, label = { Text(stringResource(R.string.loyalty_code_qr)) })
                    FilterChip(selected = format == null, onClick = { format = null }, label = { Text(stringResource(R.string.loyalty_code_none)) })
                }
                if (invalid) {
                    Text(stringResource(R.string.loyalty_code_invalid), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } else if (number.isNotBlank() && format != null) {
                    Surface(color = Color.White, contentColor = Color.Black, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                        Box(Modifier.padding(12.dp), contentAlignment = Alignment.Center) { BarcodeImage(number, format, barHeight = 56.dp, squareWidth = 0.4f) }
                    }
                }
                Text(stringResource(R.string.loyalty_photos), style = MaterialTheme.typography.labelLarge)
                PhotoSide(vm, stringResource(R.string.loyalty_front), front, frontPicker, onRemove = { dropNew(front); front = null })
                PhotoSide(vm, stringResource(R.string.loyalty_back), back, backPicker, onRemove = { dropNew(back); back = null })
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(R.string.loyalty_note)) },
                    maxLines = 3,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    vm.saveCard(
                        LoyaltyCard(
                            id = initial?.id ?: 0L, store = store, number = number, format = format.takeIf { number.isNotBlank() },
                            frontPhoto = front, backPhoto = back, note = note, createdAt = initial?.createdAt ?: System.currentTimeMillis(),
                        ),
                    )
                    onDismiss()
                },
                enabled = canSave,
            ) { Text(stringResource(R.string.prices_save)) }
        },
        dismissButton = { CancelButton(::cancel) },
    )
}

/** Un lato della carta: miniatura (con "Togli") e i pulsanti fotocamera/galleria. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhotoSide(vm: ShoppingViewModel, label: String, photo: String?, picker: PhotoPicker, onRemove: () -> Unit) {
    var viewing by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.widthIn(min = 52.dp))
        if (photo != null) {
            PhotoThumb(vm.photoFile(photo), 48.dp) { viewing = true }
            TextButton(onClick = onRemove) { Text(stringResource(R.string.shop_photo_remove)) }
        } else {
            PhotoSourceChips(picker)
        }
    }
    if (viewing) photo?.let { PhotoViewer(vm.photoFile(it)) { viewing = false } }
}

// ---------------- Codice ----------------

/** Codice disegnato a pixel netti: largo e alto [barHeight] se a barre, quadrato ([squareWidth] della larghezza) se QR. */
@Composable
private fun BarcodeImage(number: String, format: String?, barHeight: Dp, squareWidth: Float = 0.7f) {
    val bitmap = remember(number, format) { LoyaltyBarcode.encode(number, format)?.toBitmap() } ?: return
    val modifier = when {
        LoyaltyBarcode.isSquare(format) -> Modifier.fillMaxWidth(squareWidth).aspectRatio(1f)
        bitmap.height == 1 -> Modifier.fillMaxWidth().height(barHeight)
        else -> Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height)
    }
    Image(
        bitmap = bitmap,
        contentDescription = stringResource(R.string.loyalty_code_desc, number),
        contentScale = ContentScale.FillBounds,
        filterQuality = FilterQuality.None,
        modifier = modifier,
    )
}

private fun BitMatrix.toBitmap(): ImageBitmap {
    val pixels = IntArray(width * height) { i -> if (get(i % width, i / width)) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    return android.graphics.Bitmap.createBitmap(pixels, width, height, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** Tipo di codice letto dallo scanner di Google → nome di ZXing, per ridisegnarlo uguale. */
private fun zxingFormat(mlkit: Int): String? = when (mlkit) {
    Barcode.FORMAT_CODE_128 -> "CODE_128"
    Barcode.FORMAT_CODE_39 -> "CODE_39"
    Barcode.FORMAT_CODE_93 -> "CODE_93"
    Barcode.FORMAT_CODABAR -> "CODABAR"
    Barcode.FORMAT_EAN_13 -> "EAN_13"
    Barcode.FORMAT_EAN_8 -> "EAN_8"
    Barcode.FORMAT_ITF -> "ITF"
    Barcode.FORMAT_UPC_A -> "UPC_A"
    Barcode.FORMAT_UPC_E -> "UPC_E"
    Barcode.FORMAT_QR_CODE -> "QR_CODE"
    Barcode.FORMAT_DATA_MATRIX -> "DATA_MATRIX"
    Barcode.FORMAT_AZTEC -> "AZTEC"
    Barcode.FORMAT_PDF417 -> "PDF_417"
    else -> null
}

/** Luminosità dello schermo al massimo finché la carta è aperta (la cassa legge meglio il codice); poi torna com'era. */
@Composable
private fun FullBrightness() {
    val context = LocalContext.current
    val view = LocalView.current
    DisposableEffect(Unit) {
        // La finestra dell'app e, se il pannello ne ha una sua, anche quella.
        val windows = listOfNotNull(
            context.findActivity()?.window,
            generateSequence(view.parent) { it.parent }.filterIsInstance<DialogWindowProvider>().firstOrNull()?.window,
        ).distinct()
        val before = windows.map { it.attributes.screenBrightness }
        windows.forEach { w -> w.attributes = w.attributes.also { it.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL } }
        onDispose {
            windows.forEachIndexed { i, w -> w.attributes = w.attributes.also { it.screenBrightness = before[i] } }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
