package it.daybriefing.app.dashboard.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import kotlin.math.abs
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.takeOrElse
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.focusable
import androidx.compose.ui.semantics.clearAndSetSemantics
import android.os.Build
import androidx.compose.foundation.text.TextAutoSize
import it.daybriefing.app.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** Stato "compressa" di una sezione: toccando l'icona resta solo la riga di intestazione. */
data class SectionCollapse(val collapsed: Boolean, val onToggle: () -> Unit)

/** Fornito dalla dashboard a ogni sezione; null = sezione non comprimibile. */
val LocalSectionCollapse = staticCompositionLocalOf<SectionCollapse?> { null }

/** Apre la scheda dettagliata della sezione (toccando il titolo della card); null = nessuna scheda. */
val LocalSectionOpen = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Card base di ogni sezione: icona colorata, titolo, contenuto che si ridimensiona con una molla. */
@Composable
fun SectionCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)),
        shape = MaterialTheme.shapes.large,
    ) {
        val collapsed = LocalSectionCollapse.current?.collapsed == true
        Column(Modifier.expandWhenCollapsed(title).padding(20.dp)) {
            SectionHeader(title, icon, accent, trailing)
            if (!collapsed) {
                Spacer(Modifier.height(12.dp))
                // Toccando il contenuto (dove non c'è un pulsante proprio) si apre la scheda della sezione.
                Column(Modifier.fillMaxWidth().openSectionOnClick(title)) { content() }
            }
        }
    }
}

/** Sezione compressa: un tocco ovunque la riapre (non apre la scheda). */
@Composable
fun Modifier.expandWhenCollapsed(title: String): Modifier {
    val collapse = LocalSectionCollapse.current
    if (collapse == null || !collapse.collapsed) return this
    return clickable(
        onClickLabel = stringResource(R.string.section_expand, title),
        onClick = collapse.onToggle,
    )
}

/** Sezione aperta: un tocco sul contenuto apre la scheda dettagliata (i pulsanti interni restano i loro). */
@Composable
fun Modifier.openSectionOnClick(title: String): Modifier {
    val open = LocalSectionOpen.current ?: return this
    if (LocalSectionCollapse.current?.collapsed == true) return this
    return clickable(
        onClickLabel = stringResource(R.string.section_open, title),
        onClick = open,
    )
}

@Composable
fun SectionHeader(
    title: String,
    icon: ImageVector,
    accent: Color,
    trailing: (@Composable () -> Unit)? = null,
) {
    val collapse = LocalSectionCollapse.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        // Toccando l'icona la sezione si comprime (o si riapre).
        val label = stringResource(
            if (collapse?.collapsed == true) R.string.section_expand else R.string.section_collapse,
            title,
        )
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.15f))
                .then(
                    if (collapse != null) {
                        Modifier.clickable(onClickLabel = label, role = Role.Button, onClick = collapse.onToggle)
                            .semantics { contentDescription = label }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        // Toccando la riga del titolo (con la freccetta) la sezione si apre o si richiude, come l'icona.
        // La scheda dettagliata si apre con la freccia ↗ o toccando il contenuto. Senza compressione il titolo apre la scheda.
        val open = collapse?.onToggle ?: LocalSectionOpen.current
        Row(
            Modifier
                .weight(1f)
                .clip(MaterialTheme.shapes.small)
                .then(
                    if (open != null) {
                        Modifier.clickable(
                            onClickLabel = stringResource(
                                when {
                                    collapse == null -> R.string.section_open
                                    collapse.collapsed -> R.string.section_expand
                                    else -> R.string.section_collapse
                                },
                                title,
                            ),
                            role = Role.Button,
                            onClick = open,
                        )
                    } else {
                        Modifier
                    },
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                // Con TalkBack si salta da una sezione all'altra scorrendo per intestazioni.
                modifier = Modifier.semantics { heading() },
            )
            if (open != null) {
                // Freccetta sempre visibile: › da chiusa, ⌄ da aperta (gira con un'animazione).
                val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                val turned = if (collapse != null && !collapse.collapsed) (if (rtl) -90f else 90f) else 0f
                val rotation by animateFloatAsState(turned, label = "sectionChevron")
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = rotation },
                )
            }
        }
        // Con la compressione titolo e icona non aprono la scheda: la apre questa freccia ↗ (anche da compressa).
        val openTab = LocalSectionOpen.current
        if (collapse != null && openTab != null) {
            val openLabel = stringResource(R.string.section_open, title)
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClickLabel = openLabel, role = Role.Button, onClick = openTab)
                    .semantics { contentDescription = openLabel },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.NorthEast,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        trailing?.invoke()
    }
}

/**
 * Entrata a cascata (dissolvenza + leggero scorrimento verso l'alto), solo la prima volta
 * che l'elemento compare: tornando indietro con lo scroll non si ripete.
 */
@Composable
fun Modifier.entrance(key: Any, index: Int, seen: MutableSet<Any>): Modifier {
    // Con "Rimuovi animazioni" le schede compaiono subito, senza attese a cascata.
    val firstTime = key !in seen && !rememberReduceMotion()
    val progress = remember(key) { Animatable(if (firstTime) 0f else 1f) }
    LaunchedEffect(key) {
        if (firstTime) {
            seen.add(key)
            delay(index * 45L)
            progress.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
        }
    }
    return this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 32.dp.toPx()
    }
}

/** Piccola pillola colorata (es. "Oggi", "NUOVO"). */
@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Surface(shape = CircleShape, color = color.copy(alpha = 0.15f), modifier = modifier) {
        Text(
            text,
            color = color,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/**
 * True se l'utente ha scelto "Rimuovi animazioni" (scala animazioni a 0) nelle impostazioni di Android:
 * le animazioni continue diventano statiche e le entrate immediate.
 */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/**
 * Da mettere dentro una finestra (`Dialog`, `AlertDialog`) con campi di testo: con la tastiera aperta la finestra si
 * accorcia invece di scorrere in su. Senza, Android 8 e 9 la spostavano tutta verso l'alto per mostrare il cursore e
 * i pulsanti di «Aggiungi articolo» restavano sotto la tastiera (collaudo giro 11, visto durante 9.1). L'activity è già
 * così (`adjustResize`); le finestre hanno una loro impostazione. Accorciata, la finestra deve avere ancora posto per il
 * campo: in «Nuovo tema» si usa solo nel passo del nome, nascondendo l'anteprima ([enabled] falso negli altri passi =
 * la finestra torna a spostarsi in su, come prima).
 */
// WrongConstant: il valore scritto è quello della finestra stessa con cambiata solo la parte «adjust»; lint non lo sa.
@android.annotation.SuppressLint("WrongConstant")
@Composable
internal fun DialogResizesWithKeyboard(enabled: Boolean = true) {
    val view = androidx.compose.ui.platform.LocalView.current
    // Il modo che la finestra aveva prima: con [enabled] falso si rimette quello, non uno «simile».
    val original = remember { intArrayOf(-1) }
    SideEffect {
        generateSequence(view.parent) { it.parent }.filterIsInstance<androidx.compose.ui.window.DialogWindowProvider>().firstOrNull()
            ?.window?.let { w ->
                val mask = android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
                if (original[0] < 0) original[0] = w.attributes.softInputMode and mask
                val adjust = if (enabled) android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE else original[0]
                // Solo il modo di adattarsi; come si apre la tastiera (la parte «state») resta quella della finestra.
                // Si scrive negli attributi perché `setSoftInputMode(0)` non rimette il modo «non indicato».
                if ((w.attributes.softInputMode and mask) != adjust) {
                    w.attributes = w.attributes.also { it.softInputMode = (it.softInputMode and mask.inv()) or adjust }
                }
            }
    }
}

/**
 * Finestra di conferma (eliminare, togliere, uscire...): [title] e [icon] facoltativi; [destructive] colora di rosso
 * il pulsante che conferma. [onConfirm] fa tutto, anche chiudere la finestra; Annulla chiama [onDismiss].
 */
@Composable
internal fun ConfirmDialog(
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    title: String? = null,
    icon: ImageVector? = null,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = icon?.let { { Icon(it, contentDescription = null) } },
        title = title?.let { { Text(it) } },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = if (destructive) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors(),
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

/** Iniziali dei giorni (lunedì → domenica) sopra i calendari a settimane; [spacing] = spazio tra le colonne. */
@Composable
internal fun WeekdayHeader(spacing: Dp = 4.dp) {
    Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
        DayOfWeek.entries.forEach {
            Text(
                it.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** Caselle del mese da lunedì: null per quelle vuote prima del giorno 1. */
internal fun monthCells(month: YearMonth): List<LocalDate?> =
    List(month.atDay(1).dayOfWeek.value - 1) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }

/** Margini del contenuto di un pannello: 20 dp ai lati e 24 dp sotto. */
fun Modifier.sheetPadding(): Modifier = padding(horizontal = 20.dp).padding(bottom = 24.dp)

/**
 * Chiusura di un pannello dopo un'azione (es. "Salva"): il pannello scende con l'animazione, poi [onDismiss].
 * Da chiamare dentro la composable che crea [sheetState].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun sheetCloser(sheetState: SheetState, onDismiss: () -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    return { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }
}

/**
 * Lo stesso contenuto come pannello dal basso oppure come pagina di una scheda ([asPage]):
 * così storici e calendari si vedono sia dal cruscotto sia nella scheda della sezione.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetOrPage(
    asPage: Boolean,
    onDismissRequest: () -> Unit,
    sheetState: SheetState? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (asPage) Column(Modifier.fillMaxSize()) { content() } else AppSheet(onDismissRequest = onDismissRequest, sheetState = sheetState, content = content)
}

/**
 * Bordo inferiore dell'intestazione "Daybriefing" (pixel dall'alto dello schermo), scritto da chi la disegna; 0 = non
 * visibile. I pannelli aperti a tutta altezza si fermano lì sotto, così l'intestazione resta sempre visibile.
 */
object AppHeader {
    var bottomPx by mutableIntStateOf(0)
}

/** Da mettere sull'intestazione dell'app: ne registra il bordo inferiore per [AppSheet] (e lo azzera quando sparisce). */
@Composable
fun Modifier.appHeader(): Modifier {
    DisposableEffect(Unit) { onDispose { AppHeader.bottomPx = 0 } }
    return onGloballyPositioned { AppHeader.bottomPx = it.boundsInWindow().bottom.toInt() }
}

/**
 * Pannello dal basso dell'app: come ModalBottomSheet, ma con una freccia "Indietro" in alto a sinistra,
 * perché non tutti sanno (o possono) trascinarlo giù o usare il gesto/tasto indietro.
 * Aperto a tutta altezza si ferma sotto l'intestazione dell'app ([AppHeader]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState? = null,
    /** False per i pannelli con contenuto che scorre da sé (es. pagina web): nemmeno la parte alta si trascina, si chiudono con la freccia o "indietro". */
    sheetGesturesEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    // Senza gesti: trascinando non si chiude (lo scorrimento della pagina non chiude il pannello per sbaglio).
    var closingByButton by remember { mutableStateOf(false) }
    val sheetState = sheetState ?: rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { v -> sheetGesturesEnabled || closingByButton || v != SheetValue.Hidden },
    )
    val density = LocalDensity.current
    val headerPx = AppHeader.bottomPx
    fun close() {
        closingByButton = true
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismissRequest() }
    }
    // Si chiude trascinando solo dalla parte alta (freccia e maniglia), non scorrendo il contenuto:
    // così una passata veloce verso il basso nel contenuto non lo chiude per sbaglio (richiesta dell'utente).
    val drag = remember { Animatable(0f) }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        // Spazio sopra il pannello per l'intestazione dell'app (il pannello non sale oltre).
        modifier = Modifier
            .padding(top = with(density) { headerPx.toDp() })
            .offset { IntOffset(0, drag.value.roundToInt()) },
        dragHandle = {
            // Quando il pannello arriva in cima allo schermo, la freccia non deve finire sotto la barra di stato.
            val statusTop = WindowInsets.statusBars.getTop(density)
            val offset = runCatching { sheetState.requireOffset() }.getOrDefault(Float.MAX_VALUE)
            val inset = with(density) { (statusTop - offset - headerPx).coerceAtLeast(0f).toDp() }
            Box(
                Modifier
                    .fillMaxWidth()
                    .then(if (sheetGesturesEnabled) Modifier.handleDrag(drag, onClose = ::close) else Modifier)
                    .padding(top = 4.dp + inset),
                contentAlignment = Alignment.Center,
            ) {
                IconButton(
                    onClick = ::close,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                    )
                }
                BottomSheetDefaults.DragHandle()
            }
        },
    ) {
        // Il contenuto non trascina il pannello: né lo scorrimento arrivato in cima, né una passata su una parte ferma.
        Column(Modifier.fillMaxWidth().nestedScroll(KeepScrollInContent).consumeLeftoverDrags()) {
            // Android 8 e 9 danno il fuoco al primo elemento che lo accetta quando il pannello si apre: era il primo
            // campo di testo, quindi la tastiera si apriva da sola (es. «Lettura automatica delle spese», «Modifica
            // abbonamento») e il pannello scorreva fino al campo (collaudo giro 10, gruppo 2 e test 15.6). Questo punto
            // invisibile lo prende al suo posto. Chi mette apposta il cursore su un campo lo fa dopo e vince.
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) Box(Modifier.size(1.dp).clearAndSetSemantics {}.focusable())
            content()
        }
    }
}

/** Lo scorrimento avanzato dal contenuto (in cima o in fondo) si ferma qui e non muove il pannello. */
private object KeepScrollInContent : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = available
    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
}

/**
 * Le passate verticali che nessun elemento del contenuto ha usato non arrivano al pannello.
 * Dentro la soglia di trascinamento non si tocca niente: le liste aspettano quella soglia per decidere se scorrere
 * e, se qualcuno "prende" il movimento prima, rinunciano (così le Impostazioni non scorrevano più col dito vero).
 * Superata la soglia, una lista che scorre ha già preso il movimento (lei viene prima); se nessuno l'ha preso
 * lo prende questo, prima del pannello, che così non si trascina.
 */
private fun Modifier.consumeLeftoverDrags(): Modifier = pointerInput(Unit) {
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var dy = 0f
        do {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            dy += change.positionChangeIgnoreConsumed().y
            if (abs(dy) > slop && !change.isConsumed) change.consume()
        } while (event.changes.any { it.pressed })
    }
}

/** Messaggi in basso dell'app: si tolgono con la X o con una passata di lato, senza aspettare che spariscano. */
@Composable
fun DismissibleSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(state, modifier) { data ->
        key(data) {
            val swipe = rememberSwipeToDismissBoxState()
            LaunchedEffect(swipe.currentValue) {
                if (swipe.currentValue != SwipeToDismissBoxValue.Settled) data.dismiss()
            }
            SwipeToDismissBox(swipe, backgroundContent = {}) { Snackbar(data) }
        }
    }
}

/**
 * Trascinamento della parte alta di [AppSheet]: il pannello segue il dito; lasciato oltre 100 dp
 * (o con una spinta veloce verso il basso) si chiude, altrimenti torna su.
 */
@Composable
private fun Modifier.handleDrag(drag: Animatable<Float, AnimationVector1D>, onClose: () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val closeAt = with(LocalDensity.current) { 100.dp.toPx() }
    val close by rememberUpdatedState(onClose)
    return pointerInput(Unit) {
        val tracker = VelocityTracker()
        detectVerticalDragGestures(
            onDragStart = { tracker.resetTracking() },
            onDragEnd = {
                if (drag.value > closeAt || tracker.calculateVelocity().y > 1_500f) close()
                else scope.launch { drag.animateTo(0f) }
            },
            onDragCancel = { scope.launch { drag.animateTo(0f) } },
        ) { change, dy ->
            change.consume()
            val next = (drag.value + dy).coerceAtLeast(0f)
            scope.launch { drag.snapTo(next) }
            tracker.addPosition(change.uptimeMillis, Offset(0f, next))
        }
    }
}

/**
 * Pressione lunga su un elemento che ha già il suo tocco (es. un FilterChip, che non ha onLongClick): si guarda il
 * dito prima di lui; se resta fermo per il tempo della pressione lunga si chiama [onLong] e il resto del gesto si
 * consuma, così il tocco normale non scatta. Un movimento oltre touchSlop (scorrere la riga) annulla tutto.
 */
fun Modifier.onLongPressBefore(key: Any, onLong: () -> Unit): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) break
            }
        }
        if (ended == null) {
            onLong()
            do {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                e.changes.forEach { it.consume() }
            } while (e.changes.any { it.pressed })
        }
    }
}

/**
 * Testo di una riga che, se non ci sta, si rimpicciolisce (fino a metà) invece di essere tagliato: con il carattere del
 * telefono al massimo «Normale» diventava «Norm» e «Meteo» «Mete» (collaudo 25.3). Colore e stile come [Text].
 */
@Composable
fun FitText(text: String, modifier: Modifier = Modifier, style: androidx.compose.ui.text.TextStyle = LocalTextStyle.current) {
    val color = style.color.takeOrElse { LocalContentColor.current }
    val size = style.fontSize.takeOrElse { 14.sp }
    BasicText(
        text,
        modifier = modifier,
        style = style.copy(color = color),
        maxLines = 1,
        softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = size / 2, maxFontSize = size),
    )
}

/**
 * Larghezza della più lunga di [texts] scritta su una riga sola con [style], con il carattere del telefono di adesso.
 * Serve a decidere se due cose stanno affiancate o vanno una sotto l'altra: con il carattere e la dimensione di
 * visualizzazione al massimo lo schermo è stretto (circa 320 dp) e le scritte andavano a capo a metà parola
 * («backu / p», nomi delle sezioni una lettera per riga; giro 14, revisione 127).
 */
@Composable
fun singleLineWidth(texts: List<String>, style: androidx.compose.ui.text.TextStyle): Dp {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(texts, style, density) {
        val px = texts.maxOfOrNull { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width } ?: 0
        with(density) { px.toDp() }
    }
}

/** Avviso in cima alle schede Meteo e Notizie quando manca internet: nuvola barrata e [text]. */
@Composable
fun OfflineNote(text: String) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
