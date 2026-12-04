package it.daybriefing.app.news

import it.daybriefing.app.data.web.FilterList
import it.daybriefing.app.data.web.FilterSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ContentFilterTest {

    private fun list(vararg lines: String) = FilterList.Builder().apply { lines.forEach(::add) }.build()

    private fun set(trackers: List<String> = emptyList(), ads: List<String> = emptyList()) =
        FilterSet(list(*trackers.toTypedArray()), list(*ads.toTypedArray()))

    private fun FilterSet.blocks(url: String, page: String? = "www.site.it", ads: Boolean = true) =
        shouldBlock(url, url.substringAfter("://").substringBefore('/').substringBefore(':'), page, ads)

    @Test
    fun hostRulesCoverSubdomainsOnly() {
        val f = set(ads = listOf("||media.net^"))
        assertTrue(f.blocks("https://media.net/x.js"))
        assertTrue(f.blocks("https://static.media.net/x.js"))
        assertFalse(f.blocks("https://multimedia.network.it/x.js"))
        assertFalse(f.blocks("https://media.net.example.com/x.js"))
    }

    @Test
    fun trackersAlwaysAdsOnlyWhenAsked() {
        val f = set(trackers = listOf("||pghub.io^\$third-party"), ads = listOf("||doubleclick.net^"))
        assertTrue(f.blocks("https://pghub.io/js/sdk.js", ads = false))
        assertFalse(f.blocks("https://securepubads.g.doubleclick.net/tag/js/gpt.js", ads = false))
        assertTrue(f.blocks("https://securepubads.g.doubleclick.net/tag/js/gpt.js", ads = true))
        // $third-party: sul sito stesso non si blocca.
        assertFalse(f.blocks("https://pghub.io/js/sdk.js", page = "www.pghub.io"))
    }

    @Test
    fun pathAndWildcardRules() {
        val f = set(ads = listOf("||galada.it/omnitag/", "/gampad/ads?", "-ad-banner-*.js|", "|https://ads.", "/adv^"))
        assertTrue(f.blocks("https://sirius.galada.it/omnitag/main.min.js"))
        assertFalse(f.blocks("https://www.galada.it/chi-siamo"))
        assertTrue(f.blocks("https://pubads.g.doubleclick.net/gampad/ads?iu=/1/x"))
        assertTrue(f.blocks("https://cdn.x.com/top-ad-banner-300.js"))
        assertFalse(f.blocks("https://cdn.x.com/top-ad-banner-300.js?v=2"))
        assertTrue(f.blocks("https://ads.example.com/x"))
        assertTrue(f.blocks("https://x.com/adv/1.png"))
        assertTrue(f.blocks("https://x.com/adv"))
        assertFalse(f.blocks("https://x.com/advice/1.png"))
    }

    @Test
    fun resourceTypesFromAcceptHeaderOrExtension() {
        val f = set(trackers = listOf(".doubleclick.net/\$image", "||x.com/api/\$xhr", "@@||y.com/lib/\$xhr"), ads = listOf("||y.com^"))
        val gpt = "https://securepubads.g.doubleclick.net/tag/js/gpt.js"
        assertFalse(f.shouldBlock(gpt, "securepubads.g.doubleclick.net", "a.it", blockAds = false))
        assertTrue(f.shouldBlock("https://ad.doubleclick.net/pixel?x=1", "ad.doubleclick.net", "a.it", false, accept = "image/avif,image/webp,*/*"))
        assertTrue(f.shouldBlock("https://ad.doubleclick.net/p.gif", "ad.doubleclick.net", "a.it", blockAds = false))
        // Tipo che non si riconosce: il blocco non vale, l'eccezione sì.
        assertFalse(f.blocks("https://x.com/api/data", ads = false))
        assertFalse(f.blocks("https://y.com/lib/data"))
        assertTrue(f.blocks("https://y.com/other/data"))
    }

    @Test
    fun exceptionsAndDomainOption() {
        val f = set(
            ads = listOf(
                "||imasdk.googleapis.com^",
                "@@||imasdk.googleapis.com/js/sdkloader/ima3.js\$script,domain=multiplayer.it|tuttosport.com",
                "||cdn.x.com/banner/\$domain=a.it|~b.a.it",
                "||popup.com^\$popup",
                "||csp.com^\$csp=script-src 'none'",
            ),
        )
        assertFalse(f.blocks("https://imasdk.googleapis.com/js/sdkloader/ima3.js", page = "multiplayer.it"))
        assertTrue(f.blocks("https://imasdk.googleapis.com/js/sdkloader/ima3.js", page = "www.ilpost.it"))
        assertTrue(f.blocks("https://imasdk.googleapis.com/pal/x.js", page = "multiplayer.it"))
        assertTrue(f.blocks("https://cdn.x.com/banner/1.png", page = "www.a.it"))
        assertFalse(f.blocks("https://cdn.x.com/banner/1.png", page = "b.a.it"))
        assertFalse(f.blocks("https://cdn.x.com/banner/1.png", page = "www.c.it"))
        // Opzioni non gestite: regola saltata.
        assertFalse(f.blocks("https://popup.com/x"))
        assertFalse(f.blocks("https://csp.com/x"))
    }

    @Test
    fun hidingCssGenericSpecificAndExceptions() {
        val f = set(
            ads = listOf(
                "##.adv", "###banner-top", "multiplayer.it##.mp-ad", "~nohide.it##.side-ad",
                "keep.it#@#.adv", "site.it##div:has-text(Pubblicità)", "@@||clean.it^\$generichide", "@@||none.it^\$elemhide",
            ),
        )
        val mp = f.hidingCss("www.multiplayer.it", blockAds = true)
        assertTrue(".adv" in mp && "#banner-top" in mp && ".mp-ad" in mp && ".side-ad" in mp)
        assertTrue(mp.endsWith("{display:none!important}"))
        assertFalse(".mp-ad" in f.hidingCss("www.ilpost.it", blockAds = true))
        assertFalse(".side-ad" in f.hidingCss("nohide.it", blockAds = true))
        assertFalse(".adv" in f.hidingCss("keep.it", blockAds = true))
        assertFalse("has-text" in f.hidingCss("site.it", blockAds = true))
        assertFalse(".adv" in f.hidingCss("clean.it", blockAds = true))
        assertEquals("", f.hidingCss("none.it", blockAds = true))
        assertEquals("", f.hidingCss("www.multiplayer.it", blockAds = false))
    }

    /** Le liste vere incluse nell'app: il caso segnalato (Multiplayer.it) e siti che non vanno toccati. */
    @Test
    fun realListsBlockTheReportedPageAndLeaveSitesAlone() {
        fun read(vararg names: String) = FilterList.Builder().apply {
            names.forEach { File("src/main/assets/filters/$it").useLines { lines -> lines.forEach(::add) } }
        }.build()
        val start = System.nanoTime()
        val f = FilterSet(read("easyprivacy.txt"), read("easylist.txt", "easylistitaly.txt"))
        println("Liste lette in ${(System.nanoTime() - start) / 1_000_000} ms; CSS di multiplayer.it: ${f.hidingCss("multiplayer.it", true).length} caratteri")
        val page = "multiplayer.it"
        // Tracciatori: caricano la pubblicità della pagina segnalata.
        assertTrue(f.blocks("https://sirius.galada.it/omnitag/main.min.js", page, ads = false))
        assertTrue(f.blocks("https://pghub.io/js/pandg-sdk.js", page, ads = false))
        assertTrue(f.blocks("https://www.google-analytics.com/analytics.js", page, ads = false))
        assertTrue(f.blocks("https://connect.facebook.net/en_US/fbevents.js", page, ads = false))
        // Pubblicità.
        assertTrue(f.blocks("https://securepubads.g.doubleclick.net/tag/js/gpt.js", page))
        assertTrue(f.blocks("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js", page))
        assertTrue(f.blocks("https://cdn.taboola.com/libtrc/x/loader.js", page))
        assertTrue(f.blocks("https://c.amazon-adsystem.com/aax2/apstag.js", page))
        assertFalse(f.blocks("https://securepubads.g.doubleclick.net/tag/js/gpt.js", page, ads = false))
        // Il sito stesso no.
        assertFalse(f.blocks("https://multiplayer.it/static/js/main.0e9f538962d769ad.js", page))
        assertFalse(f.blocks("https://multiplayer.net-cdn.it/thumbs/images/2026/11/15/copertina.jpg", page))
        assertFalse(f.blocks("https://www.ilpost.it/wp-content/themes/ilpost/style.css", "www.ilpost.it"))
        assertFalse(f.blocks("https://news.google.com/rss/articles/x", "news.google.com"))
        assertFalse(f.blocks("https://www.amazon.it/dp/B0CHX1W1XY", "www.amazon.it"))
        assertTrue(f.hidingCss("multiplayer.it", blockAds = true).contains(".adv"))
    }
}
