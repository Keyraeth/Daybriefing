package it.daybriefing.app.data.news

import java.time.Duration
import java.time.Instant

/**
 * Quanto tempo fa è uscita una notizia, scritto accanto al sito in 'Oggi' e nella scheda Notizie. Uguale nei due posti
 * (scelta dell'utente del 24/11/2026, «come la scheda»): «adesso» nel primo minuto, poi minuti, ore fino a 24 ore, poi
 * giorni. Prima 'Oggi' passava ai giorni solo dopo 48 ore e la scheda scriveva «0 min fa» invece di «adesso».
 * Il testo lo scrive `newsAgo` in `NewsViews.kt`.
 */
sealed interface NewsAge {
    data object JustNow : NewsAge
    data class Minutes(val n: Int) : NewsAge
    data class Hours(val n: Int) : NewsAge
    data class Days(val n: Int) : NewsAge

    companion object {
        /** Una data nel futuro (orologio del sito avanti) vale «adesso». */
        fun of(published: Instant, now: Instant): NewsAge {
            val minutes = Duration.between(published, now).toMinutes().coerceAtLeast(0)
            return when {
                minutes < 1 -> JustNow
                minutes < 60 -> Minutes(minutes.toInt())
                minutes < 24 * 60 -> Hours((minutes / 60).toInt())
                else -> Days((minutes / (24 * 60)).toInt())
            }
        }
    }
}
