package it.daybriefing.app.share

import it.daybriefing.app.dashboard.components.sharedTitle
import it.daybriefing.app.data.notes.plainToHtml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareTextTest {

    @Test
    fun titleIsSubjectOrFirstLine() {
        assertEquals("Ricetta", sharedTitle("Ricetta", "testo lungo"))
        assertEquals("Prima riga", sharedTitle(null, "\n  Prima riga  \nseconda"))
        assertEquals("Prima riga", sharedTitle("  ", "Prima riga"))
    }

    @Test
    fun longTitleIsShortened() {
        val t = sharedTitle(null, "a".repeat(200))
        assertTrue(t.length <= 80)
        assertTrue(t.endsWith("…"))
    }

    @Test
    fun plainTextBecomesSafeParagraphs() {
        assertEquals("<p>a &lt;b&gt; &amp; c</p><p><br></p><p>d</p>", plainToHtml("a <b> & c\n\nd"))
    }
}
