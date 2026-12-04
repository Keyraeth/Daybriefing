package it.daybriefing.app.birthdays

import it.daybriefing.app.data.birthdays.BirthdayParser
import it.daybriefing.app.model.Birthday
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class BirthdayTest {

    @Test
    fun parsesContactFormats() {
        assertEquals(Triple(5, 14, 1990), BirthdayParser.parse("1990-05-14"))
        assertEquals(Triple(5, 14, null), BirthdayParser.parse("--05-14"))
        assertEquals(Triple(5, 14, 1990), BirthdayParser.parse("19900514"))
        assertEquals(Triple(5, 14, 1990), BirthdayParser.parse("14/05/1990"))
        assertEquals(Triple(5, 14, null), BirthdayParser.parse("1604-05-14")) // anno "sconosciuto"
        assertNull(BirthdayParser.parse("ciao"))
        assertNull(BirthdayParser.parse("1990-13-01"))
    }

    @Test
    fun nextOccurrenceAndAge() {
        val today = LocalDate.of(2026, 11, 10)
        val tomorrow = Birthday("Anna", 11, 11, 1990)
        assertEquals(1, tomorrow.daysUntil(today))
        assertEquals(36, tomorrow.ageAtNext(today))
        val past = Birthday("Luca", 3, 1, null)
        assertEquals(LocalDate.of(2027, 3, 1), past.nextOccurrence(today))
        assertNull(past.ageAtNext(today))
        assertEquals(0, Birthday("Oggi", 11, 10, 2000).daysUntil(today))
    }

    @Test
    fun leapDayInNonLeapYear() {
        val b = Birthday("Bisestile", 2, 29, 2000)
        assertEquals(LocalDate.of(2027, 2, 28), b.nextOccurrence(LocalDate.of(2026, 11, 10)))
        assertEquals(LocalDate.of(2028, 2, 29), b.nextOccurrence(LocalDate.of(2027, 3, 1)))
    }

    /** Revisione, punto 30: due omonimi non devono avere la stessa chiave nelle liste (crash di LazyColumn). */
    @Test
    fun listKeysOfNamesakesAreDifferent() {
        // 1 dicembre e 21 gennaio: mese e giorno attaccati davano "121" per tutti e due.
        assertNotEquals(Birthday("Anna", 12, 1, null).listKey, Birthday("Anna", 1, 21, null).listKey)
        // 28 e 29 febbraio: in un anno non bisestile cadono nello stesso giorno del calendario.
        assertNotEquals(Birthday("Anna", 2, 28, null).listKey, Birthday("Anna", 2, 29, 2000).listKey)
        // La stessa persona dà sempre la stessa chiave (l'anno non conta).
        assertEquals(Birthday("Anna", 2, 28, null).listKey, Birthday("Anna", 2, 28, 1990).listKey)
    }
}
