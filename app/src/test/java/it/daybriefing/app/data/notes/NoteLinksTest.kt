package it.daybriefing.app.data.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteLinksTest {
    @Test
    fun webAddresses() {
        assertEquals("https://www.sito.it", NoteLinks.web("  www.sito.it "))
        assertEquals("https://sito.it/pagina?a=1", NoteLinks.web("sito.it/pagina?a=1"))
        assertEquals("http://sito.it", NoteLinks.web("http://sito.it"))
        assertEquals("HTTPS://Sito.it/x", NoteLinks.web("HTTPS://Sito.it/x"))
        assertEquals("mailto:a@b.it", NoteLinks.web("mailto:a@b.it"))
        assertEquals("https://città.it", NoteLinks.web("città.it"))
    }

    @Test
    fun notAddresses() {
        assertNull(NoteLinks.web(""))
        assertNull(NoteLinks.web("ciao"))
        assertNull(NoteLinks.web("due parole.it"))
        assertNull(NoteLinks.web("https://"))
        assertNull(NoteLinks.web("javascript:alert(1)"))
    }

    @Test
    fun noteLinksStayNoteLinks() {
        assertEquals(5L, NoteLinks.idOf(NoteLinks.of(5)))
        assertNull(NoteLinks.idOf("https://sito.it"))
    }
}
