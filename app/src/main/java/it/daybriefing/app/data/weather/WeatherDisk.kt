package it.daybriefing.app.data.weather

import it.daybriefing.app.data.runLogged
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Ultimo meteo scaricato per ogni luogo, salvato sul telefono: senza connessione si mostra quello
 * (con l'avviso che non è aggiornato) invece di niente. Un file per luogo e tipo di dato, sovrascritto a ogni download.
 */
class WeatherDisk(private val dir: File, private val json: Json) {

    /** Risultato di [load] (e lo salva) oppure, se fallisce, l'ultima copia salvata con `stale = true`. */
    suspend fun <T> orSaved(name: String, serializer: KSerializer<T>, load: suspend () -> T): Pair<T, Boolean> {
        val file = File(dir, "$name.json")
        val fresh = try {
            load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val saved = withContext(Dispatchers.IO) {
                runCatching { json.decodeFromString(serializer, file.readText()) }.getOrNull()
            } ?: throw e
            return saved to true
        }
        withContext(Dispatchers.IO) {
            runLogged("Meteo non salvato") { dir.mkdirs(); file.writeText(json.encodeToString(serializer, fresh)) }
        }
        return fresh to false
    }
}
