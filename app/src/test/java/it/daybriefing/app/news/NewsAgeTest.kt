package it.daybriefing.app.news

import it.daybriefing.app.data.news.NewsAge
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * Tempo passato di una notizia, uguale in 'Oggi' e nella scheda Notizie (scelta dell'utente del 24/11/2026, «come la
 * scheda»): «adesso» nel primo minuto, poi minuti, ore fino a 24 ore, poi giorni.
 */
class NewsAgeTest {
    private val now = Instant.parse("2026-11-24T12:00:00Z")
    private fun ago(d: Duration) = NewsAge.of(now.minus(d), now)

    @Test fun firstMinuteIsJustNow() {
        assertEquals(NewsAge.JustNow, ago(Duration.ZERO))
        assertEquals(NewsAge.JustNow, ago(Duration.ofSeconds(59)))
    }

    @Test fun minutesUpToAnHour() {
        assertEquals(NewsAge.Minutes(1), ago(Duration.ofSeconds(60)))
        assertEquals(NewsAge.Minutes(59), ago(Duration.ofMinutes(59).plusSeconds(59)))
    }

    @Test fun hoursUpTo24Hours() {
        assertEquals(NewsAge.Hours(1), ago(Duration.ofMinutes(60)))
        assertEquals(NewsAge.Hours(23), ago(Duration.ofHours(23).plusMinutes(59)))
    }

    /** Dopo 24 ore i giorni, come nella scheda (prima in 'Oggi' le ore arrivavano fino a 48). */
    @Test fun daysFrom24Hours() {
        assertEquals(NewsAge.Days(1), ago(Duration.ofHours(24)))
        assertEquals(NewsAge.Days(1), ago(Duration.ofHours(47)))
        assertEquals(NewsAge.Days(2), ago(Duration.ofHours(48)))
        assertEquals(NewsAge.Days(30), ago(Duration.ofDays(30).plusHours(5)))
    }

    /** Una data nel futuro (orologio del sito avanti): «adesso», non un numero negativo. */
    @Test fun futureDateIsJustNow() {
        assertEquals(NewsAge.JustNow, NewsAge.of(now.plusSeconds(3600), now))
    }
}
