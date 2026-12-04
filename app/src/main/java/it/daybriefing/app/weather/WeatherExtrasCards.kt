package it.daybriefing.app.weather

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.LocalToday
import it.daybriefing.app.dashboard.tabs.TabCard
import it.daybriefing.app.dashboard.tabs.TitledCard
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.dashboard.components.SwitchRow
import it.daybriefing.app.data.settings.WeatherExtras
import it.daybriefing.app.data.weather.AirLevels
import it.daybriefing.app.data.weather.AirQuality
import it.daybriefing.app.data.weather.AqiLevel
import it.daybriefing.app.data.weather.EventWeather
import it.daybriefing.app.data.weather.Level
import it.daybriefing.app.data.weather.Pollen
import it.daybriefing.app.model.formatTemp
import it.daybriefing.app.ui.theme.StatusColors
import java.time.format.DateTimeFormatter

@Composable
fun pollenName(p: Pollen): String = stringResource(
    when (p) {
        Pollen.ALDER -> R.string.pollen_alder
        Pollen.BIRCH -> R.string.pollen_birch
        Pollen.GRASS -> R.string.pollen_grass
        Pollen.MUGWORT -> R.string.pollen_mugwort
        Pollen.OLIVE -> R.string.pollen_olive
        Pollen.RAGWEED -> R.string.pollen_ragweed
    },
)

@Composable
private fun levelLabel(l: Level): String = stringResource(
    when (l) {
        Level.LOW -> R.string.level_low
        Level.MODERATE -> R.string.level_moderate
        Level.HIGH -> R.string.level_high
        Level.VERY_HIGH -> R.string.level_very_high
    },
)

private fun levelColor(l: Level): Color = when (l) {
    Level.LOW -> StatusColors.Success
    Level.MODERATE -> StatusColors.AlertYellow
    Level.HIGH -> StatusColors.AlertOrange
    Level.VERY_HIGH -> StatusColors.AlertRed
}

private fun aqiColor(l: AqiLevel): Color = when (l) {
    AqiLevel.GOOD -> Color(0xFF50C878)
    AqiLevel.FAIR -> Color(0xFF8BC34A)
    AqiLevel.MODERATE -> StatusColors.AlertYellow
    AqiLevel.POOR -> StatusColors.AlertOrange
    AqiLevel.VERY_POOR -> StatusColors.AlertRed
    AqiLevel.EXTREMELY_POOR -> Color(0xFF8E24AA)
}

@Composable
private fun aqiLabel(l: AqiLevel): String = stringResource(
    when (l) {
        AqiLevel.GOOD -> R.string.aqi_good
        AqiLevel.FAIR -> R.string.aqi_fair
        AqiLevel.MODERATE -> R.string.aqi_moderate
        AqiLevel.POOR -> R.string.aqi_poor
        AqiLevel.VERY_POOR -> R.string.aqi_very_poor
        AqiLevel.EXTREMELY_POOR -> R.string.aqi_extremely_poor
    },
)

/** Qualità dell'aria (indice europeo) e pollini di oggi e domani, con le allergie dell'utente evidenziate. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AirCard(air: AirQuality?, allergies: Set<Pollen>, onAllergies: (Set<Pollen>) -> Unit, failed: Boolean = false) {
    TitledCard(Icons.Rounded.Air, stringResource(R.string.air_title), spacing = 10.dp) {
        // Dati non arrivati (senza connessione e senza copia salvata): restano solo le allergie.
        if (air == null && !failed) {
            Text(
                stringResource(R.string.air_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@TitledCard
        }
        if (air != null) AirData(air, allergies)
        HorizontalDivider()
        Text(stringResource(R.string.pollen_allergies), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.pollen_allergies_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pollen.entries.forEach { p ->
                FilterChip(
                    selected = p in allergies,
                    onClick = { onAllergies(if (p in allergies) allergies - p else allergies + p) },
                    label = { Text(pollenName(p)) },
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.AirData(air: AirQuality, allergies: Set<Pollen>) {
        air.aqi?.let { v ->
            val l = AirLevels.aqi(v)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(aqiColor(l)), contentAlignment = Alignment.Center) {
                    Text("$v", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color(0xFF1B1B1F))
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(aqiLabel(l), style = MaterialTheme.typography.titleSmall)
                    val parts = listOfNotNull(
                        air.pm25?.let { "PM2.5 $it" }, air.pm10?.let { "PM10 $it" }, air.ozone?.let { "O₃ $it" }, air.no2?.let { "NO₂ $it" },
                    )
                    if (parts.isNotEmpty()) Text(parts.joinToString(" · ") + " µg/m³", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (air.hasPollen) {
            HorizontalDivider()
            Text(stringResource(R.string.pollen_title), style = MaterialTheme.typography.titleSmall)
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                Text(stringResource(R.string.todo_today), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(96.dp))
                Text(stringResource(R.string.pollen_tomorrow), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(96.dp))
            }
            Pollen.entries.filter { it in air.pollenToday || it in air.pollenTomorrow }.forEach { p ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        pollenName(p),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (p in allergies) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    LevelPill(air.pollenToday[p]?.let { AirLevels.pollen(p, it) }, Modifier.width(96.dp))
                    LevelPill(air.pollenTomorrow[p]?.let { AirLevels.pollen(p, it) }, Modifier.width(96.dp))
                }
            }
        } else {
            Text(stringResource(R.string.pollen_not_here), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
}

@Composable
private fun LevelPill(l: Level?, modifier: Modifier) {
    Box(modifier) {
        if (l == null) {
            Text("—", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(levelColor(l)))
                Spacer(Modifier.width(6.dp))
                Text(levelLabel(l), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Meteo dei luoghi degli impegni (facoltativo: legge il calendario del telefono). */
@Composable
fun EventsCard(extras: WeatherExtras, events: List<EventWeather>, fahrenheit: Boolean, onEventWeather: (Boolean) -> Unit) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) onEventWeather(true) }
    TabCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SwitchRow(Icons.AutoMirrored.Rounded.EventNote, R.string.events_weather, R.string.events_weather_desc, extras.eventWeather) { on ->
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
                if (!on || granted) onEventWeather(on) else permission.launch(Manifest.permission.READ_CALENDAR)
            }
            if (extras.eventWeather) {
                if (events.isEmpty()) {
                    Text(stringResource(R.string.events_weather_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                events.forEach { e -> EventWeatherRow(e, fahrenheit) }
            }
        }
    }
}

@Composable
fun EventWeatherRow(e: EventWeather, fahrenheit: Boolean) {
    val (icon, color) = weatherVisual(e.kind, e.night)
    val today = LocalToday.current
    val day = when (e.start.toLocalDate()) {
        today -> stringResource(R.string.todo_today)
        today.plusDays(1) -> stringResource(R.string.events_tomorrow)
        else -> e.start.format(DateTimeFormatter.ofPattern("EEE d"))
    }
    val time = if (e.allDay) "" else " " + hhmm(e.start.toLocalTime())
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.title.ifBlank { e.place }, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            Text("$day$time · ${e.place}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(formatTemp(e.temp, fahrenheit), style = MaterialTheme.typography.titleSmall)
            if (e.rainChance >= 20) Text("${e.rainChance}%", style = MaterialTheme.typography.bodySmall, color = StatusColors.Rain)
        }
    }
}

/** "Avvisami se sta per piovere": notifica quando la pioggia è attesa entro un'ora. */
@Composable
fun RainAlertCard(on: Boolean, onChange: (Boolean) -> Unit) {
    TabCard {
        Column(Modifier.padding(16.dp)) {
            SwitchRow(Icons.Rounded.Umbrella, R.string.rain_alert, R.string.rain_alert_desc, on, onChange)
        }
    }
}
