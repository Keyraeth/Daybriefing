package it.daybriefing.app.weather

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import it.daybriefing.app.dashboard.components.LocalSectionCollapse
import it.daybriefing.app.dashboard.components.SectionCard
import it.daybriefing.app.dashboard.components.rememberReduceMotion
import it.daybriefing.app.model.formatTemp
import it.daybriefing.app.model.Clock
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.model.hourLabel
import it.daybriefing.app.model.onTheHour
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import androidx.compose.foundation.clickable
import androidx.compose.runtime.saveable.rememberSaveable
import it.daybriefing.app.model.HazardType
import it.daybriefing.app.dashboard.WeatherUi
import it.daybriefing.app.model.AlertLevel
import it.daybriefing.app.model.CityWeather
import it.daybriefing.app.model.HourlyRain
import it.daybriefing.app.model.LocalFahrenheit
import it.daybriefing.app.model.WeatherKind
import it.daybriefing.app.ui.theme.StatusColors

@Composable
fun WeatherCard(
    weather: WeatherUi,
    onAddCity: () -> Unit,
    onRemoveCity: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    /** Righe in più sotto le città (pollini alti, meteo di un impegno), già scritte. */
    notes: List<Pair<ImageVector, String>> = emptyList(),
    /** La città mostrata adesso (per aprire la scheda Meteo proprio su quella). */
    onShownCity: (String?) -> Unit = {},
    /** Senza connessione: lo dice già l'avviso in cima a 'Oggi', qui niente «Aggiornamento non riuscito». */
    offline: Boolean = false,
) {
    val cities = weather.cities
    val pager = rememberPagerState { cities.size }
    val collapsed = LocalSectionCollapse.current?.collapsed == true
    // Da compressa la città si cambia toccando i puntini; riaprendo, la pagina resta quella scelta.
    var page by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(pager.currentPage) { if (!collapsed) page = pager.currentPage }
    LaunchedEffect(collapsed) { if (!collapsed && cities.isNotEmpty()) pager.scrollToPage(page.coerceIn(0, cities.lastIndex)) }
    val current = if (collapsed) page.coerceIn(0, cities.lastIndex.coerceAtLeast(0)) else pager.currentPage
    val shown = cities.getOrNull(current)
    val shownId = shown?.id
    LaunchedEffect(shownId) { onShownCity(shownId) }

    SectionCard(
        title = stringResource(R.string.weather_title),
        icon = weatherVisual(shown?.kind ?: WeatherKind.SUNNY, shown?.isNight == true).first,
        accent = StatusColors.Rain,
        modifier = modifier,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (weather.loading && cities.isNotEmpty()) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                }
                // Sezione compressa: il tempo della città mostrata riassunto in icone.
                if (collapsed && shown != null) {
                    WeatherSummaryIcons(shown)
                    Spacer(Modifier.width(10.dp))
                }
                if (cities.size > 1) {
                    // Per TalkBack: quale città si vede e quante sono; prima i puntini non avevano nome (collaudo 25.5).
                    val cityName = shown?.name?.ifBlank { null } ?: stringResource(R.string.weather_current_location)
                    val position = stringResource(R.string.weather_city_position, cityName, current + 1, cities.size)
                    Box(
                        Modifier
                            .semantics { contentDescription = position }
                            .clip(CircleShape)
                            .clickable(enabled = collapsed, onClickLabel = stringResource(R.string.weather_next_city)) {
                                page = (current + 1) % cities.size
                            }
                            .padding(6.dp),
                    ) { PageDots(cities.size, current) }
                }
            }
        },
    ) {
        when {
            cities.isNotEmpty() -> {
                HorizontalPager(state = pager, pageSpacing = 16.dp, verticalAlignment = Alignment.Top) { page ->
                    val city = cities[page]
                    CityPage(city, onRemove = { onRemoveCity(city.id) })
                }
                notes.forEach { (icon, text) ->
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (weather.error && !offline) {
                    StatusLine(stringResource(R.string.weather_update_failed), stringResource(R.string.weather_retry), onRetry)
                } else if (weather.gpsUnavailable) {
                    StatusLine(stringResource(R.string.weather_gps_unavailable), null, null)
                }
            }
            !weather.loadedOnce || weather.loading -> WeatherSkeleton()
            weather.error -> {
                Text(stringResource(R.string.weather_update_failed), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onRetry) { Text(stringResource(R.string.weather_retry)) }
            }
            else -> {
                Text(
                    stringResource(
                        if (weather.gpsUnavailable) R.string.weather_gps_unavailable else R.string.weather_empty,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(onClick = onAddCity) {
                    Icon(Icons.Rounded.AddLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.weather_add_city))
                }
            }
        }
    }
}

/** Icona e colore per ogni tipo di tempo. */
fun weatherVisual(kind: WeatherKind, night: Boolean = false): Pair<ImageVector, Color> = when (kind) {
    WeatherKind.SUNNY -> if (night) Icons.Rounded.Bedtime to Color(0xFF7986CB) else Icons.Rounded.WbSunny to Color(0xFFFFB300)
    WeatherKind.CLOUDY -> Icons.Rounded.Cloud to Color(0xFF90A4AE)
    // Nessuna icona "nebbia" nella libreria Material: la nuvola si legge meglio di tre righe (sembrano un menu).
    WeatherKind.FOG -> Icons.Rounded.Cloud to Color(0xFFB0BEC5)
    WeatherKind.RAIN -> Icons.Rounded.WaterDrop to StatusColors.Rain
    WeatherKind.SNOW -> Icons.Rounded.AcUnit to Color(0xFF4FC3F7)
    WeatherKind.STORM -> Icons.Rounded.Thunderstorm to Color(0xFF5C6BC0)
}

@Composable
private fun StatusLine(text: String, action: String?, onAction: (() -> Unit)?) {
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
    }
}

/** Segnaposto pulsante mentre arrivano i dati (niente spinner a tutto schermo). */
@Composable
private fun WeatherSkeleton() {
    val alpha = if (rememberReduceMotion()) 0.6f else {
        val t = rememberInfiniteTransition(label = "skeleton")
        val a by t.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.8f,
            animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
            label = "skeletonAlpha",
        )
        a
    }
    val c = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    Column(Modifier.graphicsLayer { this.alpha = alpha }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(c))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth(0.5f).height(14.dp).clip(CircleShape).background(c))
                Box(Modifier.fillMaxWidth(0.35f).height(10.dp).clip(CircleShape).background(c))
            }
            Box(Modifier.size(width = 64.dp, height = 40.dp).clip(MaterialTheme.shapes.small).background(c))
        }
        Box(Modifier.fillMaxWidth(0.7f).height(14.dp).clip(CircleShape).background(c))
        Box(Modifier.fillMaxWidth().height(56.dp).clip(MaterialTheme.shapes.small).background(c))
    }
}

@Composable
private fun CityPage(city: CityWeather, onRemove: () -> Unit) {
    val fahrenheit = LocalFahrenheit.current
    var menuOpen by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedWeatherIcon(city.kind, city.isNight)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (city.isGps) {
                        Icon(
                            Icons.Rounded.MyLocation,
                            contentDescription = stringResource(R.string.weather_current_location),
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        city.name.ifBlank { stringResource(R.string.weather_current_location) },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                    )
                }
                Text(
                    stringResource(R.string.weather_min_max, formatTemp(city.tempMin, fahrenheit), formatTemp(city.tempMax, fahrenheit)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                formatTemp(city.tempNow, fahrenheit),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Light,
            )
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.weather_more))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = {
                            Text(stringResource(if (city.isGps) R.string.weather_stop_gps else R.string.weather_remove_city))
                        },
                        leadingIcon = {
                            Icon(if (city.isGps) Icons.Rounded.LocationOff else Icons.Rounded.Delete, contentDescription = null)
                        },
                        onClick = {
                            menuOpen = false
                            onRemove()
                        },
                    )
                }
            }
        }

        WeatherAlerts(city.alerts)

        val rainingNow = city.rainingNow()
        val rainHour = city.firstRainHour()
        val wet = rainingNow || rainHour != null
        // Con un'allerta in corso "giornata asciutta, niente ombrello" suonerebbe come un "tutto bene":
        // diciamo solo che pioggia non è prevista, senza la spunta verde.
        val dryWithAlert = !wet && city.alerts.isNotEmpty()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                when {
                    wet -> Icons.Rounded.Umbrella
                    dryWithAlert -> Icons.Rounded.WaterDrop
                    else -> Icons.Rounded.CheckCircle
                },
                contentDescription = null,
                tint = when {
                    wet -> StatusColors.Rain
                    dryWithAlert -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> StatusColors.Success
                },
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                when {
                    rainingNow -> stringResource(R.string.weather_raining_now)
                    rainHour != null -> stringResource(R.string.weather_umbrella_from, onTheHour(rainHour))
                    dryWithAlert -> stringResource(R.string.weather_no_rain_rest_of_day)
                    else -> stringResource(R.string.weather_dry_day)
                },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
        }

        RainStrip(city.rain)

        // La sera conta di più domani: anteprima in una riga.
        val tomorrow = city.tomorrow
        if (tomorrow != null && java.time.LocalTime.now().hour >= 18) {
            val (icon, tint) = weatherVisual(tomorrow.kind)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .semantics(mergeDescendants = true) {},
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.weather_tomorrow) + ": " +
                        formatTemp(tomorrow.tempMin, fahrenheit) + " – " + formatTemp(tomorrow.tempMax, fahrenheit) + " · " +
                        (tomorrow.rainHour?.let { stringResource(R.string.weather_tomorrow_rain, onTheHour(it)) } ?: stringResource(R.string.weather_tomorrow_dry)),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/** Barre orarie della probabilità di pioggia, che "crescono" all'apertura. */
@Composable
private fun RainStrip(rain: List<HourlyRain>) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }

    // Per TalkBack: una frase riassuntiva al posto delle singole barre. L'ora come orario («alle 00:00»): con il
    // numero solo TalkBack leggeva «alle 0» (revisione, punto 106).
    val peak = rain.maxByOrNull { it.probability }
    val summary = peak?.let { stringResource(R.string.a11y_rain_strip, it.probability, hhmm(it.hour, 0)) }
    Column(Modifier.clearAndSetSemantics { if (summary != null) contentDescription = summary }) {
        Text(
            stringResource(R.string.weather_rain_chance),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            rain.forEachIndexed { i, h ->
                val fraction by animateFloatAsState(
                    targetValue = if (started) h.probability / 100f else 0f,
                    animationSpec = tween(500, delayMillis = i * 20, easing = FastOutSlowInEasing),
                    label = "rainBar",
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(fraction.coerceAtLeast(0.04f))
                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                        .background(StatusColors.Rain.copy(alpha = 0.25f + 0.75f * h.probability / 100f)),
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            rain.forEachIndexed { i, h ->
                // A 12 ore «12 PM» è più larga della sua casella: resta centrata sulla barra e si allarga sulle
                // caselle vuote accanto invece di essere tagliata (orologio a 12 ore, 25/11/2026, trovato dal revisore).
                // La prima e l'ultima partono dal bordo, se no metà scritta esce dal riquadro (provato su emulator-5556).
                // A 24 ore la scritta ci sta: sempre al centro, come prima.
                val align = when {
                    !Clock.twelveHour -> Alignment.CenterHorizontally
                    i == 0 -> Alignment.Start
                    i == rain.lastIndex -> Alignment.End
                    else -> Alignment.CenterHorizontally
                }
                Text(
                    if (h.hour % 3 == 0) hourLabel(h.hour, twoDigits = false) else "",
                    modifier = Modifier.weight(1f).wrapContentWidth(align, unbounded = true),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** Icona meteo con un'animazione leggera e continua (sole che ruota, pioggia che "cade", nuvola che scorre). */
@Composable
private fun AnimatedWeatherIcon(kind: WeatherKind, night: Boolean) {
    val still = rememberReduceMotion()
    var wave = 0f
    var spin = 0f
    if (!still) {
        val t = rememberInfiniteTransition(label = "weatherIcon")
        val w by t.animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "wave",
        )
        val s by t.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing)),
            label = "spin",
        )
        wave = w
        spin = s
    }
    val (icon, color) = weatherVisual(kind, night)
    Box(
        Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.15f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier
                .size(32.dp)
                .graphicsLayer {
                    when (kind) {
                        // La luna oscilla appena, il sole ruota lentamente.
                        WeatherKind.SUNNY -> if (night) rotationZ = wave * 6f else rotationZ = spin
                        WeatherKind.CLOUDY -> translationX = wave * 3.dp.toPx()
                        // Tutti gli altri tempi, anche quelli che si aggiungeranno, salgono e scendono appena.
                        else -> translationY = wave * 2.dp.toPx()
                    }
                },
        )
    }
}

@Composable
private fun PageDots(count: Int, current: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val width by animateDpAsState(if (i == current) 16.dp else 6.dp, label = "dot")
            Box(
                Modifier
                    .height(6.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(
                        if (i == current) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant,
                    ),
            )
        }
    }
}

/**
 * Riassunto a icone per la sezione compressa: tempo di adesso, ombrello se pioverà, vento forte,
 * caldo/freddo intensi e, per ogni allerta di oggi, il triangolo del colore del livello accanto al pericolo.
 */
@Composable
private fun WeatherSummaryIcons(city: CityWeather) {
    data class Item(val icon: ImageVector, val tint: Color, val label: String, val arrow: ImageVector? = null)
    // Il tempo di adesso è già nell'icona della sezione: qui solo ciò che serve sapere in più.
    val items = mutableListOf<Item>()
    val todayAlerts = city.alerts.filter { it.today }.sortedByDescending { it.level }.distinctBy { it.hazard }
    val hazards = todayAlerts.map { it.hazard }.toSet()
    val rainHazards = setOf(HazardType.RAIN, HazardType.FLOOD, HazardType.RAIN_FLOOD)

    @Composable
    fun hazardItem(h: HazardType): Item = when (h) {
        HazardType.WIND -> Item(Icons.Rounded.Air, Color(0xFF78909C), stringResource(R.string.wx_wind))
        HazardType.THUNDERSTORM -> Item(Icons.Rounded.Thunderstorm, Color(0xFF5C6BC0), "")
        HazardType.RAIN, HazardType.FLOOD, HazardType.RAIN_FLOOD -> Item(Icons.Rounded.Umbrella, StatusColors.Rain, "")
        HazardType.SNOW_ICE -> Item(Icons.Rounded.AcUnit, Color(0xFF4FC3F7), "")
        HazardType.HIGH_TEMPERATURE -> Item(Icons.Rounded.WbSunny, Color(0xFFF57C00), "", Icons.Rounded.ArrowUpward)
        HazardType.LOW_TEMPERATURE -> Item(Icons.Rounded.AcUnit, Color(0xFF1E88E5), "", Icons.Rounded.ArrowDownward)
        HazardType.FOREST_FIRE -> Item(Icons.Rounded.LocalFireDepartment, Color(0xFFE64A19), "")
        HazardType.COASTAL -> Item(Icons.Rounded.Waves, StatusColors.Rain, "")
        HazardType.FOG -> Item(Icons.Rounded.Cloud, Color(0xFFB0BEC5), "")
        // Tutti gli altri pericoli (valanghe, «altro» e quelli che si aggiungeranno): il segnale generico.
        else -> Item(Icons.Rounded.Warning, MaterialTheme.colorScheme.onSurfaceVariant, "")
    }

    // Senza allerte: ombrello, vento, caldo e freddo dalle previsioni (stesse icone delle allerte, con la descrizione).
    if ((city.rainingNow() || city.firstRainHour() != null) && hazards.none { it in rainHazards }) {
        items += hazardItem(HazardType.RAIN).copy(label = stringResource(R.string.wx_rain))
    }
    if (city.windy && HazardType.WIND !in hazards) items += hazardItem(HazardType.WIND)
    if (city.veryHot && HazardType.HIGH_TEMPERATURE !in hazards) {
        items += hazardItem(HazardType.HIGH_TEMPERATURE).copy(label = stringResource(R.string.wx_heat))
    }
    if (city.veryCold && HazardType.LOW_TEMPERATURE !in hazards) {
        items += hazardItem(HazardType.LOW_TEMPERATURE).copy(label = stringResource(R.string.wx_cold))
    }

    val levelLabels = mapOf(
        AlertLevel.YELLOW to stringResource(R.string.alert_level_yellow),
        AlertLevel.ORANGE to stringResource(R.string.alert_level_orange),
        AlertLevel.RED to stringResource(R.string.alert_level_red),
    )
    val description = (items.mapNotNull { it.label.ifBlank { null } } +
        todayAlerts.map { a -> stringResource(R.string.wx_alert, levelLabels[a.level].orEmpty(), stringResource(hazardLabel(a.hazard))) })
        .joinToString(", ")
    val alertItems = todayAlerts.map { a -> a.level to hazardItem(a.hazard) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.clearAndSetSemantics { contentDescription = description },
    ) {
        items.forEach { SummaryIcon(it.icon, it.tint, it.arrow) }
        // Allerte: triangolo del colore del livello vicino all'icona del pericolo.
        alertItems.forEach { (level, h) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Warning, contentDescription = null, tint = alertColor(level), modifier = Modifier.size(18.dp))
                SummaryIcon(h.icon, h.tint, h.arrow)
            }
        }
    }
}

@Composable
private fun SummaryIcon(icon: ImageVector, tint: Color, arrow: ImageVector?) {
    Box(Modifier.size(22.dp)) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp).align(Alignment.Center))
        // Freccia su (caldo) o giù (freddo) nell'angolo.
        if (arrow != null) {
            Icon(
                arrow,
                contentDescription = null,
                tint = tint,
                modifier = Modifier
                    .size(12.dp)
                    .align(Alignment.BottomEnd)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow, CircleShape),
            )
        }
    }
}
