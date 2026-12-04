package it.daybriefing.app.data.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class WeatherExtrasTest {

    @Test
    fun cityIsTakenFromAnAddressWithoutStreetOrPostcode() {
        assertEquals(listOf("Bologna"), EventPlaces.candidates("Via Roma 5, 40121 Bologna BO, Italia"))
        assertEquals(listOf("Milano"), EventPlaces.candidates("Milano"))
        assertEquals(listOf("Firenze"), EventPlaces.candidates("Ufficio centrale, Firenze"))
        assertEquals(emptyList<String>(), EventPlaces.candidates("Sala 3"))
        assertEquals(emptyList<String>(), EventPlaces.candidates("Online"))
        assertEquals(listOf("Roma"), EventPlaces.candidates("Via del Corso 10, Roma"))
    }

    /** Online si cerca solo l'ultima parte di un indirizzo: un nome scritto da solo non esce dal telefono. */
    @Test
    fun onlyTheCityOfAnAddressIsLookedUpOnline() {
        assertEquals("Bologna", EventPlaces.online("Via Roma 5, 40121 Bologna BO, Italia"))
        assertEquals("Bologna", EventPlaces.online("Clinica Villa Erbosa, Via dell'Arcoveggio 50, 40129 Bologna BO"))
        assertEquals("Firenze", EventPlaces.online("Ufficio centrale, Firenze"))
        assertEquals("Roma", EventPlaces.online("Dr. Rossi, Roma, Italia"))
        // Una parte sola: mai online (vale solo se è tra le città salvate).
        assertEquals(null, EventPlaces.online("Clinica Villa Erbosa"))
        assertEquals(null, EventPlaces.online("Dr. Rossi"))
        assertEquals(null, EventPlaces.online("Milano"))
        // Senza una città in fondo non parte niente: né il nome del posto né la via.
        assertEquals(null, EventPlaces.online("Clinica Villa Erbosa, Via dell'Arcoveggio 50"))
        assertEquals(null, EventPlaces.online("Dr. Rossi, Italia"))
    }

    @Test
    fun rainSoonOnlyWhenNotRainingAndWithinTheHour() {
        val dry = SoonDto(
            SoonCurrentDto("2026-11-11T10:00", 0.0),
            SoonMinutelyDto(listOf("2026-11-11T10:15", "2026-11-11T10:30", "2026-11-11T10:45"), listOf(0.0, 0.5, 1.0)),
        )
        assertEquals(15, RainSoon.minutesToRain(dry))
        val raining = dry.copy(current = SoonCurrentDto("2026-11-11T10:00", 0.8))
        assertNull(RainSoon.minutesToRain(raining))
        val drizzle = dry.copy(minutely = SoonMinutelyDto(listOf("2026-11-11T10:15"), listOf(0.1)))
        assertNull(RainSoon.minutesToRain(drizzle))
    }

    @Test
    fun pollenLevelsAndAllergies() {
        assertEquals(Level.LOW, AirLevels.pollen(Pollen.GRASS, 2.0))
        assertEquals(Level.HIGH, AirLevels.pollen(Pollen.GRASS, 30.0))
        assertEquals(Level.MODERATE, AirLevels.pollen(Pollen.BIRCH, 30.0))
        val today = mapOf(Pollen.GRASS to 30.0, Pollen.BIRCH to 30.0)
        assertEquals(listOf(Pollen.GRASS), AirLevels.high(today, setOf(Pollen.GRASS, Pollen.BIRCH)))
        assertEquals(emptyList<Pollen>(), AirLevels.high(today, setOf(Pollen.BIRCH)))
    }

    @Test
    fun dailyPollenMaxIsPerDay() {
        val dto = AirDto(
            AirCurrentDto(aqi = 31.6),
            AirHourlyDto(
                time = listOf("2026-11-11T09:00", "2026-11-11T15:00", "2026-11-12T09:00"),
                grass = listOf(1.0, 7.0, 3.0),
            ),
        )
        val aq = AirMapper.map(dto, LocalDate.of(2026, 11, 11))
        assertEquals(32, aq.aqi)
        assertEquals(7.0, aq.pollenToday[Pollen.GRASS]!!, 0.0)
        assertEquals(3.0, aq.pollenTomorrow[Pollen.GRASS]!!, 0.0)
        assertEquals(AqiLevel.FAIR, AirLevels.aqi(32))
    }
}
