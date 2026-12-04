package it.daybriefing.app.news

import it.daybriefing.app.data.db.NewsItemEntity
import it.daybriefing.app.data.news.NewsRepository
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * Notizie lette, ignorate o salvate cancellate dopo 7 giorni (`pruneRead`) tornavano «NUOVE» all'aggiornamento
 * dopo, se il feed le conteneva ancora (revisione del 17/11/2026, punto 1).
 */
class NewsStoreTest {
    private val now = Instant.parse("2026-11-17T12:00:00Z")

    private fun item(guid: String, age: Duration) =
        NewsItemEntity(sourceId = 1, guid = guid, title = guid, link = "https://x.it/$guid", publishedAt = now.minus(age).toEpochMilli())

    private val feed = listOf(
        item("oggi", Duration.ofHours(2)),
        item("sei-giorni", Duration.ofDays(6)),
        item("otto-giorni", Duration.ofDays(8)),
        item("un-mese", Duration.ofDays(30)),
    )

    @Test
    fun laterFetchesSkipArticlesOlderThanTheCleanup() {
        // Quelle più vecchie della pulizia, se non sono già nel database, sono state cancellate da lette: non tornano.
        assertEquals(listOf("oggi", "sei-giorni"), NewsRepository.toStore(feed, firstTime = false, now = now).map { it.guid })
    }

    @Test
    fun firstFetchKeepsEverything() {
        // La prima volta si prende tutto (poi solo le 5 più recenti restano nuove, come prima).
        assertEquals(feed.map { it.guid }, NewsRepository.toStore(feed, firstTime = true, now = now).map { it.guid })
    }

    @Test
    fun startupRefreshOnlyAfterThirtyMinutes() {
        // Revisione del 17/11/2026, punto 20: ogni avvio riscaricava tutti i feed.
        val t = now.toEpochMilli()
        val min = 60_000L
        assertEquals(true, NewsRepository.needsRefresh(null, t))
        assertEquals(false, NewsRepository.needsRefresh(t - 5 * min, t))
        assertEquals(false, NewsRepository.needsRefresh(t - 30 * min, t))
        assertEquals(true, NewsRepository.needsRefresh(t - 31 * min, t))
        // Orologio tornato indietro: l'ultimo scaricamento «nel futuro» non deve bloccare gli aggiornamenti.
        assertEquals(true, NewsRepository.needsRefresh(t + 60 * min, t))
    }

    @Test
    fun cleanupAndStoreUseTheSameLimit() {
        val limit = NewsRepository.readKeptSince(now)
        assertEquals(now.minus(Duration.ofDays(7)).toEpochMilli(), limit)
        // Proprio sul confine: la pulizia non la cancella (publishedAt < limite), quindi si può salvare.
        val edge = item("confine", Duration.ofDays(7))
        assertEquals(1, NewsRepository.toStore(listOf(edge), firstTime = false, now = now).size)
    }
}
