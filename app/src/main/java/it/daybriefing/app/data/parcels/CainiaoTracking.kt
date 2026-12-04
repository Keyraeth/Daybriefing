package it.daybriefing.app.data.parcels

import it.daybriefing.app.data.runLogged
import it.daybriefing.app.data.BROWSER_UA
import it.daybriefing.app.data.bodyText
import it.daybriefing.app.data.httpGet
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Cainiao (spedizioni AliExpress): si leggono i dati che la sua pagina di tracciamento carica (`detail.json`), dal
 * telefono. Più affidabile della pagina disegnata e senza browser invisibile (va anche sui telefoni vecchi).
 * I numeri AliExpress sono spesso solo cifre e somigliano a quelli dei corrieri locali: per questo si prova Cainiao
 * anche quando il corriere scelto non trova la spedizione ([ParcelRepository.refresh]).
 */
object CainiaoTracking {
    private val json = Json { ignoreUnknownKeys = true }

    /** Numeri che vale la pena provare su Cainiao: abbastanza lunghi da non essere codici qualsiasi. */
    fun worthTrying(number: String): Boolean = number.length >= 10

    suspend fun read(number: String): TrackRead? = runLogged("Spedizione Cainiao non letta") {
        val lang = Locale.getDefault().toLanguageTag()
        val url = "https://global.cainiao.com/global/detail.json?mailNos=${URLEncoder.encode(number, "UTF-8")}&lang=$lang"
        httpGet(url, readTimeout = 12_000, headers = mapOf("User-Agent" to BROWSER_UA, "Accept" to "application/json")) {
            parse(it.bodyText().take(2_000_000))
        }
    }.getOrNull()

    /** Dal JSON di Cainiao ai passaggi (logica pura, provata nei test). Nessun passaggio = spedizione sconosciuta. */
    fun parse(body: String): TrackRead {
        val module = runCatching { json.parseToJsonElement(body).jsonObject["module"]?.jsonArray?.firstOrNull()?.jsonObject }.getOrNull()
        val details = module?.get("detailList")?.let { runCatching { it.jsonArray }.getOrNull() }.orEmpty()
        val events = details.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val local = o.str("standerdDesc")
            val english = o.str("desc")
            val text = (local ?: english)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            TrackEvent(at = instant(o), text = text, status = status(english, o.str("actionCode")))
        }.sortedByDescending { it.at ?: Long.MIN_VALUE }
        return TrackRead(found = events.isNotEmpty(), events = events, status = events.firstOrNull()?.status ?: ParcelStatus.UNKNOWN)
    }

    /**
     * Stato di un passaggio: dalla descrizione inglese (regolare), poi dal codice dell'azione. Non da quella tradotta:
     * in italiano Cainiao scrive "Consegnato dall'ufficio linehaul" per l'arrivo nel paese di destinazione.
     */
    private fun status(english: String?, action: String?): ParcelStatus {
        english?.let { s -> TrackingText.classify(s).takeIf { it != ParcelStatus.UNKNOWN }?.let { return it } }
        val a = action.orEmpty().uppercase()
        return when {
            "SIGN" in a || "DELIVERED" in a -> ParcelStatus.DELIVERED
            "FAIL" in a || "EXCEPTION" in a || "RETURN" in a -> ParcelStatus.PROBLEM
            a.startsWith("CW_") || "CREATE" in a -> ParcelStatus.INFO
            else -> ParcelStatus.TRANSIT
        }
    }

    /**
     * Momento del passaggio. Il campo `time` è calcolato come se tutto avvenisse in Cina (GMT+8), anche gli eventi in
     * Italia: si usa l'ora scritta (`timeStr`) con il suo fuso (`timeZone`, es. "GMT+1"), se ci sono.
     */
    private fun instant(o: JsonObject): Long? {
        val written = o.str("timeStr")
        val zone = o.str("timeZone")?.let { ZONE.matchEntire(it.trim()) }?.let { m ->
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toIntOrNull() ?: 0
            runCatching { ZoneOffset.ofHoursMinutes(h, if (h < 0 || m.groupValues[1].startsWith("-")) -min else min) }.getOrNull()
        }
        if (written != null && zone != null) {
            runCatching { LocalDateTime.parse(written.trim(), TIME_STR).toInstant(zone).toEpochMilli() }.getOrNull()?.let { return it }
        }
        return o["time"]?.jsonPrimitive?.longOrNull
    }

    private val ZONE = Regex("""GMT([+-]\d{1,2})(?::?(\d{2}))?""")
    private val TIME_STR = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    private fun JsonObject.str(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()
}
