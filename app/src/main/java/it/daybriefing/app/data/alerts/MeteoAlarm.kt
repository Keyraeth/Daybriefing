package it.daybriefing.app.data.alerts

import it.daybriefing.app.data.CacheAge
import it.daybriefing.app.data.bodyText
import it.daybriefing.app.data.httpGet
import it.daybriefing.app.model.AlertLevel
import it.daybriefing.app.model.HazardType
import it.daybriefing.app.model.WeatherAlert
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.Normalizer
import java.time.OffsetDateTime
import java.time.ZonedDateTime

/**
 * Allerte meteo da MeteoAlarm (licenza CC BY 4.0: va citata la fonte), per i paesi europei aderenti.
 * Per l'Italia i dati arrivano dall'Aeronautica Militare e sono per regione.
 * Nota: MeteoAlarm precisa che non sono le allerte ufficiali della Protezione Civile.
 */
class MeteoAlarmClient(private val json: Json) {

    private val mutex = Mutex()
    private val cache = mutableMapOf<String, Pair<Long, List<RegionalAlert>>>()

    /** Allerte attuali di un paese (codice ISO), con una cache di 15 minuti. Vuoto se il paese non è coperto. */
    suspend fun forCountry(countryCode: String): List<RegionalAlert> = mutex.withLock {
        val slug = MeteoAlarmCountries.slug(countryCode) ?: return emptyList()
        cache[slug]?.let { (time, list) -> if (CacheAge.fresh(time, System.currentTimeMillis(), 15 * 60_000L)) return list }
        val body = httpGet("https://feeds.meteoalarm.org/api/v1/warnings/feeds-$slug", readTimeout = 15_000) { it.bodyText() }
        val list = MeteoAlarmParser.parse(json.decodeFromString(MaFeedDto.serializer(), body))
        cache[slug] = System.currentTimeMillis() to list
        list
    }
}

/** Paesi coperti da MeteoAlarm: codice ISO → nome del feed, e lingua dei nomi delle aree. */
object MeteoAlarmCountries {
    private val slugs = mapOf(
        "AT" to "austria", "BE" to "belgium", "BA" to "bosnia-herzegovina", "BG" to "bulgaria", "HR" to "croatia",
        "CY" to "cyprus", "CZ" to "czechia", "DK" to "denmark", "EE" to "estonia", "FI" to "finland", "FR" to "france",
        "DE" to "germany", "GR" to "greece", "HU" to "hungary", "IS" to "iceland", "IE" to "ireland", "IL" to "israel",
        "IT" to "italy", "LV" to "latvia", "LT" to "lithuania", "LU" to "luxembourg", "MT" to "malta", "MD" to "moldova",
        "ME" to "montenegro", "NL" to "netherlands", "NO" to "norway", "PL" to "poland", "PT" to "portugal",
        "MK" to "republic-of-north-macedonia", "RO" to "romania", "RS" to "serbia", "SK" to "slovakia", "SI" to "slovenia",
        "ES" to "spain", "SE" to "sweden", "CH" to "switzerland", "UA" to "ukraine", "GB" to "united-kingdom",
    )

    private val languages = mapOf(
        "AT" to "de", "DE" to "de", "CH" to "de", "LU" to "fr", "FR" to "fr", "BE" to "nl", "NL" to "nl",
        "ES" to "es", "PT" to "pt", "GB" to "en", "IE" to "en", "MT" to "en", "PL" to "pl", "CZ" to "cs",
        "SK" to "sk", "SI" to "sl", "HR" to "hr", "BA" to "bs", "RS" to "sr", "ME" to "sr", "HU" to "hu",
        "RO" to "ro", "MD" to "ro", "BG" to "bg", "GR" to "el", "CY" to "el", "SE" to "sv", "NO" to "nb",
        "DK" to "da", "FI" to "fi", "EE" to "et", "LV" to "lv", "LT" to "lt", "IS" to "is", "MK" to "mk",
        "UA" to "uk", "IL" to "he", "IT" to "it",
    )

    fun slug(countryCode: String?): String? = countryCode?.uppercase()?.let { slugs[it] }
    fun language(countryCode: String?): String = countryCode?.uppercase()?.let { languages[it] } ?: "en"
}
/** Un'allerta come arriva dal feed, prima di associarla a una città. */
data class RegionalAlert(
    val areas: List<String>,
    val level: AlertLevel,
    val hazard: HazardType,
    val onset: OffsetDateTime,
    val expires: OffsetDateTime,
    val link: String?,
)

// ---------------- DTO (solo i campi che servono) ----------------

@Serializable data class MaFeedDto(val warnings: List<MaWarningDto> = emptyList())
@Serializable data class MaWarningDto(val alert: MaAlertDto)
@Serializable data class MaAlertDto(
    val msgType: String? = null,
    val status: String? = null,
    val info: List<MaInfoDto> = emptyList(),
)
@Serializable data class MaInfoDto(
    val language: String? = null,
    val onset: String? = null,
    val effective: String? = null,
    val expires: String? = null,
    val web: String? = null,
    val area: List<MaAreaDto> = emptyList(),
    val parameter: List<MaParamDto> = emptyList(),
)
@Serializable data class MaAreaDto(val areaDesc: String = "")
@Serializable data class MaParamDto(val valueName: String = "", val value: String = "")

// ---------------- Lettura del feed ----------------

object MeteoAlarmParser {

    fun parse(feed: MaFeedDto): List<RegionalAlert> = feed.warnings.mapNotNull { w ->
        val a = w.alert
        if (a.msgType.equals("Cancel", ignoreCase = true)) return@mapNotNull null
        if (a.status != null && !a.status.equals("Actual", ignoreCase = true)) return@mapNotNull null
        // Livello, tipo e orari sono uguali in tutte le lingue: basta la prima "info".
        val info = a.info.firstOrNull() ?: return@mapNotNull null
        val params = info.parameter.associate { it.valueName to it.value }
        val level = when (leadingNumber(params["awareness_level"])) {
            2 -> AlertLevel.YELLOW
            3 -> AlertLevel.ORANGE
            4 -> AlertLevel.RED
            else -> return@mapNotNull null // verde o sconosciuto: niente da segnalare
        }
        val onset = (info.onset ?: info.effective)?.let(::parseTime) ?: return@mapNotNull null
        val expires = info.expires?.let(::parseTime) ?: return@mapNotNull null
        RegionalAlert(
            areas = info.area.map { it.areaDesc },
            level = level,
            hazard = hazardOf(leadingNumber(params["awareness_type"])),
            onset = onset,
            expires = expires,
            link = info.web,
        )
    }

    private fun leadingNumber(v: String?): Int? = v?.substringBefore(';')?.trim()?.toIntOrNull()

    private fun parseTime(s: String): OffsetDateTime? = runCatching { OffsetDateTime.parse(s) }.getOrNull()

    /** Codici "awareness_type" di MeteoAlarm. */
    fun hazardOf(code: Int?): HazardType = when (code) {
        1 -> HazardType.WIND
        2 -> HazardType.SNOW_ICE
        3 -> HazardType.THUNDERSTORM
        4 -> HazardType.FOG
        5 -> HazardType.HIGH_TEMPERATURE
        6 -> HazardType.LOW_TEMPERATURE
        7 -> HazardType.COASTAL
        8 -> HazardType.FOREST_FIRE
        9 -> HazardType.AVALANCHE
        10 -> HazardType.RAIN
        12 -> HazardType.FLOOD
        13 -> HazardType.RAIN_FLOOD
        else -> HazardType.OTHER
    }
}

// ---------------- Associazione città → allerte ----------------

/** Dove si trova un luogo, con i nomi utili per riconoscerlo nelle aree di MeteoAlarm. */
data class AlertPlace(
    val region: String?,
    val countryCode: String?,
    val country: String? = null,
    /** Comune e province/contee, anche nella lingua del posto (es. "Stadt München", "Département de Paris"). */
    val names: List<String> = emptyList(),
    /** Regioni/stati (es. "Bayern", "England"): valgono solo se l'area ha esattamente quel nome. */
    val broadNames: List<String> = emptyList(),
)

object AlertMatcher {

    /** Allerte attive oggi o domani per il luogo indicato. */
    fun alertsFor(place: AlertPlace, all: List<RegionalAlert>, now: ZonedDateTime): List<WeatherAlert> {
        val isItaly = place.countryCode.equals("IT", ignoreCase = true) ||
            (place.countryCode == null && (place.country.equals("Italia", true) || place.country.equals("Italy", true)))
        val matching: (RegionalAlert) -> Boolean = if (isItaly) {
            if (place.region.isNullOrBlank()) return emptyList()
            val names = RegionNames.equivalents(place.region);
            { a -> a.areas.any { RegionNames.normalize(it) in names } }
        } else {
            val exact = AreaMatch.candidates(listOfNotNull(place.region) + place.broadNames + place.names)
            val contained = AreaMatch.candidates(place.names).filter { it.length >= 5 }.toSet()
            if (exact.isEmpty()) return emptyList();
            { a -> a.areas.any { AreaMatch.matches(it, exact, contained) } }
        }

        val startTomorrow = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
        val startDayAfter = startTomorrow.plusDays(1)

        return all.asSequence()
            .filter(matching)
            .filter { it.expires.toZonedDateTime().isAfter(now) }
            .mapNotNull { a ->
                val onset = a.onset.atZoneSameInstant(now.zone)
                val expires = a.expires.atZoneSameInstant(now.zone)
                when {
                    onset.isBefore(startTomorrow) -> WeatherAlert(a.level, a.hazard, onset, expires, today = true, link = a.link)
                    onset.isBefore(startDayAfter) -> WeatherAlert(a.level, a.hazard, onset, expires, today = false, link = a.link)
                    else -> null // più in là di domani: non serve nella panoramica del giorno
                }
            }
            .distinctBy { listOf(it.level, it.hazard, it.start, it.end) }
            .sortedWith(compareByDescending<WeatherAlert> { it.level }.thenBy { it.start })
            .toList()
    }

    /**
     * Le allerte di [alertsFor] rilette all'ora [now], per l'app aperta tra un aggiornamento del meteo e l'altro: via
     * quelle finite, e quelle «di domani» passano a oggi dopo mezzanotte. Prima restavano come al download, e
     * un'allerta finita si vedeva in 'Oggi' fino al meteo nuovo (revisione, punto 116).
     */
    fun current(alerts: List<WeatherAlert>, now: ZonedDateTime): List<WeatherAlert> {
        val startTomorrow = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
        return alerts.filter { it.end.isAfter(now) }.map { a ->
            val today = a.start.isBefore(startTomorrow)
            if (today == a.today) a else a.copy(today = today)
        }
    }
}

/**
 * Riconoscimento "al meglio" delle aree fuori dall'Italia: ogni paese le chiama a modo suo
 * (dipartimenti francesi, "Kreis X" tedeschi, regioni britanniche unite da "|"...).
 * Un'area corrisponde se, tolte le parole amministrative, è uguale a uno dei nomi del luogo,
 * oppure contiene come parole intere il comune o la provincia (almeno 5 lettere; mai la regione,
 * che comparirebbe in troppe aree: "London & South East England" non vale per tutta l'Inghilterra).
 */
object AreaMatch {

    private val prefixes = listOf(
        "kreisfreie stadt", "landkreis", "hansestadt", "kreis", "stadt", "regierungsbezirk", "bezirk",
        "departement de la", "departement de l", "departement des", "departement du", "departement de", "departement d", "departement",
        "provincia de", "provincia di", "provincia", "province of", "province de", "province", "region de", "region",
        "county of", "county", "city of", "comunidad de", "comunidad", "canton de", "canton", "kanton",
        "gemeente", "municipality of", "municipality", "district of", "district", "metropolitan city of",
    )
    private val suffixes = listOf("county", "district", "municipality", "kraj", "region", "province")

    fun clean(name: String): String {
        var n = RegionNames.normalize(name)
        prefixes.firstOrNull { n.startsWith("$it ") }?.let { n = n.removePrefix("$it ").trim() }
        suffixes.firstOrNull { n.endsWith(" $it") }?.let { n = n.removeSuffix(" $it").trim() }
        return n
    }

    fun candidates(names: List<String>): Set<String> =
        names.filter { it.isNotBlank() }.map(::clean).filter { it.length >= 2 }.toSet()

    fun matches(area: String, exact: Set<String>, contained: Set<String>): Boolean =
        area.split('|', ';', '(', ')', ',', '/').map(::clean).filter { it.isNotEmpty() }.any { part ->
            part in exact || contained.any { c -> " $part ".contains(" $c ") }
        }
}
/** Nomi delle regioni italiane nelle varianti usate da MeteoAlarm, Open-Meteo e Android (it/en/de). */
object RegionNames {

    private val groups: List<Set<String>> = listOf(
        setOf("abruzzo"),
        setOf("basilicata"),
        setOf("calabria"),
        setOf("campania"),
        setOf("emilia romagna", "emilia e romagna"),
        setOf("friuli venezia giulia"),
        setOf("lazio", "latium"),
        setOf("liguria"),
        setOf("lombardia", "lombardy", "lombardei"),
        setOf("marche", "the marches"),
        setOf("molise"),
        setOf("piemonte", "piedmont"),
        setOf("puglia", "apulia"),
        setOf("sardegna", "sardinia"),
        setOf("sicilia", "sicily"),
        setOf("toscana", "tuscany"),
        setOf(
            "trentino alto adige", "trentino alto adige sudtirol", "trentino sudtirol", "trentino south tyrol",
            "trentino", "alto adige", "sudtirol", "south tyrol",
            "provincia autonoma di trento", "provincia autonoma di bolzano",
            "autonomous province of trento", "autonomous province of bolzano",
        ),
        setOf("umbria"),
        setOf("valle d aosta", "aosta valley", "vallee d aoste", "valle d aosta vallee d aoste"),
        setOf("veneto", "venetia"),
    )

    private val marks = Regex("\\p{M}+")
    private val separators = Regex("[^\\p{L}\\p{N}]+")

    fun normalize(name: String): String =
        Normalizer.normalize(name, Normalizer.Form.NFD)
            .replace(marks, "")
            .lowercase()
            .replace(separators, " ")
            .trim()

    fun equivalents(region: String): Set<String> {
        val n = normalize(region)
        return groups.firstOrNull { n in it } ?: setOf(n)
    }
}
