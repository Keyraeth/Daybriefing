package it.daybriefing.app.search

import it.daybriefing.app.data.notes.Note
import it.daybriefing.app.data.search.Search
import it.daybriefing.app.data.search.SearchData
import it.daybriefing.app.data.search.SearchKind
import it.daybriefing.app.model.Deadline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SearchTest {

    @Test
    fun ignoresCaseAndAccents() {
        val t = Search.terms("CITTA")
        assertTrue(Search.matches(t, "Una città bellissima"))
    }

    @Test
    fun allWordsMustBePresent() {
        assertTrue(Search.matches(Search.terms("bollo auto"), "Pagare il bollo dell'auto"))
        assertFalse(Search.matches(Search.terms("bollo moto"), "Pagare il bollo dell'auto"))
        assertFalse(Search.matches(Search.terms("   "), "qualsiasi cosa"))
    }

    @Test
    fun findsNotesAndDeadlines() {
        val data = SearchData(
            notes = listOf(Note(id = 1, title = "Ricetta", plain = "Tiramisù con mascarpone")),
            deadlines = listOf(Deadline(2, "Bollo auto", LocalDate.of(2026, 12, 1), 3)),
        )
        val hits = Search.run("mascarpone", data)
        assertEquals(1, hits.size)
        assertEquals(SearchKind.NOTE, hits[0].kind)
        assertEquals(SearchKind.DEADLINE, Search.run("bollo", data).single().kind)
    }

    @Test
    fun snippetIsShortAndAroundTheWord() {
        val text = "a".repeat(200) + " parola " + "b".repeat(200)
        val s = Search.snippet(text, Search.terms("parola"))
        assertTrue(s.contains("parola"))
        assertTrue(s.length <= 92)
    }
}
