package it.daybriefing.app.data.shopping

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import it.daybriefing.app.data.Failures
import it.daybriefing.app.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File

/** Esito della lettura: [NoText] = foto senza testo leggibile; [Unavailable] = lettore del telefono non pronto. */
sealed interface ReceiptRead {
    data class Ok(val receipt: Receipt) : ReceiptRead
    data object NoText : ReceiptRead
    data object Unavailable : ReceiptRead
}

/**
 * Legge il testo della foto dello scontrino sul telefono (ML Kit di Google Play Services: la foto non viene inviata)
 * e lo passa a [ReceiptParser].
 */
object ReceiptReader {
    suspend fun read(context: Context, photo: File): ReceiptRead = withContext(Dispatchers.Default) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val text = recognizer.process(InputImage.fromFilePath(context, Uri.fromFile(photo))).await()
            val boxes = text.textBlocks.flatMap { b -> b.lines }.mapNotNull { l ->
                val r = l.boundingBox ?: return@mapNotNull null
                TextBox(l.text, r.left, r.top, r.right, r.bottom)
            }
            val rows = ReceiptParser.rows(boxes)
            val receipt = ReceiptParser.parse(rows)
            Log.d("DbShopping", "receipt boxes=${boxes.size} lines=${receipt.lines.size} total=${receipt.totalCents}")
            if (BuildConfig.DEBUG) rows.forEach { Log.v("DbShopping", "row ${if (it.indented) ">" else "|"} ${it.text}") }
            if (receipt.lines.isEmpty()) ReceiptRead.NoText else ReceiptRead.Ok(receipt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Di solito il riconoscimento non è ancora stato scaricato da Play Services (o Play Services manca).
            Failures.log("Scontrino non letto", e)
            ReceiptRead.Unavailable
        } finally {
            recognizer.close()
        }
    }
}
