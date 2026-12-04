package it.daybriefing.app.data.weather

import it.daybriefing.app.model.SavedCity
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Testo delle città salvate rovinato (revisione, punto 84): prima la modifica dopo lo riscriveva da vuoto. */
class SavedCitiesTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val bologna = """{"id":1,"name":"Bologna","region":"Emilia-Romagna","country":"Italia","latitude":44.5,"longitude":11.3}"""
    private val milano = """{"id":2,"name":"Milano","region":null,"country":"Italia","latitude":45.5,"longitude":9.2}"""

    @Test fun oneBrokenCityKeepsTheOthers() {
        val read = CityRepository.decode(json, """[$bologna,{"id":"x"},$milano]""")
        assertEquals(listOf(1L, 2L), read.cities.map(SavedCity::id))
        assertTrue(read.broken)
    }

    @Test fun goodTextIsNotBroken() {
        val read = CityRepository.decode(json, "[$bologna]")
        assertEquals(listOf("Bologna"), read.cities.map(SavedCity::name))
        assertFalse(read.broken)
        assertFalse(CityRepository.decode(json, null).broken)
    }

    @Test fun unreadableTextIsBroken() {
        val read = CityRepository.decode(json, "[{\"id\":1,")
        assertTrue(read.cities.isEmpty())
        assertTrue(read.broken)
    }
}
