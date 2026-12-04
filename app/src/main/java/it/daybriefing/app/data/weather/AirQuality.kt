package it.daybriefing.app.data.weather

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt

/** Pollini che Open-Meteo (dati CAMS) fornisce per l'Europa. */
enum class Pollen { ALDER, BIRCH, GRASS, MUGWORT, OLIVE, RAGWEED }

enum class Level { LOW, MODERATE, HIGH, VERY_HIGH }

/** Indice europeo della qualità dell'aria (EAQI). */
enum class AqiLevel { GOOD, FAIR, MODERATE, POOR, VERY_POOR, EXTREMELY_POOR }

data class AirQuality(
    val aqi: Int?,
    val pm25: Int?,
    val pm10: Int?,
    val ozone: Int?,
    val no2: Int?,
    /** Valore massimo di oggi e di domani (granuli/m³). Vuoto fuori dall'Europa. */
    val pollenToday: Map<Pollen, Double>,
    val pollenTomorrow: Map<Pollen, Double>,
) {
    val hasPollen: Boolean get() = pollenToday.isNotEmpty() || pollenTomorrow.isNotEmpty()
}

object AirLevels {
    fun aqi(v: Int): AqiLevel = when {
        v < 20 -> AqiLevel.GOOD
        v < 40 -> AqiLevel.FAIR
        v < 60 -> AqiLevel.MODERATE
        v < 80 -> AqiLevel.POOR
        v < 100 -> AqiLevel.VERY_POOR
        else -> AqiLevel.EXTREMELY_POOR
    }

    /** Soglie del National Allergy Bureau (granuli/m³): alberi, graminacee ed erbe hanno scale diverse. */
    fun pollen(p: Pollen, v: Double): Level {
        val (moderate, high, veryHigh) = when (p) {
            Pollen.ALDER, Pollen.BIRCH, Pollen.OLIVE -> Triple(15.0, 90.0, 1500.0)
            Pollen.GRASS -> Triple(5.0, 20.0, 200.0)
            Pollen.MUGWORT, Pollen.RAGWEED -> Triple(10.0, 50.0, 500.0)
        }
        return when {
            v >= veryHigh -> Level.VERY_HIGH
            v >= high -> Level.HIGH
            v >= moderate -> Level.MODERATE
            else -> Level.LOW
        }
    }

    /** Pollini (tra quelli scelti dall'utente) alti o molto alti in un giorno. */
    fun high(values: Map<Pollen, Double>, allergies: Set<Pollen>): List<Pollen> =
        values.filter { (p, v) -> p in allergies && pollen(p, v) >= Level.HIGH }.keys.sorted()
}

@Serializable
data class AirDto(val current: AirCurrentDto? = null, val hourly: AirHourlyDto? = null)

@Serializable
data class AirCurrentDto(
    @SerialName("european_aqi") val aqi: Double? = null,
    @SerialName("pm2_5") val pm25: Double? = null,
    val pm10: Double? = null,
    val ozone: Double? = null,
    @SerialName("nitrogen_dioxide") val no2: Double? = null,
)

@Serializable
data class AirHourlyDto(
    val time: List<String> = emptyList(),
    @SerialName("alder_pollen") val alder: List<Double?> = emptyList(),
    @SerialName("birch_pollen") val birch: List<Double?> = emptyList(),
    @SerialName("grass_pollen") val grass: List<Double?> = emptyList(),
    @SerialName("mugwort_pollen") val mugwort: List<Double?> = emptyList(),
    @SerialName("olive_pollen") val olive: List<Double?> = emptyList(),
    @SerialName("ragweed_pollen") val ragweed: List<Double?> = emptyList(),
)

object AirMapper {
    fun map(dto: AirDto, today: LocalDate): AirQuality {
        val h = dto.hourly ?: AirHourlyDto()
        val days = h.time.map { runCatching { LocalDateTime.parse(it).toLocalDate() }.getOrNull() }
        fun maxOn(day: LocalDate): Map<Pollen, Double> {
            val idx = days.indices.filter { days[it] == day }
            return listOf(
                Pollen.ALDER to h.alder, Pollen.BIRCH to h.birch, Pollen.GRASS to h.grass,
                Pollen.MUGWORT to h.mugwort, Pollen.OLIVE to h.olive, Pollen.RAGWEED to h.ragweed,
            ).mapNotNull { (p, list) -> idx.mapNotNull { list.getOrNull(it) }.maxOrNull()?.let { p to it } }.toMap()
        }
        val c = dto.current
        return AirQuality(
            aqi = c?.aqi?.roundToInt(),
            pm25 = c?.pm25?.roundToInt(),
            pm10 = c?.pm10?.roundToInt(),
            ozone = c?.ozone?.roundToInt(),
            no2 = c?.no2?.roundToInt(),
            pollenToday = maxOn(today),
            pollenTomorrow = maxOn(today.plusDays(1)),
        )
    }
}

// ---------------- Pioggia in arrivo (ogni 15 minuti) ----------------

@Serializable
data class SoonDto(val current: SoonCurrentDto? = null, @SerialName("minutely_15") val minutely: SoonMinutelyDto? = null)

@Serializable
data class SoonCurrentDto(val time: String, val precipitation: Double? = null)

@Serializable
data class SoonMinutelyDto(val time: List<String> = emptyList(), val precipitation: List<Double?> = emptyList())

object RainSoon {
    /** Pioggia che conta: almeno 0,2 mm in un quarto d'ora. */
    const val MIN_MM = 0.2

    /**
     * Minuti a cui comincia a piovere (entro un'ora), o null. Se piove già adesso non si avvisa: l'utente lo vede.
     */
    fun minutesToRain(dto: SoonDto): Int? {
        val now = dto.current?.time?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return null
        if ((dto.current.precipitation ?: 0.0) >= MIN_MM) return null
        val m = dto.minutely ?: return null
        m.time.forEachIndexed { i, t ->
            val at = runCatching { LocalDateTime.parse(t) }.getOrNull() ?: return@forEachIndexed
            val minutes = Duration.between(now, at).toMinutes().toInt()
            // Il valore di uno slot di 15 minuti si riferisce al quarto d'ora che finisce a quell'ora.
            if (minutes in 1..60 && (m.precipitation.getOrNull(i) ?: 0.0) >= MIN_MM) return (minutes - 15).coerceAtLeast(5)
        }
        return null
    }
}
