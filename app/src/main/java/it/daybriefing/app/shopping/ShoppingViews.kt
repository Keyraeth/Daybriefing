package it.daybriefing.app.shopping

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.DialogResizesWithKeyboard
import it.daybriefing.app.dashboard.components.monthLabel
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.money.MoneyParser
import it.daybriefing.app.data.shopping.MonthSummary
import it.daybriefing.app.data.shopping.PriceTotal
import it.daybriefing.app.data.shopping.ShoppingItem
import it.daybriefing.app.data.shopping.ShoppingList
import it.daybriefing.app.data.shopping.ShoppingMath
import it.daybriefing.app.money.CancelButton
import it.daybriefing.app.money.IconLabel
import it.daybriefing.app.money.MenuItem
import it.daybriefing.app.money.MoneyCard
import it.daybriefing.app.money.MoneySheet
import it.daybriefing.app.money.MoreMenu
import it.daybriefing.app.money.NameDialog
import it.daybriefing.app.money.SheetTitle
import it.daybriefing.app.ui.theme.StatusColors
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---------------- Riquadro nella scheda Spese ----------------

/** Riquadro "Lista della spesa": liste aperte, nuova lista, storico, diete e carte fedeltà (finestre in [ShoppingDialogs]). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShoppingCard(vm: ShoppingViewModel) {
    val lists by vm.lists.collectAsStateWithLifecycle()
    val currency by vm.currency.collectAsStateWithLifecycle()
    val open = remember(lists) { lists.orEmpty().filter { !it.completed }.sortedWith(compareBy<ShoppingList> { it.plannedDay ?: LocalDate.MAX }.thenByDescending { it.createdAt }) }
    val done = remember(lists) { lists.orEmpty().count { it.completed } }
    MoneyCard(
        title = stringResource(R.string.shop_title),
        icon = Icons.Rounded.ShoppingCart,
        trailing = {
            if (done > 0) {
                IconButton(onClick = { vm.showHistory(true) }) {
                    Icon(Icons.Rounded.History, contentDescription = stringResource(R.string.shop_history))
                }
            }
        },
    ) {
        if (open.isEmpty()) {
            Text(stringResource(R.string.shop_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        open.forEach { l ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(role = Role.Button) { vm.openList(l.id) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.ShoppingBasket, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(listTitle(l), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(
                            l.store.takeIf { it.isNotBlank() },
                            pluralStringResource(R.plurals.shop_bought_of, l.boughtCount, l.boughtCount, l.items.size),
                            l.total.shortText(currency),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = vm::newList) { IconLabel(Icons.Rounded.Add, stringResource(R.string.shop_new)) }
            OutlinedButton(onClick = { vm.showDiets(true) }) { IconLabel(Icons.Rounded.Restaurant, stringResource(R.string.diet_title)) }
            OutlinedButton(onClick = { vm.showRecipes(true) }) { IconLabel(Icons.AutoMirrored.Rounded.MenuBook, stringResource(R.string.recipe_title)) }
            OutlinedButton(onClick = { vm.showCards(true) }) { IconLabel(Icons.Rounded.CardMembership, stringResource(R.string.loyalty_title)) }
        }
    }
}

/** Finestre della lista della spesa e delle diete: fuori dall'elenco della scheda, una sopra l'altra. */
@Composable
fun ShoppingDialogs(vm: ShoppingViewModel) {
    val lists by vm.lists.collectAsStateWithLifecycle()
    val ops by vm.ops.collectAsStateWithLifecycle()
    val currency by vm.currency.collectAsStateWithLifecycle()

    if (ops.showHistory) {
        ShoppingHistorySheet(lists.orEmpty(), currency, onOpen = { vm.openList(it) }, onDismiss = { vm.showHistory(false) })
    }
    DietDialogs(vm)
    ops.openListId?.let { id ->
        val l = lists?.firstOrNull { it.id == id }
        if (lists != null && l == null) LaunchedEffect(id) { vm.openList(null) }
        l?.let { ShoppingListSheet(vm, it, currency, reading = (ops.receipt as? ReceiptState.Reading)?.listId == id) }
    }
    // Carte fedeltà: sopra la lista, così si aprono anche dalla lista (e da 'Oggi').
    LoyaltyDialogs(vm)
    when (val r = ops.receipt) {
        is ReceiptState.Review -> lists?.firstOrNull { it.id == r.listId }?.let { l ->
            ReceiptReviewSheet(l, r, currency, onApply = { prices, extras -> vm.applyReceipt(l.id, prices, extras) }, onDismiss = vm::closeReceipt)
        }
        is ReceiptState.Failed -> AlertDialog(
            onDismissRequest = vm::closeReceipt,
            icon = { Icon(Icons.AutoMirrored.Rounded.ReceiptLong, contentDescription = null) },
            title = { Text(stringResource(R.string.receipt_failed_title)) },
            text = { Text(stringResource(if (r.unavailable) R.string.receipt_unavailable else R.string.receipt_no_text)) },
            confirmButton = { TextButton(onClick = vm::closeReceipt) { Text(stringResource(android.R.string.ok)) } },
        )
        else -> Unit
    }
}

// ---------------- Testi comuni ----------------

/** "Martedì 10 novembre 2026". */
@Composable
internal fun fullDay(d: LocalDate): String {
    val fmt = remember { DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.getDefault()) }
    return d.format(fmt).replaceFirstChar { it.titlecase(Locale.getDefault()) }
}

private fun ShoppingList.doneDay(): LocalDate? = completedAt?.let { ShoppingMath.doneDay(it, ZoneId.systemDefault()) }

/** Nome della lista, altrimenti "Spesa di martedì 10 novembre", altrimenti "Lista della spesa". */
@Composable
internal fun listTitle(l: ShoppingList): String {
    if (l.name.isNotBlank()) return l.name
    val day = l.doneDay() ?: l.plannedDay ?: return stringResource(R.string.shop_title)
    val fmt = remember { DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault()) }
    return stringResource(R.string.shop_of_day, day.format(fmt))
}

/** "12,40 €" ("12,40 €*" se alcuni articoli non hanno il prezzo); null se nessuno ce l'ha. */
internal fun PriceTotal.shortText(currency: String): String? =
    takeIf { !it.none }?.let { Currencies.format(it.cents, currency) + if (it.partial) "*" else "" }

/** Totale con l'avviso se è parziale (alcuni articoli senza prezzo). */
@Composable
private fun TotalBlock(t: PriceTotal, currency: String, label: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            if (!t.none) {
                Text(Currencies.format(t.cents, currency), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = StatusColors.Expense)
            }
        }
        when {
            t.count == 0 -> Unit
            t.none -> Text(stringResource(R.string.shop_total_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            t.partial -> PartialNote(pluralStringResource(R.plurals.shop_total_partial, t.missing, t.missing, t.count))
        }
    }
}

@Composable
private fun PartialNote(text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(Icons.Rounded.Info, contentDescription = null, tint = StatusColors.Warning, modifier = Modifier.size(16.dp).padding(top = 2.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = StatusColors.Warning)
    }
}

// ---------------- Foto ----------------

/** Foto da fotocamera (app della fotocamera, nessun permesso) o dalla galleria (selettore di sistema). */
class PhotoPicker(val camera: () -> Unit, val gallery: () -> Unit)

@Composable
fun rememberPhotoPicker(onPicked: (Uri) -> Unit): PhotoPicker {
    val context = LocalContext.current
    val picked by rememberUpdatedState(onPicked)
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val path = pending
        pending = null
        if (path != null) {
            if (ok) picked(Uri.fromFile(File(path))) else File(path).delete()
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) picked(uri) }
    return remember {
        PhotoPicker(
            camera = {
                val dir = File(context.cacheDir, "camera").apply { mkdirs() }
                val file = File(dir, "shot-${System.currentTimeMillis()}.jpg")
                val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
                pending = file.path
                runCatching { take.launch(uri) }.onFailure {
                    pending = null
                    Toast.makeText(context, context.getString(R.string.shop_no_camera), Toast.LENGTH_LONG).show()
                }
            },
            gallery = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        )
    }
}

@Composable
internal fun PhotoThumb(file: File, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    coil.compose.AsyncImage(
        model = file,
        contentDescription = stringResource(R.string.shop_photo_view),
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(size).clip(MaterialTheme.shapes.small).clickable(role = Role.Image, onClick = onClick),
    )
}

/** Foto a tutto schermo; un tocco la chiude. */
@Composable
fun PhotoViewer(file: File, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).clickable(onClick = onDismiss), contentAlignment = Alignment.Center) {
            coil.compose.AsyncImage(model = file, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * Foto scelta e copiata nella cartella dell'app: [onImported] riceve il nome del file; se non riesce, un avviso.
 * [onBusy] è vero mentre la si copia.
 */
@Composable
internal fun rememberPhotoImport(
    vm: ShoppingViewModel,
    receipt: Boolean = false,
    onBusy: (Boolean) -> Unit = {},
    onImported: (String) -> Unit,
): PhotoPicker {
    val context = LocalContext.current
    return rememberPhotoPicker { uri ->
        onBusy(true)
        vm.importPhoto(uri, receipt) { name ->
            onBusy(false)
            if (name != null) onImported(name)
            else Toast.makeText(context, context.getString(R.string.shop_photo_failed), Toast.LENGTH_LONG).show()
        }
    }
}

/** "Fotocamera" e "Galleria" (dentro una FlowRow). */
@Composable
internal fun PhotoSourceChips(picker: PhotoPicker, enabled: Boolean = true) {
    AssistChip(onClick = picker.camera, enabled = enabled, label = { Text(stringResource(R.string.shop_photo_camera)) }, leadingIcon = { Icon(Icons.Rounded.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp)) })
    AssistChip(onClick = picker.gallery, enabled = enabled, label = { Text(stringResource(R.string.shop_photo_gallery)) }, leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp)) })
}

// ---------------- Lista ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShoppingListSheet(vm: ShoppingViewModel, l: ShoppingList, currency: String, reading: Boolean) {
    var editItem by remember { mutableStateOf<ShoppingItem?>(null) }
    var newItem by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var pickingDay by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<String?>(null) }
    // "Modifica la lista": accanto a ogni articolo il cestino per eliminarlo.
    var editing by rememberSaveable { mutableStateOf(false) }
    val receiptPicker = rememberPhotoImport(vm, receipt = true) { name -> vm.setReceipt(l.id, name) }
    val items = remember(l.items, l.completed) { if (l.completed) l.items else l.items.sortedBy { it.bought } }
    // Cestino di «Modifica la lista» e «Elimina l'articolo» della sua finestra: niente conferma, ma «Annulla» per
    // qualche secondo (scelte dell'utente del 20/11/2026 e del 21/11/2026).
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    fun deleteWithUndo(item: ShoppingItem) = vm.deleteItemUndoable(item.id) { removed ->
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            // Come gli «Annulla» di 'Oggi': 6 secondi per reagire; la X o una passata di lato lo tolgono prima.
            // In `finally`: chiudendo il pannello durante l'attesa la foto dell'articolo si toglie lo stesso
            // (undoDelete e forgetDeleted lavorano nel ViewModel, non in questa scope).
            var result: SnackbarResult? = null
            try {
                result = withTimeoutOrNull(6_000) {
                    snackbar.showSnackbar(
                        message = context.getString(R.string.shop_item_deleted_snack, removed.name),
                        actionLabel = context.getString(R.string.undo),
                        withDismissAction = true,
                        duration = SnackbarDuration.Indefinite,
                    )
                }
            } finally {
                if (result == SnackbarResult.ActionPerformed) vm.undoDelete(removed) else vm.forgetDeleted(removed)
            }
        }
    }

    MoneySheet(onDismiss = vm::closeList, fullHeight = true, snackbar = snackbar) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SheetTitle(listTitle(l), Modifier.weight(1f))
            if (editing) {
                TextButton(onClick = { editing = false }) { Text(stringResource(R.string.shop_edit_done)) }
            } else MoreMenu { close ->
                if (l.items.isNotEmpty()) {
                    MenuItem(stringResource(R.string.shop_edit_list), Icons.Rounded.EditNote, onClick = { close(); editing = true })
                }
                MenuItem(stringResource(R.string.shop_rename), Icons.Rounded.Edit, onClick = { close(); renaming = true })
                MenuItem(stringResource(R.string.shop_delete_list), Icons.Rounded.Delete, onClick = { close(); confirmDelete = true })
            }
        }

        // ---- Giorno ----
        val doneDay = l.doneDay()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Event, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                when {
                    doneDay != null -> stringResource(R.string.shop_done_on, fullDay(doneDay))
                    l.plannedDay != null -> stringResource(R.string.shop_planned_on, fullDay(l.plannedDay))
                    else -> stringResource(R.string.shop_no_day)
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { pickingDay = true }) { Text(stringResource(if (doneDay != null || l.plannedDay != null) R.string.shop_change_day else R.string.shop_choose_day)) }
        }

        // ---- Negozio e carta fedeltà ----
        ListStoreAndCard(vm, l)

        // ---- Spesa terminata ----
        Surface(
            color = if (l.completed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.large,
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = l.items.isNotEmpty(), role = Role.Switch) { vm.setFinished(l.id, !l.completed) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.shop_finished), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(if (l.completed) R.string.shop_completed_desc else R.string.shop_finished_desc),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(checked = l.completed, onCheckedChange = null, enabled = l.items.isNotEmpty())
            }
        }

        // ---- Articoli ----
        if (items.isEmpty()) {
            Text(stringResource(R.string.shop_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Tolto l'ultimo articolo non c'è più niente da modificare.
            if (editing) LaunchedEffect(Unit) { editing = false }
        }
        if (editing) {
            Text(stringResource(R.string.shop_edit_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column {
            items.forEach { item ->
                key(item.id) {
                    ItemRow(
                        item = item,
                        currency = currency,
                        photo = item.photo?.let(vm::photoFile),
                        onBought = { vm.setBought(item.id, it) },
                        onPhoto = { viewing = item.photo },
                        onClick = { editItem = item },
                        onDelete = if (editing) ({ deleteWithUndo(item) }) else null,
                    )
                }
            }
        }
        FilledTonalButton(onClick = { newItem = true }) { IconLabel(Icons.Rounded.Add, stringResource(R.string.shop_add_item)) }

        // ---- Totale ----
        if (l.items.isNotEmpty()) {
            HorizontalDivider()
            TotalBlock(l.total, currency, stringResource(R.string.shop_total))
        }

        // ---- Scontrino ----
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Rounded.ReceiptLong, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.receipt_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        val receipt = l.receiptPhoto
        if (receipt == null) {
            Text(stringResource(R.string.receipt_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = receiptPicker.camera) { IconLabel(Icons.Rounded.PhotoCamera, stringResource(R.string.shop_photo_camera)) }
                OutlinedButton(onClick = receiptPicker.gallery) { IconLabel(Icons.Rounded.PhotoLibrary, stringResource(R.string.shop_photo_gallery)) }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PhotoThumb(vm.photoFile(receipt), 72.dp) { viewing = receipt }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    // Le stesse due scelte della prima volta (scelta dell'utente del 20/11/2026: prima solo la fotocamera).
                    Box {
                        var replacing by remember { mutableStateOf(false) }
                        TextButton(onClick = { replacing = true }) { Text(stringResource(R.string.receipt_replace)) }
                        DropdownMenu(expanded = replacing, onDismissRequest = { replacing = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.shop_photo_camera)) },
                                leadingIcon = { Icon(Icons.Rounded.PhotoCamera, contentDescription = null) },
                                onClick = { replacing = false; receiptPicker.camera() },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.shop_photo_gallery)) },
                                leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null) },
                                onClick = { replacing = false; receiptPicker.gallery() },
                            )
                        }
                    }
                    TextButton(onClick = { vm.setReceipt(l.id, null) }) { Text(stringResource(R.string.receipt_remove)) }
                }
            }
            Button(
                onClick = { vm.readReceipt(l.id) },
                enabled = !reading,
                modifier = Modifier.fillMaxWidth(),
            ) { IconLabel(Icons.Rounded.AutoFixHigh, stringResource(R.string.receipt_fill)) }
            Text(
                stringResource(R.string.receipt_fill_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (reading) {
                Text(stringResource(R.string.receipt_reading), style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }

    if (newItem) {
        ItemDialog(vm, initial = null, currency = currency, onSave = { n, p, c -> vm.addItem(l.id, n, p, c) }, onDelete = null, onDismiss = { newItem = false })
    }
    editItem?.let { item ->
        ItemDialog(
            vm, initial = item, currency = currency,
            onSave = { n, p, c -> vm.updateItem(item.id, n, p, c) },
            // Come il cestino: «Annulla» per qualche secondo (scelta dell'utente del 21/11/2026; prima eliminava e basta).
            onDelete = { deleteWithUndo(item) },
            onDismiss = { editItem = null },
        )
    }
    if (renaming) {
        NameDialog(
            title = stringResource(R.string.shop_rename),
            initial = l.name,
            label = stringResource(R.string.shop_list_name),
            placeholder = stringResource(R.string.shop_list_name_hint),
            onSave = { vm.rename(l.id, it); renaming = false },
            onDismiss = { renaming = false },
        )
    }
    if (pickingDay) {
        val doneDay = l.doneDay()
        DayPicker(
            initial = doneDay ?: l.plannedDay ?: LocalDate.now(),
            onPick = { d -> if (doneDay != null) vm.setDoneDay(l.id, d) else vm.setPlannedDay(l.id, d); pickingDay = false },
            onClear = if (doneDay == null && l.plannedDay != null) ({ vm.setPlannedDay(l.id, null); pickingDay = false }) else null,
            onDismiss = { pickingDay = false },
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.shop_delete_title),
            text = stringResource(R.string.shop_delete_text),
            confirmLabel = stringResource(R.string.shop_delete),
            onConfirm = { confirmDelete = false; vm.deleteList(l.id) },
            onDismiss = { confirmDelete = false },
        )
    }
    viewing?.let { name -> PhotoViewer(vm.photoFile(name)) { viewing = null } }
}

/** Riga di un articolo: a destra il prezzo (se c'è) o, in modifica ([onDelete]), il cestino. */
@Composable
private fun ItemRow(
    item: ShoppingItem,
    currency: String,
    photo: File?,
    onBought: (Boolean) -> Unit,
    onPhoto: () -> Unit,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = item.bought, onCheckedChange = onBought)
        if (photo != null) {
            PhotoThumb(photo, 40.dp, onPhoto)
            Spacer(Modifier.width(10.dp))
        }
        Text(
            item.name,
            style = MaterialTheme.typography.bodyLarge,
            textDecoration = if (item.bought) TextDecoration.LineThrough else null,
            color = if (item.bought) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(8.dp))
        when {
            onDelete != null -> IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.shop_delete_item_named, item.name), tint = MaterialTheme.colorScheme.error)
            }
            item.priceCents != null -> Text(
                Currencies.format(item.priceCents, currency),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** Articolo nuovo o da modificare: solo il nome è obbligatorio; foto e prezzo facoltativi. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemDialog(
    vm: ShoppingViewModel,
    initial: ShoppingItem?,
    currency: String,
    onSave: (name: String, photo: String?, cents: Long?) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var price by rememberSaveable { mutableStateOf(initial?.priceCents?.let { "%d,%02d".format(it / 100, it % 100) }.orEmpty()) }
    var photo by rememberSaveable { mutableStateOf(initial?.photo) }
    var loading by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf(false) }
    val nameFocus = remember { FocusRequester() }
    val picker = rememberPhotoImport(vm, onBusy = { loading = it }) { n ->
        photo?.takeIf { it != initial?.photo }?.let(vm::discardPhoto)
        photo = n
    }
    val cents = price.trim().takeIf { it.isNotEmpty() }?.let { MoneyParser.parseCents(it) }
    val priceInvalid = price.isNotBlank() && cents == null
    val canSave = name.isNotBlank() && !priceInvalid && !loading
    fun reset() {
        name = ""
        price = ""
        photo = null
        // Scelta dell'utente del 20/11/2026: dopo «Aggiungi altro» il cursore torna sul nome (prima restava nel
        // campo del prezzo, con la tastiera dei numeri).
        nameFocus.requestFocus()
    }
    fun cancel() {
        photo?.takeIf { it != initial?.photo }?.let(vm::discardPhoto)
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = ::cancel,
        title = { Text(stringResource(if (initial == null) R.string.shop_add_item else R.string.shop_edit_item)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DialogResizesWithKeyboard()
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.shop_item_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().focusRequester(nameFocus),
                )
                OutlinedTextField(
                    value = price,
                    onValueChange = { price = it },
                    label = { Text(stringResource(R.string.shop_item_price)) },
                    suffix = { Text(currency) },
                    isError = priceInvalid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.shop_item_photo), style = MaterialTheme.typography.labelLarge)
                val p = photo
                if (p != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PhotoThumb(vm.photoFile(p), 64.dp) { viewing = true }
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = {
                            if (p != initial?.photo) vm.discardPhoto(p)
                            photo = null
                        }) { Text(stringResource(R.string.shop_photo_remove)) }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { PhotoSourceChips(picker) }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (onDelete != null) {
                    TextButton(onClick = { onDelete(); onDismiss() }) { IconLabel(Icons.Rounded.Delete, stringResource(R.string.shop_delete_item)) }
                }
            }
        },
        confirmButton = {
            Row {
                if (initial == null) {
                    // Più articoli di fila senza chiudere la finestra.
                    TextButton(onClick = { onSave(name, photo, cents); reset() }, enabled = canSave) { Text(stringResource(R.string.shop_add_another)) }
                }
                TextButton(onClick = { onSave(name, photo, cents); onDismiss() }, enabled = canSave) {
                    Text(stringResource(if (initial == null) R.string.shop_add else R.string.prices_save))
                }
            }
        },
        dismissButton = { CancelButton(::cancel) },
    )
    if (viewing) photo?.let { PhotoViewer(vm.photoFile(it)) { viewing = false } }
}

/** Scelta di un giorno (calendario di sistema di Material). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayPicker(
    initial: LocalDate,
    onPick: (LocalDate) -> Unit,
    onClear: (() -> Unit)?,
    onDismiss: () -> Unit,
    clearLabel: Int = R.string.shop_clear_day,
) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } ?: onDismiss()
            }) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = {
            Row {
                if (onClear != null) TextButton(onClick = onClear) { Text(stringResource(clearLabel)) }
                CancelButton(onDismiss)
            }
        },
    ) { DatePicker(state = state) }
}

// ---------------- Storico ----------------

@Composable
private fun ShoppingHistorySheet(lists: List<ShoppingList>, currency: String, onOpen: (Long) -> Unit, onDismiss: () -> Unit) {
    val months = remember(lists) { ShoppingMath.history(lists, ZoneId.systemDefault()) }
    MoneySheet(onDismiss = onDismiss, spacing = 14.dp, fullHeight = true) {
        SheetTitle(stringResource(R.string.shop_history))
        if (months.isEmpty()) {
            Text(stringResource(R.string.shop_history_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        months.forEach { m -> MonthBlock(m, currency, onOpen) }
    }
}

@Composable
private fun MonthBlock(m: MonthSummary, currency: String, onOpen: (Long) -> Unit) {
    ElevatedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(monthLabel(m.month), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                pluralStringResource(R.plurals.shop_month_count, m.lists.size, m.lists.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TotalBlock(m.total, currency, stringResource(R.string.shop_month_total))
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            m.lists.forEach { l ->
                val t = l.total
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { onOpen(l.id) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(l.doneDay()?.let { fullDay(it) }.orEmpty(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            listOfNotNull(l.name.takeIf { it.isNotBlank() }, pluralStringResource(R.plurals.shop_items_count, l.items.size, l.items.size)).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            if (t.none) "—" else Currencies.format(t.cents, currency),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (t.partial) Text(stringResource(R.string.shop_partial), style = MaterialTheme.typography.labelSmall, color = StatusColors.Warning)
                    }
                }
            }
        }
    }
}
