package it.daybriefing.app.data.weather

import it.daybriefing.app.model.WeatherKind
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForecastMapperTest {

    private val json = Json { ignoreUnknownKeys = true }

    /** Risposta Open-Meteo ridotta: adesso sono le 20:30, pioggia alle 22 e domani alle 3. */
    private fun sample(currentCode: Int = 3): ForecastDto {
        val hours = (0..47).map { h -> "2026-11-%02dT%02d:00".format(10 + h / 24, h % 24) }
        val prob = (0..47).map { h -> if (h == 22 || h == 27) 70 else 10 }
        val mm = (0..47).map { 0.0 }
        val codes = (0..47).map { 3 }
        val body = """
            {
              "current": {"time": "2026-11-10T20:30", "temperature_2m": 11.6, "weather_code": $currentCode},
              "hourly": {
                "time": ${hours.joinToString(",", "[", "]") { "\"$it\"" }},
                "precipitation_probability": $prob,
                "precipitation": $mm,
                "weather_code": $codes
              },
              "daily": {"time": ["2026-11-10", "2026-11-11"], "temperature_2m_max": [14.2, 12.0], "temperature_2m_min": [7.6, 6.0]},
              "unused": true
            }
        """.trimIndent()
        return json.decodeFromString(ForecastDto.serializer(), body)
    }

    @Test
    fun stripStartsAtCurrentHour_andMarksTomorrow() {
        val w = ForecastMapper.toCityWeather("x", "Bologna", false, sample())
        assertEquals(ForecastMapper.HOURS_AHEAD, w.rain.size)
        assertEquals(20, w.rain.first().hour)
        assertTrue(w.rain.first().isToday)
        assertFalse(w.rain.first { it.hour == 3 }.isToday)
    }

    @Test
    fun adviceOnlyConsidersToday() {
        val w = ForecastMapper.toCityWeather("x", "Bologna", false, sample())
        assertEquals(22, w.firstRainHour())
        assertFalse(w.rainingNow())
    }

    @Test
    fun temperaturesAreRounded() {
        val w = ForecastMapper.toCityWeather("x", "Bologna", false, sample())
        assertEquals(12, w.tempNow)
        assertEquals(8, w.tempMin)
        assertEquals(14, w.tempMax)
    }

    @Test
    fun realMillimetresRaiseProbability() {
        val dto = sample().let { it.copy(hourly = it.hourly.copy(precipitation = it.hourly.precipitation.mapIndexed { i, v -> if (i == 20) 1.2 else v })) }
        val w = ForecastMapper.toCityWeather("x", "Bologna", false, dto)
        assertTrue(w.rainingNow())
    }

    @Test
    fun rainyCodeAloneDoesNotInflateProbability() {
        // Caso reale osservato su Milano: codice 61 ma 0 mm e probabilità 0%.
        val dto = sample().let { it.copy(hourly = it.hourly.copy(weatherCode = it.hourly.weatherCode.map { 61 })) }
        val w = ForecastMapper.toCityWeather("x", "Bologna", false, dto)
        assertFalse(w.rainingNow())
        assertEquals(10, w.rain[1].probability)
    }

    @Test
    fun noRainToday() {
        val dto = sample().let { it.copy(hourly = it.hourly.copy(precipitationProbability = it.hourly.precipitationProbability.map { 5 })) }
        assertNull(ForecastMapper.toCityWeather("x", "", true, dto).firstRainHour())
    }

    @Test
    fun weatherCodes() {
        assertEquals(WeatherKind.SUNNY, ForecastMapper.kindOf(0))
        assertEquals(WeatherKind.FOG, ForecastMapper.kindOf(45))
        assertEquals(WeatherKind.RAIN, ForecastMapper.kindOf(81))
        assertEquals(WeatherKind.SNOW, ForecastMapper.kindOf(73))
        assertEquals(WeatherKind.STORM, ForecastMapper.kindOf(95))
    }
}
