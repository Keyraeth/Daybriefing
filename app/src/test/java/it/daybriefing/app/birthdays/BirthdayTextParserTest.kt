package it.daybriefing.app.birthdays

import it.daybriefing.app.data.birthdays.BirthdayTextParser
import it.daybriefing.app.model.Birthday
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BirthdayTextParserTest {

    private fun p(line: String, monthFirst: Boolean = false) = BirthdayTextParser.parseLine(line, monthFirst)

    @Test
    fun numericFormats() {
        assertEquals(Birthday("Mario Rossi", 12, 1, 2000), p("Mario rossi 01/12/2000")?.copy(name = "Mario Rossi"))
        assertEquals(Birthday("Mario Rossi", 1, 12, 2000), p("Mario Rossi 12/01/2000"))
        assertEquals(Birthday("Mario Rossi", 12, 1, 2000), p("Mario Rossi - 1.12.2000"))
        assertEquals(Birthday("Mario Rossi", 12, 1, 2000), p("Mario Rossi: 2000-12-01"))
        assertEquals(Birthday("Mario Rossi", 12, 1, 2000), p("01-12-2000 Mario Rossi"))
        assertEquals(Birthday("Anna", 12, 25, 1990), p("Anna 12/25/1990")) // per forza mese/giorno
        assertEquals(Birthday("Anna", 3, 4, 1990), p("Anna 3/4/1990", monthFirst = true))
        assertEquals(Birthday("Luca Bianchi", 5, 14, null), p("Luca Bianchi 14/05"))
        assertEquals(Birthday("Paolo", 6, 2, 1985), p("Paolo, 02/06/85"))
    }

    @Test
    fun severalPeopleOnOneLine() {
        val r = BirthdayTextParser.parse(
            "Mario Rossi 01/12/2000 · Anna Bianchi 1990-03-15 · Luca primo dicembre duemila · Sara 29/02/1996 · Gioseppe - martte - mattoo",
        )
        assertEquals(listOf("Mario Rossi", "Anna Bianchi", "Luca", "Sara"), r.birthdays.map { it.name })
        assertEquals(listOf("Gioseppe - martte - mattoo"), r.skipped)
        assertEquals(2, BirthdayTextParser.parse("Anna 1/2/1990; Bea 3/4/1991").birthdays.size)
    }

    @Test
    fun wordFormats() {
        assertEquals(Birthday("Mario Rossi", 12, 1, 2000), p("Mario Rossi primo dicembre duemila"))
        assertEquals(Birthday("Mario Rossi", 12, 1, 2000), p("Mario Rossi primo dicembre 2000"))
        assertEquals(Birthday("Mario Rossi", 12, 1, 2000), p("Mario Rossi 1 dicembre 2000"))
        assertEquals(Birthday("Mario Rossi", 12, 1, 2000), p("Mario Rossi 1° dic 2000"))
        assertEquals(Birthday("Giulia Verdi", 3, 21, 1990), p("Giulia Verdi ventuno marzo millenovecentonovanta"))
        assertEquals(Birthday("Sara", 8, 31, 1985), p("Sara trentuno agosto millenovecentottantacinque"))
        assertEquals(Birthday("John Smith", 12, 1, 2000), p("John Smith December 1, 2000"))
        assertEquals(Birthday("John Smith", 12, 1, 2000), p("John Smith 1st Dec 2000"))
        assertEquals(Birthday("Nonna Pina", 4, 15, null), p("Nonna Pina 15 aprile"))
        assertEquals(Birthday("Marco", 2, 29, 2020), p("Marco 29 febbraio duemilaventi"))
    }

    @Test
    fun rejectsNonsense() {
        assertNull(p("Lista della spesa"))
        assertNull(p("31/02/2000 Mario")) // 31 febbraio non esiste
        assertNull(p("01/12/2000")) // manca il nome
    }

    @Test
    fun italianNumbers() {
        assertEquals(2000, BirthdayTextParser.italianNumber("duemila"))
        assertEquals(2021, BirthdayTextParser.italianNumber("duemilaventuno"))
        assertEquals(1990, BirthdayTextParser.italianNumber("millenovecentonovanta"))
        assertEquals(1985, BirthdayTextParser.italianNumber("millenovecentottantacinque"))
        assertEquals(28, BirthdayTextParser.italianNumber("ventotto"))
    }

    @Test
    fun wholeFileSkipsUnreadableLines() {
        val r = BirthdayTextParser.parse("# compleanni\nMario Rossi 01/12/2000\n\nboh\nAnna 5 maggio")
        assertEquals(2, r.birthdays.size)
        assertEquals(listOf("boh"), r.skipped)
    }
}
