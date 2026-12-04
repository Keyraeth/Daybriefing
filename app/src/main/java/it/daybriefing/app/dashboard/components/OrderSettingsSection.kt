package it.daybriefing.app.dashboard.components

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.model.SectionType
import it.daybriefing.app.ordering.OrderMode
import it.daybriefing.app.ordering.OrderSettings
import it.daybriefing.app.ordering.SectionOrdering
import it.daybriefing.app.ordering.SectionPriority
import it.daybriefing.app.ordering.priorityOf

@StringRes
fun sectionLabel(t: SectionType): Int = when (t) {
    SectionType.WEATHER -> R.string.weather_title
    SectionType.DEADLINES -> R.string.deadlines_title
    SectionType.MEDICINES -> R.string.medicines_title
    SectionType.TASKS -> R.string.section_tasks
    SectionType.NEWS -> R.string.news_title
    SectionType.MOOD -> R.string.mood_title
    SectionType.CYCLE -> R.string.cycle_title
    SectionType.SHOPPING -> R.string.shop_title
    SectionType.DIET -> R.string.section_diet
    SectionType.PARCELS -> R.string.parcels_title
    SectionType.PRICES -> R.string.prices_title
}

/**
 * Ordine delle sezioni, come deciso con l'utente:
 * - per urgenza (predefinito), con priorità personalizzabile per ogni sezione;
 * - mai riordinare (ordine fisso predefinito);
 * - ordine manuale fisso.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderSettingsSection(
    settings: OrderSettings,
    onMode: (OrderMode) -> Unit,
    onPriority: (SectionType, SectionPriority) -> Unit,
    onWeatherOnTop: (Boolean) -> Unit,
    onMove: (SectionType, Int) -> Unit,
) {
    // Il titolo «Ordine delle sezioni» è nella riga che apre la sezione (`SettingsGroup`, 28/11/2026).
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            Triple(OrderMode.DYNAMIC, R.string.order_dynamic, R.string.order_dynamic_desc),
            Triple(OrderMode.FIXED_DEFAULT, R.string.order_fixed, R.string.order_fixed_desc),
            Triple(OrderMode.MANUAL, R.string.order_manual, R.string.order_manual_desc),
        ).forEach { (mode, title, desc) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .selectable(selected = settings.mode == mode, role = Role.RadioButton, onClick = { onMode(mode) })
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = settings.mode == mode, onClick = null)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        AnimatedContent(targetState = settings.mode, label = "orderDetails") { mode ->
            Column(
                Modifier.padding(start = 8.dp, top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when (mode) {
                    OrderMode.DYNAMIC -> {
                        // Scelta dell'utente del 30/11/2026: acceso all'inizio; toccare una priorità del meteo lo spegne.
                        SwitchRow(
                            Icons.Rounded.WbSunny,
                            R.string.order_weather_on_top,
                            R.string.order_weather_on_top_desc,
                            settings.weatherOnTop,
                            onWeatherOnTop,
                        )
                        Text(
                            stringResource(R.string.order_priority_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val longestWord = singleLineWidth(
                            SectionOrdering.DEFAULT_ORDER.flatMap { stringResource(sectionLabel(it)).split(' ') },
                            LocalTextStyle.current,
                        )
                        BoxWithConstraints {
                            // Con il carattere del telefono molto grande il nome va sopra i pulsanti: accanto, in poco
                            // spazio, andava a capo a metà parola («Weathe / r») (collaudo 25.3). Lo stesso quando accanto
                            // ai pulsanti (252 dp fissi) non ci sta la parola più lunga: con la dimensione di
                            // visualizzazione al massimo lo schermo è stretto e i nomi si leggevano una lettera per riga
                            // anche con il carattere a 1.3 (giro 14, revisione 127).
                            val stacked = LocalDensity.current.fontScale > 1.3f || maxWidth - 260.dp < longestWord
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                SectionOrdering.DEFAULT_ORDER.forEach { t ->
                                    // Con il meteo sempre in cima la sua priorità non conta: più chiara, ma si tocca
                                    // ancora (e spegne «Meteo sempre in cima»).
                                    val pinned = settings.weatherOnTop && t == SectionType.WEATHER
                                    val buttons: @Composable (Modifier) -> Unit = { m ->
                                        SingleChoiceSegmentedButtonRow(if (pinned) m.alpha(0.45f) else m) {
                                            SectionPriority.entries.forEachIndexed { i, p ->
                                                SegmentedButton(
                                                    selected = settings.priorityOf(t) == p,
                                                    onClick = { onPriority(t, p) },
                                                    shape = SegmentedButtonDefaults.itemShape(i, SectionPriority.entries.size),
                                                    icon = {},
                                                ) {
                                                    // Si rimpicciolisce se non ci sta, invece di diventare «Norm».
                                                    FitText(
                                                        stringResource(
                                                            when (p) {
                                                                SectionPriority.LOW -> R.string.priority_low
                                                                SectionPriority.NORMAL -> R.string.priority_normal
                                                                SectionPriority.HIGH -> R.string.priority_high
                                                            },
                                                        ),
                                                        style = MaterialTheme.typography.labelMedium,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (stacked) {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(stringResource(sectionLabel(t)))
                                            buttons(Modifier.fillMaxWidth())
                                        }
                                    } else Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            stringResource(sectionLabel(t)),
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        // Larghezza fissa: i nomi lunghi vanno a capo invece di essere tagliati.
                                        buttons(Modifier.width(252.dp))
                                    }
                                }
                            }
                        }
                    }
                    OrderMode.MANUAL -> {
                        val order = (settings.manualOrder + SectionOrdering.DEFAULT_ORDER).distinct()
                        order.forEachIndexed { i, t ->
                            val name = stringResource(sectionLabel(t))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${i + 1}.", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(28.dp))
                                Text(name, modifier = Modifier.weight(1f))
                                IconButton(onClick = { onMove(t, -1) }, enabled = i > 0) {
                                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.order_move_up, name))
                                }
                                IconButton(onClick = { onMove(t, +1) }, enabled = i < order.lastIndex) {
                                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.order_move_down, name))
                                }
                            }
                        }
                    }
                    OrderMode.FIXED_DEFAULT -> Unit
                }
            }
        }
    }
}
