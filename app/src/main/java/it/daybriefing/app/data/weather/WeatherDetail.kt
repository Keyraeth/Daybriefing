package it.daybriefing.app.data.weather

import it.daybriefing.app.model.WeatherKind
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** Un'ora delle previsioni dettagliate. */
data class HourPoint(
    val time: LocalDateTime,
    val temp: Int,
    val feels: Int,
    val rainChance: Int,
    val rainMm: Double,
    val wind: Int,
    val kind: WeatherKind,
    val night: Boolean,
)

/** Un giorno delle previsioni a 7 giorni. */
data class DayPoint(
    val date: LocalDate,
    val kind: WeatherKind,
    val min: Int,
    val max: Int,
    val rainChance: Int,
    val rainMm: Double,
    val windMax: Int,
    val gustMax: Int,
    val sunrise: LocalTime?,
    val sunset: LocalTime?,
    val uvMax: Double?,
)

/** Meteo completo di un luogo per la scheda Meteo. */
data class WeatherDetail(
    val feelsNow: Int,
    val humidity: Int,
    val windNow: Int,
    val gustNow: Int,
    val hours: List<HourPoint>,
    val days: List<DayPoint>,
)

@Serializable
data class DetailDto(val current: DetailCurrentDto, val hourly: DetailHourlyDto, val daily: DetailDailyDto)

@Serializable
data class DetailCurrentDto(
    val time: String,
    @SerialName("apparent_temperature") val feels: Double? = null,
    @SerialName("relative_humidity_2m") val humidity: Double? = null,
    @SerialName("wind_speed_10m") val wind: Double? = null,
    @SerialName("wind_gusts_10m") val gusts: Double? = null,
)

@Serializable
data class DetailHourlyDto(
    val time: List<String>,
    @SerialName("temperature_2m") val temp: List<Double?> = emptyList(),
    @SerialName("apparent_temperature") val feels: List<Double?> = emptyList(),
    @SerialName("precipitation_probability") val rainChance: List<Int?> = emptyList(),
    val precipitation: List<Double?> = emptyList(),
    @SerialName("weather_code") val code: List<Int?> = emptyList(),
    @SerialName("wind_speed_10m") val wind: List<Double?> = emptyList(),
    @SerialName("is_day") val isDay: List<Int?> = emptyList(),
)

@Serializable
data class DetailDailyDto(
    val time: List<String>,
    @SerialName("weather_code") val code: List<Int?> = emptyList(),
    @SerialName("temperature_2m_max") val max: List<Double?> = emptyList(),
    @SerialName("temperature_2m_min") val min: List<Double?> = emptyList(),
    @SerialName("precipitation_sum") val rainMm: List<Double?> = emptyList(),
    @SerialName("precipitation_probability_max") val rainChance: List<Int?> = emptyList(),
    @SerialName("wind_speed_10m_max") val windMax: List<Double?> = emptyList(),
    @SerialName("wind_gusts_10m_max") val gustMax: List<Double?> = emptyList(),
    val sunrise: List<String?> = emptyList(),
    val sunset: List<String?> = emptyList(),
    @SerialName("uv_index_max") val uvMax: List<Double?> = emptyList(),
)

object DetailMapper {
    /** Dall'ora attuale per le 48 ore successive; 7 giorni da oggi. Orari già nel fuso del luogo (timezone=auto). */
    fun map(dto: DetailDto): WeatherDetail {
        val now = LocalDateTime.parse(dto.current.time).truncatedTo(ChronoUnit.HOURS)
        val h = dto.hourly
        val times = h.time.map(LocalDateTime::parse)
        val start = times.indexOfFirst { !it.isBefore(now) }.coerceAtLeast(0)
        val hours = (start until minOf(start + 48, times.size)).map { i ->
            val mm = h.precipitation.getOrNull(i) ?: 0.0
            HourPoint(
                time = times[i],
                temp = h.temp.getOrNull(i)?.roundToInt() ?: 0,
                feels = h.feels.getOrNull(i)?.roundToInt() ?: 0,
                // Come in 'Oggi': millimetri veri di pioggia non convivono con una probabilità bassa.
                rainChance = ForecastMapper.rainChance(h.rainChance.getOrNull(i) ?: 0, mm),
                rainMm = mm,
                wind = h.wind.getOrNull(i)?.roundToInt() ?: 0,
                kind = ForecastMapper.kindOf(h.code.getOrNull(i) ?: 3),
                night = (h.isDay.getOrNull(i) ?: 1) == 0,
            )
        }
        val d = dto.daily
        fun timeOf(s: String?) = s?.let { runCatching { LocalDateTime.parse(it).toLocalTime() }.getOrNull() }
        val days = d.time.indices.map { i ->
            DayPoint(
                date = LocalDate.parse(d.time[i]),
                kind = ForecastMapper.kindOf(d.code.getOrNull(i) ?: 3),
                min = d.min.getOrNull(i)?.roundToInt() ?: 0,
                max = d.max.getOrNull(i)?.roundToInt() ?: 0,
                rainChance = d.rainChance.getOrNull(i) ?: 0,
                rainMm = d.rainMm.getOrNull(i) ?: 0.0,
                windMax = d.windMax.getOrNull(i)?.roundToInt() ?: 0,
                gustMax = d.gustMax.getOrNull(i)?.roundToInt() ?: 0,
                sunrise = timeOf(d.sunrise.getOrNull(i)),
                sunset = timeOf(d.sunset.getOrNull(i)),
                uvMax = d.uvMax.getOrNull(i),
            )
        }
        val c = dto.current
        return WeatherDetail(
            feelsNow = c.feels?.roundToInt() ?: hours.firstOrNull()?.feels ?: 0,
            humidity = c.humidity?.roundToInt() ?: 0,
            windNow = c.wind?.roundToInt() ?: 0,
            gustNow = c.gusts?.roundToInt() ?: 0,
            hours = hours,
            days = days,
        )
    }
}