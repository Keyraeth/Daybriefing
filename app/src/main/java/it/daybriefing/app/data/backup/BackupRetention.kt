package it.daybriefing.app.data.backup

import java.time.LocalDate
import java.time.YearMonth

/**
 * Quali backup automatici tenere (cartella e Google Drive, scelta dell'utente del 16/11/2026): uno per giorno
 * (il più recente) per gli ultimi [RECENT] giorni con un backup, più l'ultimo di ognuno dei [MONTHS] mesi
 * precedenti. Così si torna indietro di qualche giorno e, una volta al mese, di qualche mese.
 * Contano solo i file col nome del backup automatico ("daybriefing-2026-11-16.json"): gli altri non si toccano.
 */
object BackupRetention {
    const val RECENT = 5
    const val MONTHS = 6

    private val name = Regex("""^daybriefing-(\d{4}-\d{2}-\d{2})\.json$""")

    /** Giorno del backup automatico dal nome del file; null = non è un nostro backup automatico. */
    fun dateOf(fileName: String): LocalDate? =
        name.matchEntire(fileName)?.groupValues?.get(1)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /**
     * I file da cancellare. [items] vanno dal più recente (a parità di giorno conta l'ordine: il primo è il più nuovo).
     */
    fun <T> toDelete(items: List<T>, fileName: (T) -> String): List<T> {
        val dated = items.mapNotNull { item -> dateOf(fileName(item))?.let { item to it } }
            .sortedByDescending { it.second } // ordinamento stabile: nello stesso giorno resta il primo
        val newestPerDay = dated.distinctBy { it.second }
        val recent = newestPerDay.take(RECENT)
        val monthly = newestPerDay.drop(RECENT).distinctBy { YearMonth.from(it.second) }.take(MONTHS)
        val keep = (recent + monthly).map { it.first }.toSet()
        return dated.map { it.first }.filter { it !in keep }
    }
}
