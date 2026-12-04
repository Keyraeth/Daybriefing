package it.daybriefing.app.data.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/**
 * Collegamento tra scadenze ed eventi creati dall'app nel calendario del telefono (revisione del 17/11/2026, parte 3,
 * punto 6): dopo un ripristino le scadenze tornano senza l'id dell'evento e ne nasceva una copia a ogni ripristino.
 */
class CalendarLinksTest {

    // (id evento, id scadenza) degli eventi con il segno [Daybriefing].
    private val ours = listOf(100L to 5L, 101L to 5L, 102L to 7L, 103L to 9L)

    @Test fun restoredDeadlineFindsItsOwnEvent() {
        // Scadenza 5 senza collegamento dopo un ripristino: si ricollega al suo evento (il più vecchio, se sono più d'uno).
        assertEquals(100L, CalendarSync.ourEventFor(ours, 5L))
        assertEquals(102L, CalendarSync.ourEventFor(ours, 7L))
        // Nessun evento con il suo numero: se ne creerà uno.
        assertNull(CalendarSync.ourEventFor(ours, 8L))
    }

    @Test fun extraCopiesAndEventsOfGoneDeadlinesAreRemoved() {
        // Attive: 5 (collegata a 100) e 9 (collegata a 103). La 7 non è più attiva.
        val links = mapOf(5L to 100L, 9L to 103L)
        assertEquals(listOf(101L, 102L), CalendarSync.extraEvents(ours, links))
    }

    @Test fun deadlineWithoutLinkKeepsItsEvents() {
        // Scadenza attiva rimasta senza evento (inserimento non riuscito): i suoi eventi non si toccano.
        val links = mapOf(5L to null, 7L to 102L, 9L to 103L)
        assertEquals(emptyList<Long>(), CalendarSync.extraEvents(ours, links))
    }

    @Test fun ourCopyOfAnImportedEventIsRemoved() {
        // Scadenza 9 collegata a un evento dell'utente (300, importato): una nostra copia con il suo numero è in più.
        val links = mapOf(5L to 100L, 7L to 102L, 9L to 300L)
        assertEquals(listOf(101L, 103L), CalendarSync.extraEvents(ours, links))
    }

    /**
     * Revisione, punto 31: a ogni ritorno nell'app tutti i nostri eventi si riscrivevano anche se uguali (e Google
     * Calendar li rimandava online). Ora si confronta ciò che c'è nel calendario con ciò che l'app scriverebbe.
     */
    @Test fun eventFieldsAreWhatTheCalendarStores() {
        val day = LocalDate.of(2026, 12, 5).toEpochDay()
        // Evento di tutto il giorno: mezzanotte UTC, un giorno intero, fuso UTC (come lo salva il calendario).
        val start = 1_796_428_800_000L // 5/12/2026 00:00 UTC
        assertEquals(CalendarSync.EventFields("Bollo auto", start, start + 86_400_000L, 1, "UTC"), CalendarSync.eventFields("Bollo auto", day))
        // Uguale: non si riscrive. Titolo o giorno cambiati: sì.
        assertEquals(CalendarSync.eventFields("Bollo auto", day), CalendarSync.eventFields("Bollo auto", day))
        assertNotEquals(CalendarSync.eventFields("Bollo auto", day), CalendarSync.eventFields("Bollo moto", day))
        assertNotEquals(CalendarSync.eventFields("Bollo auto", day), CalendarSync.eventFields("Bollo auto", day + 1))
    }
}
