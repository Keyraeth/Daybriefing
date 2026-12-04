package it.daybriefing.app.themes

import it.daybriefing.app.dashboard.components.LocalAppMessages
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.DialogResizesWithKeyboard
import it.daybriefing.app.dashboard.components.SwitchRow
import it.daybriefing.app.money.NameDialog
import it.daybriefing.app.data.theme.AppTheme
import it.daybriefing.app.data.theme.ThemeCatalog
import it.daybriefing.app.data.theme.ThemeFont
import it.daybriefing.app.data.theme.ThemesState
import it.daybriefing.app.ui.theme.fontOf
import it.daybriefing.app.ui.theme.schemeOf
import it.daybriefing.app.ui.theme.shapesOf
import it.daybriefing.app.ui.theme.typographyOf

/** Nome mostrato: quello tradotto per i temi pronti non rinominati, altrimenti quello dato dall'utente. */
@Composable
fun themeName(t: AppTheme): String {
    val original = ThemeCatalog.builtIn(t.id)
    if (original == null || original.name != t.name) return t.name
    return stringResource(
        when (t.id) {
            "blue" -> R.string.palette_blue
            "purple" -> R.string.palette_purple
            "forest" -> R.string.palette_green
            "ocean" -> R.string.palette_teal
            "sunset" -> R.string.palette_orange
            "pink" -> R.string.palette_pink
            "graphite" -> R.string.palette_graphite
            "paper" -> R.string.theme_paper
            "night" -> R.string.theme_night
            "midnight" -> R.string.theme_midnight
            "forest_night" -> R.string.theme_forest_night
            "abyss" -> R.string.theme_abyss
            "ember" -> R.string.theme_ember
            "amoled" -> R.string.settings_amoled
            "p_gold" -> R.string.theme_p_gold
            "p_sakura" -> R.string.theme_p_sakura
            "p_aurora" -> R.string.theme_p_aurora
            "p_velvet" -> R.string.theme_p_velvet
            else -> R.string.theme_graphite_dark
        },
    )
}

/**
 * Vero mentre l'editor di un tema è aperto. Le richieste da fuori (pulsanti rapidi, widget, promemoria) che cambiano
 * scheda non chiudono le Impostazioni in quel caso: le modifiche non salvate si perderebbero senza la conferma
 * scelta dall'utente il 20/11/2026 (collaudo 22.7).
 */
object ThemeEditing {
    var open by mutableStateOf(false)
}

/**
 * Temi nelle impostazioni: chiari e scuri separati (uno attivo per tipo), creazione guidata, modifica anche dei temi
 * pronti (con "Ripristina"), duplicazione, esportazione e importazione di file.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeSection(dynamicColor: Boolean, onDynamicColor: (Boolean) -> Unit, vm: ThemeViewModel = viewModel(factory = ThemeViewModel.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle(ThemesState())
    val context = LocalContext.current
    var editing by remember { mutableStateOf<AppTheme?>(null) }
    var editingIsNew by remember { mutableStateOf(false) }
    val editorOpen = editing != null
    DisposableEffect(editorOpen) {
        ThemeEditing.open = editorOpen
        onDispose { ThemeEditing.open = false }
    }
    // Id dei temi da esportare: si ricordano mentre si sceglie il file. Erano un `remember` con i temi: se Android
    // chiudeva l'app (o il blocco dell'app faceva uscire di scena le Impostazioni) il file usciva senza temi (punto 56).
    var toExport by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.export(uri, toExport)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.import(uri) }
    // Esiti di esportazione e importazione come striscia in basso (quella delle Impostazioni, che restano aperte).
    val messages = LocalAppMessages.current
    LaunchedEffect(vm) { vm.outcomes.collect { o -> messages.show(o.text(context.resources)) } }
    fun export(list: List<AppTheme>, name: String) {
        toExport = ArrayList(list.map { it.id })
        exportLauncher.launch("$name.json")
    }
    // L'app in questo momento è scura? Il nuovo tema parte dallo stesso tipo (si può cambiare al primo passo).
    val appDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    fun newTheme(dark: Boolean) {
        editingIsNew = true
        val base = if (dark) s.dark else s.light
        editing = base.copy(id = "", name = "")
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SwitchRow(Icons.Rounded.Wallpaper, R.string.settings_dynamic_color, R.string.themes_dynamic_desc, dynamicColor, onDynamicColor)
        }
        listOf(false, true).forEach { dark ->
            Text(stringResource(if (dark) R.string.themes_dark else R.string.themes_light), style = MaterialTheme.typography.labelLarge)
            val list = s.all.filter { it.dark == dark }
            val rowState = rememberLazyListState()
            val activeId = (if (dark) s.dark else s.light).id
            val selectedIndex = list.indexOfFirst { t -> t.id == activeId }
            // Il tema in uso resta sempre in vista (anche quando è in fondo alla fila, es. uno appena creato).
            LaunchedEffect(selectedIndex, list.size) {
                if (selectedIndex < 0) return@LaunchedEffect
                val info = rowState.layoutInfo
                val shown = info.visibleItemsInfo.firstOrNull { v -> v.index == selectedIndex }
                val fully = shown != null && shown.offset >= info.viewportStartOffset && shown.offset + shown.size <= info.viewportEndOffset
                if (!fully) rowState.animateScrollToItem((selectedIndex - 1).coerceAtLeast(0))
            }
            LazyRow(state = rowState, horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
                items(list, key = { it.id }) { t ->
                    ThemeTile(
                        t = t,
                        selected = !dynamicColor && t.id == activeId,
                        edited = t.id in s.edited,
                        builtIn = s.isBuiltIn(t.id),
                        onSelect = { vm.select(t) },
                        onEdit = { editingIsNew = false; editing = t },
                        onDuplicate = { editingIsNew = true; editing = t.copy(id = "", name = "") },
                        onExport = { export(listOf(t), "tema-" + t.name.lowercase().replace(' ', '-')) },
                        onDeleteOrReset = { vm.deleteOrReset(t.id) },
                    )
                }
                item(key = "new") {
                    Column(
                        Modifier.width(92.dp).height(118.dp).clip(MaterialTheme.shapes.medium)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                            .clickable { newTheme(dark) }.padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Text(stringResource(R.string.themes_new), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        Text(stringResource(R.string.themes_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilledTonalButton(onClick = { newTheme(dark = appDark) }) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.themes_guided))
            }
            OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain", "*/*")) }) {
                Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.themes_import))
            }
            val mine = s.all.filter { !s.isBuiltIn(it.id) || it.id in s.edited }
            OutlinedButton(onClick = { export(mine, "temi-daybriefing") }, enabled = mine.isNotEmpty()) {
                Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.themes_export_mine))
            }
        }
    }

    editing?.let { t ->
        ThemeEditor(
            initial = t,
            isNew = editingIsNew,
            all = s.all,
            onSave = { saved -> vm.save(saved, andSelect = true); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThemeTile(
    t: AppTheme, selected: Boolean, edited: Boolean, builtIn: Boolean,
    onSelect: () -> Unit, onEdit: () -> Unit, onDuplicate: () -> Unit, onExport: () -> Unit, onDeleteOrReset: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    // «Elimina» e «Ripristina l'originale» chiedono conferma (scelta dell'utente del 20/11/2026: prima agivano subito).
    var confirm by remember { mutableStateOf(false) }
    if (confirm) {
        val name = themeName(t)
        ConfirmDialog(
            title = stringResource(if (builtIn) R.string.themes_reset_title else R.string.themes_delete_title, name),
            text = stringResource(if (builtIn) R.string.themes_reset_text else R.string.themes_delete_text),
            confirmLabel = stringResource(if (builtIn) R.string.themes_reset else R.string.deadline_delete),
            destructive = true,
            onConfirm = { confirm = false; onDeleteOrReset() },
            onDismiss = { confirm = false },
        )
    }
    Box {
        Column(
            Modifier
                .width(92.dp)
                .clip(MaterialTheme.shapes.medium)
                .border(tileBorder(selected), MaterialTheme.shapes.medium)
                .combinedClickable(
                    onClick = onSelect,
                    onLongClick = { menu = true },
                    onLongClickLabel = stringResource(R.string.themes_options),
                )
                .padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            MiniPreview(t, Modifier.fillMaxWidth().height(80.dp))
            Spacer(Modifier.height(4.dp))
            // Su due righe: tagliato a una riga «Il mio verde» e «Il mio verde (2)» sembravano uguali (20/11/2026).
            Text(
                themeName(t) + if (edited) " *" else "",
                style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
        }
        Box(Modifier.align(Alignment.TopEnd)) {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(28.dp)) {
                // Sopra l'anteprima: colore del testo del tema mostrato, così si vede sia sui temi chiari sia sugli scuri.
                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.themes_options), modifier = Modifier.size(18.dp), tint = Color(t.text))
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.themes_edit)) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; onEdit() })
                DropdownMenuItem(text = { Text(stringResource(R.string.themes_duplicate)) }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) }, onClick = { menu = false; onDuplicate() })
                DropdownMenuItem(text = { Text(stringResource(R.string.themes_export_one)) }, leadingIcon = { Icon(Icons.Rounded.FileUpload, null) }, onClick = { menu = false; onExport() })
                if (!builtIn || edited) {
                    DropdownMenuItem(
                        text = { Text(stringResource(if (builtIn) R.string.themes_reset else R.string.deadline_delete)) },
                        leadingIcon = { Icon(if (builtIn) Icons.Rounded.Restore else Icons.Rounded.Delete, null) },
                        onClick = { menu = false; confirm = true },
                    )
                }
            }
        }
    }
}

/**
 * Scelta veloce del tema nella prima configurazione: 4 temi chiari e 4 scuri tra quelli pronti. Toccandone uno
 * diventa il tema chiaro (o scuro) e l'app passa subito a chiaro (o scuro), così si vede com'è. Gli altri temi,
 * e quelli creati dall'utente, sono in Impostazioni → Aspetto.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingThemePicker(
    dynamicColor: Boolean,
    onDarkTheme: (Boolean) -> Unit,
    vm: ThemeViewModel = viewModel(factory = ThemeViewModel.Factory),
) {
    val s by vm.state.collectAsStateWithLifecycle(ThemesState())
    // I colori dello sfondo esistono solo da Android 12: prima vale sempre il tema scelto.
    val wallpaperColors = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    listOf(false to ONBOARDING_LIGHT, true to ONBOARDING_DARK).forEach { (dark, ids) ->
        Text(stringResource(if (dark) R.string.themes_dark else R.string.themes_light), style = MaterialTheme.typography.labelLarge)
        // Anteprime vere (una piccola schermata dell'app disegnata con il tema), da scorrere di lato.
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
            items(ids.mapNotNull { id -> s.all.firstOrNull { it.id == id } }, key = { it.id }) { t ->
                val selected = !wallpaperColors && t.id == (if (dark) s.darkId else s.lightId)
                Column(
                    Modifier
                        .width(150.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .border(tileBorder(selected), MaterialTheme.shapes.medium)
                        .clickable(onClickLabel = themeName(t)) { vm.select(t); onDarkTheme(t.dark) }
                        .padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ScaledThemePreview(t, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (selected) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(themeName(t), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
    if (wallpaperColors) {
        Text(stringResource(R.string.onb_theme_dynamic), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text(stringResource(R.string.onb_theme_more), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
}

/**
 * [ThemePreview] (schermata d'esempio con i veri componenti dell'app) disegnata larga 300 dp e rimpicciolita alla
 * larghezza disponibile: sembra uno screenshot ma è sempre aggiornata. Non si può toccare al suo interno.
 */
@Composable
private fun ScaledThemePreview(t: AppTheme, modifier: Modifier = Modifier) {
    Box(modifier) {
        Layout(
            content = { ThemePreview(t, Modifier.width(300.dp)) },
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)),
        ) { measurables, constraints ->
            val inner = 300.dp.roundToPx()
            val p = measurables.first().measure(Constraints.fixedWidth(inner))
            val scale = constraints.maxWidth.toFloat() / p.width
            layout(constraints.maxWidth, (p.height * scale).toInt()) {
                p.placeWithLayer(0, 0) {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0f, 0f)
                }
            }
        }
        // Coperchio trasparente: i pulsanti dell'anteprima non devono prendere i tocchi (li prende la scheda intera).
        Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
    }
}

/** I temi proposti nella prima configurazione (tutti gli altri restano nelle impostazioni). */
private val ONBOARDING_LIGHT = listOf("blue", "forest", "sunset", "paper")
private val ONBOARDING_DARK = listOf("night", "forest_night", "ember", "amoled")

/** Bordo di una scheda di tema: spesso e del colore principale se è quella scelta. */
@Composable
private fun tileBorder(selected: Boolean) = BorderStroke(
    if (selected) 3.dp else 1.dp,
    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
)

/** Anteprima minuscola: sfondo, una scheda, il colore principale e quelli di accento. */
@Composable
private fun MiniPreview(t: AppTheme, modifier: Modifier) {
    val r = (t.corners / 3).coerceAtLeast(2).dp
    Column(modifier.clip(RoundedCornerShape(r)).background(Color(t.background)).padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth(0.55f).height(5.dp).clip(CircleShape).background(Color(t.text)))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(r)).background(Color(t.surface)).padding(5.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(t.primary)))
                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(t.secondary)))
                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(t.tertiary)))
            }
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color(t.text).copy(alpha = 0.5f)))
            Box(Modifier.fillMaxWidth(0.7f).height(4.dp).clip(CircleShape).background(Color(t.text).copy(alpha = 0.3f)))
        }
        Box(Modifier.fillMaxWidth(0.5f).height(10.dp).clip(RoundedCornerShape(r)).background(Color(t.primary)))
    }
}

// ---------------- Editor guidato ----------------

private enum class ColorSlot { PRIMARY, SECONDARY, TERTIARY, BACKGROUND, SURFACE, TEXT }

private fun AppTheme.get(slot: ColorSlot) = when (slot) {
    ColorSlot.PRIMARY -> primary; ColorSlot.SECONDARY -> secondary; ColorSlot.TERTIARY -> tertiary
    ColorSlot.BACKGROUND -> background; ColorSlot.SURFACE -> surface; ColorSlot.TEXT -> text
}

private fun AppTheme.with(slot: ColorSlot, c: Int) = when (slot) {
    ColorSlot.PRIMARY -> copy(primary = c); ColorSlot.SECONDARY -> copy(secondary = c); ColorSlot.TERTIARY -> copy(tertiary = c)
    ColorSlot.BACKGROUND -> copy(background = c); ColorSlot.SURFACE -> copy(surface = c); ColorSlot.TEXT -> copy(text = c)
}

/** Accenti suggeriti dal colore principale: uno più spento, uno con la tinta spostata. */
private fun AppTheme.suggestAccents(): AppTheme {
    val p = Color(primary)
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(primary, it) }
    val shifted = android.graphics.Color.HSVToColor(floatArrayOf((hsv[0] + 60f) % 360f, hsv[1], hsv[2]))
    return copy(secondary = lerp(p, if (dark) Color(0xFFC4C6D0) else Color(0xFF5F6368), 0.6f).toArgb(), tertiary = shifted)
}

/** Sfondo, schede e testo suggeriti dal colore principale, per il chiaro o lo scuro. */
private fun AppTheme.suggestSurfaces(): AppTheme {
    val p = Color(primary)
    return if (!dark) copy(background = lerp(Color(0xFFFAFAFD), p, 0.04f).toArgb(), surface = Color.White.toArgb(), text = 0xFF1B1B1F.toInt())
    else copy(background = lerp(Color(0xFF111318), p, 0.05f).toArgb(), surface = lerp(Color(0xFF1C1F27), p, 0.06f).toArgb(), text = 0xFFE3E2E6.toInt())
}

/** Rapporto di contrasto WCAG tra due colori (≥ 4,5 = testo ben leggibile). */
private fun contrast(a: Int, b: Int): Double {
    val la = Color(a).luminance() + 0.05
    val lb = Color(b).luminance() + 0.05
    return maxOf(la, lb) / minOf(la, lb)
}

@Composable
fun ThemeEditor(initial: AppTheme, isNew: Boolean, all: List<AppTheme>, onSave: (AppTheme) -> Unit, onDismiss: () -> Unit) {
    var t by remember { mutableStateOf(initial) }
    var step by remember { mutableIntStateOf(if (isNew) 0 else 1) }
    var slot by remember { mutableStateOf(ColorSlot.PRIMARY) }
    val defaultName = stringResource(R.string.themes_default_name)
    val steps = listOf(R.string.te_step_base, R.string.te_step_primary, R.string.te_step_accents, R.string.te_step_surfaces, R.string.te_step_shape)
    fun save() = onSave(t.copy(name = t.name.ifBlank { defaultName }))
    LaunchedEffect(step) {
        slot = when (step) { 1 -> ColorSlot.PRIMARY; 2 -> ColorSlot.SECONDARY; 3 -> ColorSlot.BACKGROUND; else -> slot }
    }
    // Nome in «Modifica»: parte da quello mostrato (anche tradotto per i temi pronti); il tema prende il nome nuovo
    // solo se lo si cambia (scelta dell'utente del 20/11/2026: prima per rinominare bisognava duplicare).
    val shownName = themeName(initial)
    var editName by remember { mutableStateOf(shownName) }
    var renaming by remember { mutableStateOf(false) }
    // La X, la freccia ← al primo passo e «indietro» con modifiche non salvate chiedono conferma (20/11/2026).
    var confirmLeave by remember { mutableStateOf(false) }
    fun close() { if (t != initial) confirmLeave = true else onDismiss() }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Primo passo (nome del tema nuovo): con la tastiera aperta la finestra si accorcia e l'anteprima si nasconde,
        // così restano in vista titolo, freccia, X e campo del nome; chiusa la tastiera l'anteprima torna (scelta
        // dell'utente del 21/11/2026, collaudo giro 11, visto durante 14.2: prima Android 8 spostava tutta la guida in
        // su e il titolo usciva dallo schermo). Negli altri passi resta com'era: lì l'anteprima serve per i colori.
        DialogResizesWithKeyboard(enabled = step == 0)
        var height by remember { mutableIntStateOf(0) }
        val screenHeight = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.roundToPx() }
        val keyboardOpen = height in 1 until screenHeight * 3 / 4
        Surface(Modifier.fillMaxSize().onSizeChanged { height = it.height }, color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                    IconButton(onClick = { if (step > 0 && !(step == 1 && !isNew)) step-- else close() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(if (isNew) R.string.themes_new_title else R.string.themes_edit_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.te_step_of, step + 1, steps.size, stringResource(steps[step])), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = ::close) { Icon(Icons.Rounded.Close, contentDescription = stringResource(android.R.string.cancel)) }
                }
                LinearProgressIndicator(progress = { (step + 1f) / steps.size }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                // Nome di un tema già salvato: sempre in vista (fuori dalla parte che scorre: su Android 8 la colonna
                // si apre già scorsa fino al cursore «Tinta»), e si cambia in una finestra, non in un campo sempre
                // aperto, che su Android 8 apriva subito la tastiera sopra i colori (come il nome in Condivisione).
                if (!isNew) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.te_name), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(editName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = { renaming = true }) { Text(stringResource(R.string.te_rename)) }
                    }
                }
                // Anteprima dal vivo, sempre visibile (tranne mentre si scrive il nome, vedi sopra).
                if (!(step == 0 && keyboardOpen)) ThemePreview(t, Modifier.padding(16.dp).fillMaxWidth().height(230.dp))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (step) {
                        0 -> {
                            Text(stringResource(R.string.te_base_text), style = MaterialTheme.typography.bodyMedium)
                            OutlinedTextField(
                                t.name, { t = t.copy(name = it.take(40)) }, singleLine = true,
                                label = { Text(stringResource(R.string.te_name)) }, modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                            )
                            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                SegmentedButton(!t.dark, { if (t.dark) t = (all.firstOrNull { !it.dark } ?: t).copy(id = "", name = t.name) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.theme_light)) }
                                SegmentedButton(t.dark, { if (!t.dark) t = (all.firstOrNull { it.dark } ?: t).copy(id = "", name = t.name) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.theme_dark)) }
                            }
                            Text(stringResource(R.string.te_start_from), style = MaterialTheme.typography.labelLarge)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(all.filter { it.dark == t.dark }, key = { it.id }) { b ->
                                    Column(
                                        Modifier.width(84.dp).clip(MaterialTheme.shapes.small).clickable { t = b.copy(id = "", name = t.name) }.padding(4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        MiniPreview(b, Modifier.fillMaxWidth().height(70.dp))
                                        Text(themeName(b), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                    }
                                }
                            }
                            // Il carattere anche qui, non solo nell'ultimo passo: chi salva subito lo vede.
                            FontChoice(t.font) { t = t.copy(font = it) }
                        }
                        1 -> {
                            Text(stringResource(R.string.te_primary_text), style = MaterialTheme.typography.bodyMedium)
                            ColorPicker(t.primary) { t = t.copy(primary = it) }
                        }
                        2 -> {
                            Text(stringResource(R.string.te_accents_text), style = MaterialTheme.typography.bodyMedium)
                            SlotChooser(listOf(ColorSlot.SECONDARY to R.string.te_secondary, ColorSlot.TERTIARY to R.string.te_tertiary), slot, t) { slot = it }
                            SuggestButton { t = t.suggestAccents() }
                            ColorPicker(t.get(slot)) { t = t.with(slot, it) }
                        }
                        3 -> {
                            Text(stringResource(R.string.te_surfaces_text), style = MaterialTheme.typography.bodyMedium)
                            SlotChooser(listOf(ColorSlot.BACKGROUND to R.string.te_background, ColorSlot.SURFACE to R.string.te_cards, ColorSlot.TEXT to R.string.te_text), slot, t) { slot = it }
                            SuggestButton { t = t.suggestSurfaces() }
                            val minContrast = minOf(contrast(t.text, t.background), contrast(t.text, t.surface))
                            if (minContrast < 4.5) {
                                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.small) {
                                    Text(stringResource(R.string.te_low_contrast), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                            ColorPicker(t.get(slot)) { t = t.with(slot, it) }
                        }
                        else -> {
                            Text(stringResource(R.string.te_corners, t.corners), style = MaterialTheme.typography.labelLarge)
                            Slider(value = t.corners.toFloat(), onValueChange = { t = t.copy(corners = it.toInt()) }, valueRange = 0f..32f, steps = 15)
                            FontChoice(t.font) { t = t.copy(font = it) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (step < steps.lastIndex) {
                        OutlinedButton(onClick = ::save, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.deadline_save)) }
                        Button(onClick = { step++ }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.onb_next)) }
                    } else {
                        Button(onClick = ::save, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.te_save_use)) }
                    }
                }
            }
        }
    }
    if (renaming) {
        NameDialog(
            title = stringResource(R.string.te_rename),
            initial = editName,
            label = stringResource(R.string.te_name),
            placeholder = defaultName,
            onSave = { new ->
                editName = new.trim().take(40).ifBlank { shownName }
                // Uguale a quello mostrato: resta il nome salvato (per i temi pronti si traduce ancora cambiando
                // lingua, e uscendo non chiede di salvare).
                t = t.copy(name = if (editName == shownName) initial.name else editName)
                renaming = false
            },
            onDismiss = { renaming = false },
        )
    }
    if (confirmLeave) {
        ConfirmDialog(
            title = stringResource(R.string.te_leave_title),
            text = stringResource(R.string.te_leave_text),
            confirmLabel = stringResource(R.string.te_leave_confirm),
            destructive = true,
            onConfirm = { confirmLeave = false; onDismiss() },
            onDismiss = { confirmLeave = false },
        )
    }
}

/** "Suggerisci": colori calcolati dal colore principale. */
@Composable
private fun SuggestButton(onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(Icons.Rounded.AutoAwesome, null)
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.te_suggest))
    }
}

/**
 * Carattere del tema: spento = quello del telefono; acceso = si ignora il carattere di sistema e si sceglie
 * uno dei caratteri del tema (ogni scelta è scritta con il suo carattere).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FontChoice(current: ThemeFont, onPick: (ThemeFont) -> Unit) {
    val custom = current != ThemeFont.SYSTEM
    // L'ultima scelta resta in memoria: spegnendo e riaccendendo si ritrova lo stesso carattere.
    var lastCustom by remember { mutableStateOf(if (custom) current else ThemeFont.SERIF) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                .toggleable(value = custom, role = Role.Switch) { on -> onPick(if (on) lastCustom else ThemeFont.SYSTEM) }
                .padding(vertical = 4.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.te_font_custom), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.te_font_custom_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = custom, onCheckedChange = null)
        }
        if (custom) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ThemeFont.SERIF to R.string.font_serif, ThemeFont.MONO to R.string.font_mono, ThemeFont.HAND to R.string.font_hand).forEach { (f, label) ->
                    FilterChip(current == f, { lastCustom = f; onPick(f) }, label = { Text(stringResource(label), fontFamily = fontOf(f)) })
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlotChooser(slots: List<Pair<ColorSlot, Int>>, current: ColorSlot, t: AppTheme, onPick: (ColorSlot) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        slots.forEach { (s, label) ->
            FilterChip(
                selected = current == s, onClick = { onPick(s) }, label = { Text(stringResource(label)) },
                leadingIcon = { Box(Modifier.size(16.dp).clip(CircleShape).background(Color(t.get(s))).border(1.dp, Color.Gray, CircleShape)) },
            )
        }
    }
}

/** Anteprima del tema: intestazione, una scheda come nel cruscotto, chip, pulsante e interruttore. */
@Composable
fun ThemePreview(t: AppTheme, modifier: Modifier = Modifier) {
    MaterialTheme(colorScheme = schemeOf(t), shapes = shapesOf(t), typography = typographyOf(t.font)) {
        Surface(modifier.clip(MaterialTheme.shapes.large).border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                ElevatedCard(shape = MaterialTheme.shapes.large, colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.WbSunny, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.weather_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Switch(checked = true, onCheckedChange = null)
                        }
                        Text(stringResource(R.string.te_preview_text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            AssistChip(onClick = {}, label = { Text(stringResource(R.string.todo_today)) })
                            FilterChip(true, {}, label = { Text(stringResource(R.string.todo_tomorrow)) })
                            Spacer(Modifier.weight(1f))
                            Box(Modifier.size(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary))
                        }
                    }
                }
                Button(onClick = {}) { Text(stringResource(R.string.deadline_save)) }
            }
        }
    }
}

/** Colori pronti del selettore. */
private val ColorPresets = listOf(
    0xFF3557D6, 0xFF1E88E5, 0xFF00897B, 0xFF2E7D4F, 0xFF7CB342, 0xFFF9A825, 0xFFE08A00, 0xFFB4501A, 0xFFD7263D,
    0xFFB0306A, 0xFF7A4CC9, 0xFF5E35B1, 0xFF4A5560, 0xFF8A5A2B, 0xFF000000, 0xFF111318, 0xFF1C1F27, 0xFFFFFFFF, 0xFFF6F7FC, 0xFFF7F1E6,
).map { it.toInt() }

/** Selettore di colore: colori pronti, tinta / saturazione / luminosità e codice esadecimale. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPicker(color: Int, presets: List<Int> = ColorPresets, onChange: (Int) -> Unit) {
    // Tinta, intensità e luminosità tenute qui. Ricavate dal colore a ogni passo, con bianco, grigio o nero la tinta
    // (che lì non esiste) tornava a zero e il cursore «Tinta» non si spostava; col nero anche l'intensità. Si
    // ricalcolano dal colore solo quando cambia da fuori (colori pronti, codice esadecimale, un'altra voce).
    var kept by remember { mutableStateOf(FloatArray(3).also { android.graphics.Color.colorToHSV(color, it) }) }
    val hsv = if (android.graphics.Color.HSVToColor(kept) == color) kept
    else FloatArray(3).also { android.graphics.Color.colorToHSV(color, it) }
    var hex by remember(color) { mutableStateOf("%06X".format(color and 0xFFFFFF)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEach { p ->
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(Color(p))
                        .border(if (p == color) 3.dp else 1.dp, if (p == color) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.5f), CircleShape)
                        .clickable { onChange(p) },
                )
            }
        }
        fun set(h: Float = hsv[0], s: Float = hsv[1], v: Float = hsv[2]) {
            val next = floatArrayOf(h, s, v)
            kept = next
            onChange(android.graphics.Color.HSVToColor(next))
        }
        Text(stringResource(R.string.te_hue), style = MaterialTheme.typography.labelMedium)
        Box(
            Modifier.fillMaxWidth().height(10.dp).clip(CircleShape)
                .background(Brush.horizontalGradient((0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) })),
        )
        Slider(value = hsv[0], onValueChange = { set(h = it) }, valueRange = 0f..360f)
        Text(stringResource(R.string.te_saturation), style = MaterialTheme.typography.labelMedium)
        Slider(value = hsv[1], onValueChange = { set(s = it) })
        Text(stringResource(R.string.te_brightness), style = MaterialTheme.typography.labelMedium)
        Slider(value = hsv[2], onValueChange = { set(v = it) })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Color(color)).border(1.dp, Color.Gray, CircleShape))
            Spacer(Modifier.width(12.dp))
            OutlinedTextField(
                value = hex,
                onValueChange = { v ->
                    hex = v.uppercase().filter { it in "0123456789ABCDEF" }.take(6)
                    if (hex.length == 6) onChange((0xFF000000 or hex.toLong(16)).toInt())
                },
                prefix = { Text("#") }, singleLine = true, label = { Text(stringResource(R.string.te_hex)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.width(160.dp),
            )
        }
    }
}
