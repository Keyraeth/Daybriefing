package it.daybriefing.app.news

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.data.news.EnglishPhonemes
import it.daybriefing.app.data.news.ItalianPhonemes
import it.daybriefing.app.data.news.NeuralText
import it.daybriefing.app.data.news.NeuralVoices
import it.daybriefing.app.data.news.PiperVoiceFiles
import it.daybriefing.app.data.news.PronunciationDictionary
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue

/**
 * Motore delle voci naturali (sherpa-onnx, tappa 5 della lettura ad alta voce, 26/11/2026). Tutto il lavoro del motore
 * (caricare la voce, generare l'audio, liberarla) passa da un solo thread, così due letture (la lettura e la prova
 * d'ascolto delle Impostazioni) non caricano due voci insieme. La voce resta in memoria solo finché qualcuno la usa
 * ([open]/[close]): finita la lettura si libera.
 *
 * Il testo diventa fonemi sul telefono ([ItalianPhonemes], [EnglishPhonemes]) e l'audio si genera sul telefono: il
 * testo non esce mai.
 */
internal object NeuralEngine {
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "Daybriefing-voci-naturali") }

    // Solo dal thread del motore.
    private var users = 0
    private var loadedId: String? = null
    private var tts: OfflineTts? = null
    private var known: Set<Int> = emptySet()
    private var dict: PronunciationDictionary? = null

    fun submit(task: () -> Unit) = executor.execute(task)

    fun open() = executor.execute { users++ }

    fun close() = executor.execute {
        users--
        if (users <= 0) {
            users = 0
            free()
        }
    }

    private fun free() {
        tts?.release()
        tts = null
        loadedId = null
        known = emptySet()
        dict = null
    }

    /** Audio di [text] con la voce [id]; null se il testo non ha niente da dire. Solo dal thread del motore. */
    fun generate(context: Context, id: String, text: String, speed: Float): GeneratedAudio? {
        val spec = NeuralVoices.of(id) ?: throw IOException("voice $id")
        val engine = load(context, id)
        val phonemes = when (spec.language) {
            "it" -> ItalianPhonemes.phonemes(text)
            else -> EnglishPhonemes.phonemes(text, dictionary(context))
        }
        val codepoints = PiperVoiceFiles.codepoints(phonemes, known)
        if (codepoints.isEmpty()) return null
        return engine.generateWithConfig("", GenerationConfig(speed = speed, phonemeCodepoints = arrayOf(codepoints)))
    }

    private fun load(context: Context, id: String): OfflineTts {
        val current = tts
        if (current != null && loadedId == id) return current
        free()
        val store = (context.applicationContext as DaybriefingApp).container.neuralVoices
        if (!store.isInstalled(id)) throw IOException("voice $id not installed")
        val voice = PiperVoiceFiles.parse(store.config(id).readText())
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = store.model(id).path,
                    tokens = store.tokens(id).path,
                    noiseScale = voice.noiseScale,
                    noiseScaleW = voice.noiseW,
                    lengthScale = voice.lengthScale,
                ),
                numThreads = 2,
            ),
        )
        val created = OfflineTts(assetManager = null, config = config)
        tts = created
        loadedId = id
        known = PiperVoiceFiles.knownSymbols(voice.tokens)
        return created
    }

    private fun dictionary(context: Context): PronunciationDictionary =
        dict ?: context.assets.open("speech/cmudict.txt").use { PronunciationDictionary.load(it) }.also { dict = it }
}

/**
 * Una lettura con una voce naturale, da [start] (indice di [pieces]) alla fine. Il motore genera due pezzi in
 * anticipo (`NeuralText`): il primo si sente appena pronto, gli altri si generano mentre suona il precedente.
 * L'audio va in un `AudioTrack` (stessi attributi audio del lettore), quindi la pausa ferma la voce a metà parola e
 * [resume] riprende esattamente da lì.
 *
 * I richiami del [listener] arrivano sul thread principale. Si usa dal thread principale; [release] alla fine.
 */
internal class NeuralReader(
    private val context: Context,
    private val voiceId: String,
    pieces: List<String>,
    start: Int,
    private val speed: Float,
    private val attributes: AudioAttributes,
    private val listener: Listener,
) {
    interface Listener {
        /** Comincia a suonare il pezzo [index] di `pieces`. */
        fun onPiece(index: Int) {}
        fun onDone()
        /** La voce non riesce a dire il pezzo [piece] di `pieces` (quelli prima sono stati detti tutti). */
        fun onError(piece: Int, error: Throwable)
    }

    private class Chunk(val piece: Int, val samples: FloatArray, val rate: Int)
    private class Failure(val piece: Int, val error: Throwable)
    private object End

    private val main = Handler(Looper.getMainLooper())
    private val chunks: List<Pair<Int, String>> =
        pieces.withIndex().drop(start.coerceAtLeast(0)).flatMap { (i, p) -> NeuralText.chunks(p).map { i to it } }
    private val queue = LinkedBlockingQueue<Any>()
    /** Prossimo pezzo da generare (solo dal thread del motore). */
    private var next = 0
    private var ended = false

    @Volatile private var cancelled = false
    @Volatile private var paused = false
    private val lock = Any()
    private var track: AudioTrack? = null
    private val player = Thread({ play() }, "Daybriefing-voce")
    private var started = false

    fun start() {
        if (started) return
        started = true
        NeuralEngine.open()
        repeat(AHEAD) { requestNext() }
        player.start()
    }

    fun pause() {
        paused = true
        synchronized(lock) { track?.pause() }
    }

    fun resume() {
        paused = false
        synchronized(lock) { if (!cancelled) track?.play() }
    }

    /** Ferma la voce e libera tutto (il motore si libera se nessun altro lo usa). */
    fun release() {
        if (cancelled) return
        cancelled = true
        synchronized(lock) {
            track?.let {
                it.pause()
                it.flush()
                // Sblocca la scrittura in corso.
                it.stop()
            }
        }
        player.interrupt()
        if (started) NeuralEngine.close()
    }

    private fun requestNext() = NeuralEngine.submit { produce() }

    /** Genera il prossimo pezzo con qualcosa da dire (thread del motore). */
    private fun produce() {
        while (!cancelled && !ended) {
            if (next >= chunks.size) {
                ended = true
                queue.put(End)
                return
            }
            val (piece, text) = chunks[next++]
            val audio = try {
                NeuralEngine.generate(context, voiceId, text, speed)
            } catch (e: Throwable) {
                ended = true
                queue.put(Failure(piece, e))
                return
            }
            if (audio != null && audio.samples.isNotEmpty()) {
                queue.put(Chunk(piece, audio.samples, audio.sampleRate))
                return
            }
        }
    }

    /** Thread della voce: scrive l'audio man mano che arriva. */
    private fun play() {
        var written = 0L
        // Pezzo che sta suonando: da lì riparte la voce del telefono se l'audio non riesce.
        var current = chunks.firstOrNull()?.first ?: 0
        var t: AudioTrack? = null
        try {
            while (!cancelled) {
                when (val item = queue.take()) {
                    is Failure -> {
                        // Prima si finisce di dire quello già pronto, poi si passa la mano.
                        if (t != null) drain(t, written)
                        fail(item.piece, item.error)
                        return
                    }
                    End -> {
                        if (t != null) drain(t, written)
                        if (!cancelled) main.post { if (!cancelled) listener.onDone() }
                        return
                    }
                    is Chunk -> {
                        current = item.piece
                        requestNext()
                        if (t == null) t = createTrack(item.rate) ?: return
                        main.post { if (!cancelled) listener.onPiece(item.piece) }
                        write(t, item.samples)
                        written += item.samples.size
                    }
                }
            }
        } catch (_: InterruptedException) {
            // Fermata.
        } catch (e: Throwable) {
            fail(current, e)
        } finally {
            synchronized(lock) {
                track?.release()
                track = null
            }
        }
    }

    private fun fail(piece: Int, e: Throwable) {
        if (!cancelled) main.post { if (!cancelled) listener.onError(piece, e) }
    }

    private fun createTrack(rate: Int): AudioTrack? = synchronized(lock) {
        if (cancelled) return null
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setSampleRate(rate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        // Circa un quarto di secondo: abbastanza per non interrompersi, poco per una pausa pronta. Sempre un numero
        // intero di campioni (4 byte l'uno), altrimenti Android rifiuta l'audio: con i 22 050 Hz di Paola e Alba il
        // quarto di secondo dava 22 050 byte e la voce non partiva (trovato sull'emulatore il 26/11/2026).
        val bytes = maxOf(min * 2, rate / 4 * FLOAT_BYTES).let { (it + FLOAT_BYTES - 1) / FLOAT_BYTES * FLOAT_BYTES }
        val created = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(bytes)
            .build()
        track = created
        if (!paused) created.play()
        created
    }

    private fun write(t: AudioTrack, samples: FloatArray) {
        var offset = 0
        while (offset < samples.size && !cancelled) {
            val n = t.write(samples, offset, samples.size - offset, AudioTrack.WRITE_BLOCKING)
            if (n < 0) throw IOException("AudioTrack $n")
            if (n == 0) Thread.sleep(10)
            offset += n
        }
    }

    /**
     * Fine del testo: un po' di silenzio fa suonare tutto quello che resta nel buffer, poi si aspetta che la voce
     * finisca davvero (anche dopo una pausa) prima di dire «finito».
     */
    private fun drain(t: AudioTrack, written: Long) {
        write(t, FloatArray(t.bufferSizeInFrames))
        while (!cancelled && (t.playbackHeadPosition.toLong() and 0xFFFFFFFFL) < written) Thread.sleep(50)
    }

    private companion object {
        /** Pezzi generati in anticipo. */
        const val AHEAD = 2

        /** Byte di un campione audio (float). */
        const val FLOAT_BYTES = 4
    }
}
