package it.daybriefing.app.news

import it.daybriefing.app.data.news.FeedParser
import it.daybriefing.app.data.news.NewsText
import it.daybriefing.app.data.news.SiteCatalog
import it.daybriefing.app.data.news.Topic
import it.daybriefing.app.data.news.TopicCatalog
import it.daybriefing.app.model.NewsItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.Locale

class SuggestedSitesTest {

    private fun item(id: Long, title: String, topic: Boolean, sourceId: Long, new: Boolean = true, publisher: String? = null) = NewsItem(
        id = id, source = if (topic) "RPG" else "Everyeye.it", isTopic = topic, title = title, link = "https://x/$id",
        publisher = publisher, published = Instant.EPOCH, isNew = new, sourceId = sourceId,
    )

    @Test
    fun `lo stesso articolo da Google News e dal sito si mostra una volta, preso dal sito`() {
        val list = listOf(
            item(1, "Svelato l'action RPG Conan: The Black Pyramid", topic = true, sourceId = 10, publisher = "Everyeye.it"),
            item(2, "Un'altra notizia del tutto diversa da questa", topic = true, sourceId = 10),
            item(3, "Svelato l’action RPG Conan – The Black Pyramid!", topic = false, sourceId = 20),
        )
        val out = NewsText.withoutDuplicates(list)
        assertEquals(2, out.size)
        val conan = out.first()
        assertEquals(3L, conan.id) // quello del sito
        assertEquals(listOf(10L), conan.alsoIn)
        assertEquals(listOf(1L), conan.sameAs)
    }

    @Test
    fun `se una copia è già letta il doppione non torna nuovo`() {
        val out = NewsText.withoutDuplicates(
            listOf(
                item(1, "Nuovo trailer per il gioco di ruolo dell'anno", topic = true, sourceId = 10, new = true),
                item(2, "Nuovo trailer per il gioco di ruolo dell'anno", topic = false, sourceId = 20, new = false),
            ),
        )
        assertEquals(1, out.size)
        assertFalse(out[0].isNew)
    }

    @Test
    fun `titoli corti uguali da siti diversi non sono doppioni`() {
        val out = NewsText.withoutDuplicates(
            listOf(
                item(1, "Recensione", topic = false, sourceId = 20),
                item(2, "Recensione", topic = true, sourceId = 10, publisher = "IGN Italia"),
            ),
        )
        assertEquals(2, out.size)
    }

    @Test
    fun `date con nomi italiani, sigle del fuso e fuso senza due punti`() {
        assertEquals(Instant.parse("2026-11-12T10:58:51Z"), FeedParser.parseDate("gio, 12 nov 2026 11:58:51 +0100"))
        assertEquals(Instant.parse("2026-11-12T09:37:10Z"), FeedParser.parseDate("Thu, 12 Nov 2026 04:37:10 EST"))
        assertEquals(Instant.parse("2026-11-12T11:22:39Z"), FeedParser.parseDate("2026-11-12T12:22:39+0100"))
        assertEquals(Instant.parse("2026-03-10T17:00:00Z"), FeedParser.parseDate("mar, 10 mar 2026 18:00:00 +0100"))
    }

    @Test
    fun `ogni sito del catalogo appartiene a un genere e sottogenere esistenti`() {
        listOf(Locale.ITALIAN, Locale.ENGLISH).forEach { l ->
            val sites = SiteCatalog.all(l)
            assertTrue(sites.size > 150)
            sites.forEach { s ->
                val labels = TopicCatalog.labelsOf(s.genre, s.sub, l)
                assertNotNull("genere sconosciuto: ${s.genre} (${s.name})", labels)
                if (s.sub != null) assertNotNull("sottogenere sconosciuto: ${s.sub} (${s.name})", labels!!.second)
                // Solo https: Android blocca gli indirizzi http e «Segui» darebbe sempre errore (revisione del 17/11/2026).
                assertTrue("feed non https: ${s.name}", s.feedUrl.startsWith("https://"))
            }
        }
    }

    @Test
    fun `siti per argomento - sottogenere prima, poi i generali, senza ripetizioni`() {
        val nintendo = TopicCatalog.keyOf(Topic("Nintendo", "Nintendo"))
        assertEquals("Videogiochi" to "Nintendo", nintendo)
        val list = SiteCatalog.forTopics(listOf(nintendo!!), Locale.ITALIAN)
        assertEquals("Nintendo", list.first().sub)
        assertTrue(list.any { it.name == "Everyeye.it" })
        assertEquals(list.size, list.map { SiteCatalog.feedKey(it.feedUrl) }.distinct().size)
    }

    @Test
    fun `un feed del catalogo aggiunto a mano viene riconosciuto`() {
        assertEquals("Videogiochi" to null, SiteCatalog.genreOfFeed("http://everyeye.it/feed/feed_news_rss.asp/"))
        assertNull(SiteCatalog.genreOfFeed("https://esempio.invalid/feed"))
    }
}
