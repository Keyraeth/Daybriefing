package it.daybriefing.app.weather

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.WeatherUi
import it.daybriefing.app.dashboard.components.LocalToday
import it.daybriefing.app.dashboard.components.OfflineNote
import it.daybriefing.app.dashboard.tabs.TabCard
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.model.hourLabel
import it.daybriefing.app.data.settings.WeatherExtras
import it.daybriefing.app.data.weather.AirQuality
import it.daybriefing.app.data.weather.DayPoint
import it.daybriefing.app.data.weather.EventWeather
import it.daybriefing.app.data.weather.HourPoint
import it.daybriefing.app.data.weather.Pollen
import it.daybriefing.app.data.weather.WeatherDetail
import it.daybriefing.app.model.CityWeather
import it.daybriefing.app.model.LocalFahrenheit
import it.daybriefing.app.model.WeatherKind
import it.daybriefing.app.model.formatTemp
import it.daybriefing.app.ui.theme.StatusColors
import kotlinx.coroutines.ensureActive
import java.time.format.TextStyle
import java.util.Locale

/**
 * Scheda Meteo: per ogni luogo il tempo di adesso (percepita, umidità, vento e raffiche), le allerte,
 * le prossime 48 ore e i prossimi 7 giorni, alba, tramonto e indice UV.
 * Le previsioni dettagliate si scaricano solo quando si apre la scheda (e restano in cache 15 minuti).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeatherTab(
    weather: WeatherUi,
    loadDetail: suspend (cityId: String) -> Result<WeatherDetail>,
    onAddCity: () -> Unit,
    onRemoveCity: (String) -> Unit,
    onRefresh: () -> Unit,
    loadAir: suspend (cityId: String) -> Result<AirQuality> = { Result.failure(IllegalStateException()) },
    extras: WeatherExtras = WeatherExtras(),
    events: List<EventWeather> = emptyList(),
    onAllergies: (Set<Pollen>) -> Unit = {},
    onRainAlert: (Boolean) -> Unit = {},
    onEventWeather: (Boolean) -> Unit = {},
    /** Città toccata in 'Oggi': si apre su quella (poi [onFocusUsed]). */
    focusCityId: String? = null,
    onFocusUsed: () -> Unit = {},
    /** Senza connessione: un solo avviso sopra le città, i dati mostrati sono gli ultimi salvati. */
    offline: Boolean = false,
) {
    val f = LocalFahrenheit.current
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(focusCityId) {
        if (focusCityId != null) {
            selectedId = focusCityId
            onFocusUsed()
        }
    }
    val city = weather.cities.firstOrNull { it.id == selectedId } ?: weather.cities.firstOrNull()
    var detail by remember(city?.id) { mutableStateOf<WeatherDetail?>(null) }
    var air by remember(city?.id) { mutableStateOf<AirQuality?>(null) }
    var airFailed by remember(city?.id) { mutableStateOf(false) }
    var failed by remember(city?.id) { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    // Tornata la connessione si riscarica (prima si vedeva la copia salvata). Anche quando il meteo della città si
    // aggiorna (ritorno nell'app dopo 30 minuti, aggiornamento a mano): con la scheda lasciata aperta 48 ore e 7 giorni
    // restavano quelli dell'apertura. Le risposte restano in memoria 15 minuti (aria un'ora): entro quel tempo non si
    // riscarica niente.
    // ensureActive: un caricamento annullato da uno più nuovo non deve scrivere «non riuscito» (runCatching lo prende).
    LaunchedEffect(city, reload, offline) {
        val id = city?.id ?: return@LaunchedEffect
        failed = false
        val r = loadDetail(id)
        ensureActive()
        r.onSuccess { detail = it }.onFailure { failed = true }
    }
    LaunchedEffect(city, reload, offline) {
        val id = city?.id ?: return@LaunchedEffect
        airFailed = false
        val r = loadAir(id)
        ensureActive()
        r.onSuccess { air = it }.onFailure { airFailed = true }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().widthIn(max = 680.dp).align(Alignment.TopCenter),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (offline) item(key = "offline") { OfflineNote(stringResource(R.string.weather_offline_stale)) }
            // Luoghi
            item(key = "places") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    weather.cities.forEach { c ->
                        FilterChip(
                            selected = c.id == city?.id,
                            onClick = { selectedId = c.id },
                            label = { Text(c.name.ifBlank { stringResource(R.string.weather_current_location) }) },
                            leadingIcon = if (c.isGps) ({ Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp)) }) else null,
                        )
                    }
                    // Senza connessione non si possono cercare città.
                    if (!offline) AssistChip(onClick = onAddCity, label = { Text(stringResource(R.string.weather_add_city)) }, leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp)) })
                }
            }
            if (city == null) {
                item(key = "empty") {
                    Text(stringResource(R.string.weather_empty), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                return@LazyColumn
            }
            item(key = "now") { NowCard(city, detail, f) }
            if (city.alerts.isNotEmpty()) item(key = "alerts") {
                TabCard {
                    Column(Modifier.padding(16.dp)) { WeatherAlerts(city.alerts) }
                }
            }
            val d = detail
            if (d == null) {
                // Senza connessione e senza copia salvata: niente avvisi in più, basta quello in cima.
                if (!(offline && failed)) item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        if (failed) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(stringResource(R.string.weather_update_failed), style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = { reload++; onRefresh() }) { Text(stringResource(R.string.weather_retry)) }
                            }
                        } else {
                            CircularProgressIndicator()
                        }
                    }
                }
            } else {
                item(key = "hours") { HoursCard(d.hours, f) }
                item(key = "days") { DaysCard(d.days, f) }
                item(key = "sun") { SunCard(d) }
            }
            item(key = "air") { AirCard(air, extras.allergies, onAllergies, failed = airFailed) }
            item(key = "events") { EventsCard(extras, events, f, onEventWeather) }
            item(key = "rainAlert") { RainAlertCard(extras.rainAlert, onRainAlert) }
            item(key = "foot") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.weather_sources), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onRemoveCity(city.id) }) {
                        Text(stringResource(if (city.isGps) R.string.weather_stop_gps else R.string.weather_remove_city))
                    }
                }
            }
        }
    }
}

@Composable
private fun kindLabel(k: WeatherKind, night: Boolean): String = stringResource(
    when (k) {
        WeatherKind.SUNNY -> if (night) R.string.wkind_clear_night else R.string.wkind_sunny
        WeatherKind.CLOUDY -> R.string.wkind_cloudy
        WeatherKind.FOG -> R.string.wkind_fog
        WeatherKind.RAIN -> R.string.wkind_rain
        WeatherKind.SNOW -> R.string.wkind_snow
        WeatherKind.STORM -> R.string.wkind_storm
    },
)

@Composable
private fun NowCard(c: CityWeather, d: WeatherDetail?, f: Boolean) {
    val (icon, tint) = weatherVisual(c.kind, c.isNight)
    TabCard {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(64.dp))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(formatTemp(c.tempNow, f), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.SemiBold)
                    Text(kindLabel(c.kind, c.isNight), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.weather_min_max, formatTemp(c.tempMin, f), formatTemp(c.tempMax, f)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (d != null) {
                Spacer(Modifier.height(14.dp))
                StatsRow {
                    Stat(Icons.Rounded.Thermostat, stringResource(R.string.weather_feels), formatTemp(d.feelsNow, f))
                    Stat(Icons.Rounded.WaterDrop, stringResource(R.string.weather_humidity), "${d.humidity}%")
                    Stat(Icons.Rounded.Air, stringResource(R.string.weather_wind), "${d.windNow} km/h")
                    Stat(Icons.Rounded.Storm, stringResource(R.string.weather_gusts), "${d.gustNow} km/h")
                }
            }
        }
    }
}

/**
 * I valori sotto la temperatura: su una riga, distanziati come prima (`SpaceBetween`), se ci stanno interi; altrimenti
 * (carattere del telefono grande) su due righe da due. Prima la riga li stringeva comunque: con il carattere al doppio
 * «2 km/h4» e «PercepitaUmidità» si accavallavano e le raffiche andavano su quattro righe (revisione, punto 112).
 */
@Composable
private fun StatsRow(content: @Composable () -> Unit) {
    Layout(content) { items, c ->
        val gap = 8.dp.roundToPx()
        val width = c.maxWidth
        val oneRow = items.sumOf { it.maxIntrinsicWidth(c.maxHeight) } + gap * (items.size - 1) <= width
        if (oneRow) {
            val placed = items.map { it.measure(Constraints()) }
            val space = if (placed.size > 1) (width - placed.sumOf { it.width }) / (placed.size - 1) else 0
            layout(width, placed.maxOf { it.height }) {
                var x = 0
                placed.forEach { p -> p.placeRelative(x, 0); x += p.width + space }
            }
        } else {
            val half = width / 2
            val placed = items.map { it.measure(Constraints(maxWidth = half)) }
            val rows = placed.chunked(2)
            val rowGap = 12.dp.roundToPx()
            val heights = rows.map { r -> r.maxOf { it.height } }
            layout(width, heights.sum() + rowGap * (rows.size - 1)) {
                var y = 0
                rows.forEachIndexed { i, r ->
                    r.forEachIndexed { col, p -> p.placeRelative(col * half + (half - p.width) / 2, y) }
                    y += heights[i] + rowGap
                }
            }
        }
    }
}

@Composable
private fun Stat(icon: ImageVector, label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Le prossime 48 ore: ora, icona, temperatura, probabilità di pioggia (e millimetri), vento. */
@Composable
private fun HoursCard(hours: List<HourPoint>, f: Boolean) {
    TabCard {
        Column(Modifier.padding(vertical = 16.dp)) {
            Text(stringResource(R.string.weather_next_48h), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() })
            Spacer(Modifier.height(10.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(hours, key = { it.time.toString() }) { h ->
                    val (icon, tint) = weatherVisual(h.kind, h.night)
                    val midnight = h.time.hour == 0
                    Column(
                        Modifier
                            .width(58.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(if (midnight) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent)
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            if (midnight) h.time.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) else hourLabel(h.time.hour, twoDigits = true),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (midnight) FontWeight.Bold else null,
                        )
                        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                        Text(formatTemp(h.temp, f), style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${h.rainChance}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (h.rainChance >= 50) StatusColors.Rain else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (h.rainChance >= 50) FontWeight.Bold else null,
                        )
                        if (h.rainMm >= 0.1) Text(String.format(Locale.getDefault(), "%.1f mm", h.rainMm), style = MaterialTheme.typography.labelSmall, color = StatusColors.Rain, fontSize = 10.sp)
                        Text("${h.wind}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Text(stringResource(R.string.weather_hours_legend), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
    }
}

/** I prossimi 7 giorni, con una barra delle temperature confrontabile tra i giorni. */
@Composable
private fun DaysCard(days: List<DayPoint>, f: Boolean) {
    val lo = days.minOfOrNull { it.min } ?: 0
    val hi = (days.maxOfOrNull { it.max } ?: 1).coerceAtLeast(lo + 1)
    val today = LocalToday.current
    TabCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.weather_next_7d), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            days.forEach { d ->
                val (icon, tint) = weatherVisual(d.kind)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (d.date) {
                            today -> stringResource(R.string.todo_today)
                            today.plusDays(1) -> stringResource(R.string.todo_tomorrow)
                            else -> d.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).replaceFirstChar { it.titlecase() } + " ${d.date.dayOfMonth}"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.width(78.dp),
                    )
                    Icon(icon, contentDescription = kindLabel(d.kind, false), tint = tint, modifier = Modifier.size(22.dp))
                    Text(
                        if (d.rainChance > 0) "${d.rainChance}%" else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = StatusColors.Rain,
                        modifier = Modifier.width(40.dp),
                        textAlign = TextAlign.End,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(formatTemp(d.min, f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(36.dp), textAlign = TextAlign.End)
                    // Barra min–max sulla scala della settimana.
                    BoxWithConstraints(Modifier.weight(1f).height(6.dp).padding(horizontal = 6.dp)) {
                        val w = maxWidth
                        val start = w * ((d.min - lo).toFloat() / (hi - lo))
                        val len = (w * ((d.max - d.min).toFloat() / (hi - lo))).coerceAtLeast(6.dp)
                        Box(Modifier.fillMaxSize().clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest))
                        Box(Modifier.offset(x = start).width(len).fillMaxHeight().clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                    }
                    Text(formatTemp(d.max, f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(36.dp))
                }
                if (d.windMax >= 40 || d.rainMm >= 1) {
                    Text(
                        listOfNotNull(
                            if (d.rainMm >= 1) String.format(Locale.getDefault(), "%.0f mm", d.rainMm) else null,
                            if (d.windMax >= 40) stringResource(R.string.weather_wind_gusts, d.windMax, d.gustMax) else null,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 78.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SunCard(d: WeatherDetail) {
    val today = d.days.firstOrNull() ?: return
    TabCard {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceAround) {
            today.sunrise?.let { Stat(Icons.Rounded.WbTwilight, stringResource(R.string.weather_sunrise), hhmm(it)) }
            today.sunset?.let { Stat(Icons.Rounded.NightsStay, stringResource(R.string.weather_sunset), hhmm(it)) }
            today.uvMax?.let { uv ->
                val label = stringResource(
                    when {
                        uv < 3 -> R.string.uv_low
                        uv < 6 -> R.string.uv_moderate
                        uv < 8 -> R.string.uv_high
                        else -> R.string.uv_very_high
                    },
                )
                Stat(Icons.Rounded.WbSunny, stringResource(R.string.weather_uv), String.format(Locale.getDefault(), "%.0f · %s", uv, label))
            }
        }
    }
}
