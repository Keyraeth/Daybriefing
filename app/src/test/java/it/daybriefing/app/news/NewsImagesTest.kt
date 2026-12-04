package it.daybriefing.app.news

import it.daybriefing.app.data.news.ArticleImages
import it.daybriefing.app.data.news.FeedParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NewsImagesTest {
    private fun rss(item: String) = """<?xml version="1.0"?><rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/"
        xmlns:content="http://purl.org/rss/1.0/modules/content/"><channel><title>T</title><item><title>Titolo</title>
        <link>https://www.sito.it/articolo</link>$item</item></channel></rss>"""

    private fun image(item: String) = FeedParser.parse(rss(item)).items.single().image

    @Test
    fun mediaEnclosureAndHtmlImages() {
        assertEquals("https://img.sito.it/a.jpg", image("""<media:content url="https://img.sito.it/a.jpg" medium="image"/>"""))
        assertEquals("https://img.sito.it/t.jpg", image("""<media:group><media:thumbnail url="https://img.sito.it/t.jpg"/></media:group>"""))
        assertEquals("https://img.sito.it/e.png", image("""<enclosure url="https://img.sito.it/e.png" type="image/png" length="1"/>"""))
        assertEquals(
            "https://img.sito.it/h.webp",
            image("""<description><![CDATA[<p><img class="x" src="//img.sito.it/h.webp" /> testo</p>]]></description>"""),
        )
        // Percorso relativo: diventa completo rispetto all'articolo, e sempre https.
        assertEquals("https://www.sito.it/foto/r.jpg", image("""<content:encoded><![CDATA[<img src="/foto/r.jpg">]]></content:encoded>"""))
        assertEquals("https://img.sito.it/p.jpg", image("""<media:content url="http://img.sito.it/p.jpg" type="image/jpeg"/>"""))
    }

    @Test
    fun noImageWhenThereIsNone() {
        assertNull(image("""<description>solo testo</description>"""))
        // Un video non è un'immagine; un'immagine incorporata nel testo (data:) non si usa.
        assertNull(image("""<media:content url="https://v.sito.it/v.mp4" type="video/mp4"/>"""))
        assertNull(image("""<description><![CDATA[<img src="data:image/png;base64,AAAA">]]></description>"""))
    }

    @Test
    fun articlePageDeclaresItsPreview() {
        val html = """<html><head><meta charset="utf-8"><meta content="https://img.giornale.it/og.jpg?w=1200&amp;h=630" property="og:image">
            <meta name="twitter:image" content="https://img.giornale.it/tw.jpg"></head><body></body></html>"""
        assertEquals("https://img.giornale.it/og.jpg?w=1200&h=630", ArticleImages.fromHtml(html, "https://www.giornale.it/a"))
        assertEquals("https://img.giornale.it/tw.jpg", ArticleImages.fromHtml("""<meta name="twitter:image" content="https://img.giornale.it/tw.jpg">""", "https://x.it"))
        assertNull(ArticleImages.fromHtml("<html><head><title>x</title></head></html>", "https://x.it"))
    }
}
