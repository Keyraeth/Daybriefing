package it.daybriefing.app.themes

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import it.daybriefing.app.R
import kotlin.math.roundToInt

/**
 * Icone dell'app (di tutti dal 02/12/2026, prima Premium tranne la prima): ognuna è un activity-alias nel manifest; ne è attivo uno solo.
 * Valori nuovi in fondo; gli alias non vanno mai rinominati (la schermata home li ricorda). I disegni sono generati da
 * `tools/icone/genera-icone-android.js`. Il 30/11/2026 l'utente ha scelto la 140 come icona principale e ha tolto le
 * quattro icone provvisorie: i loro alias (Night, Sunset, Forest, Paper) restano, con le combinazioni di colore della 140.
 * Il 01/12/2026 sei colori anche per gli altri disegni: [label] è il disegno e [colour] il colore (per TalkBack).
 */
enum class AppIcon(val alias: String, val background: Int, val foreground: Int, val label: Int, val colour: Int? = null) {
    DEFAULT(".LauncherDefault", R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground, R.string.icon_default),
    NIGHT(".LauncherNight", R.drawable.ic_launcher_background_ocean, R.drawable.ic_launcher_foreground_ocean, R.string.icon_ocean),
    SUNSET(".LauncherSunset", R.drawable.ic_launcher_background_gold, R.drawable.ic_launcher_foreground_gold, R.string.icon_gold),
    FOREST(".LauncherForest", R.drawable.ic_launcher_background_forest, R.drawable.ic_launcher_foreground_forest, R.string.icon_forest),
    PAPER(".LauncherPaper", R.drawable.ic_launcher_background_cream, R.drawable.ic_launcher_foreground_cream, R.string.icon_cream),
    CHARCOAL(".LauncherCharcoal", R.drawable.ic_launcher_background_charcoal, R.drawable.ic_launcher_foreground_charcoal, R.string.icon_charcoal),
    LAVENDER(".LauncherLavender", R.drawable.ic_launcher_background_lavender, R.drawable.ic_launcher_foreground_lavender, R.string.icon_lavender),
    CARDS(".LauncherCards", R.drawable.ic_launcher_background_cards, R.drawable.ic_launcher_foreground_cards, R.string.icon_cards),
    CARDS_CORAL(".LauncherCardsCoral", R.drawable.ic_launcher_background_cards_coral, R.drawable.ic_launcher_foreground_cards_coral, R.string.icon_cards_coral),
    DAY_NIGHT(".LauncherDayNight", R.drawable.ic_launcher_background_day_night, R.drawable.ic_launcher_foreground_day_night, R.string.icon_day_night),
    NOTEBOOK(".LauncherNotebook", R.drawable.ic_launcher_background_notebook, R.drawable.ic_launcher_foreground_notebook, R.string.icon_notebook),
    SUNRISE_CARDS(".LauncherSunriseCards", R.drawable.ic_launcher_background_sunrise_cards, R.drawable.ic_launcher_foreground_sunrise_cards, R.string.icon_sunrise_cards),
    STRIPES(".LauncherStripes", R.drawable.ic_launcher_background_stripes, R.drawable.ic_launcher_foreground_stripes, R.string.icon_stripes),
    SUNRISE_CREAM(".LauncherSunriseCream", R.drawable.ic_launcher_background_sunrise_cream, R.drawable.ic_launcher_foreground_sunrise_cream, R.string.icon_sunrise_cream),
    CARDS_CREAM(".LauncherCardsCream", R.drawable.ic_launcher_background_cards_cream, R.drawable.ic_launcher_foreground_cards_cream, R.string.icon_cards, R.string.icon_cream),
    CARDS_FOREST(".LauncherCardsForest", R.drawable.ic_launcher_background_cards_forest, R.drawable.ic_launcher_foreground_cards_forest, R.string.icon_cards, R.string.icon_forest),
    CARDS_OCEAN(".LauncherCardsOcean", R.drawable.ic_launcher_background_cards_ocean, R.drawable.ic_launcher_foreground_cards_ocean, R.string.icon_cards, R.string.icon_ocean),
    CARDS_GOLD(".LauncherCardsGold", R.drawable.ic_launcher_background_cards_gold, R.drawable.ic_launcher_foreground_cards_gold, R.string.icon_cards, R.string.icon_gold),
    CARDS_CHARCOAL(".LauncherCardsCharcoal", R.drawable.ic_launcher_background_cards_charcoal, R.drawable.ic_launcher_foreground_cards_charcoal, R.string.icon_cards, R.string.icon_charcoal),
    CARDS_LAVENDER(".LauncherCardsLavender", R.drawable.ic_launcher_background_cards_lavender, R.drawable.ic_launcher_foreground_cards_lavender, R.string.icon_cards, R.string.icon_lavender),
    CARDS_CORAL_CREAM(".LauncherCardsCoralCream", R.drawable.ic_launcher_background_cards_coral_cream, R.drawable.ic_launcher_foreground_cards_coral_cream, R.string.icon_cards_coral, R.string.icon_cream),
    CARDS_CORAL_FOREST(".LauncherCardsCoralForest", R.drawable.ic_launcher_background_cards_coral_forest, R.drawable.ic_launcher_foreground_cards_coral_forest, R.string.icon_cards_coral, R.string.icon_forest),
    CARDS_CORAL_OCEAN(".LauncherCardsCoralOcean", R.drawable.ic_launcher_background_cards_coral_ocean, R.drawable.ic_launcher_foreground_cards_coral_ocean, R.string.icon_cards_coral, R.string.icon_ocean),
    CARDS_CORAL_GOLD(".LauncherCardsCoralGold", R.drawable.ic_launcher_background_cards_coral_gold, R.drawable.ic_launcher_foreground_cards_coral_gold, R.string.icon_cards_coral, R.string.icon_gold),
    CARDS_CORAL_CHARCOAL(".LauncherCardsCoralCharcoal", R.drawable.ic_launcher_background_cards_coral_charcoal, R.drawable.ic_launcher_foreground_cards_coral_charcoal, R.string.icon_cards_coral, R.string.icon_charcoal),
    CARDS_CORAL_LAVENDER(".LauncherCardsCoralLavender", R.drawable.ic_launcher_background_cards_coral_lavender, R.drawable.ic_launcher_foreground_cards_coral_lavender, R.string.icon_cards_coral, R.string.icon_lavender),
    DAY_NIGHT_CREAM(".LauncherDayNightCream", R.drawable.ic_launcher_background_day_night_cream, R.drawable.ic_launcher_foreground_day_night_cream, R.string.icon_day_night, R.string.icon_cream),
    DAY_NIGHT_FOREST(".LauncherDayNightForest", R.drawable.ic_launcher_background_day_night_forest, R.drawable.ic_launcher_foreground_day_night_forest, R.string.icon_day_night, R.string.icon_forest),
    DAY_NIGHT_OCEAN(".LauncherDayNightOcean", R.drawable.ic_launcher_background_day_night_ocean, R.drawable.ic_launcher_foreground_day_night_ocean, R.string.icon_day_night, R.string.icon_ocean),
    DAY_NIGHT_GOLD(".LauncherDayNightGold", R.drawable.ic_launcher_background_day_night_gold, R.drawable.ic_launcher_foreground_day_night_gold, R.string.icon_day_night, R.string.icon_gold),
    DAY_NIGHT_CHARCOAL(".LauncherDayNightCharcoal", R.drawable.ic_launcher_background_day_night_charcoal, R.drawable.ic_launcher_foreground_day_night_charcoal, R.string.icon_day_night, R.string.icon_charcoal),
    DAY_NIGHT_LAVENDER(".LauncherDayNightLavender", R.drawable.ic_launcher_background_day_night_lavender, R.drawable.ic_launcher_foreground_day_night_lavender, R.string.icon_day_night, R.string.icon_lavender),
    NOTEBOOK_CREAM(".LauncherNotebookCream", R.drawable.ic_launcher_background_notebook_cream, R.drawable.ic_launcher_foreground_notebook_cream, R.string.icon_notebook, R.string.icon_cream),
    NOTEBOOK_FOREST(".LauncherNotebookForest", R.drawable.ic_launcher_background_notebook_forest, R.drawable.ic_launcher_foreground_notebook_forest, R.string.icon_notebook, R.string.icon_forest),
    NOTEBOOK_OCEAN(".LauncherNotebookOcean", R.drawable.ic_launcher_background_notebook_ocean, R.drawable.ic_launcher_foreground_notebook_ocean, R.string.icon_notebook, R.string.icon_ocean),
    NOTEBOOK_GOLD(".LauncherNotebookGold", R.drawable.ic_launcher_background_notebook_gold, R.drawable.ic_launcher_foreground_notebook_gold, R.string.icon_notebook, R.string.icon_gold),
    NOTEBOOK_CHARCOAL(".LauncherNotebookCharcoal", R.drawable.ic_launcher_background_notebook_charcoal, R.drawable.ic_launcher_foreground_notebook_charcoal, R.string.icon_notebook, R.string.icon_charcoal),
    NOTEBOOK_LAVENDER(".LauncherNotebookLavender", R.drawable.ic_launcher_background_notebook_lavender, R.drawable.ic_launcher_foreground_notebook_lavender, R.string.icon_notebook, R.string.icon_lavender),
    SUNRISE_CARDS_CREAM(".LauncherSunriseCardsCream", R.drawable.ic_launcher_background_sunrise_cards_cream, R.drawable.ic_launcher_foreground_sunrise_cards_cream, R.string.icon_sunrise_cards, R.string.icon_cream),
    SUNRISE_CARDS_FOREST(".LauncherSunriseCardsForest", R.drawable.ic_launcher_background_sunrise_cards_forest, R.drawable.ic_launcher_foreground_sunrise_cards_forest, R.string.icon_sunrise_cards, R.string.icon_forest),
    SUNRISE_CARDS_OCEAN(".LauncherSunriseCardsOcean", R.drawable.ic_launcher_background_sunrise_cards_ocean, R.drawable.ic_launcher_foreground_sunrise_cards_ocean, R.string.icon_sunrise_cards, R.string.icon_ocean),
    SUNRISE_CARDS_GOLD(".LauncherSunriseCardsGold", R.drawable.ic_launcher_background_sunrise_cards_gold, R.drawable.ic_launcher_foreground_sunrise_cards_gold, R.string.icon_sunrise_cards, R.string.icon_gold),
    SUNRISE_CARDS_CHARCOAL(".LauncherSunriseCardsCharcoal", R.drawable.ic_launcher_background_sunrise_cards_charcoal, R.drawable.ic_launcher_foreground_sunrise_cards_charcoal, R.string.icon_sunrise_cards, R.string.icon_charcoal),
    SUNRISE_CARDS_LAVENDER(".LauncherSunriseCardsLavender", R.drawable.ic_launcher_background_sunrise_cards_lavender, R.drawable.ic_launcher_foreground_sunrise_cards_lavender, R.string.icon_sunrise_cards, R.string.icon_lavender),
    STRIPES_CREAM(".LauncherStripesCream", R.drawable.ic_launcher_background_stripes_cream, R.drawable.ic_launcher_foreground_stripes_cream, R.string.icon_stripes, R.string.icon_cream),
    STRIPES_FOREST(".LauncherStripesForest", R.drawable.ic_launcher_background_stripes_forest, R.drawable.ic_launcher_foreground_stripes_forest, R.string.icon_stripes, R.string.icon_forest),
    STRIPES_OCEAN(".LauncherStripesOcean", R.drawable.ic_launcher_background_stripes_ocean, R.drawable.ic_launcher_foreground_stripes_ocean, R.string.icon_stripes, R.string.icon_ocean),
    STRIPES_GOLD(".LauncherStripesGold", R.drawable.ic_launcher_background_stripes_gold, R.drawable.ic_launcher_foreground_stripes_gold, R.string.icon_stripes, R.string.icon_gold),
    STRIPES_CHARCOAL(".LauncherStripesCharcoal", R.drawable.ic_launcher_background_stripes_charcoal, R.drawable.ic_launcher_foreground_stripes_charcoal, R.string.icon_stripes, R.string.icon_charcoal),
    STRIPES_LAVENDER(".LauncherStripesLavender", R.drawable.ic_launcher_background_stripes_lavender, R.drawable.ic_launcher_foreground_stripes_lavender, R.string.icon_stripes, R.string.icon_lavender),
    SUNRISE_CREAM_NIGHT(".LauncherSunriseCreamNight", R.drawable.ic_launcher_background_sunrise_cream_night, R.drawable.ic_launcher_foreground_sunrise_cream_night, R.string.icon_sunrise_cream, R.string.icon_night),
    SUNRISE_CREAM_FOREST(".LauncherSunriseCreamForest", R.drawable.ic_launcher_background_sunrise_cream_forest, R.drawable.ic_launcher_foreground_sunrise_cream_forest, R.string.icon_sunrise_cream, R.string.icon_forest),
    SUNRISE_CREAM_OCEAN(".LauncherSunriseCreamOcean", R.drawable.ic_launcher_background_sunrise_cream_ocean, R.drawable.ic_launcher_foreground_sunrise_cream_ocean, R.string.icon_sunrise_cream, R.string.icon_ocean),
    SUNRISE_CREAM_GOLD(".LauncherSunriseCreamGold", R.drawable.ic_launcher_background_sunrise_cream_gold, R.drawable.ic_launcher_foreground_sunrise_cream_gold, R.string.icon_sunrise_cream, R.string.icon_gold),
    SUNRISE_CREAM_CHARCOAL(".LauncherSunriseCreamCharcoal", R.drawable.ic_launcher_background_sunrise_cream_charcoal, R.drawable.ic_launcher_foreground_sunrise_cream_charcoal, R.string.icon_sunrise_cream, R.string.icon_charcoal),
    SUNRISE_CREAM_LAVENDER(".LauncherSunriseCreamLavender", R.drawable.ic_launcher_background_sunrise_cream_lavender, R.drawable.ic_launcher_foreground_sunrise_cream_lavender, R.string.icon_sunrise_cream, R.string.icon_lavender),
}

object AppIcons {
    /**
     * I disegni nella fila, nell'ordine scelto dall'utente (30/11/2026: 140, 125, 126, 127, 130, 135, 136, 137). Di ogni
     * disegno il primo è il colore principale, gli altri le sue sei combinazioni di colore (01/12/2026: per tutti).
     */
    val DESIGNS: List<List<AppIcon>> = listOf(
        listOf(AppIcon.DEFAULT, AppIcon.PAPER, AppIcon.FOREST, AppIcon.NIGHT, AppIcon.SUNSET, AppIcon.CHARCOAL, AppIcon.LAVENDER),
        listOf(AppIcon.CARDS, AppIcon.CARDS_CREAM, AppIcon.CARDS_FOREST, AppIcon.CARDS_OCEAN, AppIcon.CARDS_GOLD, AppIcon.CARDS_CHARCOAL, AppIcon.CARDS_LAVENDER),
        listOf(AppIcon.CARDS_CORAL, AppIcon.CARDS_CORAL_CREAM, AppIcon.CARDS_CORAL_FOREST, AppIcon.CARDS_CORAL_OCEAN, AppIcon.CARDS_CORAL_GOLD, AppIcon.CARDS_CORAL_CHARCOAL, AppIcon.CARDS_CORAL_LAVENDER),
        listOf(AppIcon.DAY_NIGHT, AppIcon.DAY_NIGHT_CREAM, AppIcon.DAY_NIGHT_FOREST, AppIcon.DAY_NIGHT_OCEAN, AppIcon.DAY_NIGHT_GOLD, AppIcon.DAY_NIGHT_CHARCOAL, AppIcon.DAY_NIGHT_LAVENDER),
        listOf(AppIcon.NOTEBOOK, AppIcon.NOTEBOOK_CREAM, AppIcon.NOTEBOOK_FOREST, AppIcon.NOTEBOOK_OCEAN, AppIcon.NOTEBOOK_GOLD, AppIcon.NOTEBOOK_CHARCOAL, AppIcon.NOTEBOOK_LAVENDER),
        listOf(AppIcon.SUNRISE_CARDS, AppIcon.SUNRISE_CARDS_CREAM, AppIcon.SUNRISE_CARDS_FOREST, AppIcon.SUNRISE_CARDS_OCEAN, AppIcon.SUNRISE_CARDS_GOLD, AppIcon.SUNRISE_CARDS_CHARCOAL, AppIcon.SUNRISE_CARDS_LAVENDER),
        listOf(AppIcon.STRIPES, AppIcon.STRIPES_CREAM, AppIcon.STRIPES_FOREST, AppIcon.STRIPES_OCEAN, AppIcon.STRIPES_GOLD, AppIcon.STRIPES_CHARCOAL, AppIcon.STRIPES_LAVENDER),
        listOf(AppIcon.SUNRISE_CREAM, AppIcon.SUNRISE_CREAM_NIGHT, AppIcon.SUNRISE_CREAM_FOREST, AppIcon.SUNRISE_CREAM_OCEAN, AppIcon.SUNRISE_CREAM_GOLD, AppIcon.SUNRISE_CREAM_CHARCOAL, AppIcon.SUNRISE_CREAM_LAVENDER),
    )

    /**
     * Il menu dei colori con [shown] (il colore che il disegno ha nella fila: quello in uso, o il principale) al posto
     * [mainIndex], cioè sopra l'icona toccata, e gli altri colori del disegno prima e dopo, nel loro ordine. Di base sta
     * al centro (scelte dell'utente del 30/11/2026: «l'icona principale stessa, dello stesso colore» sopra l'icona).
     */
    fun menuOrder(design: List<AppIcon>, shown: AppIcon = design.first(), mainIndex: Int = (design.size - 1) / 2): List<AppIcon> {
        val others = design - shown
        val k = mainIndex.coerceIn(0, others.size)
        return others.take(k) + shown + others.drop(k)
    }

    /**
     * Dove va il colore principale nel menu perché stia proprio sopra l'icona toccata (richiesta dell'utente del
     * 30/11/2026): al centro se c'è spazio ai due lati, altrimenti spostato verso il bordo vicino (primo a sinistra se
     * l'icona è tutta a sinistra), con le combinazioni dall'altra parte. Misure in pixel: [anchorCenter] è il centro
     * dell'icona toccata, [firstCenter] il centro del primo posto dal bordo sinistro del menu, [pitch] la distanza tra
     * due posti, [menuWidth] la larghezza del menu, [margin] lo spazio da lasciare dal bordo dello schermo.
     */
    fun menuMainIndex(count: Int, anchorCenter: Int, windowWidth: Int, firstCenter: Int, pitch: Int, menuWidth: Int, margin: Int): Int {
        if (count <= 1 || pitch <= 0) return 0
        // Il menu comincia a anchorCenter - firstCenter - k * pitch: non deve uscire né a sinistra né a destra.
        val maxForLeft = Math.floorDiv(anchorCenter - firstCenter - margin, pitch)
        val minForRight = -Math.floorDiv(-(anchorCenter - firstCenter + menuWidth - (windowWidth - margin)), pitch)
        return ((count - 1) / 2).coerceAtMost(maxForLeft).coerceAtLeast(minForRight).coerceIn(0, count - 1)
    }

    private fun component(context: Context, icon: AppIcon) = ComponentName(context, context.packageName + icon.alias)

    /** Quella attiva: l'alias abilitato (o, se nessuno è stato toccato, quello predefinito del manifest). */
    fun current(context: Context): AppIcon {
        val pm = context.packageManager
        return AppIcon.entries.firstOrNull { icon ->
            when (pm.getComponentEnabledSetting(component(context, icon))) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == AppIcon.DEFAULT
                else -> false
            }
        } ?: AppIcon.DEFAULT
    }

    /** Prima si accende la nuova (così l'app non resta mai senza icona), poi si spengono le altre. */
    fun apply(context: Context, icon: AppIcon) {
        val pm = context.packageManager
        pm.setComponentEnabledSetting(component(context, icon), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        AppIcon.entries.filter { it != icon }.forEach {
            pm.setComponentEnabledSetting(component(context, it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }

    /**
     * Cambia l'icona e riapre l'app da quella nuova («Applica» dell'avviso, richiesta dell'utente del 01/12/2026).
     * Perché il riavvio: da Android 10 il sistema chiude, anche qualche secondo dopo, le schermate aperte dall'icona
     * appena spenta. Prima l'app si chiudeva così «a caso»: sì se era stata aperta dall'icona, no se da un promemoria
     * o da un widget, e con un ritardo diverso da telefono a telefono (la chiusura tocca il giro di schermate, il
     * «task», nato dall'icona spenta). Quindi prima si chiude il giro vecchio e poi l'app riparte dall'icona nuova in
     * un giro nuovo. Provato su Android 16 il 01/12/2026, l'ordine conta: riaprire riusando il giro vecchio non basta
     * (Android lo chiudeva lo stesso un secondo dopo); aprire prima di chiudere neppure, perché `MainActivity` è
     * `singleTop` e Android consegnava la riapertura alla schermata già in cima, che poi si chiudeva.
     */
    fun applyAndRestart(activity: Activity, icon: AppIcon) {
        // Un secondo tocco rapido su «Applica» aprirebbe l'app due volte, in due giri (revisore, 01/12/2026).
        if (activity.isFinishing) return
        apply(activity, icon)
        val restart = Intent.makeRestartActivityTask(component(activity, icon)).addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        activity.finishAndRemoveTask()
        activity.applicationContext.startActivity(restart)
    }
}

/**
 * Scelta dell'icona dell'app (Impostazioni › Aspetto), come l'ha chiesta l'utente il 30/11/2026: una fila di disegni;
 * toccando un disegno che ha più colori si apre sopra di lui il menu dei colori, con il principale proprio sopra il
 * disegno toccato (al centro del menu se c'è spazio, altrimenti verso il bordo vicino). Un
 * disegno con un colore solo si sceglie subito.
 */
@Composable
fun AppIconChooser() {
    val context = LocalContext.current
    val activity = LocalActivity.current
    // Non cambia mai mentre il pannello è aperto: un'icona nuova si applica solo riavviando l'app.
    val current = remember { AppIcons.current(context) }
    var menuOf by remember { mutableStateOf<AppIcon?>(null) }
    // Icona scelta ma non ancora applicata: si applica solo con «Applica» dell'avviso in basso, che riavvia l'app
    // (richiesta dell'utente del 01/12/2026, al posto del cambio immediato con la striscia in basso).
    var pending by remember { mutableStateOf<AppIcon?>(null) }
    // Nella fila e nel menu l'anello va sull'icona appena scelta, così si vede cosa si sta per applicare.
    val chosen = pending ?: current
    fun choose(icon: AppIcon) {
        menuOf = null
        pending = icon.takeIf { it != current }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.icon_title), style = MaterialTheme.typography.labelLarge)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(AppIcons.DESIGNS, key = { design -> design.first().name }) { design ->
                // Nella fila un disegno si vede nel colore scelto, se è quello in uso.
                val shown = if (chosen in design) chosen else design.first()
                // Centro dell'icona nella finestra, per mettere il colore principale del menu proprio sopra di lei.
                var anchorCenter by remember { mutableIntStateOf(0) }
                Box(Modifier.onGloballyPositioned { anchorCenter = it.boundsInWindow().center.x.roundToInt() }) {
                    IconBubble(
                        icon = shown,
                        selected = chosen in design,
                        size = 48.dp,
                        role = if (design.size > 1) Role.Button else Role.RadioButton,
                        onClick = { if (design.size > 1) menuOf = design.first() else choose(design.first()) },
                    )
                    if (menuOf == design.first()) {
                        val density = LocalDensity.current
                        val windowWidth = LocalView.current.rootView.width
                        val gap = with(density) { MenuGap.roundToPx() }
                        // Misure del menu, le stesse della Row qui sotto: posti larghi MenuSlot, staccati di MenuSpacing.
                        val slot = with(density) { MenuSlot.roundToPx() }
                        val pad = with(density) { MenuPadding.roundToPx() }
                        val pitch = slot + with(density) { MenuSpacing.roundToPx() }
                        val firstCenter = pad + slot / 2
                        val menuWidth = 2 * pad + design.size * slot + (design.size - 1) * (pitch - slot)
                        val mainIndex = AppIcons.menuMainIndex(design.size, anchorCenter, windowWidth, firstCenter, pitch, menuWidth, gap)
                        val mainCenter = firstCenter + mainIndex * pitch
                        Popup(
                            popupPositionProvider = remember(gap, mainCenter) { AboveAnchor(gap, mainCenter) },
                            onDismissRequest = { menuOf = null },
                            properties = PopupProperties(focusable = true),
                        ) {
                            Surface(shape = RoundedCornerShape(28.dp), tonalElevation = 3.dp, shadowElevation = 6.dp) {
                                // Su uno schermo stretto il menu scorre, così si arriva a tutti i colori.
                                Row(Modifier.horizontalScroll(rememberScrollState()).padding(MenuPadding), horizontalArrangement = Arrangement.spacedBy(MenuSpacing)) {
                                    // Sopra l'icona toccata lo stesso colore che ha nella fila.
                                    AppIcons.menuOrder(design, shown, mainIndex).forEach { icon ->
                                        IconBubble(
                                            icon = icon,
                                            selected = icon == chosen,
                                            size = MenuSlot - RingPadding * 2,
                                            role = Role.RadioButton,
                                            onClick = { choose(icon) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    pending?.let { icon ->
        // Avviso in fondo allo schermo che resta finché non si sceglie: non è la striscia degli esiti, che sparisce da
        // sola. Chiudendo le Impostazioni (o la sezione Aspetto) senza scegliere è come «Annulla».
        Popup(popupPositionProvider = WindowBottom) {
            Snackbar(
                modifier = Modifier.fillMaxWidth().padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                actionOnNewLine = true,
                action = {
                    val colors = ButtonDefaults.textButtonColors(contentColor = SnackbarDefaults.actionColor)
                    Row {
                        TextButton(onClick = { pending = null }, colors = colors) { Text(stringResource(R.string.icon_restart_cancel)) }
                        TextButton(onClick = { activity?.let { AppIcons.applyAndRestart(it, icon) } }, colors = colors) { Text(stringResource(R.string.icon_restart_apply)) }
                    }
                },
            ) { Text(stringResource(R.string.icon_restart_notice)) }
        }
    }
}

/** Mette l'avviso dell'icona in fondo alla finestra, centrato, qualunque sia il punto della pagina da cui parte. */
private object WindowBottom : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
        IntOffset((windowSize.width - popupContentSize.width) / 2, windowSize.height - popupContentSize.height)
}

/** Un'icona tonda (sfondo + primo piano come sul telefono), con l'anello se è in uso. */
@Composable
private fun IconBubble(icon: AppIcon, selected: Boolean, size: Dp, role: Role, onClick: () -> Unit) {
    val name = icon.colour?.let { stringResource(R.string.icon_design_colour, stringResource(icon.label), stringResource(it)) } ?: stringResource(icon.label)
    // Anello esterno sull'icona scelta (nel colore del testo: si vede su qualsiasi icona e tema).
    val ring = if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier
    Box(ring.padding(RingPadding), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                // Un'opzione dice a TalkBack se è quella in uso; il disegno che apre il menu è un pulsante.
                .then(if (role == Role.RadioButton) Modifier.selectable(selected = selected, role = role, onClick = onClick) else Modifier.clickable(role = role, onClick = onClick))
                .semantics { contentDescription = name },
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(icon.background), contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
            Image(painterResource(icon.foreground), contentDescription = null, modifier = Modifier.fillMaxSize())
        }
    }
}

private val RingPadding = 4.dp
private val MenuSlot = 46.dp
private val MenuSpacing = 2.dp
private val MenuPadding = 6.dp
private val MenuGap = 6.dp

/**
 * Il menu dei colori si apre sopra l'icona toccata, con il colore principale ([mainCenter] pixel dal bordo sinistro del
 * menu) proprio sopra di lei. Se il menu non sta nello schermo (schermo stretto) si ferma al bordo e scorre.
 */
private class AboveAnchor(private val gap: Int, private val mainCenter: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.center.x - mainCenter).coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        val y = (anchorBounds.top - popupContentSize.height - gap).coerceAtLeast(0)
        return IntOffset(x, y)
    }
}
