package it.daybriefing.app.data.health

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import it.daybriefing.app.data.report.csvRow
import it.daybriefing.app.data.report.writeCsvFile
import it.daybriefing.app.data.report.writePdfFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Resoconto del ciclo per il medico (richiesta dell'utente del 23/11/2026): PDF da stampare o inviare e CSV per Excel
 * e per le altre app. Qui i conti (nei test) e la scrittura dei file; i testi arrivano tradotti in [CycleReportLabels].
 */
object CycleReport {

    /** Un ciclo: mestruazioni dall'inizio alla fine e giorni fino alle mestruazioni dopo (null = ultimo ciclo). */
    data class CycleRow(val start: LocalDate, val end: LocalDate?, val periodDays: Int?, val cycleDays: Int?)

    /** Riepilogo del periodo: quanti cicli, medie e ciclo più corto e più lungo (solo i cicli completi). */
    data class Summary(val cycles: Int, val avgCycle: Int?, val avgPeriod: Int?, val shortest: Int?, val longest: Int?)

    /** Un giorno del resoconto: segno delle mestruazioni (inizio, in corso, fine) e diario. */
    data class DayRow(val date: LocalDate, val period: PeriodMark?, val day: CycleDay?)

    enum class PeriodMark { START, DURING, END, SINGLE }

    /** Cicli che cominciano tra [from] e [to]; la durata del ciclo si conta fino all'inizio successivo, anche dopo [to]. */
    fun cycles(periods: List<Period>, from: LocalDate, to: LocalDate): List<CycleRow> {
        val sorted = periods.sortedBy { it.start }
        return sorted.mapIndexedNotNull { i, p ->
            if (p.start.isBefore(from) || p.start.isAfter(to)) return@mapIndexedNotNull null
            val next = sorted.getOrNull(i + 1)
            CycleRow(
                start = p.start,
                end = p.end,
                periodDays = p.end?.let { ChronoUnit.DAYS.between(p.start, it).toInt() + 1 },
                cycleDays = next?.let { ChronoUnit.DAYS.between(p.start, it.start).toInt() },
            )
        }
    }

    /**
     * Medie come quelle del calendario del ciclo ([CycleMath]): cicli tra 15 e 60 giorni e mestruazioni tra 1 e 12,
     * così un dato sbagliato (un inizio dimenticato) non sposta la media. Qui su tutto il periodo, non sugli ultimi sei.
     */
    fun summary(rows: List<CycleRow>): Summary {
        val cycles = rows.mapNotNull { it.cycleDays }.filter { it in 15..60 }
        val periods = rows.mapNotNull { it.periodDays }.filter { it in 1..12 }
        return Summary(
            cycles = rows.size,
            avgCycle = cycles.takeIf { it.isNotEmpty() }?.average()?.let { Math.round(it).toInt() },
            avgPeriod = periods.takeIf { it.isNotEmpty() }?.average()?.let { Math.round(it).toInt() },
            shortest = cycles.minOrNull(),
            longest = cycles.maxOrNull(),
        )
    }

    /**
     * Giorni da mettere nel resoconto, tra [from] e [to]: quelli di mestruazioni registrate e quelli con qualcosa nel
     * diario. Senza [withIntimacy] rapporti e masturbazione non escono e un giorno che aveva solo quelli non c'è.
     */
    fun dayRows(periods: List<Period>, days: Map<LocalDate, CycleDay>, from: LocalDate, to: LocalDate, withIntimacy: Boolean): List<DayRow> {
        val marks = mutableMapOf<LocalDate, PeriodMark>()
        periods.forEach { p ->
            // Senza fine segnata si mette solo l'inizio: i giorni dopo sarebbero una stima, non un dato.
            val end = p.end ?: p.start
            var d = p.start
            while (!d.isAfter(end)) {
                marks[d] = when {
                    p.end == null -> PeriodMark.START
                    p.start == end -> PeriodMark.SINGLE
                    d == p.start -> PeriodMark.START
                    d == end -> PeriodMark.END
                    else -> PeriodMark.DURING
                }
                d = d.plusDays(1)
            }
        }
        val dates = (marks.keys + days.keys).filter { !it.isBefore(from) && !it.isAfter(to) }.toSortedSet()
        return dates.mapNotNull { d ->
            val day = days[d]?.let { if (withIntimacy) it else it.copy(sex = 0, protectedSex = null, orgasm = null, masturbation = false) }
                ?.takeUnless { it.isEmpty }
            val mark = marks[d]
            if (mark == null && day == null) null else DayRow(d, mark, day)
        }
    }

    /** Testo di un giorno del diario per il PDF: «Flusso: medio · Sintomi: Mal di testa +++ · …». */
    fun dayText(day: CycleDay, l: CycleReportLabels, locale: Locale = Locale.getDefault()): String = buildList {
        if (day.flow in 1..4) add("${l.flow}: ${l.flowLevels[day.flow - 1]}")
        if (day.symptoms.isNotEmpty()) add("${l.symptoms}: " + symptomsText(day, l))
        if (day.moods.isNotEmpty()) add("${l.moods}: " + moodsText(day, l))
        day.temperature?.let { add("${l.temperature}: ${formatTemperature(it, locale)} °C") }
        if (day.sex > 0) add(sexText(day, l))
        if (day.masturbation) add(l.masturbation)
        if (day.note.isNotBlank()) add("${l.note}: ${day.note.trim().replace('\n', ' ')}")
    }.joinToString(" · ")

    private fun symptomsText(day: CycleDay, l: CycleReportLabels) =
        day.symptoms.entries.sortedBy { it.key.ordinal }.joinToString(", ") { (s, v) -> "${l.symptomName(s)} ${"+".repeat(v)}" }

    private fun moodsText(day: CycleDay, l: CycleReportLabels) = day.moods.sortedBy { it.ordinal }.joinToString(", ") { l.moodName(it) }

    private fun sexText(day: CycleDay, l: CycleReportLabels): String = buildList {
        add(l.sexTimes(day.sex))
        day.protectedSex?.let { add(if (it) l.withCondom else l.withoutCondom) }
        day.orgasm?.let { add(if (it) l.orgasmYes else l.orgasmNo) }
    }.joinToString(", ")

    /** CSV: una riga per giorno, colonne fisse (le altre app e i fogli di calcolo leggono così). */
    fun csv(rows: List<DayRow>, l: CycleReportLabels, withIntimacy: Boolean, locale: Locale = Locale.getDefault()): String = buildString {
        appendLine(csvRow(l.csvColumns(withIntimacy)))
        rows.forEach { r ->
            val d = r.day
            val base = listOf(
                r.date.toString(),
                r.period?.let { l.periodMark(it) }.orEmpty(),
                d?.flow?.takeIf { it in 1..4 }?.let { l.flowLevels[it - 1] }.orEmpty(),
                d?.let { if (it.symptoms.isEmpty()) "" else symptomsText(it, l) }.orEmpty(),
                d?.let { if (it.moods.isEmpty()) "" else moodsText(it, l) }.orEmpty(),
                d?.temperature?.let { formatTemperature(it, locale) }.orEmpty(),
            )
            val intimacy = if (!withIntimacy) emptyList() else listOf(
                d?.sex?.takeIf { it > 0 }?.toString().orEmpty(),
                d?.protectedSex?.let { if (it) l.yes else l.no }.orEmpty(),
                d?.orgasm?.let { if (it) l.yes else l.no }.orEmpty(),
                if (d?.masturbation == true) l.yes else "",
            )
            appendLine(csvRow(base + intimacy + listOf(d?.note?.trim().orEmpty())))
        }
    }

    suspend fun writeCsv(context: Context, uri: Uri, rows: List<DayRow>, l: CycleReportLabels, withIntimacy: Boolean) =
        withContext(Dispatchers.IO) { writeCsvFile(context, uri, csv(rows, l, withIntimacy)) }

    /** PDF A4: titolo, periodo, riepilogo, tabella dei cicli e poi i giorni del diario, su più pagine se serve. */
    suspend fun writePdf(
        context: Context, uri: Uri, cycles: List<CycleRow>, days: List<DayRow>, l: CycleReportLabels,
    ) = withContext(Dispatchers.IO) {
        val pdf = PdfDocument()
        val w = 595
        val h = 842
        val margin = 40f
        val title = Paint().apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val section = Paint().apply { textSize = 13f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val normal = Paint().apply { textSize = 10f; isAntiAlias = true }
        val bold = Paint(normal).apply { typeface = Typeface.DEFAULT_BOLD }
        val gray = Paint(normal).apply { color = 0xFF666666.toInt() }
        val dateFmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        val colX = floatArrayOf(margin, margin + 130, margin + 260, margin + 390)
        val textWidth = w - 2 * margin - 110

        var pageNo = 0
        var page: PdfDocument.Page? = null
        var y = 0f
        fun newPage() {
            page?.let { pdf.finishPage(it) }
            pageNo++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(w, h, pageNo).create())
            y = margin
            page!!.canvas.drawText(l.footer, margin, h - margin / 2, gray)
        }
        fun ensure(space: Float) { if (y + space > h - margin - 10) newPage() }

        newPage()
        val c0 = page!!.canvas
        c0.drawText(l.title, margin, y + 14, title); y += 32
        c0.drawText(l.period, margin, y, normal); y += 16
        c0.drawText(l.summary, margin, y, bold); y += 28

        // Cicli
        ensure(40f)
        page!!.canvas.drawText(l.cyclesTitle, margin, y, section); y += 18
        fun cycleHeader() {
            l.cycleColumns.forEachIndexed { i, s -> page!!.canvas.drawText(s, colX[i], y, bold) }
            y += 6; page!!.canvas.drawLine(margin, y, w - margin, y, gray); y += 14
        }
        cycleHeader()
        cycles.forEach { r ->
            if (y > h - margin - 20) { newPage(); cycleHeader() }
            val cells = listOf(
                r.start.format(dateFmt), r.end?.format(dateFmt) ?: "—", r.periodDays?.toString() ?: "—", r.cycleDays?.toString() ?: "—",
            )
            cells.forEachIndexed { i, s -> page!!.canvas.drawText(s, colX[i], y, normal) }
            y += 15
        }

        // Diario dei giorni (solo quelli con qualcosa scritto)
        val diary = days.filter { it.day != null }
        if (diary.isNotEmpty()) {
            y += 14
            ensure(40f)
            page!!.canvas.drawText(l.diaryTitle, margin, y, section); y += 20
            diary.forEach { r ->
                val lines = wrap(dayText(r.day!!, l), normal, textWidth)
                // Il giorno intero sulla stessa pagina se ci sta; un giorno più lungo di una pagina (nota importata
                // lunghissima) continua sulla pagina dopo, riga per riga, invece di uscire dal fondo.
                ensure(15f * minOf(lines.size, 8) + 4)
                page!!.canvas.drawText(r.date.format(dateFmt), margin, y, bold)
                lines.forEach { line ->
                    ensure(15f)
                    page!!.canvas.drawText(line, margin + 110, y, normal)
                    y += 15
                }
                y += 4
            }
        }
        page?.let { pdf.finishPage(it) }
        writePdfFile(context, uri, pdf)
    }

    /**
     * Spezza [text] in righe larghe al massimo [width] punti, andando a capo tra le parole; una parola più larga di una
     * riga (un link nella nota) si spezza anche lei, altrimenti usciva dal margine e veniva tagliata.
     */
    private fun wrap(text: String, paint: Paint, width: Float): List<String> {
        val out = mutableListOf<String>()
        var line = ""
        text.split(' ').flatMap { word -> splitLong(word, paint, width) }.forEach { word ->
            val next = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(next) <= width || line.isEmpty()) line = next else { out += line; line = word }
        }
        if (line.isNotEmpty()) out += line
        return out
    }

    private fun splitLong(word: String, paint: Paint, width: Float): List<String> {
        if (paint.measureText(word) <= width) return listOf(word)
        val parts = mutableListOf<String>()
        var rest = word
        while (rest.isNotEmpty()) {
            val n = paint.breakText(rest, true, width, null).coerceAtLeast(1)
            parts += rest.substring(0, n)
            rest = rest.substring(n)
        }
        return parts
    }
}

/** Testi tradotti del resoconto del ciclo (passati dall'app, così [CycleReport] resta provabile nei test). */
data class CycleReportLabels(
    val title: String,
    val period: String,
    val summary: String,
    val footer: String,
    val cyclesTitle: String,
    val cycleColumns: List<String>,
    val diaryTitle: String,
    val flow: String,
    val flowLevels: List<String>,
    val symptoms: String,
    val moods: String,
    val temperature: String,
    val masturbation: String,
    val note: String,
    val withCondom: String,
    val withoutCondom: String,
    val orgasmYes: String,
    val orgasmNo: String,
    val yes: String,
    val no: String,
    val sexTimes: (Int) -> String,
    val symptomName: (CycleSymptom) -> String,
    val moodName: (CycleMood) -> String,
    val periodMark: (CycleReport.PeriodMark) -> String,
    /** Intestazione del CSV: con o senza le colonne dei rapporti. */
    val csvColumns: (Boolean) -> List<String>,
)
