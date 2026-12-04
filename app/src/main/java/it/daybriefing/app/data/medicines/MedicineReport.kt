package it.daybriefing.app.data.medicines

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import it.daybriefing.app.data.report.csvRow
import it.daybriefing.app.data.report.writeCsvFile
import it.daybriefing.app.data.report.writePdfFile
import it.daybriefing.app.model.Intake
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.model.hhmm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Una riga del resoconto: una dose prevista (presa o saltata) o una presa al bisogno. */
data class ReportRow(
    val date: LocalDate,
    val time: LocalTime,
    val medicine: String,
    val dose: String,
    val status: Status,
    /** Ora effettiva della presa, se registrata lo stesso giorno. */
    val takenAt: LocalTime?,
) {
    enum class Status { TAKEN, MISSED, AS_NEEDED, PENDING }
}

/** Testi tradotti usati nel resoconto (passati dall'app, così questa classe resta testabile). */
data class ReportLabels(
    val title: String,
    val period: String,
    val columns: List<String>,
    val taken: String,
    val missed: String,
    val asNeeded: String,
    val pending: String,
    val summary: String,
    val footer: String,
)

/** Resoconto delle dosi per il medico: CSV (foglio di calcolo) o PDF (da stampare o inviare). */
object MedicineReport {

    fun rows(meds: List<Medicine>, intakes: List<Intake>, from: LocalDate, to: LocalDate, now: LocalDateTime): List<ReportRow> {
        val out = mutableListOf<ReportRow>()
        var d = from
        while (!d.isAfter(to)) {
            MedicineStats.dosesOf(meds, intakes, d).forEach { r ->
                val takenAt = r.intake?.takenAt?.atZone(ZoneId.systemDefault())?.takeIf { it.toLocalDate() == d }?.toLocalTime()
                val status = when {
                    r.medicine.asNeeded -> ReportRow.Status.AS_NEEDED
                    r.intake != null -> ReportRow.Status.TAKEN
                    d == now.toLocalDate() && now.toLocalTime().isBefore(r.time.plusMinutes(30)) -> ReportRow.Status.PENDING
                    else -> ReportRow.Status.MISSED
                }
                out += ReportRow(d, r.time, r.medicine.name, r.medicine.dose, status, takenAt ?: if (r.medicine.asNeeded) r.time else null)
            }
            d = d.plusDays(1)
        }
        return out
    }

    /** CSV con separatore ";" (si apre bene in Excel con impostazioni italiane) e campi tra virgolette. */
    fun csv(rows: List<ReportRow>, l: ReportLabels): String = buildString {
        appendLine(csvRow(l.columns))
        rows.forEach { r ->
            appendLine(
                csvRow(
                    listOf(
                        // Data e ora da foglio di calcolo: ore sempre a 24, anche con l'orologio a 12 ore (25/11/2026).
                        r.date.toString(),
                        hhmm(r.time, twelve = false),
                        r.medicine,
                        r.dose,
                        statusText(r.status, l),
                        r.takenAt?.let { hhmm(it, twelve = false) }.orEmpty(),
                    ),
                ),
            )
        }
    }

    fun summary(rows: List<ReportRow>): Triple<Int, Int, Int> =
        Triple(
            rows.count { it.status == ReportRow.Status.TAKEN },
            rows.count { it.status == ReportRow.Status.MISSED },
            rows.count { it.status == ReportRow.Status.AS_NEEDED },
        )

    suspend fun writeCsv(context: Context, uri: Uri, rows: List<ReportRow>, l: ReportLabels) =
        withContext(Dispatchers.IO) { writeCsvFile(context, uri, csv(rows, l)) }

    /** PDF A4 semplice: titolo, periodo, riepilogo e tabella, su più pagine se serve. */
    suspend fun writePdf(context: Context, uri: Uri, rows: List<ReportRow>, l: ReportLabels) = withContext(Dispatchers.IO) {
        val pdf = PdfDocument()
        val w = 595
        val h = 842
        val margin = 40f
        val title = Paint().apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val normal = Paint().apply { textSize = 10f; isAntiAlias = true }
        val bold = Paint(normal).apply { typeface = Typeface.DEFAULT_BOLD }
        val gray = Paint(normal).apply { color = 0xFF666666.toInt() }
        val red = Paint(bold).apply { color = 0xFFC62828.toInt() }
        // A 12 ore «12:30 PM» è più larga della colonna: la medicina si sposta quanto serve (25/11/2026).
        val shift = (normal.measureText(hhmm(12, 30)) + 6 - 45).coerceAtLeast(0f)
        val colX = floatArrayOf(margin, margin + 80, margin + 125 + shift, margin + 285, margin + 395, margin + 470)
        val dateFmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)

        var pageNo = 0
        var page: PdfDocument.Page? = null
        var y = 0f
        fun newPage() {
            page?.let { pdf.finishPage(it) }
            pageNo++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(w, h, pageNo).create())
            y = margin
            val c = page!!.canvas
            if (pageNo == 1) {
                c.drawText(l.title, margin, y + 14, title); y += 32
                c.drawText(l.period, margin, y, normal); y += 16
                c.drawText(l.summary, margin, y, bold); y += 24
            }
            l.columns.forEachIndexed { i, s -> c.drawText(s, colX[i], y, bold) }
            y += 6
            c.drawLine(margin, y, w - margin, y, gray)
            y += 14
        }
        newPage()
        rows.forEach { r ->
            if (y > h - margin - 20) newPage()
            val c = page!!.canvas
            val cells = listOf(
                r.date.format(dateFmt), hhmm(r.time), r.medicine.take(28), r.dose.take(20),
                statusText(r.status, l), r.takenAt?.let(::hhmm).orEmpty(),
            )
            cells.forEachIndexed { i, s -> c.drawText(s, colX[i], y, if (i == 4 && r.status == ReportRow.Status.MISSED) red else normal) }
            y += 15
        }
        page?.canvas?.drawText(l.footer, margin, h - margin / 2, gray)
        page?.let { pdf.finishPage(it) }
        writePdfFile(context, uri, pdf)
    }

    private fun statusText(s: ReportRow.Status, l: ReportLabels) = when (s) {
        ReportRow.Status.TAKEN -> l.taken
        ReportRow.Status.MISSED -> l.missed
        ReportRow.Status.AS_NEEDED -> l.asNeeded
        ReportRow.Status.PENDING -> l.pending
    }
}
