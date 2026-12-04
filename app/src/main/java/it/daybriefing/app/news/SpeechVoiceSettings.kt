package it.daybriefing.app.news

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.R
import it.daybriefing.app.data.news.NeuralVoices
import it.daybriefing.app.data.settings.ReadingPrefs
import it.daybriefing.app.data.settings.SPEECH_RATE_MAX
import it.daybriefing.app.data.settings.SPEECH_RATE_MIN
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Impostazioni › Lettura ad alta voce › «Voce e velocità» (tappa 3, scelte dell'utente del 25/11/2026; per tutti dal
 * 02/12/2026, prima solo Premium): velocità con un cursore da metà al doppio; voci del telefono senza internet divise
 * per motore e numerate, ognuna con ▶ per sentirla; sotto, il consiglio su dove trovare voci più naturali. Dal
 * 26/11/2026 (tappa 5) anche le voci naturali, da scaricare (`NeuralVoiceGroup`).
 */
@Composable
fun SpeechVoiceSettings(
    prefs: ReadingPrefs,
    onVoice: (String?) -> Unit,
    onRate: (Int) -> Unit,
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.speech_voice_title), style = MaterialTheme.typography.bodyLarge)
        }
        VoiceChoice(prefs, onVoice, onRate)
        // La «Voce del telefono» si cambia dalle impostazioni del telefono.
        Text(stringResource(R.string.speech_tip), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = {
            // Impostazioni della sintesi vocale; dove il telefono non le apre così, le impostazioni generali.
            runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        }) { Text(stringResource(R.string.speech_open_settings)) }
    }
}

@Composable
private fun VoiceChoice(prefs: ReadingPrefs, onVoice: (String?) -> Unit, onRate: (Int) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val catalog = remember { VoiceCatalog(context) }
    DisposableEffect(catalog) { onDispose { catalog.close() } }
    val store = remember { (context.applicationContext as DaybriefingApp).container.neuralVoices }
    val installed by store.installed.collectAsStateWithLifecycle()
    val preview = remember { NeuralPreview(context) }
    DisposableEffect(preview) { onDispose { preview.stop() } }
    val language = remember { SpeechVoices.textLanguage(context) }
    val sample = stringResource(R.string.speech_sample)
    // Voci del telefono: si cercano aprendo le Impostazioni (null = ancora in corso).
    var groups by remember { mutableStateOf<List<VoiceGroup>?>(null) }
    LaunchedEffect(catalog) { groups = SpeechVoices.groups(catalog.load(), language, Locale.getDefault()) }
    // Il cursore si muove subito; la velocità si salva quando lo si lascia. Finché non si tocca vale quella del
    // telefono, e il cursore parte da lì.
    var rate by remember(prefs.speechRate) {
        val start = prefs.speechRate ?: (SpeechVoices.phoneRate(context) * 100).roundToInt()
        mutableFloatStateOf(((start / 10f).roundToInt() * 10).coerceIn(SPEECH_RATE_MIN, SPEECH_RATE_MAX).toFloat())
    }

    // Prova d'ascolto di una voce del telefono: può aspettare che l'elenco delle voci sia pronto, quindi un'altra
    // prova la annulla, così non parte in ritardo sopra quella nuova.
    var phonePreview by remember { mutableStateOf<Job?>(null) }

    fun listen(key: String?) {
        // La lettura in corso si mette in pausa, così non parlano due voci insieme (anche la prova precedente si ferma).
        ReadAloudPlayer.pause()
        phonePreview?.cancel()
        preview.stop()
        catalog.stop()
        val neural = SpeechVoices.parse(key)?.let { (engine, name) -> NeuralVoices.of(engine, name) }
        if (neural != null) {
            preview.play(neural.id, sample, rate / 100f)
        } else {
            phonePreview = scope.launch { catalog.preview(key, rate / 100f, sample, SpeechVoices.locale(language, Locale.getDefault())) }
        }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.speech_rate), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Text(stringResource(R.string.speech_rate_value, String.format(Locale.getDefault(), "%.1f", rate / 100f)), style = MaterialTheme.typography.labelLarge)
    }
    Slider(
        value = rate,
        onValueChange = { rate = ((it / 10f).roundToInt() * 10).toFloat() },
        onValueChangeFinished = { onRate(rate.roundToInt()) },
        valueRange = SPEECH_RATE_MIN.toFloat()..SPEECH_RATE_MAX.toFloat(),
        // Passi da 0,1×.
        steps = (SPEECH_RATE_MAX - SPEECH_RATE_MIN) / 10 - 1,
    )
    Row(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.speech_slow), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(stringResource(R.string.speech_fast), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    val loaded = groups
    // Una voce salvata che non c'è più (app delle voci tolta) si mostra come «Voce del telefono», senza riscriverla:
    // anche la lettura usa allora la voce del telefono (`ReadAloudService.applyVoice`, stessa regola dell'elenco).
    // Voce naturale: scelta solo se è sul telefono ed è della lingua dei testi (la stessa regola della lettura,
    // `ReadAloudService.speakNeural`).
    val selected = prefs.speechVoice?.takeIf { key ->
        val neural = SpeechVoices.parse(key)?.let { (engine, name) -> NeuralVoices.of(engine, name) }
        if (neural != null) {
            NeuralVoices.supported && neural.language == language && neural.id in installed
        } else {
            loaded == null || loaded.any { g -> g.voices.any { it.key == key } }
        }
    }
    VoiceRow(stringResource(R.string.speech_phone_voice), selected == null, onSelect = { onVoice(null) }, onListen = { listen(null) })
    // Sotto «Voce del telefono»: la regola vale per le voci dell'elenco (la voce del telefono la sceglie il telefono).
    Text(stringResource(R.string.speech_voices_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    when {
        loaded == null -> Text(stringResource(R.string.speech_loading), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        loaded.isEmpty() -> Text(stringResource(R.string.speech_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> loaded.forEach { group ->
            Text(group.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
            group.voices.forEach { v ->
                val label = buildList {
                    add(stringResource(R.string.speech_voice_n, v.number))
                    v.country?.let(::add)
                    if (v.natural) add(stringResource(R.string.speech_more_natural))
                }.joinToString(" · ")
                VoiceRow(label, selected == v.key, onSelect = { onVoice(v.key) }, onListen = { listen(v.key) })
            }
        }
    }
    if (NeuralVoices.supported) {
        NeuralVoiceGroup(
            store = store,
            language = language,
            selectedKey = selected,
            onSelect = { id -> onVoice(neuralKey(id)) },
            onListen = { id -> listen(neuralKey(id)) },
            onDeleted = { id -> if (prefs.speechVoice == neuralKey(id)) onVoice(null) },
        )
    }
}

@Composable
private fun VoiceRow(label: String, selected: Boolean, onSelect: () -> Unit, onListen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.RadioButton, onClick = onSelect)
            .padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        IconButton(onClick = onListen) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.speech_listen, label))
        }
    }
}
