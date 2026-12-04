package it.daybriefing.app.data.news

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream

/**
 * Una voce Piper scaricata (voci naturali, 26/11/2026) letta dal suo `.onnx.json`: quello che serve al motore
 * sherpa-onnx per usarla senza espeak-ng.
 *
 * - [tokens]: l'elenco dei simboli («simbolo id», una riga per simbolo, a capo LF). Le voci nuove (Piper 1.5) hanno
 *   anche gruppi di vocali scritti come un simbolo solo («aʊ» di «auto»): sherpa vuole un carattere per simbolo, quindi
 *   vanno su codici privati (U+E000…U+E004) e [codepoints] li scrive allo stesso modo.
 * - i dati da aggiungere dentro il modello ([metadata]), che sherpa legge per capire che è una voce Piper.
 */
data class PiperVoice(
    val tokens: String,
    val sampleRate: Int,
    val speakers: Int,
    /** Nome inglese della lingua («Italian»), come lo scrive il file della voce. */
    val language: String,
    /** Voce di espeak con cui la voce è stata addestrata («it», «en-gb-x-rp»). */
    val espeakVoice: String,
    val noiseScale: Float,
    val noiseW: Float,
    val lengthScale: Float,
)

object PiperVoiceFiles {
    /** Gruppi di vocali delle voci Piper 1.5, nell'ordine dei codici privati (lo stesso della prova tecnica). */
    val CLUSTERS = listOf("aɪ", "aʊ", "eɪ", "oʊ", "ɔɪ")
    private const val FIRST_PRIVATE = 0xE000

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(voiceJson: String): PiperVoice {
        val root = json.parseToJsonElement(voiceJson).jsonObject
        val map = root.getValue("phoneme_id_map").jsonObject
        val inference = root["inference"]?.jsonObject
        return PiperVoice(
            tokens = tokens(map.mapValues { it.value.jsonArray.first().jsonPrimitive.int }),
            sampleRate = root.getValue("audio").jsonObject.getValue("sample_rate").jsonPrimitive.int,
            speakers = root["num_speakers"]?.jsonPrimitive?.int ?: 1,
            language = root["language"]?.jsonObject?.get("name_english")?.jsonPrimitive?.content.orEmpty(),
            espeakVoice = root["espeak"]?.jsonObject?.get("voice")?.jsonPrimitive?.content.orEmpty(),
            noiseScale = inference.number("noise_scale", 0.667f),
            noiseW = inference.number("noise_w", 0.8f),
            lengthScale = inference.number("length_scale", 1f),
        )
    }

    private fun JsonObject?.number(key: String, default: Float) = this?.get(key)?.jsonPrimitive?.float ?: default

    /** «simbolo id» per riga, in ordine di id; i gruppi di vocali sui codici privati, gli altri simboli lunghi si saltano. */
    fun tokens(phonemeIdMap: Map<String, Int>): String = buildString {
        for ((symbol, id) in phonemeIdMap.entries.sortedBy { it.value }) {
            val written = when {
                symbol.codePointCount(0, symbol.length) == 1 -> symbol
                symbol in CLUSTERS -> String(Character.toChars(FIRST_PRIVATE + CLUSTERS.indexOf(symbol)))
                else -> continue
            }
            append(written).append(' ').append(id).append('\n')
        }
    }

    /** I simboli (codici dei caratteri) dell'elenco [tokens]. */
    fun knownSymbols(tokens: String): Set<Int> =
        tokens.split('\n').filter { it.isNotEmpty() }.map { it.codePointAt(0) }.toSet()

    /**
     * I fonemi come li vuole il motore: un codice per simbolo, i gruppi di vocali uniti se la voce li conosce, i
     * simboli che la voce non conosce tolti.
     */
    fun codepoints(phonemes: String, known: Set<Int>): IntArray {
        val cps = phonemes.codePoints().toArray()
        val out = ArrayList<Int>(cps.size)
        var i = 0
        while (i < cps.size) {
            if (i + 1 < cps.size) {
                val pair = String(cps, i, 2)
                val c = CLUSTERS.indexOf(pair)
                if (c >= 0 && FIRST_PRIVATE + c in known) {
                    out += FIRST_PRIVATE + c
                    i += 2
                    continue
                }
            }
            if (cps[i] in known) out += cps[i]
            i++
        }
        return out.toIntArray()
    }

    /**
     * Dati da aggiungere in coda al modello `.onnx` (campo `metadata_props` del formato ONNX, che si può ripetere: in
     * coda vale come scritto dentro). Senza, sherpa-onnx non riconosce la voce.
     */
    fun metadata(voice: PiperVoice): ByteArray {
        val entries = listOf(
            "model_type" to "vits",
            "comment" to "piper",
            "language" to voice.language,
            "voice" to voice.espeakVoice,
            "has_espeak" to "1",
            "n_speakers" to voice.speakers.toString(),
            "sample_rate" to voice.sampleRate.toString(),
        )
        val out = ByteArrayOutputStream()
        for ((key, value) in entries) {
            val entry = ByteArrayOutputStream()
            entry.field(1, key.toByteArray())
            entry.field(2, value.toByteArray())
            out.field(METADATA_PROPS, entry.toByteArray())
        }
        return out.toByteArray()
    }

    /** Numero del campo `metadata_props` di `ModelProto` nel formato ONNX. */
    private const val METADATA_PROPS = 14

    private fun ByteArrayOutputStream.field(number: Int, bytes: ByteArray) {
        varint(number shl 3 or 2)
        varint(bytes.size)
        write(bytes)
    }

    private fun ByteArrayOutputStream.varint(value: Int) {
        var v = value
        while (v >= 0x80) {
            write(v and 0x7F or 0x80)
            v = v ushr 7
        }
        write(v)
    }
}
