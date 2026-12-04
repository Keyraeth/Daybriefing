package it.daybriefing.app.data.weather

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.data.search.Search
import it.daybriefing.app.model.SavedCity
import it.daybriefing.app.model.WeatherKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Il meteo previsto dove e quando c'è un impegno del calendario del telefono. */
data class EventWeather(
    val title: String,
    val start: LocalDateTime,
    val allDay: Boolean,
    val place: String,
    val kind: WeatherKind,
    val night: Boolean,
    val temp: Int,
    val rainChance: Int,
)

/** Dal luogo scritto nell'evento ai nomi di città da cercare (solo quelli: l'indirizzo non esce dal telefono). */
object EventPlaces {
    private val streetWords = Regex(
        """^(via|viale|v\.le|piazza|p\.za|piazzale|corso|c\.so|largo|vicolo|strada|str\.|località|loc\.|frazione|fraz\.|""" +
            """street|st\.?|road|rd\.?|avenue|ave\.?|boulevard|blvd|lane|rue|avenida|calle|platz|straße|strasse|weg|gasse)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val countries = setOf(
        "italia", "italy", "italien", "france", "francia", "deutschland", "germany", "germania", "espana", "spain", "spagna",
        "svizzera", "switzerland", "schweiz", "suisse", "austria", "osterreich", "united kingdom", "uk", "regno unito", "usa",
        "united states", "stati uniti", "portugal", "portogallo", "nederland", "netherlands", "olanda", "belgio", "belgium",
    )

    /** Parole di luoghi generici (non città): con queste non si cerca nulla, per non trovare paesi omonimi. */
    private val generic = setOf(
        "casa", "home", "ufficio", "office", "lavoro", "work", "palestra", "gym", "scuola", "school", "studio", "ospedale",
        "hospital", "online", "zoom", "teams", "meet", "skype", "call", "telefono", "phone", "ristorante", "restaurant", "bar",
        "cinema", "teatro", "theatre", "sala", "aula", "room", "riunione", "meeting", "stanza", "piano", "floor", "edificio", "building",
    )

    private val shortNumber = Regex("""(^|\D)\d{1,3}(\D|$)""")
    private val postCode = Regex("""\d{4,6}""")
    private val numbers = Regex("""\b\d[\d\s/-]*\b""")
    private val province = Regex("""\b[A-Z]{2}\b""")
    private val spaces = Regex("""\s+""")

    /** "Via Roma 5, 40121 Bologna BO, Italia" → ["Bologna"]. Dall'ultima parte alla prima (la città di solito è in fondo). */
    fun candidates(location: String): List<String> =
        location.split(',', ';', '\n', '(', ')', '|', '·')
            // Un numero corto (stanza, piano, civico) indica un posto preciso, non una città: quella parte si salta.
            .filterNot { part -> shortNumber.containsMatchIn(part) && !postCode.containsMatchIn(part) }
            .map { part ->
                part.trim()
                    .replace(numbers, " ") // numeri civici e CAP
                    .replace(province, " ") // sigla della provincia (BO, MI)
                    .replace(spaces, " ").trim()
            }
            .filter {
                val n = Search.normalize(it)
                it.length >= 3 && !streetWords.containsMatchIn(it) && n !in countries && n.split(' ').first() !in generic
            }
            .reversed()
            .distinct()

    private fun parts(location: String) = location.split(',', ';', '\n', '(', ')', '|', '·').map { it.trim() }.filter { it.isNotEmpty() }

    /**
     * L'unico pezzo del luogo che si può cercare online: l'ultima parte di un luogo scritto come indirizzo, cioè
     * con più parti ("Via Roma 5, 40121 Bologna BO, Italia" → "Bologna"), saltando il paese. Un luogo di una parte
     * sola ("Dr. Rossi", "Clinica Villa Erbosa", ma anche "Bologna" scritto da solo) non si cerca online: vale solo
     * se coincide con una città salvata. Scelta dell'utente del 17/11/2026: prima, senza una città nel luogo, a
     * Open-Meteo arrivava il nome del posto, mentre l'app promette «solo il nome della città».
     */
    fun online(location: String): String? {
        val all = parts(location)
        if (all.size < 2) return null
        val last = all.indexOfLast { Search.normalize(it) !in countries }
        if (last < 1) return null
        return candidates(all[last]).firstOrNull()
    }
}

/**
 * Impegni delle prossime 48 ore con un luogo: si trova la città (prima tra quelle salvate, poi con la ricerca di
 * Open-Meteo, inviando solo il nome della città) e si prende il meteo di quell'ora. Si salta chi è vicino a casa.
 */
class EventWeatherRepository(
    private val context: Context,
    private val weather: WeatherRepository,
    private val client: OpenMeteoClient,
    private val store: DataStore<Preferences>,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val cacheKey = stringPreferencesKey("event_places_cache")

    @Serializable
    data class Spot(val lat: Double, val lon: Double, val name: String)

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    suspend fun upcoming(saved: List<SavedCity>, home: Pair<Double, Double>?, language: String): List<EventWeather> {
        if (!hasPermission()) return emptyList()
        val events = withContext(Dispatchers.IO) { readEvents() }
        if (events.isEmpty()) return emptyList()
        val cache = loadCache().toMutableMap()
        val out = mutableListOf<EventWeather>()
        for (e in events) {
            val spot = resolve(e.location, saved, cache, language) ?: continue
            if (home != null && distanceKm(home.first, home.second, spot.lat, spot.lon) < 20) continue
            val d = runLogged("Meteo di un impegno non scaricato") { weather.detailAt(spot.lat, spot.lon) }.getOrNull() ?: continue
            if (e.allDay) {
                val day = d.days.firstOrNull { it.date == e.start.toLocalDate() } ?: continue
                out += EventWeather(e.title, e.start, true, spot.name, day.kind, false, day.max, day.rainChance)
            } else {
                val hour = e.start.truncatedTo(ChronoUnit.HOURS)
                val h = d.hours.firstOrNull { it.time == hour } ?: d.hours.firstOrNull() ?: continue
                out += EventWeather(e.title, e.start, false, spot.name, h.kind, h.night, h.temp, h.rainChance)
            }
            if (out.size >= 5) break
        }
        saveCache(cache)
        return out
    }

    private data class PhoneEvent(val title: String, val location: String, val start: LocalDateTime, val allDay: Boolean)

    private fun readEvents(): List<PhoneEvent> {
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now)
            ContentUris.appendId(it, now + 48 * 3_600_000L)
        }.build()
        val cols = arrayOf(
            CalendarContract.Instances.TITLE, CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.VISIBLE,
        )
        val out = mutableListOf<PhoneEvent>()
        runLogged("Impegni del calendario non letti") {
            context.contentResolver.query(uri, cols, null, null, CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
                while (c.moveToNext() && out.size < 30) {
                    val location = c.getString(1)?.trim().orEmpty()
                    if (location.isEmpty() || c.getInt(4) == 0) continue
                    val allDay = c.getInt(3) == 1
                    // Gli eventi "tutto il giorno" sono salvati in UTC.
                    val zone = if (allDay) ZoneId.of("UTC") else ZoneId.systemDefault()
                    val start = Instant.ofEpochMilli(c.getLong(2)).atZone(zone).toLocalDateTime()
                    out += PhoneEvent(c.getString(0).orEmpty(), location, start, allDay)
                }
            }
        }
        return out
    }

    private suspend fun resolve(location: String, saved: List<SavedCity>, cache: MutableMap<String, Spot?>, language: String): Spot? {
        val online = EventPlaces.online(location)?.let(Search::normalize)
        for (cand in EventPlaces.candidates(location)) {
            val key = Search.normalize(cand)
            saved.firstOrNull { Search.normalize(it.name) == key }?.let { return Spot(it.latitude, it.longitude, it.name) }
            // Online si cerca solo la città di un indirizzo: gli altri pezzi del luogo non escono dal telefono.
            if (key != online) continue
            if (cache.containsKey(key)) { cache[key]?.let { return it }; continue }
            // Si invia solo il nome della città; si accetta solo un risultato con lo stesso nome (niente "indovinelli").
            val search = runLogged("Luogo di un impegno non cercato") { client.searchCities(cand, language) }
            val found = search.getOrNull()
                ?.firstOrNull { Search.normalize(it.name) == key }
                ?.let { Spot(it.latitude, it.longitude, it.name) }
            // Si ricorda solo una risposta vera: con la ricerca fallita (senza rete) prima si salvava «nessun luogo» e
            // l'impegno restava senza meteo per sempre (revisione, punto 83). Così si riprova al giro dopo.
            if (search.isSuccess) cache[key] = found
            if (found != null) return found
        }
        return null
    }

    private val cacheSerializer = MapSerializer(String.serializer(), Spot.serializer().nullable)

    private suspend fun loadCache(): Map<String, Spot?> = store.data.first()[cacheKey]?.let {
        runCatching { json.decodeFromString(cacheSerializer, it) }.getOrNull()
    }.orEmpty()

    private suspend fun saveCache(map: Map<String, Spot?>) {
        // Al massimo 200 luoghi ricordati.
        val trimmed = map.entries.toList().takeLast(200).associate { it.key to it.value }
        store.edit { it[cacheKey] = json.encodeToString(cacheSerializer, trimmed) }
    }

    private fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a))
    }
}
