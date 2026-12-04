package it.daybriefing.app.dashboard

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalContext
import it.daybriefing.app.news.ReadAloudRequest
import it.daybriefing.app.news.SpeechVoice
import it.daybriefing.app.news.SpeechVoices
import java.util.Locale
import it.daybriefing.app.news.rememberReadAloud
import it.daybriefing.app.weather.alertColor
import it.daybriefing.app.weather.alertLevelLabel
import it.daybriefing.app.weather.pollenName
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.data.parcels.ParcelStatus
import it.daybriefing.app.dashboard.components.*
import it.daybriefing.app.model.AlertLevel
import it.daybriefing.app.ui.theme.StatusColors
import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.Clock
import it.daybriefing.app.model.onTheHour
import it.daybriefing.app.model.LocalFahrenheit
import it.daybriefing.app.model.tempValue
import it.daybriefing.app.ordering.OrderMode
import java.time.LocalDate
import java.time.LocalTime

/**
 * Intestazione di 'Oggi' (consolidamento, capitolo 8: prima in fondo a `DashboardScreen.kt`, con lo stesso codice): barra in
 * alto con nome, data, ricerca, impostazioni e ordine delle sezioni ([DashboardTopBar]), saluto con le chip di sintesi
 * ([SummaryHeader]) e riepilogo letto ad alta voce.
 */

/** "Pollini alti oggi: …" (solo quelli a cui l'utente è allergico); null se non ce ne sono. */
@Composable
internal fun pollenHighText(state: DashboardUiState): String? =
    if (state.pollenHigh.isEmpty()) null
    else stringResource(R.string.pollen_high_today, state.pollenHigh.map { p -> pollenName(p) }.joinToString(", "))

/** Pioggia di oggi nella città: "Piove adesso", "Pioggia alle …" o "Niente pioggia oggi". */
@Composable
private fun rainText(raining: Boolean, rainHour: Int?): String = when {
    raining -> stringResource(R.string.summary_raining_now)
    rainHour != null -> stringResource(R.string.summary_rain_at, onTheHour(rainHour))
    else -> stringResource(R.string.summary_no_rain)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DashboardTopBar(
    mode: OrderMode,
    onModeChange: (OrderMode) -> Unit,
    /** Il giorno arriva dallo stato: letto qui dentro con `LocalDate.now()` restava quello di ieri dopo mezzanotte. */
    today: LocalDate,
    onOpenSettings: () -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    showOrder: Boolean = true,
    onMenu: (() -> Unit)? = null,
    /** Cerchietto per passare alla giornata di un'altra persona del gruppo (vuoto se non si è in un gruppo). */
    profile: @Composable () -> Unit = {},
) {
    var menuOpen by remember { mutableStateOf(false) }
    val todayLabel = remember(today) { longDayLabel(today) }
    // Altezza per le due righe (nome e data) anche con il carattere del telefono grande: con 64 dp fissi la data
    // restava tagliata a metà (collaudo 25.3). Con il carattere normale resta 64 dp.
    val barHeight = with(LocalDensity.current) {
        maxOf(TopAppBarDefaults.TopAppBarExpandedHeight, MaterialTheme.typography.titleLarge.lineHeight.toDp() + MaterialTheme.typography.labelMedium.lineHeight.toDp() + 16.dp)
    }
    TopAppBar(
        expandedHeight = barHeight,
        navigationIcon = {
            if (onMenu != null) IconButton(onClick = onMenu) { Icon(Icons.Rounded.Menu, contentDescription = stringResource(R.string.nav_open_menu)) }
        },
        title = {
            Column {
                Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold)
                // Una riga sola, che si rimpicciolisce se non ci sta: con il carattere grande andava a capo e
                // «novembre» restava fuori dall'intestazione (collaudo 25.3).
                FitText(
                    todayLabel,
                    style = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                )
            }
        },
        actions = {
            profile()
            IconButton(onClick = onSearch) {
                Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.search_title))
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.settings_title))
            }
            if (showOrder) Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Rounded.SwapVert, contentDescription = stringResource(R.string.order_title))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    Text(
                        stringResource(R.string.order_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    listOf(
                        OrderMode.DYNAMIC to R.string.order_dynamic,
                        OrderMode.FIXED_DEFAULT to R.string.order_fixed,
                        OrderMode.MANUAL to R.string.order_manual,
                    ).forEach { (m, label) ->
                        DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            leadingIcon = { RadioButton(selected = m == mode, onClick = null) },
                            onClick = {
                                onModeChange(m)
                                menuOpen = false
                            },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.order_customize)) },
                        leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onOpenSettings()
                        },
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        modifier = modifier,
    )
}

/** "Il tuo giorno in 3 secondi": saluto + chip di sintesi; toccando una chip si salta alla sezione. */
@Composable
internal fun SummaryHeader(state: DashboardUiState, onJump: (SectionType) -> Unit, modifier: Modifier = Modifier) {
    val greeting = when (LocalTime.now().hour) {
        in 0..12 -> R.string.greeting_morning
        in 13..17 -> R.string.greeting_afternoon
        else -> R.string.greeting_evening
    }
    // La lettura continua anche uscendo da 'Oggi', con il lettore nella tendina (scelta dell'utente del 25/11/2026).
    val voice = rememberReadAloud("summary", SpeechVoice.of(state.reading))
    val context = LocalContext.current
    val fahrenheit = LocalFahrenheit.current
    val pollen = pollenHighText(state)
    // Sfondo scelto in Impostazioni › Aspetto (niente, sfumatura o foto).
    HeaderBannerBox(state.appearance.banner, state.appearance.bannerPhoto, modifier) { onBanner ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(greeting),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            // Il riepilogo letto ad alta voce. Il pulsante c'è sempre: senza sintesi vocale il tocco mostra una striscia che
            // spiega cosa fare (scelta dell'utente del 26/11/2026, revisione 120).
            // Il testo si prepara al tocco, con i dati di quel momento (il saluto è quello scritto sullo schermo, come prima).
            // Nella tendina: «Riepilogo di oggi» e «Daybriefing».
            IconButton(onClick = {
                voice.toggle {
                    ReadAloudRequest(
                        title = context.getString(R.string.read_aloud_summary_title),
                        subtitle = context.getString(R.string.app_name),
                        text = spokenSummary(context, state, greeting, fahrenheit, pollen),
                        // Il riepilogo è nella lingua dell'app, non per forza quella del telefono (revisione, punto 110).
                        language = SpeechVoices.locale(SpeechVoices.textLanguage(context), Locale.getDefault()),
                    )
                }
            }) {
                Icon(
                    if (voice.playing) Icons.Rounded.StopCircle else Icons.Rounded.Headphones,
                    contentDescription = stringResource(if (voice.playing) R.string.reader_listen_stop else R.string.summary_listen),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Allerta più grave di oggi tra tutte le città: è la prima cosa da sapere.
            val worstCity = state.cities.maxByOrNull { it.alert }
            if (worstCity != null && worstCity.alert != AlertLevel.NONE) {
                val cityName = worstCity.name.ifBlank { stringResource(R.string.weather_current_location) }
                SummaryChip(
                    onBanner,
                    text = stringResource(alertLevelLabel(worstCity.alert)) + " · " + cityName,
                    icon = Icons.Rounded.Warning,
                    tint = alertColor(worstCity.alert),
                ) { onJump(SectionType.WEATHER) }
            }
            state.cities.firstOrNull()?.let { city ->
                val rainHour = city.firstRainHour()
                val now = city.rainingNow()
                SummaryChip(
                    onBanner,
                    text = rainText(now, rainHour),
                    icon = if (now || rainHour != null) Icons.Rounded.Umbrella else Icons.Rounded.WbSunny,
                ) { onJump(SectionType.WEATHER) }
            }
            val deadlines = state.visibleDeadlines.size
            if (deadlines > 0) {
                val urgent = state.visibleDeadlines.any { it.daysLeft(state.today) <= 0 }
                SummaryChip(
                    onBanner,
                    pluralStringResource(R.plurals.summary_deadlines, deadlines, deadlines),
                    Icons.Rounded.Event,
                    tint = if (urgent) StatusColors.AlertRed else null,
                ) {
                    onJump(SectionType.DEADLINES)
                }
            }
            val pendingMeds = state.doses.count { !it.taken }
            if (pendingMeds > 0) {
                val late = state.doses.any { it.isLate(LocalTime.now()) }
                SummaryChip(
                    onBanner,
                    pluralStringResource(R.plurals.summary_medicines, pendingMeds, pendingMeds),
                    Icons.Rounded.Medication,
                    tint = if (late) StatusColors.Warning else null,
                ) {
                    onJump(SectionType.MEDICINES)
                }
            }
            if (state.tasks.isNotEmpty() || state.todos.isNotEmpty()) {
                val late = state.todos.any { it.isLate(state.today, LocalTime.now()) }
                SummaryChip(
                    onBanner,
                    (state.tasks.size + state.todos.size).let { total -> pluralStringResource(R.plurals.summary_tasks, total, state.tasks.count { it.done } + state.todos.count { it.done }, total) },
                    Icons.Rounded.Checklist,
                    tint = if (late) StatusColors.Warning else null,
                ) { onJump(SectionType.TASKS) }
            }
            val toBuy = state.shoppingToday.filterNot { it.completed }.sumOf { l -> l.items.count { !it.bought } }
            if (toBuy > 0) {
                SummaryChip(onBanner, stringResource(R.string.summary_shopping, toBuy), Icons.Rounded.ShoppingCart) { onJump(SectionType.SHOPPING) }
            }
            val arriving = state.parcelsToday.count { it.status != ParcelStatus.DELIVERED }
            if (arriving > 0) {
                SummaryChip(onBanner, stringResource(R.string.summary_parcels, arriving), Icons.Rounded.LocalShipping) { onJump(SectionType.PARCELS) }
            }
            if (state.pricesBelow.isNotEmpty()) {
                SummaryChip(onBanner, stringResource(R.string.summary_prices, state.pricesBelow.size), Icons.Rounded.Sell, tint = StatusColors.Success) { onJump(SectionType.PRICES) }
            }
            // Tutte le nuove (state.news sono solo le prime 60, per il riquadro: il numero restava fermo).
            val fresh = state.newsUnread
            if (state.followsSomething && fresh > 0) {
                SummaryChip(onBanner, pluralStringResource(R.plurals.summary_news, fresh, fresh), Icons.Rounded.Newspaper) {
                    onJump(SectionType.NEWS)
                }
            }
        }
    }
}

/**
 * Il riepilogo della giornata scritto per essere ascoltato ([SpokenSummary], modo «Amichevole» del 25/11/2026): meteo
 * della prima città, scadenze, compleanni, medicine (col nome solo se l'utente lo sceglie), cose da fare, notizie.
 */
private fun spokenSummary(context: Context, state: DashboardUiState, @StringRes greeting: Int, fahrenheit: Boolean, pollen: String?): String {
    val weather = state.cities.firstOrNull()?.let { c ->
        SpokenWeather(
            city = c.name.ifBlank { null },
            now = tempValue(c.tempNow, fahrenheit),
            min = tempValue(c.tempMin, fahrenheit),
            max = tempValue(c.tempMax, fahrenheit),
            alert = c.alert,
            rainingNow = c.rainingNow(),
            rainHour = c.firstRainHour(),
        )
    }
    val res = context.resources
    return SpokenSummary.build(
        w = ResourceSpokenWords(res, Clock.twelveHour),
        greeting = res.getString(greeting),
        today = state.today,
        weather = weather,
        pollen = pollen?.let { "$it." },
        deadlines = state.visibleDeadlines,
        birthdays = state.visibleBirthdays,
        doses = state.doses,
        todos = state.todos,
        medicineNames = state.reading.speakMedicineNames,
        // Tutte le nuove per il numero (state.news sono solo le prime 60), i titoli dalle prime della lista.
        newsCount = if (state.followsSomething) state.newsUnread else 0,
        newsTitles = state.news.filter { it.isNew }.take(SpokenSummary.MAX_NEWS).map { it.title },
    )
}

@Composable
private fun SummaryChip(onBanner: Boolean, text: String, icon: ImageVector, tint: Color? = null, onClick: () -> Unit) {
    // Sopra uno sfondo (sfumatura o foto) la chip ha un fondo pieno, così si legge sempre.
    val base = if (onBanner) MaterialTheme.colorScheme.surface else Color.Transparent
    AssistChip(
        onClick = onClick,
        label = { Text(text, fontWeight = if (tint != null) FontWeight.SemiBold else null) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
        shape = MaterialTheme.shapes.small,
        colors = if (tint != null) {
            AssistChipDefaults.assistChipColors(
                containerColor = tint.copy(alpha = 0.15f).compositeOver(base),
                leadingIconContentColor = tint,
            )
        } else {
            AssistChipDefaults.assistChipColors(containerColor = base)
        },
        border = if (tint != null) AssistChipDefaults.assistChipBorder(enabled = true, borderColor = tint) else AssistChipDefaults.assistChipBorder(enabled = true),
    )
}
