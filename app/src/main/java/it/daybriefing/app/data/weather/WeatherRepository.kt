package it.daybriefing.app.data.weather

import it.daybriefing.app.data.Failures
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.data.alerts.AlertMatcher
import it.daybriefing.app.data.alerts.AlertPlace
import it.daybriefing.app.data.alerts.MeteoAlarmCountries
import it.daybriefing.app.data.alerts.MeteoAlarmClient
import it.daybriefing.app.data.alerts.RegionalAlert
import it.daybriefing.app.data.location.LocationProvider
import it.daybriefing.app.data.settings.LastGps
import it.daybriefing.app.data.settings.SettingsRepository
import it.daybriefing.app.model.CityWeather
import it.daybriefing.app.model.SavedCity
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.ConcurrentHashMap

data class WeatherLoadResult(
    val cities: List<CityWeather>,
    /** Almeno una richiesta è fallita (rete assente, server non raggiungibile...). */
    val hadErrors: Boolean,
    /** Almeno una città mostra l'ultimo meteo salvato sul telefono (non aggiornato). */
    val stale: Boolean = false,
)

class WeatherRepository(
    private val client: OpenMeteoClient,
    private val alerts: MeteoAlarmClient,
    private val location: LocationProvider,
    private val settings: SettingsRepository,
    /** Ultimo meteo scaricato, per mostrarlo senza connessione. */
    private val disk: WeatherDisk? = null,
) {

    /** Una città con il suo meteo e dove si trova, per associarle le allerte; [stale] = meteo salvato, non aggiornato. */
    private data class Located(val weather: CityWeather, val place: AlertPlace, val stale: Boolean = false)

    /** Scarica con [load]; se non riesce usa l'ultima copia salvata ([disk]). */
    private suspend fun <T> withSaved(name: String, serializer: KSerializer<T>, load: suspend () -> T): Pair<T, Boolean> =
        disk?.orSaved(name, serializer, load) ?: (load() to false)

    /** Nomi locali delle città salvate (id Open-Meteo → nomi), per non richiederli a ogni aggiornamento. */
    private val localNamesCache = ConcurrentHashMap<Long, Pair<List<String>, String?>>()

    /**
     * Scarica in parallelo: meteo della posizione attuale (se attiva), meteo delle città salvate
     * e allerte MeteoAlarm dei paesi coinvolti. Se le allerte non arrivano, il meteo si mostra comunque.
     */
    suspend fun load(
        saved: List<SavedCity>,
        useGps: Boolean,
        inBackground: Boolean = false,
        /** Città già arrivate (nell'ordine finale, senza allerte), man mano che arrivano: si mostrano subito. */
        onProgress: (List<CityWeather>) -> Unit = {},
    ): WeatherLoadResult = coroutineScope {
        val gps = if (useGps) async { runCatching { if (inBackground) loadLastGps() else loadGps() } } else null
        val others = saved.map { city -> async { runCatching { loadCity(city) } } }
        val all = listOfNotNull(gps) + others
        // La posizione attuale può tardare (GPS): intanto si mostrano le città salvate già pronte.
        val ready = arrayOfNulls<CityWeather>(all.size)
        all.forEachIndexed { i, job ->
            launch {
                val w = job.await().getOrNull()?.weather ?: return@launch
                val snapshot = synchronized(ready) {
                    ready[i] = w
                    ready.filterNotNull()
                }
                onProgress(snapshot)
            }
        }
        val done = all.awaitAll()
        done.mapNotNull { it.exceptionOrNull() }.forEach { Failures.log("Meteo non scaricato", it) }
        val located = done.mapNotNull { it.getOrNull() }

        // Un feed per ogni paese presente (in parallelo, con cache).
        val countries = located.mapNotNull { it.place.countryCode?.uppercase() }.toSet()
        val regional: Map<String, List<RegionalAlert>> = countries.map { cc ->
            async {
                cc to runLogged("Allerte $cc non scaricate") { alerts.forCountry(cc) }
                    .getOrDefault(emptyList())
            }
        }.awaitAll().toMap()

        val now = ZonedDateTime.now()
        WeatherLoadResult(
            cities = located.map { l ->
                val list = regional[l.place.countryCode?.uppercase()].orEmpty()
                l.weather.copy(alerts = AlertMatcher.alertsFor(l.place, list, now))
            },
            hadErrors = done.any { it.isFailure } || located.any { it.stale },
            stale = located.any { it.stale },
        )
    }

    private suspend fun loadCity(city: SavedCity): Located = coroutineScope {
        val forecast = async { withSaved("forecast-city-${city.id}", ForecastDto.serializer()) { client.forecast(city.latitude, city.longitude) } }
        val cc = city.countryCode
        // Fuori dall'Italia servono i nomi locali; se non arrivano si prova con quelli che abbiamo.
        val local = if (cc != null && !cc.equals("IT", true) && MeteoAlarmCountries.slug(cc) != null) {
            localNamesCache[city.id] ?: runCatching { client.localNames(city.id, MeteoAlarmCountries.language(cc)) }
                .getOrNull()?.also { localNamesCache[city.id] = it }
        } else {
            null
        }
        val (dto, stale) = forecast.await()
        Located(
            weather = ForecastMapper.toCityWeather(id = "city-${city.id}", name = city.name, isGps = false, dto = dto),
            place = AlertPlace(
                region = city.region,
                countryCode = cc,
                country = city.country,
                names = (listOfNotNull(city.name, city.admin2) + local?.first.orEmpty()).distinct(),
                broadNames = listOfNotNull(local?.second),
            ),
            stale = stale,
        )
    }

    private suspend fun loadGps(): Located? {
        val loc = location.current() ?: return null
        // Senza connessione il nome del luogo non arriva: si tiene l'ultimo noto.
        val place = location.place(loc.latitude, loc.longitude) ?: settings.lastGps()?.let { g ->
            return gpsLocated(loc.latitude, loc.longitude, g.name, AlertPlace(g.region, g.countryCode, null, g.areaNames.ifEmpty { listOfNotNull(g.name) }, g.broadNames))
        }
        val areaNames = place?.areaNames.orEmpty()
        val broadNames = place?.broadNames.orEmpty()
        // Ricordata per il riepilogo del mattino, che gira in background senza chiedere la posizione.
        settings.saveLastGps(
            LastGps(loc.latitude, loc.longitude, place?.name, place?.region, place?.countryCode, areaNames = areaNames, broadNames = broadNames),
        )
        return gpsLocated(loc.latitude, loc.longitude, place?.name, AlertPlace(place?.region, place?.countryCode, null, areaNames, broadNames))
    }

    /** In background: ultima posizione nota, senza accedere al GPS. */
    private suspend fun loadLastGps(): Located? {
        val g = settings.lastGps() ?: return null
        return gpsLocated(
            g.latitude, g.longitude, g.name,
            AlertPlace(g.region, g.countryCode, null, g.areaNames.ifEmpty { listOfNotNull(g.name) }, g.broadNames),
        )
    }

    private suspend fun gpsLocated(lat: Double, lon: Double, name: String?, place: AlertPlace): Located {
        val (dto, stale) = withSaved("forecast-$GPS_ID", ForecastDto.serializer()) { client.forecast(lat, lon) }
        return Located(
            weather = ForecastMapper.toCityWeather(id = GPS_ID, name = name.orEmpty(), isGps = true, dto = dto),
            place = place,
            stale = stale,
        )
    }

    /**
     * Meteo dettagliato di una città già mostrata (id "city-N" o la posizione attuale).
     * La posizione attuale usa l'ultimo punto noto: aprire la scheda non accende il GPS.
     */
    suspend fun detail(cityId: String, saved: List<SavedCity>): WeatherDetail {
        val (lat, lon) = coordsOf(cityId, saved)
        return DetailMapper.map(withSaved("detail-$cityId", DetailDto.serializer()) { client.detail(lat, lon) }.first)
    }

    /** Qualità dell'aria e pollini di una città già mostrata (stesse regole del meteo dettagliato). */
    suspend fun airQuality(cityId: String, saved: List<SavedCity>): AirQuality {
        val (lat, lon) = coordsOf(cityId, saved)
        return AirMapper.map(withSaved("air-$cityId", AirDto.serializer()) { client.airQuality(lat, lon) }.first, LocalDate.now())
    }

    /** Prima città (posizione attuale se attiva, altrimenti la prima salvata): per avvisi e pollini in background. */
    suspend fun firstPlace(saved: List<SavedCity>, useGps: Boolean): Triple<Double, Double, String>? {
        if (useGps) settings.lastGps()?.let { g -> return Triple(g.latitude, g.longitude, g.name.orEmpty()) }
        return saved.firstOrNull()?.let { c -> Triple(c.latitude, c.longitude, c.name) }
    }

    suspend fun airQualityAt(lat: Double, lon: Double): AirQuality = AirMapper.map(client.airQuality(lat, lon), LocalDate.now())

    suspend fun rainSoonAt(lat: Double, lon: Double): Int? = RainSoon.minutesToRain(client.rainSoon(lat, lon))

    suspend fun detailAt(lat: Double, lon: Double): WeatherDetail = DetailMapper.map(client.detail(lat, lon))

    private suspend fun coordsOf(cityId: String, saved: List<SavedCity>): Pair<Double, Double> =
        if (cityId == GPS_ID) {
            val g = settings.lastGps() ?: error("no location")
            g.latitude to g.longitude
        } else {
            val c = saved.firstOrNull { "city-${it.id}" == cityId } ?: error("unknown city")
            c.latitude to c.longitude
        }

    suspend fun searchCities(query: String, language: String): List<SavedCity> =
        client.searchCities(query, language)

    companion object {
        const val GPS_ID = "gps"
    }
}
