package it.daybriefing.app.model

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Ore scritte con [hhmm] (consolidamento, capitolo 5: scelta dell'utente del 24/11/2026, «tutte le ore da `hhmm`»).
 * Cinque punti scrivevano l'ora con `DateTimeFormatter` («HH:mm»): in italiano e in inglese il testo deve restare
 * identico carattere per carattere. Cambia solo con il telefono in lingue con altre cifre (persiano, arabo…), dove
 * `hhmm` usa le cifre del telefono come il resto dell'app.
 */
class TimeCodesTest {

    private val before = Locale.getDefault()

    @After fun restore() = Locale.setDefault(before)

    private val times = listOf(LocalTime.MIDNIGHT, LocalTime.of(0, 5), LocalTime.of(9, 0), LocalTime.of(14, 30), LocalTime.of(23, 59))

    @Test fun sameTextAsHhMmInItalianAndEnglish() {
        for (locale in listOf(Locale.ITALIAN, Locale.ITALY, Locale.ENGLISH, Locale.US, Locale.UK)) {
            Locale.setDefault(locale)
            for (t in times) assertEquals("$locale $t", t.format(DateTimeFormatter.ofPattern("HH:mm")), hhmm(t))
        }
    }

    /** Finestra delle allerte con la data: «3 dicembre, 14:30» come con il modello «d MMMM, HH:mm». */
    @Test fun dateAndTimeStayTheSame() {
        val at = LocalDateTime.of(2026, 12, 3, 14, 30)
        for (locale in listOf(Locale.ITALIAN, Locale.ENGLISH)) {
            Locale.setDefault(locale)
            assertEquals(
                at.format(DateTimeFormatter.ofPattern("d MMMM, HH:mm", Locale.getDefault())),
                at.format(DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault())) + ", " + hhmm(at.toLocalTime()),
            )
        }
    }

    // ---- Orologio a 12 ore (scelta dell'utente del 25/11/2026: «2:30 PM», uguale in italiano e in inglese) ----

    @Test fun twelveHourClock() {
        for (locale in listOf(Locale.ITALIAN, Locale.ENGLISH)) {
            Locale.setDefault(locale)
            assertEquals("12:00 AM", hhmm(0, 0, twelve = true))
            assertEquals("12:05 AM", hhmm(0, 5, twelve = true))
            assertEquals("9:00 AM", hhmm(9, 0, twelve = true))
            assertEquals("11:59 AM", hhmm(11, 59, twelve = true))
            assertEquals("12:00 PM", hhmm(12, 0, twelve = true))
            assertEquals("2:30 PM", hhmm(14, 30, twelve = true))
            assertEquals("11:59 PM", hhmm(23, 59, twelve = true))
            assertEquals("14:30", hhmm(14, 30, twelve = false))
        }
    }

    /** Strisce delle ore del meteo: a 24 ore restano come prima («09» nella scheda, «9» nella striscia della pioggia). */
    @Test fun hourLabels() {
        assertEquals("09", hourLabel(9, twoDigits = true, twelve = false))
        assertEquals("9", hourLabel(9, twoDigits = false, twelve = false))
        assertEquals("0", hourLabel(0, twoDigits = false, twelve = false))
        assertEquals("9 AM", hourLabel(9, twoDigits = true, twelve = true))
        assertEquals("12 AM", hourLabel(0, twoDigits = false, twelve = true))
        assertEquals("12 PM", hourLabel(12, twoDigits = false, twelve = true))
        assertEquals("3 PM", hourLabel(15, twoDigits = false, twelve = true))
    }

    /** «Pioggia dalle 9:00»: a 24 ore lo stesso testo di prima (senza lo zero davanti), a 12 ore «9:00 AM». */
    @Test fun onTheHourKeepsTheOldText() {
        // Valori scritti a mano: il testo di prima era la risorsa «dalle %1$d:00».
        assertEquals("0:00", onTheHour(0, twelve = false))
        assertEquals("9:00", onTheHour(9, twelve = false))
        assertEquals("15:00", onTheHour(15, twelve = false))
        assertEquals("9:00 AM", onTheHour(9, twelve = true))
        assertEquals("3:00 PM", onTheHour(15, twelve = true))
    }

    /** Senza scelta e senza telefono (test) le ore restano a 24. */
    @Test fun defaultIsTwentyFourHours() {
        assertEquals(ClockFormat.AUTO, Clock.format)
        assertEquals("14:30", hhmm(14, 30))
    }

    @Test fun choiceWins() {
        assertEquals(false, ClockFormat.H24.isTwelveHour(phone24 = false))
        assertEquals(true, ClockFormat.H12.isTwelveHour(phone24 = true))
        assertEquals(true, ClockFormat.AUTO.isTwelveHour(phone24 = false))
        assertEquals(false, ClockFormat.AUTO.isTwelveHour(phone24 = true))
    }
}
