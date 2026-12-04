package it.daybriefing.app.weather

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.LocalToday
import it.daybriefing.app.model.AlertLevel
import it.daybriefing.app.model.HazardType
import it.daybriefing.app.model.WeatherAlert
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.ui.theme.StatusColors
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

fun alertColor(level: AlertLevel): Color = when (level) {
    AlertLevel.RED -> StatusColors.AlertRed
    AlertLevel.ORANGE -> StatusColors.AlertOrange
    AlertLevel.YELLOW, AlertLevel.NONE -> StatusColors.AlertYellow
}

@StringRes
fun alertLevelLabel(level: AlertLevel): Int = when (level) {
    AlertLevel.RED -> R.string.alert_level_red
    AlertLevel.ORANGE -> R.string.alert_level_orange
    AlertLevel.YELLOW, AlertLevel.NONE -> R.string.alert_level_yellow
}

@StringRes
internal fun hazardLabel(h: HazardType): Int = when (h) {
    HazardType.WIND -> R.string.hazard_wind
    HazardType.SNOW_ICE -> R.string.hazard_snow_ice
    HazardType.THUNDERSTORM -> R.string.hazard_thunderstorm
    HazardType.FOG -> R.string.hazard_fog
    HazardType.HIGH_TEMPERATURE -> R.string.hazard_heat
    HazardType.LOW_TEMPERATURE -> R.string.hazard_cold
    HazardType.COASTAL -> R.string.hazard_coastal
    HazardType.FOREST_FIRE -> R.string.hazard_forest_fire
    HazardType.AVALANCHE -> R.string.hazard_avalanche
    HazardType.RAIN -> R.string.hazard_rain
    HazardType.FLOOD -> R.string.hazard_flood
    HazardType.RAIN_FLOOD -> R.string.hazard_rain_flood
    HazardType.OTHER -> R.string.hazard_other
}

/**
 * Allerte della città: un riquadro colorato per ogni livello di oggi (dal più grave),
 * poi una riga più discreta per quelle di domani. Toccando si apre la pagina MeteoAlarm.
 */
@Composable
fun WeatherAlerts(alerts: List<WeatherAlert>) {
    if (alerts.isEmpty()) return
    val uri = LocalUriHandler.current
    // Il giorno da `LocalToday`: cambiando a mezzanotte ridisegna le righe. Prima veniva dall'orologio letto solo
    // quando il riquadro si ridisegnava per altro, e «fino a domani» poteva restare per un'allerta che finisce oggi
    // (revisione, punto 99).
    val today = LocalToday.current
    val now = ZonedDateTime.now()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        alerts.filter { it.today }
            .groupBy { it.level }
            .toSortedMap(compareByDescending { it })
            .forEach { (level, group) ->
                val color = alertColor(level)
                val hazards = group.map { it.hazard }.distinct().map { stringResource(hazardLabel(it)) }
                val start = group.minOf { it.start }
                val end = group.maxOf { it.end }
                val link = group.firstNotNullOfOrNull { it.link }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .background(color.copy(alpha = 0.18f))
                        .clickable(enabled = link != null) { link?.let { runCatching { uri.openUri(it) } } }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Warning, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(alertLevelLabel(level)) + " · " + hazards.joinToString(", "),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            timeWindow(start, end, now, today),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

        val tomorrow = alerts.filter { !it.today }
        if (tomorrow.isNotEmpty()) {
            val top = tomorrow.maxOf { it.level }
            val hazards = tomorrow.filter { it.level == top }.map { it.hazard }.distinct()
                .map { stringResource(hazardLabel(it)).lowercase(Locale.getDefault()) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(MaterialTheme.shapes.extraSmall)
                        .background(alertColor(top)),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(
                        R.string.alert_tomorrow,
                        stringResource(alertLevelLabel(top)).lowercase(Locale.getDefault()),
                        hazards.joinToString(", "),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Text(
            stringResource(R.string.alert_source),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** "Dalle 13:00 · fino a domani alle 00:59", "Fino alle 23:59", ecc. */
@Composable
private fun timeWindow(start: ZonedDateTime, end: ZonedDateTime, now: ZonedDateTime, today: LocalDate): String {
    // Ore con `hhmm`, come nel resto dell'app (scelta dell'utente del 24/11/2026, consolidamento capitolo 5).
    fun hm(t: ZonedDateTime) = hhmm(t.toLocalTime())
    val parts = buildList {
        if (start.isAfter(now)) add(stringResource(R.string.alert_from, hm(start)))
        add(
            when (end.toLocalDate()) {
                today -> stringResource(R.string.alert_until_today, hm(end))
                today.plusDays(1) -> stringResource(R.string.alert_until_tomorrow, hm(end))
                else -> stringResource(
                    R.string.alert_until_date,
                    end.format(DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault())) + ", " + hm(end),
                )
            },
        )
    }
    return parts.joinToString(" · ").replaceFirstChar { it.titlecase(Locale.getDefault()) }
}
