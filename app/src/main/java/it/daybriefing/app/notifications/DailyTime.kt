package it.daybriefing.app.notifications

import java.time.ZonedDateTime

/** Orario dei lavori giornalieri (avvisi delle scadenze, «Buongiorno»): logica pura, provata in `DailyTimeTest`. */
object DailyTime {

    /**
     * Prossima volta all'orario scelto, nel fuso di [now]: oggi se non è ancora passato, altrimenti domani. Si conta
     * sull'orologio e non a «24 ore dopo»: così segue l'ora legale e il fuso, e un giro arrivato in ritardo non sposta
     * quello dopo.
     */
    fun next(now: ZonedDateTime, hour: Int, minute: Int): ZonedDateTime {
        val today = now.toLocalDate().atTime(hour, minute).atZone(now.zone)
        return if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(hour, minute).atZone(now.zone)
    }

    /**
     * Al cambio di ora o di fuso si riallinea solo se il giro di oggi è già fatto o se il suo orario, sul nuovo
     * orologio, deve ancora venire. Altrimenti (es. atterrati a est dopo le 9:00, giro non ancora fatto) spostarlo a
     * domani farebbe saltare l'avviso di oggi: si lascia com'è, arriva un po' in ritardo e a fine giro si riallinea.
     */
    fun realignOnClockChange(now: ZonedDateTime, hour: Int, minute: Int, doneToday: Boolean): Boolean =
        doneToday || now.toLocalDate().atTime(hour, minute).atZone(now.zone).isAfter(now)
}
