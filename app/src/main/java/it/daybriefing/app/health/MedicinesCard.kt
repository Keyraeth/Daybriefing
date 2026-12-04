package it.daybriefing.app.health

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.LocalToday
import it.daybriefing.app.dashboard.components.SectionCard
import it.daybriefing.app.model.Dose
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.model.Clock
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.ui.theme.StatusColors
import java.time.LocalTime
import java.time.temporal.ChronoUnit

val MedicineAccent = Color(0xFF00897B)

/**
 * Dosi di oggi in ordine di orario. Quando sono tutte prese la lista si riduce a una riga
 * con la spunta verde (si può riaprire). Le scorte in esaurimento restano sempre visibili.
 */
@Composable
fun MedicinesCard(
    doses: List<Dose>,
    medicines: List<Medicine>,
    now: LocalTime,
    onToggle: (Dose) -> Unit,
    onOpen: (Medicine) -> Unit,
    onHistory: () -> Unit,
    modifier: Modifier = Modifier,
    /** Prese di oggi delle medicine al bisogno (id → orari). */
    asNeededToday: Map<Long, List<LocalTime>> = emptyMap(),
    onTakeAsNeeded: (Medicine) -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    val today = LocalToday.current
    val asNeeded = medicines.filter { it.asNeeded && !it.isFinished(today) && !it.notStarted(today) }
    val taken = doses.count { it.taken }
    val allTaken = doses.isNotEmpty() && taken == doses.size

    SectionCard(
        title = stringResource(R.string.medicines_title),
        icon = Icons.Rounded.Medication,
        accent = MedicineAccent,
        modifier = modifier,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (doses.isNotEmpty()) {
                    Text(
                        stringResource(R.string.tasks_progress, taken, doses.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (medicines.isNotEmpty()) {
                    IconButton(onClick = onHistory) {
                        Icon(Icons.Rounded.Insights, contentDescription = stringResource(R.string.medicines_history))
                    }
                }
            }
        },
    ) {
        when {
            doses.isEmpty() && asNeeded.isNotEmpty() -> Unit
            doses.isEmpty() -> Text(
                stringResource(R.string.medicines_none_today),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            allTaken && !expanded -> Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable { expanded = true }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = StatusColors.Success, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.medicines_all_taken),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { expanded = true }) { Text(stringResource(R.string.tasks_show)) }
            }
            else -> {
                doses.forEach { d ->
                    key(d.medicine.id, d.time) { DoseRow(d, now, onToggle, onOpen) }
                }
                if (allTaken) {
                    TextButton(onClick = { expanded = false }, modifier = Modifier.align(Alignment.End)) {
                        Text(stringResource(R.string.tasks_hide))
                    }
                }
            }
        }

        // Al bisogno: si segna quando la si prende.
        asNeeded.forEach { m -> key("prn", m.id) { AsNeededRow(m, asNeededToday[m.id].orEmpty(), onTakeAsNeeded, onOpen) } }

        medicines.filter { !it.isFinished(today) && it.isLowStock(today) }.forEach { m ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable { onOpen(m) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Warning, contentDescription = null, tint = StatusColors.Warning, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    (m.pillsLeft ?: 0).let { n -> pluralStringResource(R.plurals.medicine_low_stock_named, n, m.name, n) },
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusColors.Warning,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun DoseRow(d: Dose, now: LocalTime, onToggle: (Dose) -> Unit, onOpen: (Medicine) -> Unit) {
    val late = d.isLate(now)
    val timeStyle = MaterialTheme.typography.labelLarge
    // Con il carattere del telefono grande l'ora cresce: la colonna si allarga con lei, così «12:30 PM» resta
    // su una riga e il nome ha meno spazio (prima a 1.3 si leggeva «12:30 P»; scelta dell'utente del
    // 26/11/2026, revisione 108). `toDp` segue anche la crescita non lineare di Android 14 e successivi.
    val grow = with(LocalDensity.current) { timeStyle.fontSize.toDp().value / timeStyle.fontSize.value }
        .coerceAtLeast(1f)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable { onOpen(d.medicine) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            hhmm(d.time),
            style = timeStyle,
            fontWeight = FontWeight.SemiBold,
            color = if (late) StatusColors.Warning else MaterialTheme.colorScheme.onSurface,
            // A 12 ore «12:30 PM» non ci sta in 56 dp e andava a capo (orologio a 12 ore, 25/11/2026).
            modifier = Modifier.width((if (Clock.twelveHour) 80.dp else 56.dp) * grow),
            maxLines = 1,
        )
        Column(Modifier.weight(1f)) {
            Text(d.medicine.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    d.medicine.dose.ifBlank { null },
                    therapyProgress(d.medicine),
                    if (late) stringResource(R.string.medicine_late) else null,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = if (late) StatusColors.Warning else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (late) FontWeight.SemiBold else null,
            )
        }
        AnimatedContent(
            targetState = d.taken,
            transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.85f)) togetherWith fadeOut() },
            label = "doseButton",
        ) { taken ->
            if (taken) {
                FilledTonalButton(onClick = { onToggle(d) }) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.medicine_taken))
                }
            } else {
                Button(
                    onClick = { onToggle(d) },
                    colors = ButtonDefaults.buttonColors(containerColor = if (late) StatusColors.Warning else MedicineAccent),
                ) { Text(stringResource(R.string.medicine_take)) }
            }
        }
    }
}

/** "Giorno 3 di 7" per le terapie a termine. */
@Composable
internal fun therapyProgress(m: Medicine): String? {
    val end = m.endDate ?: return null
    val start = m.firstDay ?: return null
    val total = ChronoUnit.DAYS.between(start, end).toInt() + 1
    val day = ChronoUnit.DAYS.between(start, LocalToday.current).toInt() + 1
    if (day < 1 || total < 1) return null
    return stringResource(R.string.medicine_therapy_day, day.coerceAtMost(total), total)
}

@Composable
private fun AsNeededRow(m: Medicine, takenToday: List<LocalTime>, onTake: (Medicine) -> Unit, onOpen: (Medicine) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable { onOpen(m) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.medicine_prn_short),
            style = MaterialTheme.typography.labelMedium,
            color = MedicineAccent,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(56.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(m.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                if (takenToday.isEmpty()) {
                    m.dose.ifBlank { stringResource(R.string.medicine_prn) }
                } else {
                    pluralStringResource(R.plurals.medicine_prn_today, takenToday.size, takenToday.size, takenToday.sorted().joinToString(", ") { hhmm(it) })
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(onClick = { onTake(m) }) { Text(stringResource(R.string.medicine_prn_take)) }
    }
}
