package it.daybriefing.app.news

import it.daybriefing.app.data.news.ArticleReader
import it.daybriefing.app.data.news.FeedClient
import it.daybriefing.app.data.news.FeedDiscovery
import it.daybriefing.app.data.news.FeedParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.Locale

class FeedParserTest {

    private val rss = """
        <?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0"><channel>
          <title>Il Post</title>
          <item>
            <title>Le cose da sapere oggi &amp; domani</title>
            <link>https://www.ilpost.it/2026/11/10/cose/</link>
            <guid isPermaLink="false">https://www.ilpost.it/?p=1</guid>
            <pubDate>Tue, 10 Nov 2026 18:00:00 +0100</pubDate>
          </item>
          <item>
            <title>Notizia da Google News - ANSA</title>
            <link>https://news.google.com/rss/articles/abc</link>
            <pubDate>Tue, 10 Nov 2026 16:30:00 GMT</pubDate>
            <source url="https://www.ansa.it">ANSA</source>
          </item>
        </channel></rss>
    """.trimIndent()

    private val atom = """
        <?xml version="1.0" encoding="utf-8"?>
        <feed xmlns="http://www.w3.org/2005/Atom">
          <title>HDblog</title>
          <entry>
            <title type="html">Android 16: le novità</title>
            <link rel="alternate" href="https://www.hdblog.it/a/1"/>
            <id>tag:hdblog.it,2026:1</id>
            <updated>2026-11-10T17:00:00+01:00</updated>
          </entry>
        </feed>
    """.trimIndent()

    @Test
    fun parsesRss() {
        val f = FeedParser.parse(rss)
        assertEquals("Il Post", f.title)
        assertEquals(2, f.items.size)
        val a = f.items[0]
        assertEquals("Le cose da sapere oggi & domani", a.title)
        assertEquals("https://www.ilpost.it/?p=1", a.guid)
        assertEquals(Instant.parse("2026-11-10T17:00:00Z"), a.published)
        val b = f.items[1]
        assertEquals("ANSA", b.publisher)
        assertEquals("https://news.google.com/rss/articles/abc", b.guid) // senza guid si usa il link
    }

    @Test
    fun parsesAtom() {
        val f = FeedParser.parse(atom)
        assertEquals("HDblog", f.title)
        val e = f.items.single()
        assertEquals("https://www.hdblog.it/a/1", e.link)
        assertEquals("tag:hdblog.it,2026:1", e.guid)
        assertEquals(Instant.parse("2026-11-10T16:00:00Z"), e.published)
    }

    // Revisione, punto 34: feed non UTF-8 (accenti rotti) e righe vuote prima di <?xml (feed non letto).
    private fun latinFeed(declaration: String) =
        "$declaration<rss version=\"2.0\"><channel><title>Città</title><item><title>Perché è così</title>" +
            "<link>https://example.it/1</link></item></channel></rss>"

    @Test
    fun feedInTheEncodingItDeclares() {
        val bytes = latinFeed("<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n").toByteArray(Charsets.ISO_8859_1)
        val f = FeedParser.parse(FeedParser.decode(bytes, "text/xml"))
        assertEquals("Città", f.title)
        assertEquals("Perché è così", f.items.single().title)
    }

    @Test
    fun feedInTheEncodingOfTheServer() {
        val bytes = latinFeed("").toByteArray(charset("windows-1252"))
        assertEquals("Perché è così", FeedParser.parse(FeedParser.decode(bytes, "application/rss+xml; charset=windows-1252")).items.single().title)
    }

    @Test
    fun utf8FeedAsBefore() {
        val plain = latinFeed("<?xml version=\"1.0\" encoding=\"UTF-8\"?>").toByteArray(Charsets.UTF_8)
        assertEquals("Perché è così", FeedParser.parse(FeedParser.decode(plain, null)).items.single().title)
        // Con il BOM all'inizio, e con un server che dice una cosa sbagliata: vale la dichiarazione del feed.
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + plain
        assertEquals("Perché è così", FeedParser.parse(FeedParser.decode(bom, "text/xml; charset=ISO-8859-1")).items.single().title)
    }

    @Test
    fun blankLinesBeforeTheStart() {
        val f = FeedParser.parse("\n\n  \r\n" + latinFeed("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"))
        assertEquals("Perché è così", f.items.single().title)
    }

    @Test
    fun onlyWebLinks() {
        // Revisione, punto 36: i link delle notizie finivano nel lettore e nel browser così com'erano (javascript:, file:…).
        val f = FeedParser.parse(
            """<rss><channel>
              <item><title>A</title><link>javascript:alert(1)</link></item>
              <item><title>B</title><link> file:///data/data/x </link><guid>b-1</guid></item>
              <item><title>C</title><link>intent://scan/#Intent;scheme=zxing;end</link></item>
              <item><title>D</title><link> HTTPS://www.sito.it/d </link></item>
              <item><title>E</title><link>http://www.sito.it/e</link></item>
            </channel></rss>""",
        )
        assertEquals(listOf("", "", "", "HTTPS://www.sito.it/d", "http://www.sito.it/e"), f.items.map { it.link })
        assertEquals(listOf("A", "b-1", "C"), f.items.take(3).map { it.guid }) // senza link buono il guid è il titolo
        val atom = FeedParser.parse(
            """<feed xmlns="http://www.w3.org/2005/Atom"><entry><title>X</title><link href="javascript:alert(1)"/></entry></feed>""",
        )
        assertEquals("", atom.items.single().link)
        assertFalse(ArticleReader.isWebLink("javascript:alert(1)"))
        assertFalse(ArticleReader.isWebLink(""))
        assertTrue(ArticleReader.isWebLink("https://www.sito.it/"))
    }

    @Test
    fun recognisesFeedsAndHtml() {
        assertTrue(FeedParser.isFeed(rss))
        assertTrue(FeedParser.isFeed(atom))
        assertFalse(FeedParser.isFeed("<!doctype html><html><head></head></html>"))
    }

    @Test
    fun findsFeedLinksInHtml() {
        val html = """
            <html><head>
            <link rel="stylesheet" href="/style.css">
            <link rel="alternate" type="application/rss+xml" title="Feed" href="/feed/">
            <link type="application/atom+xml" rel="alternate" href='https://example.com/atom.xml'>
            </head></html>
        """.trimIndent()
        assertEquals(
            listOf("https://www.example.com/feed/", "https://example.com/atom.xml"),
            FeedDiscovery.linksInHtml(html, "https://www.example.com/news/"),
        )
    }

    @Test
    fun httpAddressesAreTriedInHttpsFirst() {
        // Revisione, punto 37: «http://sito.it» scritto a mano dava «Non ho trovato un feed» (http bloccato da Android 9).
        assertEquals(listOf("https://sito.it/feed", "http://sito.it/feed"), FeedClient.httpsFirst("http://sito.it/feed"))
        assertEquals(listOf("https://sito.it"), FeedClient.httpsFirst("https://sito.it"))
        assertEquals("http://sito.it", FeedClient.normalizeUrl(" http://sito.it "))
    }

    @Test
    fun urls() {
        assertEquals("https://ilpost.it", FeedClient.normalizeUrl(" ilpost.it "))
        assertEquals(
            "https://news.google.com/rss/search?q=Formula+1&hl=it&gl=IT&ceid=IT:it",
            FeedClient.googleNewsUrl("Formula 1", Locale.ITALY),
        )
    }
}
