package it.daybriefing.app.data.report

import android.content.Context
import android.graphics.pdf.PdfDocument
import android.net.Uri

/** Nome di file proposto da un titolo: «Spese novembre 2026» → «spese_novembre_2026» (lettere accentate tenute). */
fun reportFileName(title: String): String = title.trim().lowercase().replace(Regex("[^\\p{L}\\p{N}-]+"), "_").trim('_')

/** Riga CSV con separatore ";" (si apre bene in Excel con impostazioni italiane) e campi tra virgolette. */
fun csvRow(fields: List<String>): String = fields.joinToString(";") { "\"" + it.replace("\"", "\"\"") + "\"" }

/** Scrive il CSV nel file scelto, con il BOM: Excel riconosce l'UTF-8 (accenti corretti). Da chiamare fuori dal thread principale. */
fun writeCsvFile(context: Context, uri: Uri, csv: String) {
    context.contentResolver.openOutputStream(uri, "wt")?.use {
        it.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
        it.write(csv.toByteArray(Charsets.UTF_8))
    } ?: error("cannot write")
}

/** Salva il PDF (con le pagine già chiuse) nel file scelto e lo chiude comunque. Da chiamare fuori dal thread principale. */
fun writePdfFile(context: Context, uri: Uri, pdf: PdfDocument) {
    try {
        context.contentResolver.openOutputStream(uri, "wt")?.use { pdf.writeTo(it) } ?: error("cannot write")
    } finally {
        pdf.close()
    }
}
