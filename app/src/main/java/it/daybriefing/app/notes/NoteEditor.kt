package it.daybriefing.app.notes

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.core.net.toUri
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import it.daybriefing.app.themes.ColorPicker
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar as PlatformTextToolbar
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.mohamedrejeb.richeditor.model.RichTextState
import com.mohamedrejeb.richeditor.model.rememberRichTextState
import com.mohamedrejeb.richeditor.ui.material3.RichTextEditor
import com.mohamedrejeb.richeditor.ui.material3.RichTextEditorDefaults
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.shareText
import it.daybriefing.app.data.notes.CanvasText
import it.daybriefing.app.data.notes.CheckItem
import it.daybriefing.app.data.notes.Drawing
import it.daybriefing.app.data.notes.Note
import it.daybriefing.app.data.notes.NoteBackground
import it.daybriefing.app.data.notes.NoteCategory
import it.daybriefing.app.data.notes.NoteFolder
import it.daybriefing.app.data.notes.NoteLinks
import it.daybriefing.app.data.theme.ThemeFont
import it.daybriefing.app.ui.theme.fontOf
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import java.io.File

/** Colori per testo, evidenziatore, penna e sfondo della nota. */
internal val noteInkColors = listOf(
    Color(0xFF1B1B1F), Color(0xFFD7263D), Color(0xFFE08A00), Color(0xFFF2C200), Color(0xFF2E9E5B),
    Color(0xFF00897B), Color(0xFF3557D6), Color(0xFF7A4CC9), Color(0xFFC2185B), Color(0xFF6D4C41), Color(0xFFFFFFFF),
)
internal val noteColors = listOf(
    0, 0xFFFFF4C2.toInt(), 0xFFFFE0D6.toInt(), 0xFFFCE4EC.toInt(), 0xFFE8EAF6.toInt(), 0xFFE0F2F1.toInt(),
    0xFFE8F5E9.toInt(), 0xFFF3E5F5.toInt(), 0xFFECEFF1.toInt(), 0xFF263238.toInt(), 0xFF3E2723.toInt(),
)

/**
 * Menu del testo selezionato (Copia, Taglia...) che non copre la barra di formattazione [keepClear]: se la selezione è
 * a meno di [gap] sotto la barra, il riquadro passato ad Android parte dalla barra, così il menu va sopra la barra
 * (o sotto la selezione se sopra non c'è posto).
 */
private class BarAvoidingToolbar(private val base: PlatformTextToolbar) : PlatformTextToolbar by base {
    var keepClear = Rect.Zero
    var gap = 0f
    private fun moved(r: Rect) =
        if (keepClear != Rect.Zero && r.top >= keepClear.top && r.top < keepClear.bottom + gap) r.copy(top = keepClear.top) else r

    override fun showMenu(rect: Rect, onCopyRequested: (() -> Unit)?, onPasteRequested: (() -> Unit)?, onCutRequested: (() -> Unit)?, onSelectAllRequested: (() -> Unit)?) =
        base.showMenu(moved(rect), onCopyRequested, onPasteRequested, onCutRequested, onSelectAllRequested)

    override fun showMenu(
        rect: Rect, onCopyRequested: (() -> Unit)?, onPasteRequested: (() -> Unit)?, onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?, onAutofillRequested: (() -> Unit)?,
    ) = base.showMenu(moved(rect), onCopyRequested, onPasteRequested, onCutRequested, onSelectAllRequested, onAutofillRequested)
}

/** Testo leggibile su una nota colorata. */
internal fun inkOn(noteColor: Int): Color = if (Color(noteColor).luminance() > 0.5f) Color(0xFF1B1B1F) else Color(0xFFF2F2F2)

/**
 * Editor a tutto schermo (sotto l'intestazione dell'app): titolo, descrizione, cartella, categoria e tag,
 * poi il testo formattato oppure il foglio da disegno. Salva da solo mentre si scrive.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, FlowPreview::class)
@Composable
fun NoteEditor(
    initial: Note,
    state: NotesUiState,
    onSave: (Note) -> Unit,
    onClose: (Note) -> Unit,
    onOpenNote: (Note, Long) -> Unit,
    onDelete: (Long) -> Unit,
    onSaveFolder: (NoteFolder) -> Unit,
    onSaveCategory: (NoteCategory, (Long) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    /** File di una nota vocale, nuovo file per registrarne una, cancellazione del file. */
    audioFile: (String) -> File? = { null },
    newAudioFile: () -> File? = { null },
    deleteAudio: (String) -> Unit = {},
    /** L'editor esce di scena senza «indietro» né «Elimina»; il secondo valore è vero se tornerà (schermata ricreata). */
    onLeave: (Note, Boolean) -> Unit = { _, _ -> },
    /** Falso quando è aperta un'altra scheda ma l'editor resta composto (pagina vicina con «Schede in alto»). */
    shown: Boolean = true,
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var title by rememberSaveable(initial.id) { mutableStateOf(initial.title) }
    var description by rememberSaveable(initial.id) { mutableStateOf(initial.description) }
    var folderId by rememberSaveable(initial.id) { mutableStateOf(initial.folderId) }
    var categoryId by rememberSaveable(initial.id) { mutableStateOf(initial.categoryId) }
    var tags by rememberSaveable(initial.id) { mutableStateOf(initial.tags) }
    var color by rememberSaveable(initial.id) { mutableIntStateOf(initial.color) }
    var background by rememberSaveable(initial.id) { mutableStateOf(initial.background) }
    var pinned by rememberSaveable(initial.id) { mutableStateOf(initial.pinned) }
    var drawing by remember(initial.id) { mutableStateOf(initial.drawing) }
    var checklist by remember(initial.id) { mutableStateOf(initial.checklist) }
    var remindAt by rememberSaveable(initial.id) { mutableStateOf(initial.remindAt) }
    var audio by remember(initial.id) { mutableStateOf(initial.audio) }
    // Carattere di tutta la nota (l'editor non sa salvarlo per pezzi di testo).
    var font by rememberSaveable(initial.id) { mutableStateOf(initial.font) }
    // Una nota con solo il disegno si riapre sul disegno.
    var drawMode by rememberSaveable(initial.id) { mutableStateOf(initial.plain.isBlank() && !initial.drawing.isEmpty) }
    val rich = rememberRichTextState()
    // Il testo entra nell'editor solo quando parte l'effetto qui sotto, dopo il primo disegno. Se l'editor esce di
    // scena prima (pagina delle Note composta già nascosta con «Schede in alto»), `leave` riceveva il testo vuoto:
    // una nota con titolo si salvava senza testo, una con solo il testo si eliminava (revisione, punto 75). Finché il
    // testo non è caricato vale quello della nota salvata: l'utente non può averlo ancora cambiato.
    val loaded = remember(initial.id) { booleanArrayOf(false) }
    LaunchedEffect(initial.id) {
        rich.setHtml(initial.html)
        loaded[0] = true
        rich.config.linkColor = Color(0xFF3557D6)
        rich.config.linkTextDecoration = TextDecoration.Underline
    }

    fun current() = initial.copy(
        title = title, description = description,
        html = if (!loaded[0]) initial.html else if (rich.annotatedString.text.isBlank()) "" else rich.toHtml(),
        plain = if (!loaded[0]) initial.plain else rich.annotatedString.text,
        drawing = drawing, folderId = folderId, categoryId = categoryId, tags = tags,
        color = color, background = background, pinned = pinned,
        // Le voci lasciate vuote non si salvano.
        checklist = checklist.filter { c -> c.text.isNotBlank() }, remindAt = remindAt, audio = audio,
        font = font,
    )

    // Salvataggio automatico, poco dopo l'ultima modifica.
    LaunchedEffect(initial.id) {
        snapshotFlow { listOf(title, description, rich.annotatedString, drawing, folderId, categoryId, tags, color, background, pinned, checklist, remindAt, audio, font) }
            .drop(1)
            .debounce(700)
            .collect { onSave(current()) }
    }
    // Chiusa con «indietro» o eliminata: ci pensano già onClose e onDelete.
    val closed = remember(initial.id) { booleanArrayOf(false) }
    fun close() { closed[0] = true; onClose(current()) }
    // Uscita senza «indietro» (cambio di scheda, nota aperta dal widget o da una notifica, blocco dell'app): prima la
    // nota vuota di «Nuova nota» restava (in elenco, in «Il tuo mese», nel backup) e il salvataggio in attesa (700 ms)
    // si perdeva con le ultime lettere.
    val leave by rememberUpdatedState(onLeave)
    val activity = LocalActivity.current
    DisposableEffect(initial.id) {
        onDispose { if (!closed[0]) leave(current(), activity?.isChangingConfigurations == true) }
    }
    // Con «Schede in alto» la pagina delle Note può restare composta mentre si guarda la scheda vicina: l'editor non
    // esce di scena e `onLeave` non arriva, quindi la nota vuota di «Nuova nota» restava aperta al ritorno (revisione,
    // punto 67; scelta dell'utente del 21/11/2026: deve tornare l'elenco, come con una scheda lontana).
    // Anche `initial` vuota: se la pagina viene composta già nascosta, il testo può non essere ancora caricato
    // nell'editor e una nota con solo il testo sembrerebbe vuota.
    LaunchedEffect(shown) { if (!shown && initial.isEmpty && current().isEmpty) close() }
    // Solo con la scheda Note in vista: da nascosto passava prima di quello di `DashboardScreen` e il primo «indietro»
    // chiudeva in silenzio la nota invece di tornare a 'Oggi' (revisione, punto 73).
    BackHandler(enabled = shown) { close() }

    val surface = if (color == 0) MaterialTheme.colorScheme.background else Color(color)
    val onSurface = if (color == 0) MaterialTheme.colorScheme.onBackground else inkOn(color)
    val lineColor = onSurface.copy(alpha = 0.12f)

    var menuOpen by remember { mutableStateOf(false) }
    var pickFolder by remember { mutableStateOf(false) }
    var pickCategory by remember { mutableStateOf(false) }
    var editTags by remember { mutableStateOf(false) }
    var pickLook by remember { mutableStateOf(false) }
    var pickLink by remember { mutableStateOf(false) }
    var barBounds by remember { mutableStateOf(Rect.Zero) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pickReminder by remember { mutableStateOf(false) }
    var recordInto by remember { mutableStateOf<File?>(null) }
    var explainMic by remember { mutableStateOf(false) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) recordInto = newAudioFile()
    }
    fun startRecording() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) recordInto = newAudioFile() else explainMic = true
    }

    // Un tocco su un collegamento "note://" apre la nota collegata; gli altri link si aprono nel browser.
    val defaultUri = LocalUriHandler.current
    val uriHandler = remember(defaultUri) {
        object : UriHandler {
            override fun openUri(uri: String) {
                val id = NoteLinks.idOf(uri)
                if (id != null) onOpenNote(current(), id) else runCatching { defaultUri.openUri(uri) }
            }
        }
    }

    CompositionLocalProvider(LocalUriHandler provides uriHandler, LocalContentColor provides onSurface) {
        Column(modifier.fillMaxSize().background(surface)) {
            // ---- Barra in alto ----
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { close() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                }
                SingleChoiceSegmentedButtonRow(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    SegmentedButton(selected = !drawMode, onClick = { drawMode = false }, shape = SegmentedButtonDefaults.itemShape(0, 2), icon = {}) {
                        ModeLabel(Icons.Rounded.TextFields, R.string.note_mode_text)
                    }
                    SegmentedButton(selected = drawMode, onClick = { focus.clearFocus(); keyboard?.hide(); drawMode = true }, shape = SegmentedButtonDefaults.itemShape(1, 2), icon = {}) {
                        ModeLabel(Icons.Rounded.Draw, R.string.note_mode_draw)
                    }
                }
                IconButton(onClick = { pinned = !pinned }) {
                    Icon(Icons.Rounded.PushPin, contentDescription = stringResource(if (pinned) R.string.note_unpin else R.string.note_pin),
                        tint = if (pinned) MaterialTheme.colorScheme.primary else onSurface.copy(alpha = 0.5f))
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.weather_more)) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.checklist_menu)) }, leadingIcon = { Icon(Icons.Rounded.Checklist, null) }, onClick = {
                            menuOpen = false
                            drawMode = false
                            if (checklist.isEmpty()) checklist = listOf(CheckItem(""))
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.reminder_menu)) }, leadingIcon = { Icon(Icons.Rounded.Alarm, null) }, onClick = { menuOpen = false; pickReminder = true })
                        DropdownMenuItem(text = { Text(stringResource(R.string.voice_menu)) }, leadingIcon = { Icon(Icons.Rounded.Mic, null) }, onClick = { menuOpen = false; drawMode = false; startRecording() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.note_look)) }, leadingIcon = { Icon(Icons.Rounded.Palette, null) }, onClick = { menuOpen = false; pickLook = true })
                        DropdownMenuItem(text = { Text(stringResource(R.string.reader_share)) }, leadingIcon = { Icon(Icons.Rounded.Share, null) }, onClick = {
                            menuOpen = false
                            val n = current()
                            val text = listOf(n.title, n.description, n.plain).filter { it.isNotBlank() }.joinToString("\n\n")
                            shareText(context, text)
                        })
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.deadline_delete), color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menuOpen = false; confirmDelete = true },
                        )
                    }
                }
            }

            // ---- Titolo, descrizione, cartella / categoria / tag ----
            Column(Modifier.padding(horizontal = 20.dp)) {
                PlainField(title, { title = it.take(200) }, stringResource(R.string.note_title_hint), MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold, color = onSurface), onSurface)
                PlainField(description, { description = it.take(300) }, stringResource(R.string.note_description_hint), MaterialTheme.typography.bodyMedium.copy(color = onSurface.copy(alpha = 0.75f)), onSurface)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    MetaChip(Icons.Rounded.Folder, state.folder(folderId)?.name ?: stringResource(R.string.note_no_folder)) { pickFolder = true }
                    val cat = state.category(categoryId)
                    MetaChip(Icons.AutoMirrored.Rounded.Label, cat?.name ?: stringResource(R.string.note_no_category), cat?.let { Color(it.color) }) { pickCategory = true }
                    MetaChip(Icons.Rounded.Tag, if (tags.isEmpty()) stringResource(R.string.note_add_tags) else tags.joinToString(" ") { "#$it" }) { editTags = true }
                    remindAt?.let { at -> MetaChip(Icons.Rounded.Alarm, reminderLabel(at)) { pickReminder = true } }
                }
                // Note vocali e lista di controllo, sopra il testo.
                if (!drawMode && audio.isNotEmpty()) {
                    VoiceClipsBlock(audio, audioFile, onSurface, onDelete = { c -> deleteAudio(c.file); audio = audio - c })
                }
                if (!drawMode && checklist.isNotEmpty()) {
                    ChecklistBlock(checklist, onSurface) { checklist = it }
                }
            }

            if (!drawMode) {
                Box(Modifier.onGloballyPositioned { barBounds = it.boundsInRoot() }) {
                    TextToolbar(rich, font, onFont = { font = it }, onLink = { pickLink = true })
                }
                // Il cursore è su un link (a una nota o a un sito): si può aprire con un tocco.
                val linkUrl = if (rich.isLink) rich.selectedLinkUrl else null
                val linkedId = NoteLinks.idOf(linkUrl)
                if (linkedId == null && linkUrl != null) {
                    AssistChip(
                        onClick = { uriHandler.openUri(linkUrl) },
                        label = { Text(stringResource(R.string.note_open_link, linkUrl.toUri().host ?: linkUrl), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp)) },
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
                if (linkedId != null) {
                    val target = state.note(linkedId)
                    AssistChip(
                        onClick = { onOpenNote(current(), linkedId) },
                        label = { Text(stringResource(R.string.note_open_link, target?.title?.ifBlank { null } ?: stringResource(R.string.note_untitled))) },
                        leadingIcon = { Icon(Icons.Rounded.Link, null, Modifier.size(18.dp)) },
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
                // Il menu Copia/Taglia di una parola appena sotto la barra la copriva (collaudo del 17/11/2026):
                // in quel caso va sopra la barra o sotto la parola.
                val platformBar = LocalTextToolbar.current
                val menuGap = with(LocalDensity.current) { 72.dp.toPx() }
                val avoidingBar = remember(platformBar) { BarAvoidingToolbar(platformBar) }
                SideEffect { avoidingBar.keepClear = barBounds; avoidingBar.gap = menuGap }
                CompositionLocalProvider(LocalTextToolbar provides avoidingBar) {
                RichTextEditor(
                    state = rich,
                    modifier = Modifier.fillMaxWidth().weight(1f).noteBackground(background, lineColor),
                    placeholder = { Text(stringResource(R.string.note_text_hint)) },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = onSurface, lineHeight = 26.sp)
                        .let { s -> if (font == ThemeFont.SYSTEM) s else s.copy(fontFamily = fontOf(font)) },
                    colors = RichTextEditorDefaults.richTextEditorColors(
                        containerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        textColor = onSurface,
                        placeholderColor = onSurface.copy(alpha = 0.45f),
                    ),
                )
                }
            } else {
                // Sul foglio da disegno la tastiera non serve: niente cursore nei campi di testo.
                LaunchedEffect(Unit) { focus.clearFocus(); keyboard?.hide() }
                DrawArea(drawing, { drawing = it }, background)
            }
        }
    }

    // ---- Dialoghi ----
    if (pickFolder) {
        ChoiceDialog(
            title = stringResource(R.string.note_folder),
            items = listOf<Pair<Long?, String>>(null to stringResource(R.string.note_no_folder)) + state.folders.map { it.id to it.name },
            selected = folderId,
            onPick = { folderId = it; pickFolder = false },
            newLabel = stringResource(R.string.note_new_folder),
            onNew = { name -> onSaveFolder(NoteFolder(0, name)) },
            onDismiss = { pickFolder = false },
        )
    }
    if (pickCategory) {
        ChoiceDialog(
            title = stringResource(R.string.note_category),
            items = listOf<Pair<Long?, String>>(null to stringResource(R.string.note_no_category)) + state.categories.map { it.id to it.name },
            selected = categoryId,
            onPick = { categoryId = it; pickCategory = false },
            newLabel = stringResource(R.string.note_new_category),
            onNew = { name -> onSaveCategory(NoteCategory(0, name, noteInkColors[(state.categories.size + 1) % noteInkColors.size].toArgbInt())) { } },
            onDismiss = { pickCategory = false },
        )
    }
    if (pickReminder) {
        ReminderDialog(
            initial = remindAt,
            onSet = { at -> remindAt = at },
            onClear = if (remindAt != null) ({ remindAt = null }) else null,
            onDismiss = { pickReminder = false },
        )
    }
    recordInto?.let { f ->
        VoiceRecorderDialog(f, onSaved = { clip -> audio = audio + clip }, onDismiss = { recordInto = null })
    }
    if (explainMic) {
        ConfirmDialog(
            title = stringResource(R.string.voice_permission_title),
            text = stringResource(R.string.voice_permission_text),
            confirmLabel = stringResource(R.string.settings_permission_allow),
            icon = Icons.Rounded.Mic,
            onConfirm = { explainMic = false; micPermission.launch(Manifest.permission.RECORD_AUDIO) },
            onDismiss = { explainMic = false },
        )
    }
    if (editTags) TagsDialog(tags, state.tags, onDone = { tags = it; editTags = false }, onDismiss = { editTags = false })
    if (pickLook) LookDialog(color, background, onColor = { color = it }, onBackground = { background = it }, onDismiss = { pickLook = false })
    if (pickLink) {
        LinkDialog(state.notes.filter { it.id != initial.id && !it.isEmpty }, hasSelection = !rich.selection.collapsed, onWeb = { text, url ->
            if (rich.selection.collapsed) rich.addLink(text = text, url = url) else rich.addLinkToSelection(url)
            pickLink = false
        }, onPick = { target ->
            val url = NoteLinks.of(target.id)
            val sel = rich.selection
            if (sel.collapsed) rich.addLink(text = target.title.ifBlank { context.getString(R.string.note_untitled) }, url = url)
            else rich.addLinkToSelection(url)
            pickLink = false
        }, onDismiss = { pickLink = false })
    }
    if (confirmDelete) {
        ConfirmDialog(
            text = stringResource(R.string.note_delete_confirm),
            confirmLabel = stringResource(R.string.deadline_delete),
            onConfirm = { confirmDelete = false; closed[0] = true; onDelete(initial.id) },
            onDismiss = { confirmDelete = false },
            destructive = true,
        )
    }
}

@Composable
private fun PlainField(value: String, onChange: (String) -> Unit, hint: String, style: TextStyle, cursor: Color) {
    BasicTextField(
        value = value,
        onValueChange = onChange,
        textStyle = style,
        cursorBrush = SolidColor(cursor),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(hint, style = style.copy(color = style.color.copy(alpha = 0.4f)))
                inner()
            }
        },
    )
}

/** Icona e testo di un pulsante della scelta Testo / Disegno. */
@Composable
private fun ModeLabel(icon: ImageVector, label: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(label))
    }
}

@Composable
private fun MetaChip(icon: ImageVector, text: String, tint: Color? = null, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(icon, null, Modifier.size(16.dp), tint = tint ?: LocalContentColor.current) },
        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = LocalContentColor.current.copy(alpha = 0.25f)),
        colors = AssistChipDefaults.assistChipColors(labelColor = LocalContentColor.current),
    )
}

/** Barra degli stili del testo, scorrevole in orizzontale. */
@Composable
private fun TextToolbar(rich: RichTextState, font: ThemeFont, onFont: (ThemeFont) -> Unit, onLink: () -> Unit) {
    val span = rich.currentSpanStyle
    val para = rich.currentParagraphStyle
    var sizeMenu by remember { mutableStateOf(false) }
    var fontMenu by remember { mutableStateOf(false) }
    var colorMenu by remember { mutableStateOf(false) }
    var highlightMenu by remember { mutableStateOf(false) }
    ScrollHintRow(Modifier.fillMaxWidth(), Modifier.padding(horizontal = 12.dp)) {
        ToolIcon(Icons.Rounded.FormatBold, R.string.fmt_bold, span.fontWeight == FontWeight.Bold) { rich.toggleSpanStyle(SpanStyle(fontWeight = FontWeight.Bold)) }
        ToolIcon(Icons.Rounded.FormatItalic, R.string.fmt_italic, span.fontStyle == FontStyle.Italic) { rich.toggleSpanStyle(SpanStyle(fontStyle = FontStyle.Italic)) }
        ToolIcon(Icons.Rounded.FormatUnderlined, R.string.fmt_underline, span.textDecoration?.contains(TextDecoration.Underline) == true) { rich.toggleSpanStyle(SpanStyle(textDecoration = TextDecoration.Underline)) }
        ToolIcon(Icons.Rounded.FormatStrikethrough, R.string.fmt_strike, span.textDecoration?.contains(TextDecoration.LineThrough) == true) { rich.toggleSpanStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) }
        Box {
            ToolIcon(Icons.Rounded.FormatSize, R.string.fmt_size, false) { sizeMenu = true }
            DropdownMenu(sizeMenu, { sizeMenu = false }) {
                listOf(R.string.fmt_size_small to 14.sp, R.string.fmt_size_normal to 17.sp, R.string.fmt_size_large to 22.sp, R.string.fmt_size_title to 28.sp).forEach { (label, size) ->
                    DropdownMenuItem(text = { Text(stringResource(label), fontSize = size) }, onClick = {
                        rich.addSpanStyle(SpanStyle(fontSize = size, fontWeight = if (size >= 28.sp) FontWeight.Bold else null))
                        sizeMenu = false
                    })
                }
            }
        }
        Box {
            ToolIcon(Icons.Rounded.FontDownload, R.string.fmt_font, false) { fontMenu = true }
            DropdownMenu(fontMenu, { fontMenu = false }) {
                // Vale per tutta la nota.
                listOf(ThemeFont.SYSTEM to R.string.font_default, ThemeFont.SERIF to R.string.font_serif, ThemeFont.MONO to R.string.font_mono, ThemeFont.HAND to R.string.font_hand).forEach { (f, label) ->
                    DropdownMenuItem(
                        text = { Text(stringResource(label), fontFamily = if (f == ThemeFont.SYSTEM) null else fontOf(f)) },
                        trailingIcon = if (f == font) ({ Icon(Icons.Rounded.Check, null) }) else null,
                        onClick = { onFont(f); fontMenu = false },
                    )
                }
            }
        }
        Box {
            ToolIcon(Icons.Rounded.FormatColorText, R.string.fmt_color, span.color != Color.Unspecified) { colorMenu = true }
            DropdownMenu(colorMenu, { colorMenu = false }) {
                ColorGrid(noteInkColors) { c -> rich.addSpanStyle(SpanStyle(color = c)); colorMenu = false }
            }
        }
        Box {
            ToolIcon(Icons.Rounded.BorderColor, R.string.fmt_highlight, span.background != Color.Unspecified) { highlightMenu = true }
            DropdownMenu(highlightMenu, { highlightMenu = false }) {
                ColorGrid(noteInkColors.drop(2).dropLast(1)) { c -> rich.addSpanStyle(SpanStyle(background = c.copy(alpha = 0.35f))); highlightMenu = false }
                DropdownMenuItem(text = { Text(stringResource(R.string.fmt_no_highlight)) }, onClick = { rich.removeSpanStyle(SpanStyle(background = span.background)); highlightMenu = false })
            }
        }
        ToolIcon(Icons.AutoMirrored.Rounded.FormatListBulleted, R.string.fmt_bullets, rich.isUnorderedList) { rich.toggleUnorderedList() }
        ToolIcon(Icons.Rounded.FormatListNumbered, R.string.fmt_numbers, rich.isOrderedList) { rich.toggleOrderedList() }
        ToolIcon(Icons.Rounded.FormatAlignCenter, R.string.fmt_center, para.textAlign == TextAlign.Center) { rich.toggleParagraphStyle(ParagraphStyle(textAlign = TextAlign.Center)) }
        ToolIcon(Icons.AutoMirrored.Rounded.FormatAlignRight, R.string.fmt_right, para.textAlign == TextAlign.End) { rich.toggleParagraphStyle(ParagraphStyle(textAlign = TextAlign.End)) }
        ToolIcon(Icons.Rounded.Link, R.string.note_link, rich.isLink, onClick = onLink)
        ToolIcon(Icons.Rounded.FormatClear, R.string.fmt_clear, false) { rich.clearSpanStyles() }
    }
}

/**
 * Barra di strumenti che scorre di lato: finché ce ne sono altri a destra si vede una freccetta (toccandola si va in
 * fondo), che sparisce quando si è arrivati all'ultimo strumento (richiesta del collaudo del 17/11/2026).
 */
@Composable
private fun ScrollHintRow(modifier: Modifier, inner: Modifier, content: @Composable RowScope.() -> Unit) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    Box(modifier, contentAlignment = Alignment.CenterEnd) {
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll).then(inner), verticalAlignment = Alignment.CenterVertically, content = content)
        if (scroll.canScrollForward) {
            Surface(
                onClick = { scope.launch { scroll.animateScrollTo(scroll.maxValue) } },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                shadowElevation = 2.dp,
                modifier = Modifier.padding(end = 2.dp).size(28.dp),
            ) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.tools_more), Modifier.padding(2.dp))
            }
        }
    }
}

@Composable
private fun ToolIcon(icon: ImageVector, label: Int, active: Boolean, onClick: () -> Unit) {
    IconToggleButton(checked = active, onCheckedChange = { onClick() }, colors = IconButtonDefaults.iconToggleButtonColors(checkedContainerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Icon(icon, contentDescription = stringResource(label))
    }
}

@Composable
private fun ColorGrid(colors: List<Color>, onPick: (Color) -> Unit) {
    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        colors.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { c ->
                    Box(Modifier.size(32.dp).clip(CircleShape).background(c).border(1.dp, Color.Gray.copy(alpha = 0.4f), CircleShape).clickable { onPick(c) })
                }
            }
        }
    }
}

/** Scelta di un colore del disegno: si prova nella finestra e vale con "Fine" (o chiudendo la finestra). */
@Composable
private fun DrawColorDialog(title: Int, initial: Int, presets: List<Int>, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    var draft by rememberSaveable { mutableIntStateOf(initial) }
    fun done() { onPick(draft); onDismiss() }
    AlertDialog(
        onDismissRequest = ::done,
        title = { Text(stringResource(title)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { ColorPicker(draft, presets) { draft = it } } },
        confirmButton = { TextButton(onClick = ::done) { Text(stringResource(R.string.cal_colors_done)) } },
    )
}

/** Area di disegno con gli strumenti; lo strumento Testo mette una riga di testo dove si tocca. */
@Composable
private fun ColumnScope.DrawArea(drawing: Drawing, onChange: (Drawing) -> Unit, background: NoteBackground) {
    var tool by rememberSaveable { mutableStateOf(DrawTool.PEN) }
    // Il foglio ha il suo colore (bianco se non scelto), non quello del tema: penna e righe si regolano su di lui.
    val paperDark = isDarkPaper(drawing.paper)
    val line = (if (paperDark) Color.White else Color.Black).copy(alpha = 0.12f)
    fun defaultInk(dark: Boolean) = if (dark) Color.White else noteInkColors.first()
    var color by remember { mutableStateOf(defaultInk(paperDark)) }
    // Foglio passato da chiaro a scuro (o viceversa): la penna predefinita si adegua per restare visibile.
    // Un colore scelto a mano resta; i tratti già disegnati non cambiano.
    LaunchedEffect(paperDark) { if (color == defaultInk(!paperDark)) color = defaultInk(paperDark) }
    var paperMenu by remember { mutableStateOf(false) }
    var width by rememberSaveable { mutableFloatStateOf(3f) }
    val undo = remember { mutableStateListOf<Drawing>() }
    val redo = remember { mutableStateListOf<Drawing>() }
    var textAt by remember { mutableStateOf<Triple<Float, Float, Int?>?>(null) }
    // Chiusa la finestra della riga di testo, il cursore non deve tornare sul titolo (tastiera sopra il disegno).
    val focusManager = LocalFocusManager.current
    val keyboardCtl = LocalSoftwareKeyboardController.current
    LaunchedEffect(textAt == null) {
        if (textAt == null) {
            delay(150) // il focus torna alla schermata solo dopo che la finestra si è chiusa
            focusManager.clearFocus(); keyboardCtl?.hide()
        }
    }
    var colorMenu by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    // Disegno sempre aggiornato: Compose può riusare il riferimento a change() di un'altra ricomposizione, e prima
    // "Annulla" riportava al disegno com'era all'apertura (spariva tutto invece dell'ultimo tratto).
    val drawingNow by rememberUpdatedState(drawing)
    val onChangeNow by rememberUpdatedState(onChange)
    fun change(d: Drawing) { undo.add(drawingNow); if (undo.size > 50) undo.removeAt(0); redo.clear(); onChangeNow(d) }

    // Strumenti che scorrono a sinistra; Annulla, Ripeti e Cancella tutto fissi a destra (prima finivano fuori schermo).
    Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    ScrollHintRow(Modifier.weight(1f), Modifier.padding(start = 12.dp)) {
        ToolIcon(Icons.Rounded.Edit, R.string.draw_pen, tool == DrawTool.PEN) { tool = DrawTool.PEN }
        ToolIcon(Icons.Rounded.Brush, R.string.draw_highlighter, tool == DrawTool.HIGHLIGHTER) { tool = DrawTool.HIGHLIGHTER }
        ToolIcon(Icons.Rounded.CleaningServices, R.string.draw_eraser, tool == DrawTool.ERASER) { tool = DrawTool.ERASER }
        ToolIcon(Icons.Rounded.TextFields, R.string.draw_text, tool == DrawTool.TEXT) { tool = DrawTool.TEXT }
        val inkLabel = stringResource(R.string.draw_ink)
        IconButton(onClick = { colorMenu = true }, modifier = Modifier.semantics { contentDescription = inkLabel }) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(color).border(1.dp, Color.Gray, CircleShape))
        }
        // Colore del foglio: quadratino (la penna è un cerchio), si sceglie come il colore della penna.
        val paperLabel = stringResource(R.string.draw_paper)
        val square = RoundedCornerShape(4.dp)
        IconButton(onClick = { paperMenu = true }, modifier = Modifier.semantics { contentDescription = paperLabel }) {
            Box(Modifier.size(24.dp).clip(square).background(Color(drawing.paper)).border(1.dp, Color.Gray, square))
        }
        listOf(2f, 4f, 8f).forEach { w ->
            IconToggleButton(checked = width == w, onCheckedChange = { width = w }) {
                Box(Modifier.size((w * 2 + 4).dp).clip(CircleShape).background(LocalContentColor.current))
            }
        }
    }
        IconButton(onClick = { undo.removeLastOrNull()?.let { redo.add(drawing); onChange(it) } }, enabled = undo.isNotEmpty()) {
            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = stringResource(R.string.draw_undo))
        }
        IconButton(onClick = { redo.removeLastOrNull()?.let { undo.add(drawing); onChange(it) } }, enabled = redo.isNotEmpty()) {
            Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = stringResource(R.string.draw_redo))
        }
        IconButton(onClick = { confirmClear = true }, enabled = !drawing.isEmpty) {
            Icon(Icons.Rounded.DeleteSweep, contentDescription = stringResource(R.string.draw_clear))
        }
    }
    // Colori di penna e foglio: quelli pronti più tinta, saturazione, luminosità e codice (come nei temi).
    // Il foglio si cambia solo con "Fine", così "Annulla" non deve ripercorrere ogni movimento dei cursori.
    if (colorMenu) DrawColorDialog(R.string.draw_ink, color.toArgbInt(), noteInkColors.map { it.toArgbInt() }, { colorMenu = false }) { color = Color(it) }
    if (paperMenu) DrawColorDialog(R.string.draw_paper, drawing.paper, paperColors, { paperMenu = false }) { p ->
        if (p != drawing.paper) change(drawing.copy(paper = p))
    }
    if (tool == DrawTool.TEXT) {
        Text(stringResource(R.string.draw_text_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp))
    }
    DrawingCanvas(
        drawing = drawing,
        onChange = ::change,
        tool = tool,
        color = color,
        width = width,
        modifier = Modifier.fillMaxWidth().weight(1f).background(Color(drawing.paper)).noteBackground(background, line),
        onTextTap = { x, y, i -> textAt = Triple(x, y, i) },
    )

    textAt?.let { (x, y, index) ->
        val existing = index?.let { drawing.texts.getOrNull(it) }
        var text by remember(textAt) { mutableStateOf(existing?.text ?: "") }
        AlertDialog(
            onDismissRequest = { textAt = null },
            title = { Text(stringResource(if (existing == null) R.string.draw_text_new else R.string.draw_text_edit)) },
            text = { OutlinedTextField(text, { text = it.take(200) }, singleLine = false, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(onClick = {
                    val t = text.trim()
                    val list = drawing.texts.toMutableList()
                    when {
                        existing != null && t.isEmpty() -> list.removeAt(index)
                        existing != null -> list[index] = existing.withText(t)
                        t.isNotEmpty() -> list += CanvasText(x, (y - 12f).coerceAtLeast(0f), t, color.toArgbInt(), if (width >= 8f) 26f else if (width >= 4f) 21f else 17f)
                    }
                    change(drawing.copy(texts = list))
                    textAt = null
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                if (existing != null) {
                    TextButton(onClick = { change(drawing.copy(texts = drawing.texts.filterIndexed { i, _ -> i != index })); textAt = null }) {
                        Text(stringResource(R.string.deadline_delete), color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    TextButton(onClick = { textAt = null }) { Text(stringResource(android.R.string.cancel)) }
                }
            },
        )
    }
    if (confirmClear) {
        ConfirmDialog(
            text = stringResource(R.string.draw_clear_confirm),
            confirmLabel = stringResource(R.string.draw_clear),
            onConfirm = { change(Drawing(paper = drawing.paper)); confirmClear = false },
            onDismiss = { confirmClear = false },
        )
    }
}

/** Scelta singola in un elenco, con "Nuova…" in fondo. */
@Composable
internal fun ChoiceDialog(
    title: String,
    items: List<Pair<Long?, String>>,
    selected: Long?,
    onPick: (Long?) -> Unit,
    newLabel: String,
    onNew: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf<String?>(null) }
    // La scelta si conferma con "Salva" (come nei tag); mentre si scrive un nome nuovo il pulsante diventa "Crea".
    var chosen by remember { mutableStateOf(selected) }
    var waitingNew by remember { mutableStateOf(false) }
    val knownIds = remember { items.map { it.first }.toMutableSet() }
    // Appena creata, la nuova voce risulta già scelta.
    LaunchedEffect(items) {
        val fresh = items.map { it.first }.firstOrNull { it !in knownIds }
        knownIds += items.map { it.first }
        if (waitingNew && fresh != null) { chosen = fresh; waitingNew = false }
    }
    val n = newName
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                items.forEach { (id, name) ->
                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { chosen = id }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = id == chosen, onClick = null)
                        Spacer(Modifier.width(10.dp))
                        Text(name)
                    }
                }
                if (n == null) {
                    TextButton(onClick = { newName = "" }) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text(newLabel) }
                } else {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                    OutlinedTextField(
                        n, { newName = it.take(40) }, singleLine = true, label = { Text(newLabel) },
                        modifier = Modifier.focusRequester(focus),
                    )
                }
            }
        },
        confirmButton = {
            if (n != null) {
                TextButton(onClick = { onNew(n.trim()); waitingNew = true; newName = null }, enabled = n.isNotBlank()) { Text(stringResource(R.string.choice_create)) }
            } else {
                TextButton(onClick = { onPick(chosen) }) { Text(stringResource(R.string.deadline_save)) }
            }
        },
        // "Annulla" mentre si crea torna all'elenco; altrimenti chiude senza cambiare nulla.
        dismissButton = { TextButton(onClick = { if (n != null) newName = null else onDismiss() }) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagsDialog(current: List<String>, all: List<String>, onDone: (List<String>) -> Unit, onDismiss: () -> Unit) {
    var tags by remember { mutableStateOf(current) }
    var input by remember { mutableStateOf("") }
    fun add() {
        val t = input.trim().removePrefix("#").replace(",", " ").trim()
        if (t.isNotEmpty() && t !in tags) tags = tags + t
        input = ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.note_tags)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.forEach { t -> InputChip(selected = true, onClick = { tags = tags - t }, label = { Text("#$t") }, trailingIcon = { Icon(Icons.Rounded.Close, null, Modifier.size(14.dp)) }) }
                }
                OutlinedTextField(
                    value = input, onValueChange = { input = it.take(30) }, singleLine = true,
                    label = { Text(stringResource(R.string.note_tag_new)) },
                    trailingIcon = { IconButton(onClick = ::add, enabled = input.isNotBlank()) { Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.note_tag_new)) } },
                    keyboardActions = KeyboardActions(onDone = { add() }),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                )
                val suggestions = all.filter { it !in tags }.take(12)
                if (suggestions.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        suggestions.forEach { t -> SuggestionChip(onClick = { tags = tags + t }, label = { Text("#$t") }) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { add(); onDone(tags) }) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookDialog(color: Int, background: NoteBackground, onColor: (Int) -> Unit, onBackground: (NoteBackground) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.note_look)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.note_color), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    noteColors.forEach { c ->
                        Box(
                            Modifier.size(36.dp).clip(CircleShape)
                                .background(if (c == 0) MaterialTheme.colorScheme.background else Color(c))
                                .border(if (c == color) 3.dp else 1.dp, if (c == color) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.5f), CircleShape)
                                .clickable { onColor(c) },
                        )
                    }
                }
                Text(stringResource(R.string.note_background), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        NoteBackground.NONE to R.string.bg_none, NoteBackground.LINES to R.string.bg_lines,
                        NoteBackground.GRID to R.string.bg_grid, NoteBackground.DOTS to R.string.bg_dots,
                    ).forEach { (b, label) -> FilterChip(selected = b == background, onClick = { onBackground(b) }, label = { Text(stringResource(label)) }) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } },
    )
}

/**
 * Link nel testo: a un sito (indirizzo, più il testo da mostrare se non c'è niente di selezionato) oppure a
 * un'altra nota. Con del testo selezionato il link va su quello.
 */
@Composable
private fun LinkDialog(
    notes: List<Note>,
    hasSelection: Boolean,
    onWeb: (text: String, url: String) -> Unit,
    onPick: (Note) -> Unit,
    onDismiss: () -> Unit,
) {
    var q by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var linkText by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    fun addWeb() {
        val url = NoteLinks.web(address)
        if (url == null) wrong = true else onWeb(linkText.trim().ifEmpty { address.trim() }, url)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.note_link_title)) },
        text = {
            Column {
                OutlinedTextField(
                    address, { address = it; wrong = false }, singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Language, null) },
                    label = { Text(stringResource(R.string.note_link_address)) },
                    isError = wrong,
                    supportingText = if (wrong) { { Text(stringResource(R.string.note_link_wrong)) } } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = if (hasSelection) ImeAction.Done else ImeAction.Next),
                    keyboardActions = KeyboardActions(onDone = { addWeb() }),
                )
                if (!hasSelection) {
                    OutlinedTextField(
                        linkText, { linkText = it }, singleLine = true,
                        label = { Text(stringResource(R.string.note_link_text)) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addWeb() }),
                    )
                }
                TextButton(onClick = ::addWeb, enabled = address.isNotBlank(), modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.note_link_add))
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(stringResource(R.string.note_link_pick), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(q, { q = it }, singleLine = true, leadingIcon = { Icon(Icons.Rounded.Search, null) }, label = { Text(stringResource(R.string.notes_search)) })
                Spacer(Modifier.height(8.dp))
                val shown = notes.filter { it.matches(q) }.sortedByDescending { it.updatedAt }
                if (shown.isEmpty()) Text(stringResource(R.string.notes_none_found), style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.heightIn(max = 240.dp)) {
                    items(shown, key = { it.id }) { n ->
                        ListItem(
                            headlineContent = { Text(n.title.ifBlank { stringResource(R.string.note_untitled) }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = (n.description.ifBlank { n.plain }).takeIf { it.isNotBlank() }?.let { s -> { Text(s, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                            modifier = Modifier.clickable { onPick(n) },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
