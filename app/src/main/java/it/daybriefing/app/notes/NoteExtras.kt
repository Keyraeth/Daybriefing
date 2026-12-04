package it.daybriefing.app.notes

import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.LocalAppMessages
import it.daybriefing.app.dashboard.components.LocalToday
import it.daybriefing.app.model.Clock
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.data.notes.CheckItem
import it.daybriefing.app.data.notes.VoiceClip
import kotlinx.coroutines.delay
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

fun formatDuration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** Lista di controllo: caselle da spuntare, testo modificabile; "Invio" aggiunge la voce successiva. */
@Composable
fun ChecklistBlock(items: List<CheckItem>, ink: Color, onChange: (List<CheckItem>) -> Unit) {
    // Lista appena creata (una sola voce vuota): il cursore va subito lì.
    var focusIndex by remember { mutableStateOf(if (items.size == 1 && items[0].text.isEmpty()) 0 else null) }
    Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
        items.forEachIndexed { i, item ->
            val focus = remember { FocusRequester() }
            LaunchedEffect(focusIndex) { if (focusIndex == i) { runCatching { focus.requestFocus() }; focusIndex = null } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = item.done, onCheckedChange = { on -> onChange(items.toMutableList().also { it[i] = item.copy(done = on) }) })
                BasicTextField(
                    value = item.text,
                    onValueChange = { v -> onChange(items.toMutableList().also { it[i] = item.copy(text = v.replace("\n", "").take(300)) }) },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = if (item.done) ink.copy(alpha = 0.5f) else ink,
                        textDecoration = if (item.done) TextDecoration.LineThrough else null,
                    ),
                    cursorBrush = SolidColor(ink),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = {
                        onChange(items.toMutableList().also { it.add(i + 1, CheckItem("")) })
                        focusIndex = i + 1
                    }),
                    decorationBox = { inner ->
                        Box {
                            if (item.text.isEmpty()) Text(stringResource(R.string.checklist_item_hint), style = MaterialTheme.typography.bodyLarge.copy(color = ink.copy(alpha = 0.4f)))
                            inner()
                        }
                    },
                    modifier = Modifier.weight(1f).focusRequester(focus),
                )
                IconButton(onClick = { onChange(items.filterIndexed { j, _ -> j != i }) }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.checklist_remove), tint = ink.copy(alpha = 0.5f), modifier = Modifier.size(18.dp))
                }
            }
        }
        TextButton(onClick = { onChange(items + CheckItem("")); focusIndex = items.size }) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.checklist_add))
        }
    }
}

/** Promemoria: prima la data, poi l'ora. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderDialog(initial: Long?, onSet: (Long) -> Unit, onClear: (() -> Unit)?, onDismiss: () -> Unit) {
    val zone = ZoneId.systemDefault()
    // Proposta: tra un'ora, all'ora piena (alle 23 diventa mezzanotte di domani, non di oggi).
    val start = initial?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() }
        ?: LocalDateTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0)
    var date by remember { mutableStateOf<LocalDate?>(null) }
    var past by remember { mutableStateOf(false) }
    if (date == null) {
        val state = rememberDatePickerState(initialSelectedDateMillis = start.toLocalDate().toEpochDay() * 86_400_000L)
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(onClick = { state.selectedDateMillis?.let { ms -> date = LocalDate.ofEpochDay(ms / 86_400_000L) } }) { Text(stringResource(R.string.reminder_next)) }
            },
            dismissButton = {
                Row {
                    if (onClear != null) TextButton(onClick = { onClear(); onDismiss() }) { Text(stringResource(R.string.reminder_remove)) }
                    TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
                }
            },
        ) { DatePicker(state = state) }
    } else {
        val time = rememberTimePickerState(start.hour, start.minute, is24Hour = !Clock.twelveHour)
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.reminder_time)) },
            text = {
                Column {
                    TimePicker(state = time)
                    if (past) Text(stringResource(R.string.reminder_past), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val at = date!!.atTime(time.hour, time.minute).atZone(zone).toInstant().toEpochMilli()
                    // Un orario già passato non suonerebbe mai: si chiede di sceglierne un altro.
                    if (at <= System.currentTimeMillis()) { past = true; return@TextButton }
                    onSet(at)
                    onDismiss()
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

@Composable
fun reminderLabel(at: Long): String {
    val dt = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    val today = LocalToday.current
    val day = when (dt.toLocalDate()) {
        today -> stringResource(R.string.todo_today)
        today.plusDays(1) -> stringResource(R.string.events_tomorrow)
        else -> dt.toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }
    return "$day " + hhmm(dt.toLocalTime())
}

/** Note vocali: ascolta / ferma, durata, elimina. Un solo audio alla volta. */
@Composable
fun VoiceClipsBlock(clips: List<VoiceClip>, fileOf: (String) -> File?, ink: Color, onDelete: (VoiceClip) -> Unit) {
    var playing by remember { mutableStateOf<String?>(null) }
    var position by remember { mutableLongStateOf(0L) }
    val player = remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(Unit) { onDispose { player.value?.release(); player.value = null } }
    LaunchedEffect(playing) {
        while (playing != null) {
            position = runCatching { player.value?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)
            delay(250)
        }
    }
    // File rovinato o mancante: prima il tocco su «Ascolta» non faceva niente; ora la striscia in basso lo dice
    // (scelta dell'utente del 26/11/2026, revisione 87).
    val messages = LocalAppMessages.current
    val unplayable = stringResource(R.string.voice_unplayable)
    fun stop() { player.value?.release(); player.value = null; playing = null; position = 0 }
    fun play(c: VoiceClip) {
        stop()
        val f = fileOf(c.file)?.takeIf { it.exists() }
        if (f == null) { messages.show(unplayable); return }
        val mp = MediaPlayer()
        // File rovinato o illeggibile: il lettore si rilascia subito, altrimenti restava occupato fino alla chiusura
        // dell'app (revisione, punto 87).
        player.value = runLogged("Nota vocale non riprodotta") {
            mp.apply {
                setDataSource(f.absolutePath)
                setOnCompletionListener { stop() }
                // Errore che arriva solo durante l'ascolto: si ferma e si dice, come per un file che non parte.
                setOnErrorListener { _, _, _ -> stop(); messages.show(unplayable); true }
                prepare()
                start()
            }
        }.onFailure { mp.release(); messages.show(unplayable) }.getOrNull()
        if (player.value != null) playing = c.file
    }
    var confirm by remember { mutableStateOf<VoiceClip?>(null) }
    Column {
        clips.forEach { c ->
            val isPlaying = playing == c.file
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (isPlaying) stop() else play(c) }) {
                    Icon(
                        if (isPlaying) Icons.Rounded.StopCircle else Icons.Rounded.PlayCircle,
                        contentDescription = stringResource(if (isPlaying) R.string.voice_stop else R.string.voice_play),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                Column(Modifier.weight(1f)) {
                    LinearProgressIndicator(
                        progress = { if (isPlaying && c.durationMs > 0) (position.toFloat() / c.durationMs).coerceIn(0f, 1f) else 0f },
                        modifier = Modifier.fillMaxWidth(),
                        drawStopIndicator = {},
                    )
                    Text(
                        (if (isPlaying) formatDuration(position) + " / " else "") + formatDuration(c.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = ink.copy(alpha = 0.7f),
                    )
                }
                IconButton(onClick = { confirm = c }) {
                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.voice_delete), tint = ink.copy(alpha = 0.5f))
                }
            }
        }
    }
    confirm?.let { c ->
        ConfirmDialog(
            text = stringResource(R.string.voice_delete_confirm),
            confirmLabel = stringResource(R.string.deadline_delete),
            onConfirm = { if (playing == c.file) stop(); onDelete(c); confirm = null },
            onDismiss = { confirm = null },
        )
    }
}

/**
 * Registrazione di una nota vocale: parte subito, si vede il tempo, "Salva" o "Annulla". Audio AAC mono, leggero
 * (circa 250 KB al minuto), salvato solo nella memoria privata dell'app. Massimo 10 minuti.
 */
@Composable
fun VoiceRecorderDialog(file: File, onSaved: (VoiceClip) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var started by remember { mutableLongStateOf(0L) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var failed by remember { mutableStateOf(false) }
    DisposableEffect(file) {
        var made: MediaRecorder? = null
        val r = runCatching {
            @Suppress("DEPRECATION")
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()).also { made = it }.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioChannels(1)
                setAudioSamplingRate(22_050)
                setAudioEncodingBitRate(32_000)
                setMaxDuration(10 * 60_000)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
        }.onFailure {
            // Registrazione che non parte (es. microfono occupato o negato): prepare() ha già creato il file, che restava
            // vuoto in notes_audio, e il registratore non veniva rilasciato (revisione, punto 49).
            failed = true
            made?.release()
            file.delete()
        }.getOrNull()
        recorder = r
        started = SystemClock.elapsedRealtime()
        onDispose {
            // Uscendo senza salvare: si ferma e si butta il file.
            recorder?.let { rec -> runCatching { rec.stop() }; rec.release(); file.delete() }
            recorder = null
        }
    }
    LaunchedEffect(recorder) {
        while (recorder != null) {
            elapsed = SystemClock.elapsedRealtime() - started
            if (elapsed >= 10 * 60_000L) break
            delay(200)
        }
    }
    fun save() {
        val rec = recorder ?: return
        val ok = runCatching { rec.stop() }.isSuccess
        rec.release()
        recorder = null
        if (ok && file.length() > 0) onSaved(VoiceClip(file.name, elapsed)) else file.delete()
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = {},
        icon = { Icon(Icons.Rounded.Mic, contentDescription = null, tint = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) },
        title = { Text(stringResource(if (failed) R.string.voice_failed else R.string.voice_recording)) },
        text = { if (!failed) Text(formatDuration(elapsed), style = MaterialTheme.typography.displaySmall) },
        confirmButton = { if (!failed) TextButton(onClick = ::save) { Text(stringResource(R.string.deadline_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
