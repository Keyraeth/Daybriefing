package it.daybriefing.app.data.weather

import it.daybriefing.app.data.CacheAge
import it.daybriefing.app.data.bodyText
import it.daybriefing.app.data.httpGet
import it.daybriefing.app.model.CityWeather
import it.daybriefing.app.model.HourlyRain
import it.daybriefing.app.model.SavedCity
import it.daybriefing.app.model.TomorrowWeather
import it.daybriefing.app.model.WeatherKind
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Client per Open-Meteo (gratuito, senza chiave API).
 * - Previsioni: modello "best_match", che per l'Italia usa i modelli ad alta risoluzione disponibili.
 * - Ricerca città: Geocoding API di Open-Meteo.
 */
class OpenMeteoClient(private val json: Json) {

    /** Previsioni già scaricate (per punto), riusate per qualche minuto: Open-Meteo aggiorna i modelli ogni ora. */
    private val forecastCache = TtlCache<ForecastDto>(5 * 60_000L)
    private val detailCache = TtlCache<DetailDto>(15 * 60_000L)
    private val airCache = TtlCache<AirDto>(60 * 60_000L)

    suspend fun forecast(latitude: Double, longitude: Double): ForecastDto = forecastCache.get(point(latitude, longitude)) { p ->
        val url = "https://api.open-meteo.com/v1/forecast?$p" +
            "&current=temperature_2m,weather_code,is_day" +
            "&hourly=precipitation_probability,precipitation,weather_code" +
            "&daily=temperature_2m_max,temperature_2m_min,weather_code,precipitation_probability_max,wind_speed_10m_max" +
            "&timezone=auto&forecast_days=2"
        json.decodeFromString(ForecastDto.serializer(), get(url))
    }

    /** Previsioni dettagliate per la scheda Meteo: 48 ore e 7 giorni (scaricate solo quando si apre la scheda). */
    suspend fun detail(latitude: Double, longitude: Double): DetailDto = detailCache.get(point(latitude, longitude)) { p ->
        val url = "https://api.open-meteo.com/v1/forecast?$p" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,wind_speed_10m,wind_gusts_10m,weather_code,is_day" +
            "&hourly=temperature_2m,apparent_temperature,precipitation_probability,precipitation,weather_code,wind_speed_10m,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,precipitation_probability_max," +
            "wind_speed_10m_max,wind_gusts_10m_max,sunrise,sunset,uv_index_max" +
            "&timezone=auto&forecast_days=7"
        json.decodeFromString(DetailDto.serializer(), get(url))
    }

    /** Qualità dell'aria e pollini (Open-Meteo Air Quality, dati CAMS): aggiornati ogni ora, in cache un'ora. */
    suspend fun airQuality(latitude: Double, longitude: Double): AirDto = airCache.get(point(latitude, longitude)) { p ->
        val url = "https://air-quality-api.open-meteo.com/v1/air-quality?$p" +
            "&current=european_aqi,pm10,pm2_5,nitrogen_dioxide,ozone" +
            "&hourly=alder_pollen,birch_pollen,grass_pollen,mugwort_pollen,olive_pollen,ragweed_pollen" +
            "&timezone=auto&forecast_days=2"
        json.decodeFromString(AirDto.serializer(), get(url))
    }

    /** Precipitazioni dei prossimi 60 minuti a quarti d'ora (per l'avviso "pioggia in arrivo"). */
    suspend fun rainSoon(latitude: Double, longitude: Double): SoonDto {
        val url = "https://api.open-meteo.com/v1/forecast?${point(latitude, longitude)}" +
            "&current=precipitation&minutely_15=precipitation&forecast_minutely_15=5&timezone=auto"
        return json.decodeFromString(SoonDto.serializer(), get(url))
    }

    suspend fun searchCities(query: String, language: String): List<SavedCity> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val url = "https://geocoding-api.open-meteo.com/v1/search" +
            "?name=${URLEncoder.encode(q, "UTF-8")}&count=8&language=$language&format=json"
        val dto = json.decodeFromString(GeoSearchDto.serializer(), get(url))
        return dto.results.orEmpty().map {
            SavedCity(it.id, it.name, it.admin1, it.country, it.latitude, it.longitude, it.countryCode, admin2 = it.admin2)
        }
    }

    /**
     * Nomi della località nella lingua del posto (es. "München", "Kreisfreie Stadt München", "Bayern"),
     * per riconoscerla nelle aree delle allerte. Restituisce (nomi locali fini, regione).
     */
    suspend fun localNames(id: Long, language: String): Pair<List<String>, String?> {
        val dto = json.decodeFromString(GeoResultDto.serializer(), get("https://geocoding-api.open-meteo.com/v1/get?id=$id&language=$language"))
        return listOfNotNull(dto.name, dto.admin2, dto.admin3, dto.admin4) to dto.admin1
    }

    /** "latitude=44.4949&longitude=11.3426": sempre il punto come separatore decimale, anche con il telefono in italiano. */
    private fun point(latitude: Double, longitude: Double) =
        String.format(Locale.US, "latitude=%.4f&longitude=%.4f", latitude, longitude)

    private suspend fun get(url: String): String =
        httpGet(url, readTimeout = 8_000, headers = mapOf("Accept" to "application/json")) { it.bodyText() }

    /** Risposte già scaricate per punto, riusate finché hanno meno di [ttlMs] millisecondi. */
    private class TtlCache<T>(private val ttlMs: Long) {
        private val map = ConcurrentHashMap<String, Pair<Long, T>>()

        suspend fun get(key: String, load: suspend (String) -> T): T {
            map[key]?.let { (at, value) -> if (CacheAge.fresh(at, System.currentTimeMillis(), ttlMs)) return value }
            return load(key).also { map[key] = System.currentTimeMillis() to it }
        }
    }
}

// ---------------- DTO ----------------

@Serializable
data class ForecastDto(val current: CurrentDto, val hourly: HourlyDto, val daily: DailyDto)

@Serializable
data class CurrentDto(
    val time: String,
    @SerialName("temperature_2m") val temperature: Double,
    @SerialName("weather_code") val weatherCode: Int,
    @SerialName("is_day") val isDay: Int = 1,
)

@Serializable
data class HourlyDto(
    val time: List<String>,
    @SerialName("precipitation_probability") val precipitationProbability: List<Int?> = emptyList(),
    val precipitation: List<Double?> = emptyList(),
    @SerialName("weather_code") val weatherCode: List<Int?> = emptyList(),
)

@Serializable
data class DailyDto(
    val time: List<String>,
    @SerialName("temperature_2m_max") val max: List<Double?>,
    @SerialName("temperature_2m_min") val min: List<Double?>,
    @SerialName("weather_code") val weatherCode: List<Int?> = emptyList(),
    @SerialName("precipitation_probability_max") val precipitationMax: List<Int?> = emptyList(),
    @SerialName("wind_speed_10m_max") val windMax: List<Double?> = emptyList(),
)

@Serializable
data class GeoSearchDto(val results: List<GeoResultDto>? = null)

@Serializable
data class GeoResultDto(
    val id: Long,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val country: String? = null,
    val admin1: String? = null,
    val admin2: String? = null,
    val admin3: String? = null,
    val admin4: String? = null,
    @SerialName("country_code") val countryCode: String? = null,
)

// ---------------- Conversione nel modello dell'app ----------------

object ForecastMapper {

    const val HOURS_AHEAD = 18

    fun toCityWeather(id: String, name: String, isGps: Boolean, dto: ForecastDto): CityWeather {
        // Gli orari sono già nel fuso della località (timezone=auto).
        val now = LocalDateTime.parse(dto.current.time).truncatedTo(ChronoUnit.HOURS)
        val today: LocalDate = now.toLocalDate()
        val times = dto.hourly.time.map(LocalDateTime::parse)
        val start = times.indexOfFirst { !it.isBefore(now) }.coerceAtLeast(0)

        val rain = (start until minOf(start + HOURS_AHEAD, times.size)).map { i ->
            HourlyRain(
                hour = times[i].hour,
                probability = rainChance(dto.hourly.precipitationProbability.getOrNull(i) ?: 0, dto.hourly.precipitation.getOrNull(i) ?: 0.0),
                isToday = times[i].toLocalDate() == today,
            )
        }

        val dayIndex = dto.daily.time.indexOf(today.toString()).coerceAtLeast(0)
        val temp = dto.current.temperature.roundToInt()
        return CityWeather(
            id = id,
            name = name,
            isGps = isGps,
            kind = kindOf(dto.current.weatherCode),
            isNight = dto.current.isDay == 0,
            tempNow = temp,
            tempMin = dto.daily.min.getOrNull(dayIndex)?.roundToInt() ?: temp,
            tempMax = dto.daily.max.getOrNull(dayIndex)?.roundToInt() ?: temp,
            rain = rain,
            tomorrow = tomorrowOf(dto, times, today.plusDays(1), dayIndex + 1),
            windMax = dto.daily.windMax.getOrNull(dayIndex)?.roundToInt() ?: 0,
        )
    }

    /** Domani in breve: tempo prevalente, minime/massime e l'ora in cui inizia a piovere (dalle 6 in poi). */
    private fun tomorrowOf(dto: ForecastDto, times: List<LocalDateTime>, date: LocalDate, i: Int): TomorrowWeather? {
        val max = dto.daily.max.getOrNull(i) ?: return null
        val min = dto.daily.min.getOrNull(i) ?: return null
        val rainHour = times.indices.firstOrNull { h ->
            times[h].toLocalDate() == date && times[h].hour >= 6 &&
                ((dto.hourly.precipitationProbability.getOrNull(h) ?: 0) >= 50 || (dto.hourly.precipitation.getOrNull(h) ?: 0.0) >= 0.3)
        }?.let { times[it].hour }
        return TomorrowWeather(
            kind = kindOf(dto.daily.weatherCode.getOrNull(i) ?: 3),
            tempMin = min.roundToInt(),
            tempMax = max.roundToInt(),
            rainHour = rainHour,
            rainChance = dto.daily.precipitationMax.getOrNull(i) ?: 0,
        )
    }

    /**
     * Probabilità di pioggia di un'ora: se sono previsti millimetri reali di pioggia, non si mostra una probabilità bassa.
     * (Il solo codice meteo non basta: a volte indica "pioggia debole" con 0 mm e probabilità 0%.)
     */
    fun rainChance(probability: Int, mm: Double): Int = if (mm >= 0.3) maxOf(probability, 50) else probability

    /** Codici meteo WMO usati da Open-Meteo. */
    fun kindOf(code: Int): WeatherKind = when (code) {
        0, 1 -> WeatherKind.SUNNY
        2, 3 -> WeatherKind.CLOUDY
        45, 48 -> WeatherKind.FOG
        in 51..67, in 80..82 -> WeatherKind.RAIN
        in 71..77, 85, 86 -> WeatherKind.SNOW
        in 95..99 -> WeatherKind.STORM
        else -> WeatherKind.CLOUDY
    }
}
