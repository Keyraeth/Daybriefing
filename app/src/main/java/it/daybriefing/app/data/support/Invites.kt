package it.daybriefing.app.data.support

import java.time.LocalDate

/** L'invito che 'Oggi' mostra sotto il saluto (fase 2 dell'app gratis, 02/12/2026). */
enum class TodayInvite { NONE, REVIEW, DONATE }

/**
 * Risposte salvate agli inviti: [reviewDone] dopo uno qualunque dei tre pulsanti dell'invito alla recensione (o lo
 * swipe), [donateDismissedDay] il giorno in cui si è chiuso l'ultimo invito a donare.
 */
data class InvitePrefs(val reviewDone: Boolean = false, val donateDismissedDay: Long? = null)

object Invites {
    /** Versione Play: una volta sola, dopo due settimane d'uso (scelta dell'utente del 02/12/2026). */
    const val REVIEW_AFTER_DAYS = 14L
    /** Versione GitHub: il primo dopo un mese d'uso, poi un mese dopo l'ultima chiusura (scelta del 02/12/2026). */
    const val DONATE_EVERY_DAYS = 30L

    /**
     * [donations] vero nella versione GitHub (`BuildConfig.DONATIONS`); [firstDay] il giorno in cui l'app è stata
     * installata su questo telefono. Ogni versione ha il suo invito e mai quello dell'altra.
     */
    fun due(donations: Boolean, firstDay: LocalDate, today: LocalDate, prefs: InvitePrefs): TodayInvite {
        if (!donations) {
            val show = !prefs.reviewDone && !today.isBefore(firstDay.plusDays(REVIEW_AFTER_DAYS))
            return if (show) TodayInvite.REVIEW else TodayInvite.NONE
        }
        val afterFirstMonth = !today.isBefore(firstDay.plusDays(DONATE_EVERY_DAYS))
        val afterLastClose = prefs.donateDismissedDay?.let { today.toEpochDay() >= it + DONATE_EVERY_DAYS } ?: true
        return if (afterFirstMonth && afterLastClose) TodayInvite.DONATE else TodayInvite.NONE
    }
}
