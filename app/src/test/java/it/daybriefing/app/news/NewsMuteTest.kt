package it.daybriefing.app.news

import it.daybriefing.app.data.news.FeedParser
import it.daybriefing.app.data.news.NewsMute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Parole da nascondere nelle notizie (richiesta dell'utente del 23/11/2026): parola intera; maiuscole, accenti e spazi
 * o trattini tra lettere e numeri non contano («gta6» = «GTA 6»).
 */
class NewsMuteTest {
    private fun hides(text: String, vararg words: String) = NewsMute.Matcher(words.toList()).matches(text)

    @Test
    fun lettersAndDigitsTogetherOrApart() {
        assertTrue(hides("GTA 6: nuovo trailer", "gta6"))
        assertTrue(hides("Gta6, la data di uscita", "gta6"))
        assertTrue(hides("Il trailer di GTA-6 è record", "gta6"))
        assertTrue(hides("gta6 rinviato", "GTA 6"))
        // Un numero diverso non è la stessa parola.
        assertFalse(hides("GTA 60 anni dopo", "gta6"))
        assertFalse(hides("GTA 5 torna in offerta", "gta6"))
    }

    @Test
    fun wholeWordsOnly() {
        assertTrue(hides("Nuova auto elettrica", "auto"))
        assertTrue(hides("L'auto dell'anno", "auto"))
        assertFalse(hides("Aggiornamento automatico in arrivo", "auto"))
        assertFalse(hides("L'autore del libro", "auto"))
    }

    @Test
    fun caseAndAccentsDoNotMatter() {
        assertTrue(hides("PERCHÉ succede?", "perche"))
        assertTrue(hides("perche succede", "Perché"))
        assertTrue(hides("Città più belle", "citta"))
    }

    @Test
    fun phrasesMustBeTogether() {
        assertTrue(hides("Stasera il Grande  Fratello in diretta", "grande fratello"))
        assertFalse(hides("Il fratello più grande", "grande fratello"))
    }

    @Test
    fun noWordsHidesNothing() {
        assertFalse(hides("Qualsiasi notizia"))
        assertFalse(NewsMute.Matcher(listOf("!!!", "  ")).matches("!!! notizia"))
    }

    @Test
    fun cleanWord() {
        assertEquals("gta 6", NewsMute.clean("  gta   6 "))
        assertNull(NewsMute.clean("   "))
        assertNull(NewsMute.clean("?!"))
        assertEquals(NewsMute.MAX_WORD, NewsMute.clean("a".repeat(200))!!.length)
    }

    @Test
    fun sameWord() {
        assertTrue(NewsMute.same("gta6", "GTA 6"))
        assertFalse(NewsMute.same("gta6", "gta 5"))
    }

    @Test
    fun feedTextWithoutHtml() {
        val xml = """
            <rss><channel><title>Prova</title>
              <item>
                <title>Uscita rinviata</title>
                <link>https://example.com/a</link>
                <description><![CDATA[<p>Il nuovo <b>GTA 6</b> arriverà più tardi.</p>]]></description>
                <content:encoded><![CDATA[<p>Testo completo &amp; altro.</p>]]></content:encoded>
              </item>
            </channel></rss>
        """.trimIndent()
        val item = FeedParser.parse(xml).items.single()
        assertEquals("Il nuovo GTA 6 arriverà più tardi. Testo completo & altro.", item.text)
        assertTrue(hides(item.title + " " + item.text, "gta6"))
    }

    private fun rssText(description: String): String = FeedParser.parse(
        "<rss><channel><title>Prova</title><item><title>T</title><link>https://example.com/c</link>" +
            "<description><![CDATA[$description]]></description></item></channel></rss>",
    ).items.single().text

    @Test
    fun tagsSeparateWords() {
        // HTML tutto attaccato: prima diventava «calciogta6» e la parola non si trovava.
        assertEquals("calcio gta6", rssText("<ul><li>calcio</li><li>gta6</li></ul>"))
    }

    @Test
    fun htmlEntitiesBecomeLetters() {
        assertEquals("La città è bella", rssText("La citt&agrave; &#232; bella"))
        assertTrue(hides(rssText("Perch&eacute; succede"), "perche"))
    }

    @Test
    fun wordPressFooterIsNotArticleText() {
        // La frase fissa dei siti WordPress contiene il nome del sito e «post»: nascondeva tutto il sito.
        assertEquals("Testo vero della notizia.", rssText("<p>Testo vero della notizia.</p><p>L'articolo Titolo proviene da Il Post.</p>"))
        assertEquals("Real text.", rssText("<p>Real text.</p><p>The post <a href=\"x\">Title</a> appeared first on Some Site.</p>"))
        assertFalse(hides(rssText("Real text. The post Title appeared first on Some Site."), "post"))
    }

    @Test
    fun duplicateHiddenIfOneCopyIs() {
        val now = java.time.Instant.parse("2026-11-23T10:00:00Z")
        fun item(id: Long, topic: Boolean, muted: Boolean) = it.daybriefing.app.model.NewsItem(
            id = id, source = if (topic) "Videogiochi" else "Sito", isTopic = topic, title = "Uscita del nuovo gioco rinviata al prossimo anno",
            link = "https://example.com/$id", publisher = null, published = now, isNew = true, sourceId = id, muted = muted,
        )
        val merged = it.daybriefing.app.data.news.NewsText.withoutDuplicates(listOf(item(1, topic = true, muted = false), item(2, topic = false, muted = true)))
        assertEquals(1, merged.size)
        assertTrue(merged.single().muted)
    }

    @Test
    fun atomFeedText() {
        val xml = """
            <feed xmlns="http://www.w3.org/2005/Atom"><title>Prova</title>
              <entry><title>Titolo</title><id>1</id><link href="https://example.com/b"/>
                <summary>Riassunto con parola chiave</summary></entry>
            </feed>
        """.trimIndent()
        assertEquals("Riassunto con parola chiave", FeedParser.parse(xml).items.single().text)
    }
}
