package it.daybriefing.app.data.money

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import it.daybriefing.app.data.report.csvRow
import it.daybriefing.app.data.report.writeCsvFile
import it.daybriefing.app.data.report.writePdfFile
import it.daybriefing.app.model.hhmm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Testi tradotti del report (passati dall'app). */
data class MoneyReportLabels(
    val title: String,
    val columns: List<String>,
    val spent: String,
    val income: String,
    val balance: String,
    val byCategory: String,
    val byMonth: String,
    val uncategorized: String,
    val incomeShort: String,
    val expenseShort: String,
    val footer: String,
    /** Nomi dei mesi (gennaio..dicembre), per il report annuale. */
    val months: List<String>,
    /** Con più valute: «Totali per valuta» e «Per categoria e valuta». */
    val byCurrency: String = "",
    val byCategoryCurrency: String = "",
)

/** Report delle spese di un mese o di un anno: CSV (foglio di calcolo) o PDF. */
object MoneyReport {

    fun csv(list: List<Expense>, cats: Map<Long, ExpenseCategory>, l: MoneyReportLabels): String = buildString {
        appendLine(csvRow(l.columns))
        list.sortedBy { it.at }.forEach { e ->
            val cat = e.categoryId?.let { cats[it] }
            appendLine(
                csvRow(
                    listOf(
                        // Data e ora da foglio di calcolo: ore sempre a 24, anche con l'orologio a 12 ore (25/11/2026).
                        e.at.toLocalDate().toString(),
                        hhmm(e.at.hour, e.at.minute, twelve = false),
                        if (e.income) l.incomeShort else l.expenseShort,
                        cat?.name ?: l.uncategorized,
                        e.note,
                        e.sourceApp.orEmpty(),
                        // Importo con la virgola decimale per Excel in italiano, punto in inglese.
                        String.format(Locale.getDefault(), "%.2f", (if (e.income) e.cents else -e.cents) / 100.0),
                        e.currency,
                    ),
                ),
            )
        }
    }

    suspend fun writeCsv(context: Context, uri: Uri, list: List<Expense>, cats: Map<Long, ExpenseCategory>, l: MoneyReportLabels) =
        withContext(Dispatchers.IO) { writeCsvFile(context, uri, csv(list, cats, l)) }

    /**
     * PDF A4: titolo, totali per valuta, spese per categoria, (per l'anno) totali per mese, poi l'elenco dei movimenti.
     * [yearly] = true aggiunge la tabella dei mesi.
     */
    suspend fun writePdf(
        context: Context,
        uri: Uri,
        list: List<Expense>,
        cats: Map<Long, ExpenseCategory>,
        l: MoneyReportLabels,
        yearly: Boolean,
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
        val green = Paint(normal).apply { color = 0xFF2E7D32.toInt() }
        val right = Paint(normal).apply { textAlign = Paint.Align.RIGHT }
        val rightBold = Paint(bold).apply { textAlign = Paint.Align.RIGHT }
        val rightGreen = Paint(green).apply { textAlign = Paint.Align.RIGHT }
        val dateFmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)

        var pageNo = 0
        var page: PdfDocument.Page? = null
        var y = 0f
        fun newPage() {
            page?.let { pdf.finishPage(it) }
            pageNo++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(w, h, pageNo).create())
            y = margin
        }
        fun ensure(space: Float) { if (y + space > h - margin - 20) newPage() }
        fun c() = page!!.canvas

        newPage()
        c().drawText(l.title, margin, y + 14, title); y += 36

        // Totali: con più valute una tabella (le parole Uscite/Entrate/Saldo una volta sola), una riga per valuta.
        val totals = MoneyRepository.totals(list)
        val many = totals.size > 1
        if (many) {
            ensure(30f)
            c().drawText(l.byCurrency, margin, y, section)
            c().drawText(l.spent, margin + 300, y, rightBold)
            c().drawText(l.income, margin + 410, y, rightBold)
            c().drawText(l.balance, w - margin, y, rightBold)
            y += 18
            totals.forEach { t ->
                ensure(16f)
                c().drawText(t.currency, margin, y, bold)
                c().drawText(Currencies.format(t.spent, t.currency), margin + 300, y, right)
                c().drawText(Currencies.format(t.income, t.currency), margin + 410, y, rightGreen)
                c().drawText(Currencies.format(t.balance, t.currency, signed = true), w - margin, y, rightBold)
                y += 16
            }
        } else {
            totals.forEach { t ->
                ensure(16f)
                c().drawText(
                    "${l.spent}: ${Currencies.format(t.spent, t.currency)}   ${l.income}: ${Currencies.format(t.income, t.currency)}   " +
                        "${l.balance}: ${Currencies.format(t.balance, t.currency, signed = true)}",
                    margin, y, bold,
                )
                y += 16
            }
        }
        y += 10

        // Per categoria (e valuta: una riga per ogni valuta usata nella categoria; la percentuale è sulla sua valuta)
        val rows = MoneyRepository.byCategory(list)
        if (rows.isNotEmpty()) {
            ensure(30f)
            c().drawText(if (many) l.byCategoryCurrency else l.byCategory, margin, y, section); y += 18
            val totalOf = rows.groupBy { it.currency }.mapValues { (_, r) -> r.sumOf { it.cents }.coerceAtLeast(1) }
            rows.forEach { r ->
                ensure(15f)
                val cat = r.categoryId?.let { cats[it] }
                c().drawText(cat?.name ?: l.uncategorized, margin, y, normal)
                c().drawText("${r.cents * 100 / totalOf.getValue(r.currency)}%", margin + 330, y, right)
                c().drawText(Currencies.format(r.cents, r.currency), w - margin, y, right)
                y += 15
            }
            y += 10
        }

        // Per mese (report annuale): una riga per mese e valuta.
        if (yearly && totals.isNotEmpty()) {
            ensure(30f)
            c().drawText(l.byMonth, margin, y, section)
            c().drawText(l.income, margin + 380, y, rightBold)
            c().drawText(l.spent, w - margin, y, rightBold)
            y += 18
            (1..12).forEach { m ->
                totals.forEach { t ->
                    val items = list.filter { it.at.monthValue == m && it.currency == t.currency }
                    if (items.isEmpty()) return@forEach
                    ensure(15f)
                    c().drawText(l.months[m - 1] + if (many) " · ${t.currency}" else "", margin, y, normal)
                    c().drawText(Currencies.format(items.filter { it.income }.sumOf { it.cents }, t.currency), margin + 380, y, rightGreen)
                    c().drawText(Currencies.format(items.filterNot { it.income }.sumOf { it.cents }, t.currency), w - margin, y, right)
                    y += 15
                }
            }
            y += 10
        }

        // Movimenti
        // A 12 ore «12:30 PM» è più larga della colonna: categoria e nota si spostano quanto serve (25/11/2026).
        val shift = (normal.measureText(hhmm(12, 30)) + 6 - 40).coerceAtLeast(0f)
        val colX = floatArrayOf(margin, margin + 70, margin + 110 + shift, margin + 230 + shift, margin + 380)
        ensure(40f)
        listOf(l.columns[0], l.columns[1], l.columns[3], l.columns[4] + " · " + l.columns[5]).forEachIndexed { i, s -> c().drawText(s, colX[i], y, bold) }
        c().drawText(l.columns[6], w - margin, y, rightBold)
        y += 6
        c().drawLine(margin, y, w - margin, y, gray)
        y += 14
        list.sortedBy { it.at }.forEach { e ->
            ensure(15f)
            val cat = e.categoryId?.let { cats[it] }
            c().drawText(e.at.toLocalDate().format(dateFmt), colX[0], y, normal)
            c().drawText(hhmm(e.at.hour, e.at.minute), colX[1], y, normal)
            c().drawText((cat?.name ?: l.uncategorized).take(20), colX[2], y, normal)
            c().drawText(listOf(e.note, e.sourceApp.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ").take(30), colX[3], y, normal)
            c().drawText(
                Currencies.format(if (e.income) e.cents else -e.cents, e.currency, signed = true),
                w - margin, y, if (e.income) rightGreen else right,
            )
            y += 15
        }
        page?.canvas?.drawText(l.footer, margin, h - margin / 2, gray)
        page?.let { pdf.finishPage(it) }
        writePdfFile(context, uri, pdf)
    }
}
