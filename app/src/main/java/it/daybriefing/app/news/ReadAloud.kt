package it.daybriefing.app.news

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.LocalAppMessages
import it.daybriefing.app.data.news.Sentences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Testo diviso in frasi per la sintesi vocale: una frase per volta, così «Riprendi» ricomincia dalla frase interrotta
 * (la sintesi vocale di Android non sa mettere in pausa: si ferma e si riparte). Una frase lunghissima senza punti si
 * spezza dove capita, perché la sintesi vocale accetta al massimo ~4000 caratteri per volta.
 */
object SpeechText {
    fun sentences(text: String, max: Int = 3500): List<String> =
        // Si taglia dopo . ! ? … e a ogni a capo, non dopo le abbreviazioni e le iniziali (revisione 119).
        Sentences.split(text, ".!?…").flatMap { it.chunked(max) }
}

/**
 * Cosa leggere, con quale voce, e cosa scrive il lettore nella tendina delle notifiche. [language]: lingua del testo;
 * null = quella del telefono (le notizie: quelle degli argomenti arrivano nella lingua del telefono, `Feeds`).
 */
data class ReadAloudRequest(
    val title: String,
    val subtitle: String,
    val text: String,
    val voice: SpeechVoice = SpeechVoice(),
    val language: Locale? = null,
)

enum class ReadAloudState { IDLE, PLAYING, PAUSED }

/** Cosa sta leggendo il lettore: [key] dice di chi è la lettura ("summary", "news:<link>"). */
data class ReadAloudStatus(val key: String? = null, val state: ReadAloudState = ReadAloudState.IDLE)

/**
 * Lettura ad alta voce dell'app (una sola alla volta, per tutta l'app). La voce gira in [ReadAloudService], con il
 * lettore nella tendina delle notifiche, così continua chiudendo la notizia o 'Oggi', con l'app in sottofondo e a
 * schermo bloccato (scelte dell'utente del 25/11/2026). Va usato dal thread principale.
 */
object ReadAloudPlayer {
    private val _status = MutableStateFlow(ReadAloudStatus())
    val status: StateFlow<ReadAloudStatus> = _status.asStateFlow()

    /**
     * Chiave della lettura non partita perché il telefono non ha una sintesi vocale utilizzabile: la sua schermata lo spiega
     * con una striscia. Il pulsante resta: al tocco dopo si riprova, così se la sintesi torna funziona subito (scelta
     * dell'utente del 26/11/2026, revisione 120; prima il pulsante spariva senza messaggio).
     */
    val noEngineKey = MutableStateFlow<String?>(null)

    /** Lettura non riuscita (di solito manca la voce della lingua): chiave della lettura, la sua schermata lo spiega. */
    val failedKey = MutableStateFlow<String?>(null)

    /** Lettura chiesta e non ancora presa dal servizio (il testo non passa dall'Intent: può essere lungo). */
    internal var pending: Pair<String, ReadAloudRequest>? = null

    /** Il servizio in corso, se c'è (stesso processo). */
    internal var service: ReadAloudService? = null

    /** Legge [request] da capo, al posto di quello che si stava leggendo. */
    fun play(context: Context, key: String, request: ReadAloudRequest) {
        pending = key to request
        failedKey.value = null
        noEngineKey.value = null
        _status.value = ReadAloudStatus(key, ReadAloudState.PLAYING)
        ContextCompat.startForegroundService(
            context,
            Intent(context, ReadAloudService::class.java).setAction(ReadAloudService.ACTION_PLAY),
        )
    }

    /** Riprende la lettura in pausa (il servizio resta acceso finché la lettura è in pausa). */
    fun resume() {
        service?.resume()
    }

    /** Mette in pausa la lettura in corso (per la prova d'ascolto delle voci nelle Impostazioni). */
    fun pause() {
        service?.pause()
    }

    fun stop() {
        // Una lettura chiesta e non ancora partita non deve partire dopo «Ferma».
        pending = null
        val s = service
        if (s != null) s.stopReading() else publish(ReadAloudStatus())
    }

    internal fun publish(status: ReadAloudStatus) {
        _status.value = status
    }
}

/** Stato del pulsante «Ascolta» / «Ferma la lettura» di una schermata. */
class ReadAloudButton internal constructor(
    /** La voce sta leggendo il testo di questa schermata: il pulsante è «Ferma la lettura». */
    val playing: Boolean,
    private val onToggle: (() -> ReadAloudRequest) -> Unit,
) {
    /** Ferma se legge, riprende se è in pausa, altrimenti legge da capo il testo di [request] (preparato al tocco). */
    fun toggle(request: () -> ReadAloudRequest) = onToggle(request)
}

/**
 * Pulsante della lettura per la schermata [key]: «Ferma» mentre legge il suo testo; in pausa (dalla tendina)
 * «Ascolta» riprende da dove era (scelta dell'utente del 25/11/2026). La lettura non si ferma quando la schermata
 * sparisce.
 */
@Composable
fun rememberReadAloud(
    key: String,
    /** Voce e velocità scelte (`SpeechVoice.of`): valgono per le letture che partono da questo pulsante. */
    voice: SpeechVoice,
): ReadAloudButton {
    val context = LocalContext.current
    val status by ReadAloudPlayer.status.collectAsStateWithLifecycle()
    val noEngine by ReadAloudPlayer.noEngineKey.collectAsStateWithLifecycle()
    val failed by ReadAloudPlayer.failedKey.collectAsStateWithLifecycle()
    val messages = LocalAppMessages.current
    // Telefono senza sintesi vocale: si spiega cosa fare; il pulsante resta e il tocco dopo riprova.
    LaunchedEffect(noEngine, key) {
        if (noEngine == key) {
            messages.show(context.getString(R.string.speak_no_engine))
            ReadAloudPlayer.noEngineKey.value = null
        }
    }
    // Lettura non riuscita: si spiega cosa fare (installare la voce dalle impostazioni della sintesi vocale).
    LaunchedEffect(failed, key) {
        if (failed == key) {
            messages.show(context.getString(R.string.speak_failed))
            ReadAloudPlayer.failedKey.value = null
        }
    }
    val mine = status.key == key
    val playing = mine && status.state == ReadAloudState.PLAYING
    val paused = mine && status.state == ReadAloudState.PAUSED
    return ReadAloudButton(playing) { request ->
        when {
            playing -> ReadAloudPlayer.stop()
            paused -> ReadAloudPlayer.resume()
            else -> ReadAloudPlayer.play(context, key, request().copy(voice = voice))
        }
    }
}
