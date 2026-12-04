package it.daybriefing.app.dashboard

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.FitText
import it.daybriefing.app.data.settings.NavPrefs
import it.daybriefing.app.data.settings.NavStyle
import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.enumOrNull

/**
 * Le schede dell'app: "Oggi" (tutte le sezioni in breve) e una scheda dettagliata per ogni sezione.
 * L'intestazione dell'app resta sempre in alto. Tutte le schede ci sono sempre; Umore e Ciclo, se non attivati,
 * mancano solo dalla scheda Oggi.
 */
enum class AppTab(@param:StringRes val label: Int, val icon: ImageVector, val section: SectionType? = null) {
    TODAY(R.string.tab_today, Icons.Rounded.WbSunny),
    CALENDAR(R.string.tab_calendar, Icons.Rounded.CalendarMonth),
    WEATHER(R.string.weather_title, Icons.Rounded.Cloud, SectionType.WEATHER),
    DEADLINES(R.string.deadlines_title, Icons.Rounded.Event, SectionType.DEADLINES),
    MEDICINES(R.string.medicines_title, Icons.Rounded.Medication, SectionType.MEDICINES),
    TASKS(R.string.section_tasks, Icons.Rounded.Checklist, SectionType.TASKS),
    NEWS(R.string.news_title, Icons.Rounded.Newspaper, SectionType.NEWS),
    NOTES(R.string.tab_notes, Icons.Rounded.EditNote),
    MONEY(R.string.tab_money, Icons.Rounded.Payments),
    MONTH(R.string.tab_month, Icons.Rounded.Insights),
    MOOD(R.string.mood_title, Icons.Rounded.Mood, SectionType.MOOD),
    CYCLE(R.string.cycle_title, Icons.Rounded.WaterDrop, SectionType.CYCLE);

    companion object {
        /** Lista della spesa e dieta non hanno una scheda propria: stanno in Spese. */
        fun of(section: SectionType): AppTab = entries.firstOrNull { it.section == section } ?: MONEY
        fun byName(n: String): AppTab? = enumOrNull<AppTab>(n)

        /**
         * Ordine sullo schermo (schede in alto, menu laterale, «Altro», scelte delle Impostazioni, barra in basso),
         * per argomento: scelta dell'utente del 30/11/2026. È una lista a parte perché l'ordine dell'enum non si
         * cambia (`SavedNamesTest`): una scheda nuova va in fondo all'enum e qui nel posto che sceglie l'utente.
         */
        val ORDER: List<AppTab> = listOf(
            TODAY,
            CALENDAR, TASKS, DEADLINES, NOTES,
            MONEY,
            WEATHER, NEWS,
            MEDICINES, MOOD, CYCLE, MONTH,
        )

        /** Le schede nella navigazione: tutte tranne quelle tolte dall'utente. Oggi c'è sempre. */
        fun visible(hidden: Set<String>): List<AppTab> = ORDER.filter { it == TODAY || it.name !in hidden }
    }
}

// ---------------- Stile 1: barra in basso + "Altro" ----------------

@Composable
fun AppBottomBar(barTabs: List<AppTab>, current: AppTab, onSelect: (AppTab) -> Unit, onMore: () -> Unit) {
    NavigationBar {
        barTabs.forEach { t ->
            NavigationBarItem(
                selected = t == current,
                onClick = { onSelect(t) },
                icon = { Icon(t.icon, contentDescription = null) },
                // Con il carattere del telefono al massimo il nome si rimpicciolisce invece di tagliarsi (collaudo 25.3).
                label = { FitText(stringResource(t.label)) },
            )
        }
        // "Altro" è evidenziato quando la scheda aperta non è tra quelle in barra.
        NavigationBarItem(
            selected = current !in barTabs,
            onClick = onMore,
            icon = { Icon(Icons.Rounded.MoreHoriz, contentDescription = null) },
            label = { FitText(stringResource(R.string.nav_more)) },
        )
    }
}

/** Griglia con tutte le schede (da "Altro"), più la scorciatoia per scegliere quelle in barra. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreTabsSheet(tabs: List<AppTab>, current: AppTab, onSelect: (AppTab) -> Unit, onCustomize: () -> Unit, onDismiss: () -> Unit) {
    AppSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(stringResource(R.string.nav_all_sections), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
            // La griglia prende solo lo spazio che resta e scorre: con il carattere al doppio riempiva il pannello e
            // «Scegli le schede da mostrare» in fondo si vedeva tagliata (revisione, punto 125).
            LazyVerticalGrid(GridCells.Fixed(3), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f, fill = false).heightIn(max = 480.dp)) {
                items(tabs, key = { it.name }) { t ->
                    val on = t == current
                    Column(
                        Modifier
                            .clip(MaterialTheme.shapes.medium)
                            .background(if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                            .clickable(role = Role.Tab) { onSelect(t) }
                            .padding(vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(t.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(6.dp))
                        // Si rimpicciolisce se non ci sta, come nella barra in basso: con il carattere al doppio «Il tuo
                        // mese» si leggeva a metà (revisione, punto 113).
                        FitText(stringResource(t.label), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            TextButton(onClick = onCustomize, modifier = Modifier.padding(top = 8.dp)) {
                Icon(Icons.Rounded.Tune, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.nav_customize))
            }
        }
    }
}

// ---------------- Stile 2: schede scorrevoli in alto ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopTabs(tabs: List<AppTab>, current: AppTab, onSelect: (AppTab) -> Unit) {
    val index = tabs.indexOf(current).coerceAtLeast(0)
    PrimaryScrollableTabRow(selectedTabIndex = index, edgePadding = 12.dp, containerColor = MaterialTheme.colorScheme.background) {
        tabs.forEach { t ->
            Tab(
                selected = t == current,
                onClick = { onSelect(t) },
                text = { Text(stringResource(t.label), maxLines = 1) },
                icon = { Icon(t.icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
            )
        }
    }
}

// ---------------- Stile 3: menu laterale ----------------

@Composable
fun AppDrawerContent(tabs: List<AppTab>, current: AppTab, onSelect: (AppTab) -> Unit, onSettings: () -> Unit) {
    ModalDrawerSheet {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
            tabs.forEach { t ->
                NavigationDrawerItem(
                    label = { Text(stringResource(t.label)) },
                    icon = { Icon(t.icon, contentDescription = null) },
                    selected = t == current,
                    onClick = { onSelect(t) },
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            NavigationDrawerItem(
                label = { Text(stringResource(R.string.settings_title)) },
                icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                selected = false,
                onClick = onSettings,
            )
        }
    }
}

// ---------------- Scelta dello stile (configurazione, novità, impostazioni) ----------------

/** I tre stili con una piccola anteprima disegnata, come nelle immagini mostrate all'utente. */
@Composable
fun NavStyleChooser(selected: NavStyle?, onSelect: (NavStyle) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(
            Triple(NavStyle.BOTTOM_BAR, R.string.nav_style_bottom, R.string.nav_style_bottom_desc),
            Triple(NavStyle.TOP_TABS, R.string.nav_style_top, R.string.nav_style_top_desc),
            Triple(NavStyle.DRAWER, R.string.nav_style_drawer, R.string.nav_style_drawer_desc),
        ).forEach { (style, title, desc) ->
            val on = style == selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .border(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                    .clickable(role = Role.RadioButton) { onSelect(style) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MiniPhone(style)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RadioButton(selected = on, onClick = null)
            }
        }
    }
}

/** Miniatura del telefono con il tipo di navigazione. */
@Composable
private fun MiniPhone(style: NavStyle) {
    val line = MaterialTheme.colorScheme.outlineVariant
    val accent = MaterialTheme.colorScheme.primary
    val card = MaterialTheme.colorScheme.surfaceContainerHigh
    Box(
        Modifier
            .size(width = 52.dp, height = 92.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, line, RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.fillMaxSize().padding(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.fillMaxWidth(0.6f).height(5.dp).filled(line, 2.dp))
            if (style == NavStyle.TOP_TABS) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.size(12.dp, 5.dp).filled(accent, 3.dp))
                    repeat(2) { Box(Modifier.size(12.dp, 5.dp).filled(line, 3.dp)) }
                }
            }
            repeat(3) { Box(Modifier.fillMaxWidth().height(11.dp).filled(card, 3.dp)) }
            Spacer(Modifier.weight(1f))
            if (style == NavStyle.BOTTOM_BAR) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Box(Modifier.size(6.dp).filled(accent, 3.dp))
                    repeat(4) { Box(Modifier.size(6.dp).filled(line, 3.dp)) }
                }
            }
        }
        if (style == NavStyle.DRAWER) {
            Column(
                Modifier.fillMaxHeight().width(26.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(4.dp).filled(accent, 2.dp))
                repeat(6) { Box(Modifier.fillMaxWidth().height(4.dp).filled(line, 2.dp)) }
            }
        }
    }
}

/** Rettangolo arrotondato pieno della miniatura. */
private fun Modifier.filled(color: Color, corner: Dp): Modifier = clip(RoundedCornerShape(corner)).background(color)

/** Quali schede mostrare nella navigazione (tutte all'inizio). Oggi non si può togliere. */
@Composable
fun VisibleTabsChooser(hidden: Set<AppTab>, onChange: (Set<AppTab>) -> Unit) {
    Text(stringResource(R.string.nav_visible_title), style = MaterialTheme.typography.labelLarge)
    Text(stringResource(R.string.nav_visible_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    TabChips(AppTab.ORDER, isOn = { t -> t !in hidden }, enabled = { t -> t != AppTab.TODAY }) { t, on ->
        onChange(if (on) hidden + t else hidden - t)
    }
}

/** Quali schede tenere nella barra in basso (al massimo 4, le altre restano in "Altro"). */
@Composable
fun BarTabsChooser(all: List<AppTab>, selected: List<AppTab>, onChange: (List<AppTab>) -> Unit) {
    Text(stringResource(R.string.nav_style_bottom), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
    Text(stringResource(R.string.nav_bar_choose, NavPrefs.MAX_BAR), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    TabChips(all, isOn = { t -> t in selected }, enabled = { t -> t in selected || selected.size < NavPrefs.MAX_BAR }) { t, on ->
        when {
            on && selected.size > 1 -> onChange(selected - t)
            !on && selected.size < NavPrefs.MAX_BAR -> onChange(all.filter { it in selected || it == t })
        }
    }
}

/** Una chip per scheda (icona e nome); [onClick] riceve anche se la chip era accesa. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TabChips(tabs: List<AppTab>, isOn: (AppTab) -> Boolean, enabled: (AppTab) -> Boolean, onClick: (AppTab, Boolean) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        tabs.forEach { t ->
            val on = isOn(t)
            FilterChip(
                selected = on,
                onClick = { onClick(t, on) },
                label = { Text(stringResource(t.label)) },
                leadingIcon = { Icon(t.icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                enabled = enabled(t),
            )
        }
    }
}
