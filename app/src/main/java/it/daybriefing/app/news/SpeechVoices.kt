package it.daybriefing.app.news

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import it.daybriefing.app.R
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.data.settings.ReadingPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * Voce e velocità della lettura ad alta voce (Impostazioni › Lettura ad alta voce, tappa 3 del 25/11/2026; per tutti
 * dal 02/12/2026, prima solo Premium). [engine] e [name] null = «Voce del telefono»; [rate] null = velocità scelta nelle
 * impostazioni del telefono (come prima della tappa 3), 1 = velocità normale.
 */
data class SpeechVoice(val engine: String? = null, val name: String? = null, val rate: Float? = null) {
    companion object {
        /** La velocità del telefono resta finché non si tocca il cursore. */
        fun of(prefs: ReadingPrefs): SpeechVoice {
            val (engine, name) = SpeechVoices.parse(prefs.speechVoice) ?: (null to null)
            return SpeechVoice(engine, name, prefs.speechRate?.let { it / 100f })
        }
    }
}

/** Una voce di un motore vocale del telefono, con i dati che servono all'elenco (senza `Voice`, per i test). */
data class VoiceInfo(
    val engine: String,
    val engineLabel: String,
    val name: String,
    val locale: Locale,
    val quality: Int,
    /** Lavora senza internet (le voci online mandano il testo ai server di chi fa la voce: non si mostrano). */
    val offline: Boolean,
    /** Già scaricata sul telefono. */
    val installed: Boolean,
)

/** Una riga dell'elenco: «Voce [number]», con «più naturale» e il paese se servono. */
data class VoiceOption(val key: String, val number: Int, val natural: Boolean, val country: String?)

/** Le voci di un motore vocale (Google, Samsung, RHVoice…), con il nome del motore come titolo. */
data class VoiceGroup(val engine: String, val label: String, val voices: List<VoiceOption>)

object SpeechVoices {
    /** Qualità «alta» delle voci di Android (`Voice.QUALITY_HIGH`). */
    private const val QUALITY_HIGH = 400

    fun key(engine: String, name: String) = "$engine|$name"

    fun parse(key: String?): Pair<String, String>? {
        if (key == null || '|' !in key) return null
        val engine = key.substringBefore('|')
        val name = key.substringAfter('|')
        return if (engine.isBlank() || name.isBlank()) null else engine to name
    }

    /**
     * Lingua della voce: quella del testo letto ([textLanguage], la lingua dei testi dell'app), con il paese del
     * telefono se la lingua è la stessa. Prima era la lingua del telefono: su un telefono in tedesco il riepilogo in
     * inglese si leggeva con la voce tedesca (revisione, punto 110).
     */
    fun locale(textLanguage: String, phone: Locale): Locale =
        if (phone.language == textLanguage) phone else Locale(textLanguage)

    /**
     * Elenco delle voci da scegliere: solo quelle della lingua [language] già sul telefono e senza internet, per
     * motore, numerate in ordine di paese e di nome (così «Voce 1» resta la stessa). «Più naturale» solo se la voce è di qualità
     * alta e migliore di altre dell'elenco (se sono tutte uguali non dice niente); il paese solo se ce n'è più d'uno.
     */
    fun groups(voices: List<VoiceInfo>, language: String, display: Locale): List<VoiceGroup> {
        val usable = voices.filter { usable(it, language) }
        if (usable.isEmpty()) return emptyList()
        val lowest = usable.minOf { it.quality }
        val manyCountries = usable.map { it.locale.country }.distinct().size > 1
        return usable.groupBy { it.engine }
            .map { (engine, list) ->
                VoiceGroup(
                    engine = engine,
                    label = list.first().engineLabel,
                    voices = list.sortedWith(compareBy({ it.locale.country }, { it.name })).mapIndexed { i, v ->
                        VoiceOption(
                            key = key(v.engine, v.name),
                            number = i + 1,
                            natural = v.quality >= QUALITY_HIGH && v.quality > lowest,
                            country = if (manyCountries) v.locale.getDisplayCountry(display).ifBlank { null } else null,
                        )
                    },
                )
            }
            .sortedBy { it.label.lowercase() }
    }

    /**
     * Una voce si usa solo se è della lingua del testo, già scaricata e senza internet: la stessa regola per l'elenco
     * delle Impostazioni e per la lettura, così quello che si legge è quello che lo schermo dice scelto.
     */
    fun usable(voice: VoiceInfo, language: String) = voice.offline && voice.installed && voice.locale.language == language

    /** Lingua dei testi dell'app («it» o «en»): è la lingua del riepilogo e dell'elenco delle voci. */
    fun textLanguage(context: Context): String = context.getString(R.string.speech_language)

    /** Velocità scelta nelle impostazioni del telefono (Sintesi vocale › Velocità), 1 = normale. */
    fun phoneRate(context: Context): Float =
        Settings.Secure.getInt(context.contentResolver, Settings.Secure.TTS_DEFAULT_RATE, 100) / 100f
}

/**
 * Voci dei motori vocali del telefono e prova d'ascolto, per le Impostazioni. Tiene acceso un motore per volta;
 * [close] lo spegne (quando le Impostazioni si chiudono). Va usato dal thread principale.
 */
class VoiceCatalog(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsEngine: String? = null
    /** Elenco e prova usano lo stesso motore: una cosa per volta (una prova toccata mentre l'elenco carica aspetta). */
    private val busy = Mutex()

    /** Tutte le voci di tutti i motori installati (anche quelle da scartare: le filtra [SpeechVoices.groups]). */
    suspend fun load(): List<VoiceInfo> = busy.withLock {
        val engines = open(null)?.engines.orEmpty()
        engines.flatMap { info ->
            val t = open(info.name) ?: return@flatMap emptyList()
            // Chiede le voci all'app del motore (possono essere centinaia): fuori dal thread principale.
            withContext(Dispatchers.IO) {
                runLogged("Voci di un motore vocale non lette", onlyType = true) { t.voices.orEmpty() }.getOrDefault(emptySet())
            }.map { it.toInfo(info.name, info.label) }
        }
    }

    /** Legge [text] con la voce [key] (null = voce del telefono) alla velocità [rate]. */
    suspend fun preview(key: String?, rate: Float, text: String, locale: Locale) = busy.withLock {
        val parsed = SpeechVoices.parse(key)
        val t = open(parsed?.first) ?: return@withLock
        t.stop()
        t.language = locale
        if (parsed != null) t.voices.orEmpty().firstOrNull { it.name == parsed.second }?.let { t.voice = it }
        t.setSpeechRate(rate)
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "preview")
        Unit
    }

    /** Ferma la prova in corso (ne parte un'altra, magari di una voce naturale). */
    fun stop() {
        tts?.stop()
    }

    fun close() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        ttsEngine = null
    }

    /** Il motore [engine] (null = quello del telefono) pronto, o null se non parte entro qualche secondo. */
    private suspend fun open(engine: String?): TextToSpeech? {
        val current = tts
        if (current != null && ttsEngine == engine) return current
        close()
        val done = CompletableDeferred<Boolean>()
        val created = TextToSpeech(context.applicationContext, { status -> main.post { done.complete(status == TextToSpeech.SUCCESS) } }, engine)
        val ok = try {
            withTimeoutOrNull(5_000) { done.await() } ?: false
        } catch (e: CancellationException) {
            // Impostazioni chiuse mentre il motore partiva: lo si spegne.
            created.shutdown()
            throw e
        }
        if (!ok) {
            created.shutdown()
            return null
        }
        tts = created
        ttsEngine = engine
        return created
    }
}

internal fun Voice.toInfo(engine: String, label: String) = VoiceInfo(
    engine = engine,
    engineLabel = label,
    name = name,
    locale = locale,
    quality = quality,
    offline = !isNetworkConnectionRequired,
    installed = TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in features.orEmpty(),
)
