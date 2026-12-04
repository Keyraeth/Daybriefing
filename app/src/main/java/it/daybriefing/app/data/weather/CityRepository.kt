package it.daybriefing.app.data.weather

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import it.daybriefing.app.data.Failures
import it.daybriefing.app.model.SavedCity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray

/** Città salvate e uso della posizione: restano sul telefono (nessun account). */
class CityRepository(private val store: DataStore<Preferences>, private val json: Json) {

    private val citiesKey = stringPreferencesKey("weather_cities")
    private val gpsKey = booleanPreferencesKey("weather_use_gps")
    private val listSerializer = ListSerializer(SavedCity.serializer())

    val cities: Flow<List<SavedCity>> = store.data.map { prefs -> decode(json, prefs[citiesKey]).cities }.flowOn(Dispatchers.Default)

    val useGps: Flow<Boolean> = store.data.map { it[gpsKey] ?: false }

    suspend fun add(city: SavedCity) = editCities { list ->
        if (list.any { it.id == city.id }) list else list + city
    }

    suspend fun remove(id: Long) = editCities { list -> list.filterNot { it.id == id } }

    /** Usato dal ripristino del backup. */
    suspend fun replaceAll(list: List<SavedCity>, useGps: Boolean) {
        store.edit {
            it[citiesKey] = json.encodeToString(listSerializer, list)
            it[gpsKey] = useGps
        }
    }

    suspend fun setUseGps(enabled: Boolean) {
        store.edit { it[gpsKey] = enabled }
    }

    private suspend fun editCities(block: (List<SavedCity>) -> List<SavedCity>) {
        store.edit { prefs ->
            val read = decode(json, prefs[citiesKey])
            // Qui il testo si riscrive: quello che non si legge va perso, quindi resta scritto nel registro.
            if (read.broken) Failures.log("Città salvate in parte illeggibili, riscritte", IllegalStateException("weather_cities"))
            prefs[citiesKey] = json.encodeToString(listSerializer, block(read.cities))
        }
    }

    /** Città lette e se una parte del testo non si è potuta leggere. */
    internal class Read(val cities: List<SavedCity>, val broken: Boolean)

    companion object {
        /**
         * Legge le città una per una: una città rovinata si salta e le altre restano. Prima un errore in un punto
         * qualsiasi dava l'elenco vuoto, e la modifica dopo (aggiungere o togliere una città) lo riscriveva da vuoto
         * perdendo tutte le città (revisione, punto 84). Senza log: si legge a ogni cambio delle impostazioni.
         */
        internal fun decode(json: Json, text: String?): Read {
            if (text == null) return Read(emptyList(), false)
            val items = runCatching { json.parseToJsonElement(text).jsonArray }.getOrNull() ?: return Read(emptyList(), true)
            val cities = items.mapNotNull { runCatching { json.decodeFromJsonElement(SavedCity.serializer(), it) }.getOrNull() }
            return Read(cities, cities.size != items.size)
        }
    }
}
