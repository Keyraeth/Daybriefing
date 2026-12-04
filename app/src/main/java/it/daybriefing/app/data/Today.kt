package it.daybriefing.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/**
 * La data di oggi dell'app: una sola fonte per 'Oggi', le schede, i pannelli e i loro ViewModel (consolidamento del
 * codice, capitolo 5, 24/11/2026). Sta in `AppContainer`; le schermate la ricevono come `LocalToday`.
 *
 * Cambia solo con [check], che chiamano l'orologio di 'Oggi' (ogni 30 secondi, `DashboardScreen`) e il ritorno
 * nell'app (`DashboardViewModel.onResume`): passata la mezzanotte tutto ciò che si vede passa al giorno nuovo nello
 * stesso momento. Prima ognuno leggeva `LocalDate.now()` per conto suo: dopo mezzanotte 'Oggi' poteva avere la data di
 * domani con le dosi e le cose da fare di ieri, e una schermata che non si ridisegnava restava a ieri.
 *
 * Lavori in background, sveglie, ricevitori, widget (attraverso `WidgetUpdates.day`) e notifiche leggono l'orologio a
 * ogni giro e non la usano; così
 * l'ora di un'azione (salvato alle, file del resoconto, data di creazione), che è l'istante vero.
 *
 * [clock] si chiede a ogni lettura, perché il fuso del telefono può cambiare; nei test è un orologio finto.
 */
class Today(private val clock: () -> Clock = Clock::systemDefaultZone) {

    private val _date = MutableStateFlow(LocalDate.now(clock()))

    /** Il giorno che l'app considera oggi. */
    val date: StateFlow<LocalDate> = _date.asStateFlow()

    /** L'ora di adesso con lo stesso orologio (urgenza e ritardo di dosi e cose da fare). */
    fun time(): LocalTime = LocalTime.now(clock())

    /**
     * Rilegge la data; true se è cambiata (mezzanotte passata, data o fuso del telefono spostati, anche all'indietro).
     */
    fun check(): Boolean {
        val now = LocalDate.now(clock())
        val old = _date.value
        return now != old && _date.compareAndSet(old, now)
    }

    companion object {
        /**
         * Mese da mostrare dopo un cambio di giorno da [before] ad [after]: se si guardava il mese corrente si passa al
         * nuovo (fine mese con l'app aperta), un altro mese scelto resta quello.
         */
        fun followingMonth(shown: YearMonth, before: LocalDate, after: LocalDate): YearMonth =
            if (shown == YearMonth.from(before)) YearMonth.from(after) else shown
    }
}
