package it.daybriefing.app.sharing

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import it.daybriefing.app.R
import it.daybriefing.app.deadlines.DeadlinesCard
import it.daybriefing.app.health.CycleCard
import it.daybriefing.app.health.CycleSheet
import it.daybriefing.app.health.MedicinesCard
import it.daybriefing.app.health.MoodCard
import it.daybriefing.app.health.cycleReportLabels
import it.daybriefing.app.parcels.ParcelsTodayCard
import it.daybriefing.app.data.health.CycleInfo
import it.daybriefing.app.data.health.CycleReport
import androidx.compose.ui.platform.LocalContext
import it.daybriefing.app.dashboard.components.DismissibleSnackbarHost
import it.daybriefing.app.dashboard.components.LocalToday
import it.daybriefing.app.dashboard.components.SectionCard
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.shopping.LoyaltyCard
import it.daybriefing.app.prices.PricesTodayCard
import it.daybriefing.app.data.diet.Recipe
import it.daybriefing.app.shopping.DietTodayCard
import it.daybriefing.app.shopping.RecipeRow
import it.daybriefing.app.shopping.RecipeSheet
import it.daybriefing.app.shopping.ShoppingViewModel
import it.daybriefing.app.shopping.LoyaltyCardSheet
import it.daybriefing.app.shopping.LoyaltyRow
import it.daybriefing.app.shopping.ShoppingTodayCard
import it.daybriefing.app.tasks.RemindActions
import it.daybriefing.app.tasks.TasksCard
import java.io.File
import it.daybriefing.app.data.notes.Drawing
import it.daybriefing.app.notes.DrawingThumbnail
import it.daybriefing.app.data.sharing.PeerToday
import it.daybriefing.app.data.sharing.SharedArea
import it.daybriefing.app.data.sharing.PeerTodayMath
import it.daybriefing.app.data.sharing.SNote
import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.hhmm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import it.daybriefing.app.data.ItalianAd
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Ascolta i "Ricordaglielo" in arrivo solo mentre l'app è in primo piano. Da mettere una volta sola. */
@Composable
fun NudgeListener(vm: PeersViewModel = viewModel(factory = PeersViewModel.Factory)) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.listenForNudges() }
    }
}

/**
 * Cerchietto in alto a destra: chi sto guardando (io o un'altra persona del gruppo). Toccandolo si sceglie di chi
 * vedere la giornata. Non compare se non si è in un gruppo con almeno un'altra persona.
 */
@Composable
fun ProfileSwitchButton(viewing: String?, onSwitch: (String?) -> Unit, vm: PeersViewModel = viewModel(factory = PeersViewModel.Factory)) {
    val groups by vm.groups.collectAsStateWithLifecycle()
    val myName by vm.myName.collectAsStateWithLifecycle()
    // Le persone di tutti i gruppi; la chiave è "gruppo|persona" (la stessa persona può essere in due gruppi).
    val others = groups.orEmpty().flatMap { g -> g.others.map { m -> Triple("${g.id}|${m.uid}", m, g.name) } }
    if (others.isEmpty()) return
    val manyGroups = groups.orEmpty().size > 1
    var open by remember { mutableStateOf(false) }
    val current = others.firstOrNull { it.first == viewing }?.second
    val label = stringResource(R.string.profile_switch)
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = label }) {
            Avatar(current?.name ?: myName, peer = current != null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.profile_me, myName.ifBlank { "…" })) },
                leadingIcon = { Avatar(myName, peer = false, size = 28) },
                trailingIcon = { if (current == null) Icon(Icons.Rounded.Check, contentDescription = null) },
                onClick = { open = false; onSwitch(null) },
            )
            others.forEach { (key, m, groupName) ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(m.name ?: stringResource(R.string.sharing_no_name))
                            if (manyGroups) {
                                Text(
                                    groupName ?: stringResource(R.string.group_default_name),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    leadingIcon = { Avatar(m.name, peer = true, size = 28) },
                    trailingIcon = { if (key == viewing) Icon(Icons.Rounded.Check, contentDescription = null) },
                    onClick = { open = false; onSwitch(key) },
                )
            }
        }
    }
}

@Composable
private fun Avatar(name: String?, peer: Boolean, size: Int = 32) {
    val bg = if (peer) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer
    val fg = if (peer) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(bg)
            .border(2.dp, if (peer) MaterialTheme.colorScheme.tertiary else Color.Transparent, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(name?.trim()?.firstOrNull()?.uppercase() ?: "?", color = fg, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
    }
}

/** La scheda Oggi di un'altra persona: le sezioni che condivide, solo da guardare. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeerTodayScreen(viewKey: String, onSwitch: (String?) -> Unit, vm: PeersViewModel = viewModel(factory = PeersViewModel.Factory)) {
    val peers by vm.peers.collectAsStateWithLifecycle()
    val groups by vm.groups.collectAsStateWithLifecycle()
    val gid = viewKey.substringBefore('|')
    val uid = viewKey.substringAfter('|')
    val peer = peers.firstOrNull { it.key == viewKey }
    // La persona è uscita, è stata tolta o il gruppo non c'è più: si torna alla propria giornata.
    LaunchedEffect(groups) {
        val list = groups ?: return@LaunchedEffect
        val g = list.firstOrNull { it.id == gid }
        if (g == null || (g.members.isNotEmpty() && g.others.none { it.uid == uid })) onSwitch(null)
    }
    BackHandler { onSwitch(null) }

    // La data e l'ora di chi guarda: le dosi "in ritardo" si ricalcolano ogni minuto; il giorno è quello unico dell'app.
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = LocalTime.now() } }
    val today = LocalToday.current
    val data by produceState<PeerToday?>(null, peer?.areas, today, now) {
        value = peer?.let { p -> withContext(Dispatchers.Default) { PeerTodayMath.compute(p.areas, today, now) } }
    }
    val name = peer?.member?.name ?: stringResource(R.string.sharing_no_name)

    // "Ricordaglielo": per 10 minuti la stessa cosa non si può ricordare di nuovo (niente raffiche di notifiche).
    val sent by vm.sent.collectAsStateWithLifecycle()
    val sending by vm.sending.collectAsStateWithLifecycle()
    val recent = remember(sent, now) { sent.filterValues { System.currentTimeMillis() - it < 10 * 60_000L }.keys }
    val remind = RemindActions(
        onTodo = { t -> vm.remind(gid, uid, "todo-${t.id}", t.title, isTodo = true, itemId = t.id) },
        onTask = { k -> vm.remind(gid, uid, "task-${k.id}", k.title, isTodo = false, itemId = k.id) },
        sent = recent,
        busy = sending,
    )
    val snackbar = remember { SnackbarHostState() }
    // Il nome arriva dopo il primo disegno: il messaggio legge sempre il testo aggiornato (collaudo giro 11, test 17.1;
    // prima l'effetto qui sotto teneva quello del primo disegno, «Promemoria inviato a In attesa del nome…»).
    val sentText by rememberUpdatedState(ItalianAd.text(LocalContext.current.resources, stringResource(R.string.remind_done, name), name))
    val offlineText = stringResource(R.string.sharing_err_offline)
    val failedText = stringResource(R.string.sharing_err_failed)
    LaunchedEffect(vm) {
        vm.events.collect { r ->
            snackbar.showSnackbar(
                when (r) {
                    RemindResult.SENT -> sentText
                    RemindResult.OFFLINE -> offlineText
                    RemindResult.FAILED -> failedText
                },
                withDismissAction = true,
            )
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { onSwitch(null) }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.peer_back))
                    }
                },
                title = {
                    Column {
                        Text(name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val updated = peer?.updatedAt?.let { stringResource(R.string.peer_updated, updatedLabel(it)) } ?: stringResource(R.string.peer_read_only)
                        Text(
                            // Con più gruppi si vede anche da quale gruppo arriva (le sezioni condivise possono essere diverse).
                            if ((groups?.size ?: 0) > 1) "${peer?.groupName ?: stringResource(R.string.group_default_name)} · $updated" else updated,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = { ProfileSwitchButton(viewKey, onSwitch, vm) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
            // Striscia colorata: si capisce sempre che non è la propria giornata.
            Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Visibility, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(R.string.peer_viewing, name),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
            // Veglia sulle medicine, se questa persona le condivide.
            if (peer != null && SharedArea.MEDICINES in peer.member.areas) {
                MedicineWatchRow(uid, name, vm)
            }
            val d = data
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                when {
                    // Finché non arriva la prima risposta le sezioni vuote non vogliono dire «In attesa dei dati».
                    peer == null || !peer.loaded || d == null -> CircularProgressIndicator(Modifier.padding(top = 48.dp))
                    d.isEmpty -> Text(
                        stringResource(if (peer.member.areas.isEmpty()) R.string.peer_nothing else R.string.peer_waiting, name),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(32.dp),
                    )
                    else -> PeerList(d, now, peer.drawings, remind, name)
                }
                DismissibleSnackbarHost(snackbar,Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp))
            }
        }
    }
}

/** "Avvisami se Giulia salta una medicina", con l'attesa (30 min, 1 h, 2 h). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MedicineWatchRow(uid: String, name: String, vm: PeersViewModel) {
    val w by vm.watch.collectAsStateWithLifecycle()
    val on = uid in w.uids
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .toggleable(value = on, role = Role.Switch) { v -> vm.setWatch(uid, v) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.MedicalServices, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.watch_switch, name), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.watch_switch_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(checked = on, onCheckedChange = null)
        }
        if (on) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60, 120).forEach { m ->
                    FilterChip(
                        selected = w.minutes == m,
                        onClick = { vm.setWatchMinutes(m) },
                        label = { Text(if (m < 60) pluralStringResource(R.plurals.watch_after_min, m, m) else stringResource(R.string.watch_after_h, m / 60)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PeerList(d: PeerToday, now: LocalTime, drawings: Map<Long, Drawing>, remind: RemindActions, name: String) {
    val listState = rememberLazyListState()
    // Ricette dell'altra persona (01/12/2026): con il suo nome, come le carte; la chiave resta quella dei pasti.
    val recipes = remember(d.recipes, name) { d.recipes?.map { it.copy(ownerName = name) } }
    var openRecipe by remember { mutableStateOf<String?>(null) }
    // Un riquadro che compare in cima (es. la prima cosa da fare dell'altra persona) finiva sopra la parte visibile:
    // la lista con le chiavi tiene fermo il riquadro che si vedeva, e sembrava che il dato non fosse arrivato (collaudo
    // giro 10, visto durante 20.5 e 20.15). Se si guardava la cima, si resta in cima. Letto senza osservare lo
    // scorrimento, per non ridisegnare a ogni passata.
    val atTop = Snapshot.withoutReadObservation { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 }
    LaunchedEffect(d.sections) { if (atTop) listState.scrollToItem(0) }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxHeight().widthIn(max = 680.dp).fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(d.sections, key = { it.name }) { type ->
            // Attività: righe solo da guardare, con "Ricordaglielo" accanto a quelle ancora da fare.
            if (type == SectionType.TASKS) {
                TasksCard(
                    tasks = d.tasks, currentRun = d.taskRun, onToggle = {}, onEdit = {}, onHistory = {},
                    todos = d.todos, upcoming = d.upcomingTodos, onToggleTodo = {}, onEditTodo = {}, onAddTodo = null,
                    remind = remind,
                )
                return@items
            }
            // Ciclo: senza pulsanti, con la riga del diario di oggi e il calendario da guardare (23/11/2026).
            if (type == SectionType.CYCLE) {
                d.cycle?.let { PeerCycle(it, d) }
                return@items
            }
            ReadOnly {
                when (type) {
                    SectionType.DEADLINES -> DeadlinesCard(
                        deadlines = d.visibleDeadlines, next = d.nextDeadline, today = d.today,
                        onDone = {}, onOpen = {}, birthdays = d.birthdays,
                    )
                    SectionType.MEDICINES -> MedicinesCard(
                        doses = d.doses, medicines = d.medicines, now = now,
                        onToggle = {}, onOpen = {}, onHistory = {}, asNeededToday = d.asNeededToday, onTakeAsNeeded = {},
                    )
                    SectionType.MOOD -> d.moodWeek?.let { MoodCard(today = d.moodToday, week = it, onPick = {}, onOpen = {}) }
                    else -> Unit
                }
            }
        }
        if (d.hasMoney) item(key = "money") { PeerMoneyCard(d) }
        // Le altre parti della scheda Spese: sempre visibili se condivise, con una riga quando non c'è niente.
        d.shopping?.let { lists ->
            item(key = "shopping") {
                if (lists.isEmpty()) PeerEmptyCard(R.string.shop_title, Icons.Rounded.ShoppingCart, R.string.peer_no_shopping)
                else ReadOnly { ShoppingTodayCard(lists, d.shopCurrency, onBought = {}, onOpen = {}, maxItems = Int.MAX_VALUE) }
            }
        }
        d.loyalty?.let { cards -> item(key = "loyalty") { PeerLoyaltyCard(cards, name) } }
        d.diets?.let { diets ->
            item(key = "diet") {
                if (diets.isEmpty()) PeerEmptyCard(R.string.section_diet, Icons.Rounded.Restaurant, R.string.peer_no_diet)
                // Se condivide anche le ricette, quelle dei pasti si aprono; il resto si guarda soltanto.
                else if (recipes != null) DietTodayCard(diets, d.today, onOpen = null, recipes = recipes, onOpenRecipe = { r, _ -> openRecipe = r.key })
                else ReadOnly { DietTodayCard(diets, d.today, onOpen = null) }
            }
        }
        d.parcels?.let { parcels ->
            item(key = "parcels") {
                if (parcels.isEmpty()) PeerEmptyCard(R.string.parcels_title, Icons.Rounded.LocalShipping, R.string.peer_no_parcels)
                else ReadOnly { ParcelsTodayCard(parcels, onOpen = {}) }
            }
        }
        d.prices?.let { prices ->
            item(key = "prices") {
                if (prices.isEmpty()) PeerEmptyCard(R.string.prices_title, Icons.Rounded.Sell, R.string.peer_no_prices)
                else ReadOnly { PricesTodayCard(prices, onOpen = {}) }
            }
        }
        recipes?.let { list -> item(key = "recipes") { PeerRecipesCard(list) { openRecipe = it.key } } }
        if (d.hasNotes) item(key = "notes") { PeerNotesCard(d.notes, drawings) }
    }
    // Chiusa da sola se l'altra persona la toglie o smette di condividere le ricette.
    openRecipe?.let { k -> recipes?.firstOrNull { it.key == k } }?.let { r -> PeerRecipe(r) { openRecipe = null } }
}

/** Le ricette dell'altra persona (01/12/2026): si aprono da leggere. */
@Composable
private fun PeerRecipesCard(recipes: List<Recipe>, onOpen: (Recipe) -> Unit) {
    PeerCard(R.string.recipe_title, Icons.AutoMirrored.Rounded.MenuBook) {
        if (recipes.isEmpty()) PeerNothing(R.string.peer_no_recipes)
        recipes.forEach { r -> key(r.key) { RecipeRow(r, size = 40.dp) { onOpen(r) } } }
    }
}

/**
 * Ricetta dell'altra persona, solo da leggere; la lista della spesa che se ne fa è mia (scelta dell'utente del
 * 01/12/2026) e nasce in Spese: da qui non si apre, lo dice un messaggio.
 */
@Composable
private fun PeerRecipe(r: Recipe, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val shopping: ShoppingViewModel = viewModel(factory = ShoppingViewModel.Factory)
    RecipeSheet(
        r,
        onDismiss = onDismiss,
        onMakeList = { day ->
            shopping.shoppingFromRecipe(r, day, open = false)
            Toast.makeText(context, context.getString(R.string.recipe_list_created, r.name), Toast.LENGTH_LONG).show()
        },
    )
}

/** Riquadro di una sezione dell'altra persona (stesso aspetto per tutte). */
@Composable
private fun PeerCard(title: Int, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    SectionCard(title = stringResource(title), icon = icon, accent = MaterialTheme.colorScheme.secondary, content = content)
}

/** Riga "niente da mostrare" dentro un riquadro. */
@Composable
private fun PeerNothing(text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun PeerEmptyCard(title: Int, icon: ImageVector, text: Int) {
    PeerCard(title, icon) { PeerNothing(text) }
}

/**
 * Il ciclo dell'altra persona (23/11/2026): il riquadro senza «Sono iniziate / finite oggi», con la riga del suo diario
 * di oggi se lo condivide, e il calendario da guardare (le sue mestruazioni e il diario che ha scelto di mostrare).
 */
@Composable
private fun PeerCycle(info: CycleInfo, d: PeerToday) {
    var open by remember { mutableStateOf(false) }
    val res = LocalContext.current.resources
    val todayText = d.cycleDays[d.today]?.let { day ->
        remember(day) { CycleReport.dayText(day, cycleReportLabels(res, d.today, d.today, CycleReport.Summary(0, null, null, null, null))) }
    }
    CycleCard(info, onStart = {}, onEnd = {}, onOpen = { open = true }, readOnly = true, diaryToday = todayText)
    if (open) {
        CycleSheet(
            info = info, days = d.cycleDays, onSavePeriod = {}, onDeletePeriod = {}, onSaveDay = {}, onHide = {},
            onDismiss = { open = false }, onImport = {}, onExport = { _, _, _ -> }, readOnly = true, peerDiary = d.cycleDiary,
        )
    }
}

/**
 * I riquadri di Oggi riusati per un'altra persona: i tocchi si fermano qui sopra (si può solo guardare e scorrere).
 * Lo scorrimento passa lo stesso, perché un trascinamento non è un tocco.
 */
@Composable
private fun ReadOnly(content: @Composable () -> Unit) {
    Box {
        content()
        Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { } })
    }
}

/** Le carte fedeltà dell'altra persona: non si modificano, ma un tocco apre il codice da mostrare alla cassa. */
@Composable
private fun PeerLoyaltyCard(cards: List<LoyaltyCard>, name: String) {
    var open by remember { mutableStateOf<LoyaltyCard?>(null) }
    val named = remember(cards, name) { cards.map { it.copy(ownerName = name) } }
    PeerCard(R.string.loyalty_title, Icons.Rounded.CardMembership) {
        if (named.isEmpty()) PeerNothing(R.string.peer_no_loyalty)
        named.forEach { card -> key(card.key) { LoyaltyRow(card, forToday = false, photoFile = ::File) { open = card } } }
    }
    // Le carte condivise non hanno foto: [photoFile] non viene mai usato.
    open?.let { LoyaltyCardSheet(it, photoFile = ::File, onDismiss = { open = null }) }
}

@Composable
private fun PeerMoneyCard(d: PeerToday) {
    PeerCard(R.string.tab_money, Icons.Rounded.Payments) {
        if (d.expenses.isEmpty()) {
            PeerNothing(R.string.peer_no_expenses)
            return@PeerCard
        }
        val totals = remember(d.expenses) { d.expenses.filterNot { it.income }.groupBy { it.currency }.mapValues { (_, l) -> l.sumOf { it.cents } } }
        Text(stringResource(R.string.peer_month_spent), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            totals.entries.joinToString("  ·  ") { (cur, cents) -> Currencies.format(cents, cur) },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        val cats = remember(d.categories) { d.categories.associateBy { it.id } }
        val dayFmt = remember { DateTimeFormatter.ofPattern("d MMM") }
        d.expenses.take(8).forEach { e ->
            val cat = e.categoryId?.let(cats::get)
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(cat?.emoji ?: "•", modifier = Modifier.width(28.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.note.ifBlank { cat?.name ?: stringResource(R.string.tab_money) }, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(e.at.format(dayFmt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    Currencies.format(if (e.income) e.cents else -e.cents, e.currency, signed = true),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun PeerNotesCard(notes: List<SNote>, drawings: Map<Long, Drawing>) {
    PeerCard(R.string.tab_notes, Icons.Rounded.EditNote) {
        if (notes.isEmpty()) {
            PeerNothing(R.string.peer_no_notes)
            return@PeerCard
        }
        notes.forEach { n -> PeerNoteRow(n, drawings[n.id]) }
    }
}

/** Una nota: il titolo; toccandola si apre il testo, la lista e il disegno. */
@Composable
private fun PeerNoteRow(n: SNote, drawing: Drawing?) {
    var open by rememberSaveable(n.id) { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button) { open = !open }
            .animateContentSize()
            .padding(vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (n.pinned) {
                Icon(Icons.Rounded.PushPin, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                n.title.ifBlank { n.text.lineSequence().firstOrNull { it.isNotBlank() } ?: n.checklist.firstOrNull()?.text }
                    ?: stringResource(if (n.hasDrawing) R.string.peer_note_drawing_title else R.string.peer_note_untitled),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = if (open) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open) {
            if (n.text.isNotBlank()) Text(n.text.trim(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            n.checklist.forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    Icon(
                        if (c.done) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(c.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (drawing != null && !drawing.isEmpty) {
                // Il foglio con le sue proporzioni (al massimo alto quanto largo), il disegno ridotto per starci.
                val ratio = remember(drawing) { drawingRatio(drawing) }
                DrawingThumbnail(drawing, Modifier.padding(top = 8.dp).fillMaxWidth().aspectRatio(ratio))
            } else if (n.hasDrawing) {
                Text(stringResource(R.string.peer_note_drawing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** Larghezza/altezza del disegno (con un po' di margine), tra 1 (quadrato) e 2 (largo il doppio). */
private fun drawingRatio(d: Drawing): Float {
    val xs = d.strokes.flatMap { s -> s.points.filterIndexed { i, _ -> i % 2 == 0 } } + d.texts.map { it.x + 80 }
    val ys = d.strokes.flatMap { s -> s.points.filterIndexed { i, _ -> i % 2 == 1 } } + d.texts.map { it.y + 24 }
    val w = (xs.maxOrNull() ?: 1f).coerceAtLeast(1f)
    val h = (ys.maxOrNull() ?: 1f).coerceAtLeast(1f)
    return (w / h).coerceIn(1f, 2f)
}

@Composable
private fun updatedLabel(millis: Long): String {
    val t = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    // Ora da `hhmm` per la scelta 12/24 ore (orologio a 12 ore, 25/11/2026; prima il formato di Android).
    return if (t.toLocalDate() == LocalToday.current) {
        hhmm(t.toLocalTime())
    } else {
        t.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)) + ", " + hhmm(t.toLocalTime())
    }
}
