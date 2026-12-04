package it.daybriefing.app.data.news

import android.content.Context
import android.os.Build
import it.daybriefing.app.data.Failures
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Una voce naturale (tappa 5 della lettura ad alta voce, 26/11/2026, per tutti dal 02/12/2026): voce Piper scaricata da Hugging
 * Face (`rhasspy/piper-voices`) solo quando la persona la sceglie. Versione dei file fissata ([NeuralVoices.REVISION])
 * e controllata con l'impronta SHA-256: un file cambiato o rovinato non si usa.
 *
 * [id] è salvato nelle preferenze come nome della voce scelta (`SavedNamesTest`): non si cambia.
 */
data class NeuralVoiceSpec(
    val id: String,
    /** Nome mostrato («Paola»). */
    val label: String,
    /** Lingua dei testi che sa leggere («it», «en»). */
    val language: String,
    /** Percorso nel deposito di Hugging Face, senza `.onnx`. */
    val path: String,
    /** Byte del modello (`.onnx`): quelli che si scaricano, per la finestra «pesa N MB». */
    val bytes: Long,
    val modelSha256: String,
    val configSha256: String,
) {
    val megabytes: Int get() = ((bytes + 500_000) / 1_000_000).toInt()
}

object NeuralVoices {
    /**
     * «Motore» delle voci naturali nella chiave della voce scelta (`SpeechVoices.key`): non è un'app del telefono.
     * Salvato nelle preferenze (`SavedNamesTest`): non si cambia.
     */
    const val ENGINE = "daybriefing.neural"

    /** Versione dei file su Hugging Face (26/11/2026): le impronte qui sotto sono di questa. */
    const val REVISION = "5ec43b186ef915a195d3ddbcfd9916e76c503c3f"

    /** Le voci scelte dall'utente il 26/11/2026 (licenze controllate quel giorno, elencate in `AboutSheet`). */
    val ALL = listOf(
        NeuralVoiceSpec(
            id = "paola", label = "Paola", language = "it", path = "it/it_IT/paola/medium/it_IT-paola-medium",
            bytes = 63_221_984,
            modelSha256 = "f9b8658aa8c01f8280aa88488f6e7643a639b6225a81514c40440a01f6364a20",
            configSha256 = "10e46e8534dd2d4051f1534ba6542f189f854454acea44a6d45ff464a83260fa",
        ),
        NeuralVoiceSpec(
            id = "riccardo", label = "Riccardo", language = "it", path = "it/it_IT/riccardo/x_low/it_IT-riccardo-x_low",
            bytes = 28_130_791,
            modelSha256 = "1368de15f123275a7ef951c9e5e30be0f58a032daa14a0da44037443c1d1d21b",
            configSha256 = "146ab9c634afe524e9fb7530f2510df7a42fb1db56b52658ca1fb3d98001a62a",
        ),
        NeuralVoiceSpec(
            id = "alba", label = "Alba", language = "en", path = "en/en_GB/alba/medium/en_GB-alba-medium",
            bytes = 63_221_984,
            modelSha256 = "1f9da809b6da1ef4190bb5dd6cce4f4af803274539e9cf9e0693085150bac3d7",
            configSha256 = "ed4b1f015a8aae5eb26d4bdeed7b712c660f5698a0dd954aa6df9c8be60b900b",
        ),
    )

    fun of(id: String?): NeuralVoiceSpec? = ALL.firstOrNull { it.id == id }

    /** La voce naturale di una voce scelta ([engine], [name] della chiave salvata), o null se è una voce del telefono. */
    fun of(engine: String?, name: String?): NeuralVoiceSpec? = if (engine == ENGINE) of(name) else null

    fun forLanguage(language: String) = ALL.filter { it.language == language }

    fun url(spec: NeuralVoiceSpec, suffix: String) =
        "https://huggingface.co/rhasspy/piper-voices/resolve/$REVISION/${spec.path}$suffix"

    /**
     * Il motore c'è per i telefoni ARM (64 e 32 bit) e per gli emulatori x86_64. L'APK ha librerie native solo per
     * questi, quindi dove l'app si installa è sempre vero: il controllo resta per un pacchetto che un giorno ne avesse
     * altre.
     */
    val supported: Boolean by lazy { Build.SUPPORTED_ABIS.any { it in setOf("arm64-v8a", "armeabi-v7a", "x86_64") } }
}

/** Una voce in scaricamento ([progress] da 0 a 1) o non scaricata (con il motivo, che resta finché non si riprova). */
sealed interface VoiceDownload {
    data class Running(val progress: Float) : VoiceDownload
    data class Failed(val noSpace: Boolean) : VoiceDownload
}

/**
 * Le voci naturali sul telefono: scaricare (con impronta controllata), eliminare, sapere quali ci sono. I file stanno
 * in `noBackupFilesDir/voices/<id>/` (fuori dal backup di Android: si riscaricano) e solo una cartella completa conta:
 * si scarica in `<id>.part` e si rinomina alla fine.
 *
 * Su internet parte solo la richiesta dei due file della voce a Hugging Face: nessun dato dell'utente.
 */
class NeuralVoiceStore(context: Context) {
    private val root = File(context.applicationContext.noBackupFilesDir, "voices")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = mutableMapOf<String, Job>()

    private val _installed = MutableStateFlow(scan())
    /** Id delle voci scaricate e complete. */
    val installed: StateFlow<Set<String>> = _installed.asStateFlow()

    private val _downloads = MutableStateFlow<Map<String, VoiceDownload>>(emptyMap())
    val downloads: StateFlow<Map<String, VoiceDownload>> = _downloads.asStateFlow()

    fun dir(id: String) = File(root, id)
    fun model(id: String) = File(dir(id), MODEL)
    fun tokens(id: String) = File(dir(id), TOKENS)
    fun config(id: String) = File(dir(id), CONFIG)

    fun isInstalled(id: String) = id in _installed.value

    init {
        // Scaricamenti lasciati a metà (app chiusa da Android): si buttano.
        root.listFiles { f -> f.name.endsWith(".part") }?.forEach { it.deleteRecursively() }
    }

    private fun scan(): Set<String> =
        NeuralVoices.ALL.filter { v -> listOf(MODEL, TOKENS, CONFIG).all { File(File(root, v.id), it).isFile } }.map { it.id }.toSet()

    /** Scarica la voce [id] (se non c'è e non si sta già scaricando). Lo stato si segue in [downloads]. */
    @Synchronized
    fun download(id: String) {
        val spec = NeuralVoices.of(id) ?: return
        if (isInstalled(id) || jobs[id]?.isActive == true) return
        _downloads.update { it + (id to VoiceDownload.Running(0f)) }
        // Cartella propria di questo scaricamento: uno annullato che finisce tardi non tocca quello ripartito.
        val part = File(root, "$id.${System.nanoTime()}.part")
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            fun mine() = synchronized(this@NeuralVoiceStore) { jobs[id] === job }
            try {
                fetch(spec, part, ::mine)
                synchronized(this@NeuralVoiceStore) {
                    if (jobs[id] !== job) throw CancellationException()
                    val target = dir(id)
                    target.deleteRecursively()
                    if (!part.renameTo(target)) throw IOException("rename")
                }
                _installed.value = scan()
                if (mine()) _downloads.update { it - id }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Failures.log("Voce naturale non scaricata", e)
                synchronized(this@NeuralVoiceStore) {
                    if (mine()) _downloads.update { it + (id to VoiceDownload.Failed(noSpace = e is NoSpace)) }
                }
            } finally {
                part.deleteRecursively()
                synchronized(this@NeuralVoiceStore) { if (jobs[id] === job) jobs.remove(id) }
            }
        }
        jobs[id] = job
        job.start()
    }

    /** Ferma lo scaricamento di [id]: i file scaricati fin lì si cancellano. */
    @Synchronized
    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
        _downloads.update { it - id }
    }

    /** Elimina la voce [id] dal telefono (anche uno scaricamento in corso). */
    fun delete(id: String) {
        cancel(id)
        scope.launch {
            dir(id).deleteRecursively()
            _installed.value = scan()
        }
    }

    private class NoSpace : IOException("no space")

    /** [mine] = questo scaricamento è ancora quello attivo (non annullato né sostituito). */
    private suspend fun fetch(spec: NeuralVoiceSpec, part: File, mine: () -> Boolean) {
        part.deleteRecursively()
        part.mkdirs()
        // Spazio: la voce più un margine, per non riempire il telefono.
        if (part.usableSpace < spec.bytes + 50_000_000L) throw NoSpace()
        val configBytes = get(NeuralVoices.url(spec, ".onnx.json")) { conn -> conn.inputStream.use { it.readBytes() } }
        if (sha256(configBytes) != spec.configSha256) throw IOException("config sha256")
        val voice = PiperVoiceFiles.parse(String(configBytes, Charsets.UTF_8))
        val model = File(part, MODEL)
        val context = currentCoroutineContext()
        get(NeuralVoices.url(spec, ".onnx")) { conn ->
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            var shown = -1
            conn.inputStream.use { input ->
                model.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        context.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        done += read
                        val percent = (done * 100 / spec.bytes).toInt()
                        if (percent != shown) {
                            shown = percent
                            // Dopo «Annulla» la lettura in corso può ancora tornare: la riga non deve ricomparire.
                            synchronized(this@NeuralVoiceStore) {
                                if (mine()) {
                                    _downloads.update { it + (spec.id to VoiceDownload.Running((done.toFloat() / spec.bytes).coerceAtMost(1f))) }
                                }
                            }
                        }
                    }
                }
            }
            if (digest.digest().toHex() != spec.modelSha256) throw IOException("model sha256")
        }
        // I dati che sherpa-onnx cerca dentro il modello (in coda vale come scritto dentro) e l'elenco dei simboli.
        model.appendBytes(PiperVoiceFiles.metadata(voice))
        File(part, TOKENS).writeText(voice.tokens)
        File(part, CONFIG).writeBytes(configBytes)
    }

    /** GET che segue i reindirizzamenti di Hugging Face (verso il suo archivio dei file), fuori dal thread principale. */
    private suspend fun <T> get(url: String, read: (HttpURLConnection) -> T): T = withContext(Dispatchers.IO) {
        var current = url
        repeat(5) {
            val conn = URL(current).openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                val code = conn.responseCode
                if (code in 300..399) {
                    val next = conn.getHeaderField("Location") ?: throw IOException("redirect")
                    current = URL(URL(current), next).toString()
                    return@repeat
                }
                if (code !in 200..299) throw IOException("HTTP $code")
                return@withContext read(conn)
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("too many redirects")
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()
    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    companion object {
        const val MODEL = "model.onnx"
        const val TOKENS = "tokens.txt"
        const val CONFIG = "voice.json"
    }
}
