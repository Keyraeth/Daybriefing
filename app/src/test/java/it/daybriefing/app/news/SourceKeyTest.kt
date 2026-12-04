package it.daybriefing.app.news

import it.daybriefing.app.data.news.SourceKey
import it.daybriefing.app.model.NewsSourceType
import org.junit.Assert.assertEquals
import org.junit.Test

class SourceKeyTest {
    @Test
    fun sourcesOfHistoryRoundTrip() {
        val keys = listOf(
            SourceKey(NewsSourceType.PAGE, "https://www.ilpost.it/feed/", null, "Il Post"),
            SourceKey(NewsSourceType.TOPIC, "https://news.google.com/rss/search?q=rpg", "videogiochi RPG", "RPG\tnuovi"),
        )
        val back = SourceKey.decodeAll(keys.joinToString("\n") { it.encode() })
        assertEquals(keys[0], back[0])
        // Tabulazioni e a capo nei nomi non rompono il formato.
        assertEquals("RPG nuovi", back[1].title)
        assertEquals(2, back.size)
    }

    @Test
    fun brokenLinesAreIgnored() {
        assertEquals(emptyList<SourceKey>(), SourceKey.decodeAll(""))
        assertEquals(emptyList<SourceKey>(), SourceKey.decodeAll("XYZ\ta\tb\tc\nsolo testo"))
    }
}
