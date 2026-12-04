package it.daybriefing.app.news

import it.daybriefing.app.data.news.ArticleReader
import it.daybriefing.app.data.news.ReaderBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class ArticleReaderTest {

    @Test
    fun httpLinksOpenAsHttps() {
        // Android blocca gli indirizzi http: una notizia con link http non si apriva né in Testo né in Pagina.
        assertEquals("https://www.sito.it/a?x=1", ArticleReader.secure("http://www.sito.it/a?x=1"))
        assertEquals("https://www.sito.it/a", ArticleReader.secure("HTTP://www.sito.it/a"))
        assertEquals("https://www.sito.it/a", ArticleReader.secure("https://www.sito.it/a"))
        assertEquals("ftp://x", ArticleReader.secure("ftp://x"))
    }

    @Test
    fun pageIsReadUpToALimit() {
        // Revisione, punto 35: la pagina si leggeva tutta in memoria, senza limite. Una pagina che non finisce mai:
        // si smette poco dopo il limite.
        val endless = object : InputStream() {
            override fun read(): Int = 'a'.code
            override fun read(b: ByteArray, off: Int, len: Int): Int { b.fill('a'.code.toByte(), off, off + len); return len }
        }
        val text = ArticleReader.readPage(endless, Charsets.UTF_8)
        assertTrue(text.length >= ArticleReader.MAX_PAGE_BYTES)
        assertTrue(text.length <= ArticleReader.MAX_PAGE_BYTES + 64 * 1024)
        // Una pagina normale si legge intera, nella sua codifica.
        val page = "<p>Perché è così</p>"
        assertEquals(page, ArticleReader.readPage(ByteArrayInputStream(page.toByteArray(Charsets.ISO_8859_1)), Charsets.ISO_8859_1))
    }

    private val body = (1..6).joinToString("") { i ->
        "<p>Paragrafo numero $i dell'articolo, con abbastanza testo da sembrare un vero contenuto giornalistico scritto per bene.</p>"
    }

    private val html = """
        <html><head><title>Titolo della notizia - Giornale</title></head><body>
        <nav><a href="/">Home</a> <a href="/sport">Sport</a></nav>
        <div class="banner-ad">COMPRA ORA SCONTI</div>
        <article>
          <h1>Titolo della notizia</h1>
          <p class="byline">di Mario Rossi</p>
          <figure><img src="/img/foto.jpg" width="800"><figcaption>La foto principale</figcaption></figure>
          $body
          <blockquote>Una citazione importante dentro l'articolo.</blockquote>
          <ul><li>Primo punto</li><li>Secondo punto</li></ul>
          <img src="https://tracker.example.com/pixel.gif" width="1">
        </article>
        <footer>Copyright</footer>
        </body></html>
    """.trimIndent()

    @Test
    fun extractsMainContent() {
        val a = ArticleReader.extract("https://www.giornale.example/notizia", html)
        assertTrue(a.title.contains("Titolo della notizia"))
        assertEquals("giornale.example", a.site)
        val paragraphs = a.blocks.filterIsInstance<ReaderBlock.Paragraph>()
        assertTrue(paragraphs.size >= 6)
        assertTrue(a.readable)
        // Niente menu, pubblicità o pixel di tracciamento.
        assertFalse(a.blocks.any { it is ReaderBlock.Paragraph && it.text.contains("COMPRA ORA") })
        val images = a.blocks.filterIsInstance<ReaderBlock.Image>()
        assertEquals(listOf("https://www.giornale.example/img/foto.jpg"), images.map { it.url })
        assertTrue(a.blocks.any { it is ReaderBlock.Bullet && it.text == "Primo punto" })
    }

    @Test
    fun shortPagesAreNotReadable() {
        val a = ArticleReader.extract("https://x.example/", "<html><body><p>Solo una riga.</p></body></html>")
        assertFalse(a.readable)
    }
}
