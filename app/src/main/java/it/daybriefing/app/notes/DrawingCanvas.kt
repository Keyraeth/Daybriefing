package it.daybriefing.app.notes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.daybriefing.app.data.notes.CanvasText
import it.daybriefing.app.data.notes.Drawing
import it.daybriefing.app.data.notes.NoteBackground
import it.daybriefing.app.data.notes.PAPER_SLATE
import it.daybriefing.app.data.notes.Stroke
import kotlin.math.hypot

enum class DrawTool { PEN, HIGHLIGHTER, ERASER, TEXT }

/**
 * Foglio per disegnare o scrivere a mano con il dito (o la penna).
 * - Penna ed evidenziatore: tratti liberi.
 * - Gomma: toccando o passando sopra un tratto lo si cancella (anche le righe di testo).
 * - Testo: toccando un punto si aggiunge una riga di testo proprio lì; toccando una riga la si modifica.
 * Le coordinate si salvano in dp, così il disegno resta uguale su schermi diversi.
 */
@Composable
fun DrawingCanvas(
    drawing: Drawing,
    onChange: (Drawing) -> Unit,
    tool: DrawTool,
    color: Color,
    width: Float,
    modifier: Modifier = Modifier,
    /** Tocco con lo strumento Testo: posizione in dp e indice della riga già presente (null = nuova). */
    onTextTap: (x: Float, y: Float, index: Int?) -> Unit = { _, _, _ -> },
) {
    val current = remember { mutableStateListOf<Offset>() }
    val measurer = rememberTextMeasurer()
    // Valori sempre aggiornati letti dal gesto, che resta attivo (non si riavvia a ogni tratto).
    val drawingNow by rememberUpdatedState(drawing)
    val toolNow by rememberUpdatedState(tool)
    val colorNow by rememberUpdatedState(color)
    val widthNow by rememberUpdatedState(width)
    val onChangeNow by rememberUpdatedState(onChange)
    val onTextTapNow by rememberUpdatedState(onTextTap)
    // Tratti e testi già fatti: convertiti una volta sola, non a ogni fotogramma.
    val px = LocalDensity.current.density
    val strokePaths = remember(drawing.strokes, px) { drawing.strokes.map { it.toPainted(px) } }
    val textLayouts = remember(drawing.texts) {
        drawing.texts.map { t -> t to measurer.measure(t.text, TextStyle(color = Color(t.color), fontSize = t.size.sp)) }
    }
    val layoutsNow by rememberUpdatedState(textLayouts)
    // Riga di testo che si sta trascinando: indice e spostamento in pixel (letto solo nel disegno).
    var dragText by remember { mutableStateOf<Pair<Int, Offset>?>(null) }
    Canvas(
        modifier
            .fillMaxSize()
            // Il tratto resta dentro il foglio anche se il dito esce (prima copriva il titolo).
            .clipToBounds()
            .pointerInput(Unit) {
                val d = density
                fun inside(p: Offset) = Offset(p.x.coerceIn(0f, size.width.toFloat()), p.y.coerceIn(0f, size.height.toFloat()))
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val start = down.position
                    val tool0 = toolNow
                    var moved = false
                    fun erase(p: Offset) {
                        val dr = drawingNow
                        val x = p.x / d
                        val y = p.y / d
                        val r = 14f
                        val strokes = dr.strokes.filterNot { s -> s.points.chunked(2).any { (px1, py1) -> hypot(px1 - x, py1 - y) < r + s.width } }
                        val texts = dr.texts.filterNot { t -> x in (t.x - 4)..(t.x + t.text.length * t.size * 0.6f) && y in (t.y - 4)..(t.y + t.size * 1.4f) }
                        if (strokes.size != dr.strokes.size || texts.size != dr.texts.size) onChangeNow(dr.copy(strokes = strokes, texts = texts))
                    }
                    if (tool0 == DrawTool.PEN || tool0 == DrawTool.HIGHLIGHTER) { current.clear(); current.add(start) }
                    // Strumento Testo: se si tocca una riga già scritta, trascinandola la si sposta.
                    val grabbed = if (tool0 == DrawTool.TEXT) {
                        layoutsNow.indexOfFirst { (t, l) ->
                            val left = t.x * d - 12; val top = t.y * d - 12
                            start.x in left..(left + l.size.width + 24) && start.y in top..(top + l.size.height + 24)
                        }.takeIf { it >= 0 }
                    } else null
                    if (tool0 == DrawTool.ERASER) erase(start)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        if (change.positionChange() != Offset.Zero) {
                            if (hypot(change.position.x - start.x, change.position.y - start.y) > 6f) moved = true
                            when (tool0) {
                                DrawTool.PEN, DrawTool.HIGHLIGHTER -> current.add(inside(change.position))
                                DrawTool.ERASER -> erase(change.position)
                                DrawTool.TEXT -> if (grabbed != null && moved) dragText = grabbed to (change.position - start)
                            }
                            change.consume()
                        }
                    }
                    when (tool0) {
                        DrawTool.PEN, DrawTool.HIGHLIGHTER -> {
                            // Un tocco senza movimento lascia un punto.
                            val pts = if (current.size == 1) listOf(current[0], current[0] + Offset(0.5f, 0.5f)) else current.toList()
                            val stroke = Stroke(
                                color = colorNow.toArgbInt(),
                                width = if (tool0 == DrawTool.HIGHLIGHTER) widthNow * 3 else widthNow,
                                highlighter = tool0 == DrawTool.HIGHLIGHTER,
                                points = pts.flatMap { listOf(it.x / d, it.y / d) },
                            )
                            current.clear()
                            val dr = drawingNow
                            onChangeNow(dr.copy(strokes = dr.strokes + stroke))
                        }
                        DrawTool.TEXT -> if (grabbed != null && moved) {
                            // Riga spostata: nuova posizione salvata (in dp), senza uscire dal foglio a sinistra/in alto.
                            val delta = dragText?.second ?: Offset.Zero
                            dragText = null
                            val dr = drawingNow
                            dr.texts.getOrNull(grabbed)?.let { old ->
                                val moved2 = old.copy(x = (old.x + delta.x / d).coerceAtLeast(0f), y = (old.y + delta.y / d).coerceAtLeast(0f))
                                onChangeNow(dr.copy(texts = dr.texts.toMutableList().also { it[grabbed] = moved2 }))
                            }
                        } else if (!moved) {
                            onTextTapNow(start.x / d, start.y / d, grabbed)
                        }
                        DrawTool.ERASER -> Unit
                    }
                }
            },
    ) {
        strokePaths.forEach { drawPainted(it) }
        if (current.size > 1) {
            val w = (if (tool == DrawTool.HIGHLIGHTER) width * 3 else width).dp.toPx()
            drawPath(
                smoothPath(current),
                color = if (tool == DrawTool.HIGHLIGHTER) color.copy(alpha = 0.35f) else color,
                style = DrawStroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        val drag = dragText
        textLayouts.forEachIndexed { i, (t, layout) ->
            val shift = if (drag != null && drag.first == i) drag.second else Offset.Zero
            drawText(layout, topLeft = Offset(t.x.dp.toPx(), t.y.dp.toPx()) + shift)
        }
    }
}

/** Un tratto pronto da disegnare (in pixel). */
private class PaintedStroke(val path: Path, val color: Color, val width: Float)

private fun Stroke.toPainted(density: Float): PaintedStroke {
    val pts = points.chunked(2).filter { it.size == 2 }.map { (x, y) -> Offset(x * density, y * density) }
    val c = Color(color)
    return PaintedStroke(smoothPath(pts), if (highlighter) c.copy(alpha = 0.35f) else c, width * density)
}

private fun DrawScope.drawPainted(p: PaintedStroke) =
    drawPath(p.path, p.color, style = DrawStroke(width = p.width, cap = StrokeCap.Round, join = StrokeJoin.Round))

/** Colore in ARGB per salvarlo (stesso calcolo usato da sempre per i disegni e le categorie delle note). */
internal fun Color.toArgbInt(): Int = android.graphics.Color.argb(
    (alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt(),
)

private fun smoothPath(points: List<Offset>): Path = Path().apply {
    if (points.isEmpty()) return@apply
    moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size) {
        val p = points[i - 1]
        val q = points[i]
        quadraticTo(p.x, p.y, (p.x + q.x) / 2, (p.y + q.y) / 2)
    }
    lineTo(points.last().x, points.last().y)
}

/** Disegna il motivo dello sfondo della nota (righe, quadretti o puntini). */
fun Modifier.noteBackground(bg: NoteBackground, line: Color): Modifier = drawBehind {
    when (bg) {
        NoteBackground.NONE -> Unit
        NoteBackground.LINES -> {
            val step = 32.dp.toPx()
            var y = step
            while (y < size.height) { drawLine(line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()); y += step }
        }
        NoteBackground.GRID -> {
            val step = 24.dp.toPx()
            var y = step
            while (y < size.height) { drawLine(line, Offset(0f, y), Offset(size.width, y), 1f); y += step }
            var x = step
            while (x < size.width) { drawLine(line, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
        }
        NoteBackground.DOTS -> {
            val step = 24.dp.toPx()
            var y = step
            while (y < size.height) {
                var x = step
                while (x < size.width) { drawCircle(line, 1.5.dp.toPx(), Offset(x, y)); x += step }
                y += step
            }
        }
    }
}

/** Colori del foglio da disegno (il primo, bianco, è quello predefinito). Fissi: il foglio non segue il tema. */
internal val paperColors: List<Int> = listOf(
    0xFFFFFFFF, 0xFFFFF8E7, 0xFFFFF4B8, 0xFFDDEEFF, // bianco, avorio, giallo chiaro, azzurro chiaro
    0xFFDFF3E0, 0xFFFCE1EA, 0xFFE6E6E6, // verde chiaro, rosa chiaro, grigio chiaro
).map { it.toInt() } + PAPER_SLATE // lavagna

/** Foglio scuro: servono penna e righe chiare. */
internal fun isDarkPaper(paper: Int): Boolean = Color(paper).luminance() < 0.4f

/** Anteprima piccola del disegno (per le schede dell'elenco), sul suo colore di foglio. */
@Composable
fun DrawingThumbnail(drawing: Drawing, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val shape = RoundedCornerShape(8.dp)
    Canvas(modifier.clip(shape).background(Color(drawing.paper)).border(1.dp, Color.Gray.copy(alpha = 0.3f), shape)) {
        val all = drawing.strokes.flatMap { it.points.chunked(2) }.filter { it.size == 2 }
        val maxX = (all.maxOfOrNull { it[0] } ?: 1f).coerceAtLeast(drawing.texts.maxOfOrNull { it.x + 80 } ?: 1f)
        val maxY = (all.maxOfOrNull { it[1] } ?: 1f).coerceAtLeast(drawing.texts.maxOfOrNull { it.y + 24 } ?: 1f)
        val scale = minOf(size.width / maxX.dp.toPx(), size.height / maxY.dp.toPx(), 1f)
        drawContext.transform.scale(scale, scale, Offset.Zero)
        drawing.strokes.forEach { drawPainted(it.toPainted(density)) }
        drawing.texts.forEach { t ->
            drawText(measurer.measure(t.text, TextStyle(color = Color(t.color), fontSize = t.size.sp)), topLeft = Offset(t.x.dp.toPx(), t.y.dp.toPx()))
        }
    }
}

internal fun CanvasText.withText(s: String) = copy(text = s)
