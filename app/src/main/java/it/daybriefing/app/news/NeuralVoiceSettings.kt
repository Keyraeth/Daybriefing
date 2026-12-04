package it.daybriefing.app.news

import android.content.Context
import android.media.AudioAttributes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.data.Failures
import it.daybriefing.app.data.news.NeuralVoiceSpec
import it.daybriefing.app.data.news.NeuralVoiceStore
import it.daybriefing.app.data.news.NeuralVoices
import it.daybriefing.app.data.news.VoiceDownload

/**
 * «Voci naturali» in Impostazioni › Lettura ad alta voce › «Voce e velocità» (tappa 5, scelte dell'utente del
 * 26/11/2026; per tutti dal 02/12/2026, prima solo Premium): le voci della lingua dei testi dell'app. Una voce non scaricata si tocca per
 * scaricarla, dopo una finestra che dice quanto pesa e da dove arriva; durante lo scaricamento barra e «Annulla»;
 * scaricata si sceglie, si ascolta con ▶ e si elimina. Finito lo scaricamento chiesto da qui, la voce diventa quella
 * scelta.
 */
@Composable
internal fun NeuralVoiceGroup(
    store: NeuralVoiceStore,
    language: String,
    selectedKey: String?,
    onSelect: (String) -> Unit,
    onListen: (String) -> Unit,
    onDeleted: (String) -> Unit,
) {
    val voices = NeuralVoices.forLanguage(language)
    if (voices.isEmpty()) return
    val installed by store.installed.collectAsStateWithLifecycle()
    val downloads by store.downloads.collectAsStateWithLifecycle()
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var selectWhenReady by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(installed, selectWhenReady) {
        val id = selectWhenReady
        if (id != null && id in installed) {
            onSelect(id)
            selectWhenReady = null
        }
    }

    Text(stringResource(R.string.speech_neural_title), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
    Text(stringResource(R.string.speech_neural_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    voices.forEach { v ->
        val download = downloads[v.id]
        val isInstalled = v.id in installed
        NeuralVoiceRow(
            spec = v,
            installed = isInstalled,
            download = download,
            selected = isInstalled && selectedKey == neuralKey(v.id),
            onTap = {
                when {
                    isInstalled -> onSelect(v.id)
                    download is VoiceDownload.Failed -> {
                        selectWhenReady = v.id
                        store.download(v.id)
                    }
                    else -> asking = v.id
                }
            },
            onCancel = {
                selectWhenReady = null
                store.cancel(v.id)
            },
            onListen = { onListen(v.id) },
            onDelete = { deleting = v.id },
        )
    }

    NeuralVoices.of(asking)?.let { v ->
        ConfirmDialog(
            title = stringResource(R.string.speech_neural_download_title, v.label),
            text = stringResource(R.string.speech_neural_download_text, v.megabytes),
            confirmLabel = stringResource(R.string.speech_neural_download),
            icon = Icons.Rounded.Download,
            onConfirm = {
                asking = null
                selectWhenReady = v.id
                store.download(v.id)
            },
            onDismiss = { asking = null },
        )
    }
    NeuralDeleteDialog(store, deleting, onDeleted = { id ->
        deleting = null
        onDeleted(id)
    }, onDismiss = { deleting = null })
}

/** Chiave salvata della voce naturale [id] (come quelle delle voci del telefono: `SpeechVoices.key`). */
internal fun neuralKey(id: String) = SpeechVoices.key(NeuralVoices.ENGINE, id)

@Composable
private fun NeuralDeleteDialog(store: NeuralVoiceStore, id: String?, onDeleted: (String) -> Unit, onDismiss: () -> Unit) {
    val v = NeuralVoices.of(id) ?: return
    ConfirmDialog(
        title = stringResource(R.string.speech_neural_delete_title, v.label),
        text = stringResource(R.string.speech_neural_delete_text, v.megabytes),
        confirmLabel = stringResource(R.string.speech_neural_delete_confirm),
        icon = Icons.Rounded.Delete,
        destructive = true,
        onConfirm = {
            store.delete(v.id)
            onDeleted(v.id)
        },
        onDismiss = onDismiss,
    )
}

@Composable
private fun NeuralVoiceRow(
    spec: NeuralVoiceSpec,
    installed: Boolean,
    download: VoiceDownload?,
    selected: Boolean,
    onTap: () -> Unit,
    onCancel: () -> Unit,
    onListen: () -> Unit,
    onDelete: () -> Unit,
) {
    val running = download as? VoiceDownload.Running
    val description = stringResource(
        when (spec.id) {
            "paola" -> R.string.speech_neural_voice_paola
            "riccardo" -> R.string.speech_neural_voice_riccardo
            else -> R.string.speech_neural_voice_alba
        },
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = running == null, role = Role.RadioButton, onClick = onTap)
            .padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = installed)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(spec.label, style = MaterialTheme.typography.bodyLarge)
            val (line, error) = when {
                installed -> description to false
                running != null -> stringResource(R.string.speech_neural_downloading, (running.progress * 100).toInt()) to false
                download is VoiceDownload.Failed ->
                    stringResource(if (download.noSpace) R.string.speech_neural_no_space else R.string.speech_neural_failed) to true
                else -> description + " · " + stringResource(R.string.speech_neural_size, spec.megabytes) to false
            }
            Text(
                line,
                style = MaterialTheme.typography.bodySmall,
                color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (running != null) {
                LinearProgressIndicator(progress = { running.progress }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            }
        }
        when {
            installed -> {
                IconButton(onClick = onListen) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.speech_listen, spec.label))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.speech_neural_delete, spec.label))
                }
            }
            running != null -> TextButton(onClick = onCancel) { Text(stringResource(android.R.string.cancel)) }
            else -> IconButton(onClick = onTap) {
                Icon(Icons.Rounded.Download, contentDescription = stringResource(R.string.speech_neural_download_title, spec.label))
            }
        }
    }
}

/**
 * Prova d'ascolto di una voce naturale nelle Impostazioni: una frase, poi la voce si libera. Si usa dal thread
 * principale; [stop] quando le Impostazioni si chiudono o parte un'altra prova.
 */
internal class NeuralPreview(private val context: Context) {
    private var reader: NeuralReader? = null
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    fun play(id: String, text: String, speed: Float) {
        stop()
        lateinit var r: NeuralReader
        r = NeuralReader(
            context.applicationContext, id, listOf(text), 0, speed, attributes,
            object : NeuralReader.Listener {
                override fun onDone() {
                    if (reader === r) stop()
                }

                override fun onError(piece: Int, error: Throwable) {
                    Failures.log("Prova della voce naturale non riuscita", error, onlyType = true)
                    if (reader === r) stop()
                }
            },
        )
        reader = r
        r.start()
    }

    fun stop() {
        reader?.release()
        reader = null
    }
}
