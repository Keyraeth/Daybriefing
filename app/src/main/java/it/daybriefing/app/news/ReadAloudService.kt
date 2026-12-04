package it.daybriefing.app.news

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.readAloudShortcut
import it.daybriefing.app.data.Failures
import it.daybriefing.app.data.news.NeuralVoices
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.notifications.PENDING_FLAGS
import it.daybriefing.app.notifications.openAppIntent
import it.daybriefing.app.notifications.registerChannel
import java.util.Locale

/**
 * Lettura ad alta voce con il lettore nella tendina delle notifiche (scelte dell'utente del 25/11/2026, per tutti):
 * solo pausa/riprendi e ferma, con titolo e giornale (o «Riepilogo di oggi»), uguale anche a schermo bloccato.
 *
 * È un servizio in primo piano di tipo «riproduzione audio», così Android non lo ferma con l'app in sottofondo o a
 * schermo bloccato. Il lettore è quello di Android per l'audio (sessione multimediale): compare anche nei comandi
 * rapidi e a schermo bloccato, risponde al tasto delle cuffie e, da Android 13, si vede anche senza il permesso delle
 * notifiche (i lettori audio sono esclusi da quel permesso). Resta acceso anche in pausa, finché non si ferma, la
 * lettura finisce o la pausa dura 10 minuti.
 *
 * Audio: chiamate e altri audio mettono in pausa; se l'interruzione è breve (chiamata, messaggio vocale) la lettura
 * riprende da sola; staccando le cuffie va in pausa.
 *
 * Voci naturali (tappa 5 del 26/11/2026): con una di loro la voce non è la sintesi vocale del telefono ma
 * [NeuralReader], accanto e con gli stessi comandi; la pausa la ferma a metà parola e la ripresa riparte da lì. Se la
 * voce manca o non riesce si continua con la voce del telefono, dalla stessa frase.
 */
class ReadAloudService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var session: MediaSession
    private lateinit var audio: AudioManager
    private var tts: TextToSpeech? = null
    /** Motore vocale chiesto per [tts] (null = quello del telefono). */
    private var ttsEngine: String? = null
    private var ready = false
    /** Cosa fare appena la sintesi vocale è pronta. */
    private var whenReady: (() -> Unit)? = null
    /** Lettura in corso con una voce naturale (al posto di [tts]). */
    private var neural: NeuralReader? = null

    private var key: String? = null
    private var request: ReadAloudRequest? = null
    private var pieces: List<String> = emptyList()
    /** Frase in corso: «Riprendi» riparte da qui. */
    private var index = 0
    /** Cresce a ogni partenza, pausa o fermata: le risposte della sintesi vocale per le frasi vecchie si ignorano. */
    private var generation = 0
    private var state = ReadAloudState.IDLE
    private var lastStartId = 0

    /** Inizio della pausa (orologio che conta anche il telefono addormentato). */
    private var pausedAt = 0L
    /**
     * In pausa da 10 minuti: la lettura si chiude e il lettore sparisce (scelta dell'utente del 25/11/2026). Serve
     * perché da Android 13 il lettore in pausa tolto dai comandi rapidi viene solo nascosto: senza limite il servizio
     * restava acceso per sempre senza lettore. Si controlla ogni 30 secondi: a telefono addormentato il controllo
     * aspetta il risveglio, ma conta il tempo vero.
     */
    private val pauseCheck = object : Runnable {
        override fun run() {
            if (state != ReadAloudState.PAUSED) return
            if (SystemClock.elapsedRealtime() - pausedAt >= PAUSE_LIMIT_MS) stopReading() else main.postDelayed(this, PAUSE_CHECK_MS)
        }
    }

    /** Pausa per un'interruzione breve (chiamata, altro audio): si riprende quando l'audio torna libero. */
    private var resumeOnFocusGain = false
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            // Una voce abbassata non si capisce: si mette in pausa invece di abbassarla.
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change -> onFocusChange(change) }, main)
            .build()
    }

    /** Cuffie staccate: pausa (altrimenti la voce passerebbe all'altoparlante). */
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause()
        }
    }
    private var noisyRegistered = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ReadAloudPlayer.service = this
        audio = getSystemService(AudioManager::class.java)
        session = MediaSession(this, "Daybriefing").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resume()
                override fun onPause() = pause()
                override fun onStop() = stopReading()
                override fun onCustomAction(action: String, extras: Bundle?) {
                    if (action == CUSTOM_STOP) stopReading()
                }
            })
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        when (intent?.action) {
            ACTION_PLAY -> {
                val p = ReadAloudPlayer.pending
                ReadAloudPlayer.pending = null
                if (p != null) {
                    begin(p.first, p.second)
                } else {
                    // Android chiede il primo piano entro pochi secondi da ogni avvio, anche senza niente da leggere.
                    goForeground()
                    if (request == null) stopReading()
                }
            }
            ACTION_PAUSE -> pause()
            ACTION_RESUME -> resume()
            ACTION_STOP -> stopReading()
        }
        // Pulsante di un lettore rimasto da un servizio già chiuso: niente da fare, il servizio non resta acceso.
        if (intent?.action != ACTION_PLAY && request == null) stopSelf(startId)
        return START_NOT_STICKY
    }

    private fun begin(newKey: String, r: ReadAloudRequest) {
        generation++
        tts?.stop()
        releaseNeural()
        // Voce di un altro motore vocale (scelta nelle Impostazioni dopo l'ultima lettura): si riparte con quel motore.
        if (tts != null && ttsEngine != r.voice.engine) {
            whenReady = null
            tts?.shutdown()
            tts = null
            ready = false
        }
        key = newKey
        request = r
        pieces = SpeechText.sentences(r.text)
        index = 0
        resumeOnFocusGain = false
        state = ReadAloudState.PLAYING
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, r.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, r.subtitle)
                .build(),
        )
        session.isActive = true
        goForeground()
        if (pieces.isEmpty()) {
            stopReading()
            return
        }
        // Audio occupato (per esempio durante una chiamata): resta in pausa, si riprende dal lettore.
        if (!requestFocus()) {
            state = ReadAloudState.PAUSED
            startPauseClock()
            publish()
            return
        }
        speakWhenReady()
        publish()
    }

    fun pause() {
        pause(keepFocus = false)
    }

    private fun pause(keepFocus: Boolean) {
        if (state != ReadAloudState.PLAYING) return
        generation++
        whenReady = null
        tts?.stop()
        neural?.pause()
        state = ReadAloudState.PAUSED
        startPauseClock()
        if (!keepFocus) abandonFocus()
        unregisterNoisy()
        publish()
    }

    private fun startPauseClock() {
        pausedAt = SystemClock.elapsedRealtime()
        main.removeCallbacks(pauseCheck)
        main.postDelayed(pauseCheck, PAUSE_CHECK_MS)
    }

    fun resume() {
        if (state != ReadAloudState.PAUSED) return
        resumeOnFocusGain = false
        if (!requestFocus()) return
        state = ReadAloudState.PLAYING
        speakWhenReady()
        publish()
    }

    /** Ferma la lettura e toglie il lettore dalla tendina. */
    fun stopReading() {
        main.removeCallbacks(pauseCheck)
        generation++
        whenReady = null
        tts?.stop()
        releaseNeural()
        state = ReadAloudState.IDLE
        request = null
        key = null
        resumeOnFocusGain = false
        abandonFocus()
        unregisterNoisy()
        session.isActive = false
        // Una lettura nuova chiesta nel frattempo ha già scritto il suo stato: non lo si cancella.
        if (ReadAloudPlayer.pending == null) ReadAloudPlayer.publish(ReadAloudStatus())
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Con il numero dell'ultimo avvio: se nel frattempo è arrivata una lettura nuova, il servizio resta acceso.
        stopSelf(lastStartId)
    }

    override fun onDestroy() {
        main.removeCallbacks(pauseCheck)
        generation++
        tts?.stop()
        tts?.shutdown()
        tts = null
        releaseNeural()
        abandonFocus()
        unregisterNoisy()
        session.release()
        if (ReadAloudPlayer.service === this) ReadAloudPlayer.service = null
        if (ReadAloudPlayer.pending == null && state != ReadAloudState.IDLE) ReadAloudPlayer.publish(ReadAloudStatus())
        super.onDestroy()
    }

    // --- Sintesi vocale ---

    private fun speakWhenReady() {
        if (speakNeural()) return
        // Voce, lingua e velocità della lettura in corso (quelle del suo «Ascolta»: una voce scelta nelle Impostazioni
        // durante una pausa vale dalla lettura dopo). Si rimettono anche alla ripresa: il motore può averle perse.
        whenReady = {
            if (applyVoice()) speakFrom(index) else useDefaultEngine()
        }
        val t = tts
        if (t != null) {
            if (ready) runWhenReady()
            return
        }
        val wanted = request?.voice?.engine
        var created: TextToSpeech? = null
        // Un motore che non c'è più (app delle voci disinstallata): Android usa quello del telefono.
        val engine = TextToSpeech(applicationContext, { status ->
            // Può arrivare anche durante la creazione: si risponde dopo, dal thread principale. La risposta di un
            // motore già spento (cambio di voce) si ignora.
            main.post { onEngineReady(created, status == TextToSpeech.SUCCESS) }
        }, wanted)
        created = engine
        tts = engine
        ttsEngine = wanted
        engine.setAudioAttributes(attributes)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                val (gen, i) = parse(utteranceId) ?: return
                main.post { if (gen == generation) index = i }
            }

            override fun onDone(utteranceId: String?) {
                val (gen, i) = parse(utteranceId) ?: return
                main.post { if (gen == generation && i == pieces.lastIndex) stopReading() }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = failed(utteranceId)

            override fun onError(utteranceId: String?, errorCode: Int) = failed(utteranceId)
        })
        if (engine.engines.isEmpty()) main.post { onEngineReady(engine, false) }
    }

    private fun onEngineReady(engine: TextToSpeech?, ok: Boolean) {
        if (ready || engine == null || engine !== tts) return
        if (!ok) {
            tts?.shutdown()
            tts = null
            // Il motore si ricrea al tocco dopo: se la sintesi vocale torna, la lettura parte (revisione 120).
            ReadAloudPlayer.noEngineKey.value = key
            stopReading()
            return
        }
        ready = true
        runWhenReady()
    }

    /**
     * Lingua del testo (il riepilogo nella lingua dell'app: revisione, punto 110), poi la voce scelta se si può usare
     * per questo testo (stessa lingua, scaricata, senza internet: `SpeechVoices.usable`, la regola dell'elenco delle
     * Impostazioni), e la velocità (senza scelta quella del telefono, come prima). Falso = la voce scelta non va bene
     * e il motore non è quello del telefono: si legge con la voce del telefono.
     */
    private fun applyVoice(): Boolean {
        val t = tts ?: return true
        val r = request ?: return true
        val v = r.voice
        val language = r.language ?: Locale.getDefault()
        t.language = language
        val name = v.name
        if (name != null) {
            val chosen = runLogged("Voce scelta non letta", onlyType = true) { t.voices.orEmpty() }.getOrNull()
                ?.firstOrNull { it.name == name && SpeechVoices.usable(it.toInfo(v.engine.orEmpty(), ""), language.language) }
            if (chosen != null) t.voice = chosen else if (ttsEngine != null) return false
        }
        t.setSpeechRate(v.rate ?: SpeechVoices.phoneRate(this))
        return true
    }

    /** La voce scelta non si può usare per questo testo: si riparte dalla stessa frase con la voce del telefono. */
    private fun useDefaultEngine() {
        val r = request ?: return
        request = r.copy(voice = SpeechVoice(rate = r.voice.rate))
        tts?.shutdown()
        tts = null
        ready = false
        speakWhenReady()
    }

    /**
     * Voce naturale scelta: legge lei, dalla frase [index] o (in pausa) esattamente da dove si era fermata. Se non è
     * sul telefono (eliminata) o non è della lingua del testo, la lettura continua con la voce del telefono, alla
     * stessa velocità. Falso = se ne occupa la sintesi vocale del telefono.
     */
    private fun speakNeural(): Boolean {
        val r = request ?: return false
        val spec = NeuralVoices.of(r.voice.engine, r.voice.name) ?: return false
        val language = (r.language ?: Locale.getDefault()).language
        val store = (application as DaybriefingApp).container.neuralVoices
        if (!NeuralVoices.supported || spec.language != language || !store.isInstalled(spec.id)) {
            // Anche un lettore in pausa (voce eliminata durante la pausa): libera la voce dalla memoria.
            releaseNeural()
            request = r.copy(voice = SpeechVoice(rate = r.voice.rate))
            return false
        }
        neural?.let {
            it.resume()
            return true
        }
        lateinit var reader: NeuralReader
        reader = NeuralReader(
            context = this,
            voiceId = spec.id,
            pieces = pieces,
            start = index,
            speed = r.voice.rate ?: SpeechVoices.phoneRate(this),
            attributes = attributes,
            listener = object : NeuralReader.Listener {
                override fun onPiece(index: Int) {
                    if (neural === reader) this@ReadAloudService.index = index
                }

                override fun onDone() {
                    if (neural === reader) stopReading()
                }

                override fun onError(piece: Int, error: Throwable) {
                    if (neural === reader) {
                        this@ReadAloudService.index = piece
                        neuralFailed(error)
                    }
                }
            },
        )
        neural = reader
        reader.start()
        return true
    }

    /** La voce naturale non è riuscita: si continua con la voce del telefono dalla frase che non ha detto. */
    private fun neuralFailed(error: Throwable) {
        Failures.log("Voce naturale non riuscita", error, onlyType = true)
        releaseNeural()
        val r = request ?: return
        request = r.copy(voice = SpeechVoice(rate = r.voice.rate))
        if (state == ReadAloudState.PLAYING) speakWhenReady()
    }

    private fun releaseNeural() {
        neural?.release()
        neural = null
    }

    private fun runWhenReady() {
        val w = whenReady
        whenReady = null
        w?.invoke()
    }

    private fun speakFrom(from: Int) {
        val t = tts ?: return
        if (from > pieces.lastIndex) {
            stopReading()
            return
        }
        val gen = generation
        for (i in from..pieces.lastIndex) {
            t.speak(pieces[i], if (i == from) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "r${gen}_$i")
        }
    }

    /** Lettura non riuscita (di solito manca la voce della lingua e non c'è internet per scaricarla). */
    private fun failed(utteranceId: String?) {
        val (gen, _) = parse(utteranceId) ?: return
        main.post {
            if (gen != generation) return@post
            ReadAloudPlayer.failedKey.value = key
            stopReading()
        }
    }

    private fun parse(id: String?): Pair<Int, Int>? {
        val parts = id?.removePrefix("r")?.split('_') ?: return null
        val gen = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val i = parts.getOrNull(1)?.toIntOrNull() ?: return null
        return gen to i
    }

    // --- Audio ---

    private fun requestFocus(): Boolean {
        val ok = audio.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (ok && !noisyRegistered) {
            ContextCompat.registerReceiver(
                this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyRegistered = true
        }
        return ok
    }

    private fun abandonFocus() {
        audio.abandonAudioFocusRequest(focusRequest)
    }

    private fun unregisterNoisy() {
        if (noisyRegistered) {
            unregisterReceiver(noisy)
            noisyRegistered = false
        }
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocusGain) resume()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                if (state == ReadAloudState.PLAYING) {
                    pause(keepFocus = true)
                    resumeOnFocusGain = true
                }
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocusGain = false
                pause(keepFocus = false)
            }
        }
    }

    // --- Lettore nella tendina ---

    /** Aggiorna stato dell'app, sessione multimediale e lettore nella tendina. */
    private fun publish() {
        ReadAloudPlayer.publish(ReadAloudStatus(key, state))
        val playing = state == ReadAloudState.PLAYING
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP)
                // «Ferma» nel lettore di Android 13 e successivi (che non usa i pulsanti della notifica).
                .addCustomAction(PlaybackState.CustomAction.Builder(CUSTOM_STOP, getString(R.string.read_aloud_stop), R.drawable.ic_read_stop).build())
                .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (playing) 1f else 0f)
                .build(),
        )
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
    }

    private fun goForeground() {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
        )
    }

    private fun notification(): Notification {
        val playing = state == ReadAloudState.PLAYING
        val toggle = if (playing) {
            action(R.drawable.ic_read_pause, R.string.read_aloud_pause, ACTION_PAUSE)
        } else {
            action(R.drawable.ic_read_play, R.string.read_aloud_resume, ACTION_RESUME)
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(request?.title)
            .setContentText(request?.subtitle)
            // Il tocco porta a ciò che si sta ascoltando: 'Oggi' per il riepilogo, la notizia per una notizia (giro 14,
            // test 8.6); prima apriva solo l'app.
            .setContentIntent(openAppIntent(this, shortcut = readAloudShortcut(key)))
            // Lettore tolto dalla tendina (dove Android lo permette): la lettura si ferma.
            .setDeleteIntent(serviceIntent(ACTION_STOP))
            .setCategory(Notification.CATEGORY_TRANSPORT)
            // A schermo bloccato come nella tendina (scelta dell'utente del 25/11/2026).
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .addAction(toggle)
            .addAction(action(R.drawable.ic_read_stop, R.string.read_aloud_stop, ACTION_STOP))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1))
            .build()
    }

    private fun action(icon: Int, label: Int, action: String) =
        Notification.Action.Builder(Icon.createWithResource(this, icon), getString(label), serviceIntent(action)).build()

    private fun serviceIntent(action: String): PendingIntent =
        PendingIntent.getService(this, action.hashCode(), Intent(this, ReadAloudService::class.java).setAction(action), PENDING_FLAGS)

    companion object {
        /** Canale del lettore: id salvato da Android con le scelte dell'utente (`SavedNamesTest`). */
        const val CHANNEL_ID = "read_aloud"
        /**
         * Numero della notifica del lettore: fuori da tutti gli intervalli delle altre notifiche senza etichetta
         * (prima 900 001, che stava tra quelli della veglia sulle medicine: un avviso poteva sparire con il lettore).
         */
        const val NOTIFICATION_ID = 1004
        const val ACTION_PLAY = "it.daybriefing.app.READ_ALOUD_PLAY"
        const val ACTION_PAUSE = "it.daybriefing.app.READ_ALOUD_PAUSE"
        const val ACTION_RESUME = "it.daybriefing.app.READ_ALOUD_RESUME"
        const val ACTION_STOP = "it.daybriefing.app.READ_ALOUD_STOP"
        private const val CUSTOM_STOP = "stop"
        private const val PAUSE_LIMIT_MS = 10 * 60_000L
        private const val PAUSE_CHECK_MS = 30_000L

        /** Senza suono: è un lettore, non un avviso. */
        fun createChannel(context: Context) =
            registerChannel(context, CHANNEL_ID, R.string.channel_read_aloud, NotificationManager.IMPORTANCE_LOW, R.string.channel_read_aloud_desc)
    }
}
