package it.daybriefing.app.backup

import android.content.res.Resources
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CardMembership
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.shortDate
import it.daybriefing.app.data.backup.BackupFile
import it.daybriefing.app.data.backup.BackupPart
import it.daybriefing.app.data.backup.BackupRetention
import it.daybriefing.app.data.backup.DriveFile
import it.daybriefing.app.data.backup.RestoreReport
import it.daybriefing.app.data.backup.includedParts
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.ui.Outcome
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Prima di "Crea backup": l'utente sceglie le sezioni da mettere nel file. I dati di salute partono accesi solo se
 * l'utente ha scelto di includerli nel backup automatico.
 */
@Composable
fun BackupExportDialog(includeHealth: Boolean, onExport: (Set<BackupPart>) -> Unit, onDismiss: () -> Unit) =
    BackupPartsDialog(
        title = stringResource(R.string.backup_export_title),
        text = stringResource(R.string.backup_export_text),
        confirmLabel = stringResource(R.string.settings_backup_export),
        initial = BackupPart.full(includeHealth),
        onConfirm = onExport,
        onDismiss = onDismiss,
    )

/**
 * Sezioni del backup automatico (cartella o Drive). Se l'utente ne toglie qualcuna, un avviso ricorda che resta
 * solo nei backup già fatti, che a poco a poco si cancellano ([BackupRetention]).
 */
@Composable
fun BackupAutoPartsDialog(current: Set<BackupPart>, onSave: (Set<BackupPart>) -> Unit, onDismiss: () -> Unit) =
    BackupPartsDialog(
        title = stringResource(R.string.backup_auto_parts_title),
        text = stringResource(R.string.backup_auto_parts_text),
        confirmLabel = stringResource(R.string.backup_auto_parts_save),
        initial = current,
        onConfirm = onSave,
        onDismiss = onDismiss,
        warning = { chosen ->
            if ((current - chosen).isEmpty()) null
            else pluralStringResource(R.plurals.backup_auto_parts_removed, BackupRetention.MONTHS, BackupRetention.RECENT, BackupRetention.MONTHS)
        },
    )

/**
 * Dopo aver scelto un backup: l'utente sceglie quali sezioni ripristinare (tra quelle del file, tutte accese).
 * Solo quelle si sostituiscono sul telefono, le altre restano come sono.
 */
@Composable
fun BackupRestoreDialog(file: BackupFile, onRestore: (Set<BackupPart>) -> Unit, onDismiss: () -> Unit) {
    val inFile = file.includedParts()
    val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(file.createdAt), ZoneId.systemDefault())
    BackupPartsDialog(
        title = stringResource(R.string.backup_restore_title),
        text = stringResource(R.string.backup_restore_text, shortDate(at.toLocalDate()), hhmm(at.toLocalTime())),
        confirmLabel = stringResource(R.string.settings_backup_import),
        initial = inFile,
        available = BackupPart.entries.filter { it in inFile },
        onConfirm = onRestore,
        onDismiss = onDismiss,
    )
}

/**
 * Elenco delle sezioni con le caselle: "Seleziona tutto" accende o spegne ogni voce; senza nessuna voce scelta non
 * si può confermare. [warning] = avviso (o null) per la scelta del momento.
 */
@Composable
private fun BackupPartsDialog(
    title: String,
    text: String,
    confirmLabel: String,
    initial: Set<BackupPart>,
    onConfirm: (Set<BackupPart>) -> Unit,
    onDismiss: () -> Unit,
    available: List<BackupPart> = BackupPart.entries,
    warning: @Composable (Set<BackupPart>) -> String? = { null },
) {
    var names by rememberSaveable { mutableStateOf(initial.map { it.name }) }
    val chosen = available.filter { it.name in names }.toSet()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            // L'elenco scorre; l'avviso resta fermo sotto, sempre visibile.
            Column {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Text(text, style = MaterialTheme.typography.bodyMedium)
                    PartsList(available, chosen) { names = it.map { p -> p.name } }
                }
                val note = if (chosen.isEmpty()) stringResource(R.string.backup_export_none) else warning(chosen)
                if (note != null) {
                    HorizontalDivider()
                    Text(
                        note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(chosen) }, enabled = chosen.isNotEmpty()) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

/** "Seleziona tutto" (se c'è più di una voce) e una casella per ogni sezione. */
@Composable
private fun PartsList(available: List<BackupPart>, chosen: Set<BackupPart>, onChange: (Set<BackupPart>) -> Unit) {
    if (available.size > 1) {
        val all = chosen.size == available.size
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clip(MaterialTheme.shapes.small)
                .toggleable(value = all, role = Role.Switch) { on -> onChange(if (on) available.toSet() else emptySet()) }
                .padding(vertical = 6.dp),
        ) {
            Text(stringResource(R.string.backup_select_all), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Switch(checked = all, onCheckedChange = null)
        }
        HorizontalDivider()
    }
    available.forEach { p ->
        val on = p in chosen
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                .toggleable(value = on, role = Role.Checkbox) { now -> onChange(if (now) chosen + p else chosen - p) }
                .padding(vertical = 2.dp),
        ) {
            Checkbox(checked = on, onCheckedChange = null, modifier = Modifier.padding(8.dp))
            Icon(partIcon(p), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(partLabel(p)), style = MaterialTheme.typography.bodyLarge)
                if (p.health) {
                    Text(stringResource(R.string.backup_part_health), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * Backup su Google Drive, dal più recente: data, ora e sezioni contenute (per quelli di prima le sezioni si vedono
 * dopo averlo scelto). [loadingId] = backup che si sta scaricando.
 */
@Composable
fun DriveBackupsDialog(files: List<DriveFile>, loadingId: String?, onPick: (DriveFile) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.drive_pick_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.drive_pick_text), style = MaterialTheme.typography.bodyMedium)
                files.forEach { f ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                            .clickable(enabled = loadingId == null) { onPick(f) }
                            .padding(vertical = 8.dp),
                    ) {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(driveFileLabel(f), style = MaterialTheme.typography.bodyLarge)
                            val parts = f.parts
                            Text(
                                if (parts == null) stringResource(R.string.drive_pick_parts_unknown)
                                else BackupPart.entries.filter { it in parts }.map { stringResource(partLabel(it)) }.joinToString(", "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (loadingId == f.id) {
                            Spacer(Modifier.width(8.dp))
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

/** "lun 16 nov · 14:30" dall'ora di caricamento su Drive; se manca, il giorno dal nome del file. */
private fun driveFileLabel(f: DriveFile): String {
    val at = f.createdTime?.let { t -> runCatching { LocalDateTime.ofInstant(Instant.parse(t), ZoneId.systemDefault()) }.getOrNull() }
    return when {
        at != null -> shortDate(at.toLocalDate()) + " · " + hhmm(at.toLocalTime())
        else -> BackupRetention.dateOf(f.name)?.let { shortDate(it) } ?: f.name
    }
}

/**
 * Messaggio dopo «Ripristina backup» da file: il nome della sezione se è una sola, altrimenti quante sono. Prima
 * contava solo scadenze, medicine, attività, fonti e città e con le sole Note diceva «0» a tutto (revisione, punto 66,
 * 19/11/2026). Quante sono è un plurale (revisione, punto 103).
 */
internal fun restoredMessage(parts: Set<BackupPart>, label: (Int) -> String): Outcome =
    parts.singleOrNull()?.let { Outcome(R.string.backup_restored_one, listOf(label(partLabel(it)))) }
        ?: Outcome(R.plurals.backup_restored_many, listOf(parts.size), quantity = parts.size)

/**
 * Messaggio del ripristino con le foto e le note vocali che non si sono potute rimettere («Backup ripristinato: Note.
 * 1 nota vocale non è stata rimessa»): prima diceva «riuscito» e basta (revisione, punto 85; testo scelto
 * dall'utente il 25/11/2026). Senza file mancanti il messaggio resta [text].
 */
internal fun withMissingFiles(r: Resources, text: String, missing: RestoreReport): String {
    val photos = missing.missingPhotos.takeIf { it > 0 }?.let { r.getQuantityString(R.plurals.backup_missing_photos, it, it) }
    val voice = missing.missingVoiceNotes.takeIf { it > 0 }?.let { r.getQuantityString(R.plurals.backup_missing_voice_notes, it, it) }
    val tail = when {
        photos != null && voice != null -> r.getString(R.string.backup_missing_both, photos, voice)
        photos != null -> r.getQuantityString(R.plurals.backup_missing_one_kind, missing.missingPhotos, photos)
        voice != null -> r.getQuantityString(R.plurals.backup_missing_one_kind, missing.missingVoiceNotes, voice)
        else -> return text
    }
    return r.getString(R.string.backup_restored_with_missing, text, tail)
}

private fun partLabel(p: BackupPart): Int = when (p) {
    BackupPart.WEATHER -> R.string.backup_part_weather
    BackupPart.DEADLINES -> R.string.backup_part_deadlines
    BackupPart.BIRTHDAYS -> R.string.backup_part_birthdays
    BackupPart.TASKS -> R.string.backup_part_tasks
    BackupPart.MEDICINES -> R.string.backup_part_medicines
    BackupPart.MOOD -> R.string.backup_part_mood
    BackupPart.CYCLE -> R.string.backup_part_cycle
    BackupPart.MONEY -> R.string.backup_part_money
    BackupPart.NOTES -> R.string.backup_part_notes
    BackupPart.NEWS -> R.string.backup_part_news
    BackupPart.THEMES -> R.string.backup_part_themes
    BackupPart.SETTINGS -> R.string.backup_part_settings
    BackupPart.NEWS_HISTORY -> R.string.backup_part_news_history
    BackupPart.SHOPPING -> R.string.backup_part_shopping
    BackupPart.DIETS -> R.string.backup_part_diets
    BackupPart.LOYALTY -> R.string.loyalty_title
}

private fun partIcon(p: BackupPart): ImageVector = when (p) {
    BackupPart.WEATHER -> Icons.Rounded.WbSunny
    BackupPart.DEADLINES -> Icons.Rounded.Event
    BackupPart.BIRTHDAYS -> Icons.Rounded.Cake
    BackupPart.TASKS -> Icons.Rounded.Checklist
    BackupPart.MEDICINES -> Icons.Rounded.Medication
    BackupPart.MOOD -> Icons.Rounded.Mood
    BackupPart.CYCLE -> Icons.Rounded.WaterDrop
    BackupPart.MONEY -> Icons.Rounded.Payments
    BackupPart.NOTES -> Icons.AutoMirrored.Rounded.Notes
    BackupPart.NEWS -> Icons.Rounded.Newspaper
    BackupPart.THEMES -> Icons.Rounded.Palette
    BackupPart.SETTINGS -> Icons.Rounded.Settings
    BackupPart.NEWS_HISTORY -> Icons.Rounded.History
    BackupPart.SHOPPING -> Icons.Rounded.ShoppingCart
    BackupPart.DIETS -> Icons.Rounded.Restaurant
    BackupPart.LOYALTY -> Icons.Rounded.CardMembership
}
