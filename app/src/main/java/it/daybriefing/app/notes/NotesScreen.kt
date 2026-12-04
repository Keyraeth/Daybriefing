package it.daybriefing.app.notes

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.onLongPressBefore
import it.daybriefing.app.data.notes.Note
import it.daybriefing.app.data.notes.NoteCategory
import it.daybriefing.app.data.notes.NoteFolder
import kotlinx.coroutines.delay
import it.daybriefing.app.model.hhmm
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Dove si può lasciare una nota trascinata. */
private sealed interface DropTarget {
    data class Folder(val id: Long?) : DropTarget
    data object Pin : DropTarget
    data object Delete : DropTarget
}

private const val NO_FOLDER = -2L

/**
 * Scheda "Note" a tutto schermo (l'intestazione dell'app resta in alto): ricerca, filtri per categoria, tag,
 * fissate e disegni, ordinamento, vista elenco / griglia / cartelle. Tenendo premuta una nota la si trascina
 * su una cartella (o su "Fissa" / "Elimina").
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NotesScreen(
    contentPadding: PaddingValues,
    vm: NotesViewModel = viewModel(factory = NotesViewModel.Factory),
    /** Nota da aprire subito (da condivisione, ricerca, widget o promemoria). */
    openRequest: Long? = null,
    onOpenRequestHandled: () -> Unit = {},
    /** Falso quando la scheda aperta è un'altra ma questa pagina resta composta (vedi `NoteEditor`, `shown`). */
    shown: Boolean = true,
) {
    val s by vm.state.collectAsStateWithLifecycle()
    // Note aperte (la più recente in cima): dai collegamenti si torna indietro alla nota precedente.
    var openStack by rememberSaveable { mutableStateOf(listOf<Long>()) }
    LaunchedEffect(openRequest) {
        if (openRequest != null) {
            openStack = listOf(openRequest)
            onOpenRequestHandled()
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<Long?>(null) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var pinnedOnly by rememberSaveable { mutableStateOf(false) }
    var drawingsOnly by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(NoteSort.UPDATED) }
    var view by rememberSaveable { mutableStateOf(NoteView.LIST) }
    var folder by rememberSaveable { mutableStateOf<Long?>(null) } // null = tutte, NO_FOLDER = senza cartella
    var editCategory by remember { mutableStateOf<NoteCategory?>(null) }
    var editFolder by remember { mutableStateOf<NoteFolder?>(null) }
    var sortMenu by remember { mutableStateOf(false) }

    val openId = openStack.lastOrNull()
    // Uscendo dall'editor nessun campo deve restare attivo (niente tastiera sull'elenco).
    val focusManager = LocalFocusManager.current
    // Su Android 8 e 9 clearFocus() non basta: il fuoco tornava subito al primo campo, la ricerca «Cerca nelle note», e
    // la tastiera si riapriva sull'elenco (revisione, punto 117). Lì il fuoco va a un punto invisibile sopra la ricerca.
    val parking = remember { FocusRequester() }
    val oldAndroid = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P
    LaunchedEffect(openId == null) {
        if (openId == null) {
            focusManager.clearFocus()
            if (oldAndroid) parking.requestFocus()
        }
    }
    if (openId != null) {
        val note = s.note(openId)
        if (note == null) {
            // Una nota appena creata (da condivisione, widget, "Nuova nota") arriva dal database un attimo dopo,
            // e l'elenco già in memoria può essere vecchio: si aspetta un po' prima di concludere che non c'è.
            if (s.loaded) LaunchedEffect(openId) {
                // Nota vuota tolta uscendo dall'editor (`NotesViewModel.leave`): non c'è niente da aspettare.
                if (!vm.wasDropped(openId)) delay(1_500)
                if (s.note(openId) == null) openStack = openStack.dropLast(1)
            }
            Box(Modifier.fillMaxSize().padding(contentPadding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            // Dopo un ripristino delle Note l'editor riparte dalla nota ripristinata; quello di prima non salva più
            // (revisione, punto 48: riscriveva la nota vecchia sopra quella ripristinata).
            key(openId, s.restores) {
                val since = s.restores
                NoteEditor(
                    initial = note,
                    state = s,
                    onSave = { n -> vm.save(n, since) },
                    onClose = { n -> vm.close(n, since); openStack = openStack.dropLast(1) },
                    onOpenNote = { n, id -> vm.save(n, since); if (s.note(id) != null) openStack = openStack + id },
                    onDelete = { id -> vm.delete(id, since); openStack = openStack.dropLast(1) },
                    onSaveFolder = vm::saveFolder,
                    onSaveCategory = vm::saveCategory,
                    audioFile = vm::audioFile,
                    newAudioFile = vm::newAudioFile,
                    deleteAudio = vm::deleteAudio,
                    onLeave = { n, comingBack -> vm.leave(n, comingBack, since) },
                    shown = shown,
                    // Con la tastiera aperta l'editor si accorcia (l'intestazione resta al suo posto).
                    modifier = Modifier
                        .padding(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding())
                        .consumeWindowInsets(PaddingValues(bottom = contentPadding.calculateBottomPadding()))
                        .imePadding(),
                )
            }
        }
        return
    }

    // Solo con la scheda Note in vista (revisione, punto 73: come per l'editor, vedi `NoteEditor`).
    BackHandler(enabled = shown && folder != null) { folder = null }

    // ---- Trascinamento ----
    val view0 = LocalView.current
    var rootOffset by remember { mutableStateOf(Offset.Zero) }
    val cardBounds = remember { mutableMapOf<Long, Rect>() }
    val targetBounds = remember { mutableStateMapOf<DropTarget, Rect>() }
    var dragId by remember { mutableStateOf<Long?>(null) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    /** Nota rilasciata su «Elimina» (con i ripristini di quel momento), in attesa della conferma. */
    var confirmDelete by remember { mutableStateOf<Pair<Long, Int>?>(null) }
    fun targetAt(p: Offset) = targetBounds.entries.firstOrNull { it.value.contains(p) }?.key
    // Ricompone solo quando cambia la destinazione sotto il dito, non a ogni movimento.
    val hovered by remember { derivedStateOf { targetAt(dragPos) } }
    // Letto al momento del rilascio (il gesto è partito con una composizione precedente). s.restores: l'azione vale
    // solo per la nota che si vede, non per quella con lo stesso numero di un ripristino arrivato nel frattempo
    // (revisione, punto 57).
    val dropNow by rememberUpdatedState { id: Long, at: Offset ->
        when (val t = targetAt(at)) {
            is DropTarget.Folder -> vm.move(id, t.id, s.restores)
            DropTarget.Pin -> vm.setPinned(id, !(s.note(id)?.pinned ?: false), s.restores)
            // Si chiede conferma come dentro la nota (scelta dell'utente del 17/11/2026): prima spariva subito,
            // con disegni e note vocali, anche per un dito scivolato sul bersaglio sbagliato.
            DropTarget.Delete -> confirmDelete = id to s.restores
            null -> Unit
        }
    }
    confirmDelete?.let { (id, since) ->
        ConfirmDialog(
            text = stringResource(R.string.note_delete_confirm),
            confirmLabel = stringResource(R.string.deadline_delete),
            onConfirm = { confirmDelete = null; vm.delete(id, since) },
            onDismiss = { confirmDelete = null },
            destructive = true,
        )
    }
    fun drop() {
        val id = dragId ?: return
        dropNow(id, dragPos)
        dragId = null
    }
    fun dragModifier(id: Long) = Modifier
        .onGloballyPositioned { cardBounds[id] = it.boundsInRoot() }
        .pointerInput(id) {
            detectDragGesturesAfterLongPress(
                onDragStart = { o ->
                    dragId = id
                    dragPos = (cardBounds[id]?.topLeft ?: Offset.Zero) + o
                    view0.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                },
                onDrag = { change, amount -> change.consume(); dragPos += amount },
                onDragEnd = { drop() },
                onDragCancel = { dragId = null },
            )
        }

    // ---- Note da mostrare ----
    // Ricalcolato solo quando cambiano le note o i filtri (non durante il trascinamento).
    val filtered = remember(s.notes, folder, category, tag, pinnedOnly, drawingsOnly, query, sort) { s.notes.asSequence()
        .filter { !it.isEmpty }
        .filter { folder == null || (folder == NO_FOLDER && it.folderId == null) || it.folderId == folder }
        .filter { category == null || it.categoryId == category }
        .filter { tag == null || tag in it.tags }
        .filter { !pinnedOnly || it.pinned }
        .filter { !drawingsOnly || !it.drawing.isEmpty }
        .filter { it.matches(query) }
        .sortedWith(
            compareByDescending<Note> { it.pinned }.then(
                when (sort) {
                    NoteSort.UPDATED -> compareByDescending { it.updatedAt }
                    NoteSort.CREATED -> compareByDescending { it.createdAt }
                    NoteSort.TITLE -> compareBy { it.title.ifBlank { it.plain }.lowercase() }
                },
            ),
        ).toList() }

    Box(Modifier.fillMaxSize().onGloballyPositioned { rootOffset = it.boundsInRoot().topLeft }) {
        Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding())) {
            if (oldAndroid) Box(Modifier.size(1.dp).clearAndSetSemantics {}.focusRequester(parking).focusable())
            // Ricerca
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.notes_search)) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, stringResource(R.string.notes_clear_search)) } },
                singleLine = true,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            // Filtri
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(pinnedOnly, { pinnedOnly = !pinnedOnly }, label = { Text(stringResource(R.string.notes_pinned)) }, leadingIcon = { Icon(Icons.Rounded.PushPin, null, Modifier.size(16.dp)) })
                FilterChip(drawingsOnly, { drawingsOnly = !drawingsOnly }, label = { Text(stringResource(R.string.notes_drawings)) }, leadingIcon = { Icon(Icons.Rounded.Draw, null, Modifier.size(16.dp)) })
                s.categories.forEach { c ->
                    FilterChip(
                        selected = category == c.id,
                        onClick = { category = if (category == c.id) null else c.id },
                        label = { Text(c.name) },
                        leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(Color(c.color))) },
                        // Tenendo premuto si apre "Modifica categoria" (il tocco normale resta il filtro).
                        modifier = Modifier.onLongPressBefore(c) { editCategory = c },
                    )
                    // Categoria scelta come filtro: accanto compare anche "Modifica categoria" (rinomina, colore, elimina).
                    if (category == c.id) AssistChip(
                        onClick = { editCategory = c },
                        label = { Text(stringResource(R.string.note_edit_category)) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, null, Modifier.size(16.dp)) },
                    )
                }
                AssistChip(onClick = { editCategory = NoteCategory(0, "", noteInkColors[(s.categories.size + 2) % noteInkColors.size].toArgbInt()) }, label = { Text(stringResource(R.string.note_new_category)) }, leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(16.dp)) })
                s.tags.take(20).forEach { t -> FilterChip(tag == t, { tag = if (tag == t) null else t }, label = { Text("#$t") }) }
            }
            // Vista e ordinamento
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (folder != null) {
                    IconButton(onClick = { folder = null }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
                    Text(
                        if (folder == NO_FOLDER) stringResource(R.string.note_no_folder) else s.folder(folder)?.name.orEmpty(),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                    )
                } else {
                    Text(pluralNotes(filtered.size), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f).padding(start = 8.dp))
                }
                IconToggleButton(view == NoteView.LIST, { view = NoteView.LIST }) { Icon(Icons.AutoMirrored.Rounded.ViewList, stringResource(R.string.notes_view_list)) }
                IconToggleButton(view == NoteView.GRID, { view = NoteView.GRID }) { Icon(Icons.Rounded.GridView, stringResource(R.string.notes_view_grid)) }
                IconToggleButton(view == NoteView.FOLDERS, { view = NoteView.FOLDERS; folder = null }) { Icon(Icons.Rounded.Folder, stringResource(R.string.notes_view_folders)) }
                Box {
                    IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.notes_sort)) }
                    DropdownMenu(sortMenu, { sortMenu = false }) {
                        listOf(NoteSort.UPDATED to R.string.notes_sort_updated, NoteSort.CREATED to R.string.notes_sort_created, NoteSort.TITLE to R.string.notes_sort_title).forEach { (o, label) ->
                            DropdownMenuItem(text = { Text(stringResource(label)) }, leadingIcon = { RadioButton(sort == o, null) }, onClick = { sort = o; sortMenu = false })
                        }
                    }
                }
            }

            if (view == NoteView.FOLDERS && folder == null) {
                LazyVerticalGrid(
                    GridCells.Adaptive(150.dp),
                    contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    item { FolderTile(stringResource(R.string.note_no_folder), s.notes.count { !it.isEmpty && it.folderId == null }, Icons.Rounded.FolderOff, onClick = { folder = NO_FOLDER }) }
                    items(s.folders, key = { it.id }) { f ->
                        FolderTile(f.name, s.notes.count { !it.isEmpty && it.folderId == f.id }, Icons.Rounded.Folder, onClick = { folder = f.id }, onLongClick = { editFolder = f })
                    }
                    item { FolderTile(stringResource(R.string.note_new_folder), null, Icons.Rounded.CreateNewFolder, onClick = { editFolder = NoteFolder(0, "") }) }
                }
            } else if (filtered.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(if (s.notes.none { !it.isEmpty }) R.string.notes_empty else R.string.notes_none_found),
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(32.dp),
                    )
                }
            } else {
                LazyVerticalStaggeredGrid(
                    columns = if (view == NoteView.GRID) StaggeredGridCells.Adaptive(160.dp) else StaggeredGridCells.Fixed(1),
                    contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalItemSpacing = 12.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    items(filtered, key = { it.id }) { n ->
                        NoteCard(
                            n, s, compact = view == NoteView.GRID,
                            dragging = dragId == n.id,
                            onClick = { openStack = listOf(n.id) },
                            modifier = dragModifier(n.id).animateItem(),
                        )
                    }
                }
            }
        }

        // Nuova nota (nella cartella aperta e con la categoria filtrata).
        ExtendedFloatingActionButton(
            onClick = { vm.create(folder?.takeIf { it != NO_FOLDER }, category) { id -> openStack = listOf(id) } },
            icon = { Icon(Icons.Rounded.EditNote, null) },
            text = { Text(stringResource(R.string.notes_new)) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp),
        )

        // Durante il trascinamento: destinazioni in alto e la nota che segue il dito.
        AnimatedVisibility(dragId != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter).padding(top = contentPadding.calculateTopPadding())) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shadowElevation = 6.dp, shape = MaterialTheme.shapes.large, modifier = Modifier.padding(8.dp)) {
                Column(Modifier.padding(10.dp)) {
                    Text(stringResource(R.string.notes_drop_hint), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DropChip(DropTarget.Folder(null), stringResource(R.string.note_no_folder), Icons.Rounded.FolderOff, hovered, targetBounds)
                        s.folders.forEach { f -> DropChip(DropTarget.Folder(f.id), f.name, Icons.Rounded.Folder, hovered, targetBounds) }
                        DropChip(DropTarget.Pin, stringResource(if (dragId?.let { s.note(it)?.pinned } == true) R.string.note_unpin else R.string.note_pin), Icons.Rounded.PushPin, hovered, targetBounds)
                        DropChip(DropTarget.Delete, stringResource(R.string.deadline_delete), Icons.Rounded.Delete, hovered, targetBounds, danger = true)
                    }
                }
            }
        }
        dragId?.let { id ->
            s.note(id)?.let { n ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    shadowElevation = 12.dp,
                    color = if (n.color == 0) MaterialTheme.colorScheme.surfaceContainerHigh else Color(n.color),
                    // Posizione letta solo nella fase di layout: seguire il dito non ricompone la schermata.
                    modifier = Modifier.offset { val p = dragPos - rootOffset; IntOffset((p.x - 80.dp.toPx()).toInt(), (p.y - 28.dp.toPx()).toInt()) }.width(160.dp),
                ) {
                    Text(
                        n.title.ifBlank { n.plain.ifBlank { stringResource(R.string.note_untitled) } },
                        maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }
    }

    editCategory?.let { c ->
        NameColorDialog(
            title = stringResource(if (c.id == 0L) R.string.note_new_category else R.string.note_edit_category),
            initialName = c.name, initialColor = c.color,
            onSave = { name, color -> vm.saveCategory(c.copy(name = name, color = color)) },
            onDelete = if (c.id != 0L) ({ vm.deleteCategory(c.id); if (category == c.id) category = null }) else null,
            onDismiss = { editCategory = null },
        )
    }
    editFolder?.let { f ->
        NameColorDialog(
            title = stringResource(if (f.id == 0L) R.string.note_new_folder else R.string.note_edit_folder),
            initialName = f.name, initialColor = null,
            onSave = { name, _ -> vm.saveFolder(f.copy(name = name)) },
            onDelete = if (f.id != 0L) ({ vm.deleteFolder(f.id) }) else null,
            onDismiss = { editFolder = null },
        )
    }
}

@Composable
private fun DropChip(target: DropTarget, label: String, icon: ImageVector, hovered: DropTarget?, bounds: MutableMap<DropTarget, Rect>, danger: Boolean = false) {
    val on = hovered == target
    val accent = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Surface(
        shape = CircleShape,
        color = if (on) accent else MaterialTheme.colorScheme.surface,
        contentColor = if (on) MaterialTheme.colorScheme.onPrimary else accent,
        border = BorderStroke(1.dp, accent),
        modifier = Modifier.onGloballyPositioned { bounds[target] = it.boundsInRoot() },
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteCard(n: Note, s: NotesUiState, compact: Boolean, dragging: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val bg = if (n.color == 0) MaterialTheme.colorScheme.surfaceContainerLow else Color(n.color)
    val fg = if (n.color == 0) MaterialTheme.colorScheme.onSurface else inkOn(n.color)
    val cat = s.category(n.categoryId)
    Surface(
        onClick = onClick,
        color = bg,
        contentColor = fg,
        shape = MaterialTheme.shapes.medium,
        border = if (n.color == 0) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
        modifier = modifier.fillMaxWidth().then(if (dragging) Modifier.background(Color.Transparent).border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium) else Modifier),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    n.title.ifBlank { stringResource(R.string.note_untitled) },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                // Note vocali: microfono accanto al titolo, prima della puntina (scelta dell'utente del 27/11/2026, giro 14,
                // test 6.2: «Microfono accanto al titolo»).
                if (n.audio.isNotEmpty()) {
                    Icon(Icons.Rounded.Mic, pluralStringResource(R.plurals.notes_voice_count, n.audio.size, n.audio.size), Modifier.size(16.dp))
                }
                if (n.audio.isNotEmpty() && n.pinned) Spacer(Modifier.width(4.dp))
                if (n.pinned) Icon(Icons.Rounded.PushPin, stringResource(R.string.notes_pinned), Modifier.size(16.dp))
            }
            if (n.description.isNotBlank()) Text(n.description, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (n.plain.isNotBlank()) Text(n.plain, style = MaterialTheme.typography.bodyMedium, maxLines = if (compact) 6 else 3, overflow = TextOverflow.Ellipsis, color = fg.copy(alpha = 0.8f))
            if (!n.drawing.isEmpty) DrawingThumbnail(n.drawing, Modifier.fillMaxWidth().height(if (compact) 110.dp else 80.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                s.folder(n.folderId)?.let { f -> MiniLabel("📁 ${f.name}", fg) }
                cat?.let { c -> MiniLabel(c.name, Color(c.color)) }
                n.tags.take(4).forEach { t -> MiniLabel("#$t", fg) }
            }
            Text(
                // Data di Android, ora da `hhmm` per la scelta 12/24 ore (orologio a 12 ore, 25/11/2026).
                Instant.ofEpochMilli(n.updatedAt).atZone(ZoneId.systemDefault()).let { t ->
                    t.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)) + ", " + hhmm(t.toLocalTime())
                },
                style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.6f),
            )
        }
    }
}

@Composable
private fun MiniLabel(text: String, color: Color) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = color, modifier = Modifier.clip(CircleShape).background(color.copy(alpha = 0.12f)).padding(horizontal = 8.dp, vertical = 2.dp), maxLines = 1)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderTile(name: String, count: Int?, icon: ImageVector, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Column(Modifier.padding(16.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
            Spacer(Modifier.height(8.dp))
            Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (count != null) Text(pluralNotes(count), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun pluralNotes(n: Int) = pluralStringResource(R.plurals.notes_n, n, n)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NameColorDialog(title: String, initialName: String, initialColor: Int?, onSave: (String, Int) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    var color by remember { mutableIntStateOf(initialColor ?: 0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        // Elimina: cestino rosso in alto a destra, sulla riga del titolo.
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, modifier = Modifier.weight(1f))
                if (onDelete != null) {
                    IconButton(onClick = { onDelete(); onDismiss() }) {
                        Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.deadline_delete), tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it.take(40) }, singleLine = true, label = { Text(stringResource(R.string.money_category_name)) })
                if (initialColor != null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        noteInkColors.dropLast(1).forEach { c ->
                            val argb = c.toArgbInt()
                            Box(Modifier.size(30.dp).clip(CircleShape).background(c).then(if (argb == color) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier).clickable { color = argb })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name.trim(), color); onDismiss() }, enabled = name.isNotBlank()) { Text(stringResource(R.string.deadline_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
