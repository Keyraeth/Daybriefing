package it.daybriefing.app.money

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import it.daybriefing.app.dashboard.components.LocalAppMessages
import it.daybriefing.app.dashboard.components.LocalToday
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.monthLabel
import it.daybriefing.app.dashboard.components.relativeDayLabel
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.money.Expense
import it.daybriefing.app.data.money.ExpenseCategory
import it.daybriefing.app.data.money.MoneyRepository
import it.daybriefing.app.data.money.MoneyReportLabels
import it.daybriefing.app.data.money.CategorySum
import it.daybriefing.app.data.money.MoneyTotals
import it.daybriefing.app.dashboard.components.shortDate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import it.daybriefing.app.data.report.reportFileName
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.parcels.ParcelDialogs
import it.daybriefing.app.parcels.ParcelRequest
import it.daybriefing.app.parcels.ParcelsCard
import it.daybriefing.app.parcels.ParcelViewModel
import it.daybriefing.app.prices.PriceDialogs
import it.daybriefing.app.prices.PriceWatchCard
import it.daybriefing.app.prices.PriceViewModel
import it.daybriefing.app.sharing.SplitListsCard
import it.daybriefing.app.shopping.LoyaltyCardsCard
import it.daybriefing.app.shopping.ShoppingCard
import it.daybriefing.app.shopping.ShoppingDialogs
import it.daybriefing.app.shopping.ShoppingViewModel
import it.daybriefing.app.ui.theme.StatusColors
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** Che cosa esportare: un mese o un anno, in PDF o CSV; [fileName] senza estensione. */
private data class ExportRequest(val from: LocalDate, val to: LocalDate, val pdf: Boolean, val yearly: Boolean, val title: String, val fileName: String)

private val ExportRequestSaver = listSaver<ExportRequest?, Any>(
    save = { r -> if (r == null) emptyList() else listOf(r.from.toEpochDay(), r.to.toEpochDay(), r.pdf, r.yearly, r.title, r.fileName) },
    restore = { l ->
        if (l.isEmpty()) null
        else ExportRequest(LocalDate.ofEpochDay(l[0] as Long), LocalDate.ofEpochDay(l[1] as Long), l[2] as Boolean, l[3] as Boolean, l[4] as String, l[5] as String)
    },
)

/**
 * Sottoschede della scheda Spese (scelta dell'utente del 17/11/2026): il mese vale solo per i movimenti; lista della
 * spesa e carte fedeltà, spedizioni e prodotti seguiti stanno a parte. Nuove voci in fondo (l'indice si ricorda),
 * ognuna con il suo [title] (prima i titoli erano un elenco a parte, preso per posizione).
 */
enum class MoneyPage(@param:StringRes val title: Int) {
    MOVEMENTS(R.string.money_page_movements),
    SHOPPING(R.string.money_page_shopping),
    TRACKING(R.string.money_page_tracking),
}

/** Filtro dei totali: solo uscite, solo entrate o tutte e due, di una valuta. */
private const val ONLY_SPENT = 1
private const val ONLY_INCOME = 2
private const val BOTH = 3

/**
 * Filtro toccando i totali (scheda Movimenti e archivio): [currency] null = tutto. Tocco su un importo: prima solo
 * quel tipo, poi anche l'altro (stessa valuta), poi di nuovo tutto.
 */
private data class TotalsFilter(val currency: String? = null, val kind: Int = BOTH) {
    fun tap(c: String, k: Int): TotalsFilter = when {
        currency == c && kind == k -> copy(kind = BOTH)
        currency == c && kind == BOTH -> TotalsFilter()
        else -> TotalsFilter(c, k)
    }

    fun matches(e: Expense): Boolean = currency == null || (e.currency == currency && when (kind) {
        ONLY_SPENT -> !e.income
        ONLY_INCOME -> e.income
        else -> true
    })

    /** Valuta filtrata che non c'è più (cambiato mese o anno): si torna a tutto. */
    fun validIn(totals: List<MoneyTotals>): TotalsFilter = if (currency == null || totals.any { it.currency == currency }) this else TotalsFilter()
}

private val TotalsFilterSaver = listSaver<TotalsFilter, Any>(
    save = { listOf(it.currency.orEmpty(), it.kind) },
    restore = { TotalsFilter((it[0] as String).ifEmpty { null }, it[1] as Int) },
)

/**
 * Scheda "Spese": nella sottoscheda Movimenti il mese scelto (totali, in arrivo, categorie, movimenti giorno per
 * giorno), l'archivio di tutti gli anni con i report e la lettura automatica dalle notifiche delle app scelte.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoneyScreen(
    contentPadding: PaddingValues,
    vm: MoneyViewModel = viewModel(factory = MoneyViewModel.Factory),
    /** Nuova spesa da aprire subito (testo condiviso, pulsante rapido...). */
    newRequest: ExpensePrefill? = null,
    onNewRequestHandled: () -> Unit = {},
    /** Spesa esistente da aprire (dalla ricerca). */
    openRequest: ExpenseOpen? = null,
    onOpenRequestHandled: () -> Unit = {},
    /** Link di un prodotto di cui seguire il prezzo (condiviso dall'app di un negozio). */
    priceRequest: String? = null,
    onPriceRequestHandled: () -> Unit = {},
    /** Spedizione da seguire (testo condiviso) o da aprire (dalla notifica). */
    parcelRequest: ParcelRequest? = null,
    onParcelRequestHandled: () -> Unit = {},
    /** Sottoscheda da aprire (es. dal riquadro Spedizioni di 'Oggi'). */
    pageRequest: MoneyPage? = null,
    onPageRequestHandled: () -> Unit = {},
    /** Senza internet: avviso piccolo nei riquadri Spedizioni e Prodotti seguiti. */
    offline: Boolean = false,
) {
    val s by vm.state.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableIntStateOf(MoneyPage.MOVEMENTS.ordinal) }
    LaunchedEffect(pageRequest) { if (pageRequest != null) { page = pageRequest.ordinal; onPageRequestHandled() } }
    // Un link condiviso o una spesa da aprire portano alla sottoscheda giusta.
    LaunchedEffect(newRequest, openRequest) { if (newRequest != null || openRequest != null) page = MoneyPage.MOVEMENTS.ordinal }
    LaunchedEffect(priceRequest, parcelRequest) { if (priceRequest != null || parcelRequest != null) page = MoneyPage.TRACKING.ordinal }
    val pricesVm: PriceViewModel = viewModel(factory = PriceViewModel.Factory)
    val parcelsVm: ParcelViewModel = viewModel(factory = ParcelViewModel.Factory)
    val shoppingVm: ShoppingViewModel = viewModel(factory = ShoppingViewModel.Factory)
    val context = LocalContext.current
    LifecycleResumeEffect(Unit) {
        vm.refreshListener()
        onPauseOrDispose { }
    }
    var editFor by rememberSaveable { mutableStateOf<Long?>(null) } // 0 = nuova
    var prefill by remember { mutableStateOf<ExpensePrefill?>(null) }
    LaunchedEffect(newRequest) {
        if (newRequest != null) {
            prefill = newRequest
            editFor = 0L
            onNewRequestHandled()
        }
    }
    var pendingOpen by remember { mutableStateOf<ExpenseOpen?>(null) }
    LaunchedEffect(openRequest) {
        if (openRequest != null) {
            vm.setMonth(openRequest.month)
            pendingOpen = openRequest
            onOpenRequestHandled()
        }
    }
    // Si apre quando il mese giusto è caricato.
    LaunchedEffect(pendingOpen, s.month, s.expenses) {
        val p = pendingOpen ?: return@LaunchedEffect
        if (s.upcoming.any { it.id == p.id } || (s.month == p.month && s.expenses.any { it.id == p.id })) {
            editFor = p.id
            pendingOpen = null
        }
    }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showArchive by rememberSaveable { mutableStateOf(false) }
    var showBudgets by rememberSaveable { mutableStateOf(false) }
    var showRules by rememberSaveable { mutableStateOf(false) }
    /** null = chiuso, 0 = nuovo abbonamento, altrimenti l'id. */
    var subFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var onlyUncategorized by rememberSaveable { mutableStateOf(false) }

    // ---- Export (scelto il file, si scrive il report) ----
    val labels = reportLabels()
    // Ricordata anche se Android chiude l'app mentre si sceglie il file (revisione, parte 3 punto 42): prima era un
    // `remember`, al ritorno era vuota e il file scelto restava vuoto senza messaggio.
    var pending by rememberSaveable(stateSaver = ExportRequestSaver) { mutableStateOf<ExportRequest?>(null) }
    fun runExport(uri: android.net.Uri?) {
        val req = pending ?: return
        pending = null
        if (uri == null) return
        vm.export(uri, req.from, req.to, req.pdf, req.yearly, labels.copy(title = req.title))
    }
    // Esito come striscia in basso (fino al 24/11/2026 un Toast; scelta dell'utente, capitolo 3 del consolidamento).
    val messages = LocalAppMessages.current
    LaunchedEffect(vm) {
        vm.outcomes.collect { outcome -> messages.show(outcome.text(context.resources)) }
    }
    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { runExport(it) }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { runExport(it) }
    val monthTitle = monthLabel(s.month)
    val exportPrefix = stringResource(R.string.money_report_title)
    // Il nome del file dice cosa contiene (es. «spese_novembre_2026.pdf»), non il nome dell'app (collaudo del 17/11/2026).
    val monthFile = reportFileName(stringResource(R.string.money_file_month, monthTitle))
    val yearFile = stringResource(R.string.money_file_year)
    fun export(req: ExportRequest) {
        pending = req
        if (req.pdf) pdfLauncher.launch("${req.fileName}.pdf") else csvLauncher.launch("${req.fileName}.csv")
    }
    fun exportMonth(pdf: Boolean) =
        export(ExportRequest(s.month.atDay(1), s.month.atEndOfMonth(), pdf, yearly = false, "$exportPrefix · $monthTitle", monthFile))

    // Filtro dei totali: una valuta (solo uscite, solo entrate o tutte e due).
    var filter by rememberSaveable(stateSaver = TotalsFilterSaver) { mutableStateOf(TotalsFilter()) }

    // Le sottoschede scorrono col dito (collaudo del 17/11/2026). Con «Schede in alto» la passata cambia prima
    // sottoscheda e solo dall'ultima (o dalla prima) passa alla scheda accanto: il pager interno restituisce al pager
    // delle schede il movimento che non può usare.
    val pager = rememberPagerState(initialPage = page) { MoneyPage.entries.size }
    LaunchedEffect(page) { if (pager.currentPage != page) pager.animateScrollToPage(page) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { page = it } }

    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
        SecondaryTabRow(selectedTabIndex = page, modifier = Modifier.widthIn(max = 680.dp).align(Alignment.CenterHorizontally)) {
            MoneyPage.entries.forEach { p ->
                val i = p.ordinal
                Tab(selected = page == i, onClick = { page = i }, text = { Text(stringResource(p.title), maxLines = 2, textAlign = TextAlign.Center) })
            }
        }
        HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), key = { it }) { p -> Box(Modifier.fillMaxSize()) {
            val listPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = contentPadding.calculateBottomPadding() + 96.dp)
            val listModifier = Modifier.fillMaxSize().widthIn(max = 680.dp).align(Alignment.TopCenter)
            when (MoneyPage.entries[p]) {
                MoneyPage.MOVEMENTS -> {
                    val thisMonth = YearMonth.from(LocalToday.current)
                    val totals = remember(s.expenses) { s.totals }
                    val f = filter.validIn(totals)
                    val ofCurrency = remember(s.expenses, f) { if (f.currency == null) s.expenses else s.expenses.filter(f::matches) }
                    // Raggruppamenti calcolati solo quando cambiano i movimenti o i filtri.
                    val byDay = remember(ofCurrency, onlyUncategorized) {
                        val list = if (onlyUncategorized) ofCurrency.filter { it.categoryId == null && !it.income } else ofCurrency
                        list.groupBy { it.at.toLocalDate() }.toSortedMap(compareByDescending { it })
                    }
                    val cats = remember(ofCurrency) { MoneyRepository.byCategory(ofCurrency) }
                    val uncategorized = remember(ofCurrency) { ofCurrency.count { it.categoryId == null && !it.income } }
                    LazyColumn(listModifier, contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // ---- Mese ----
                        item(key = "month") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { vm.shiftMonth(-1) }) {
                                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = stringResource(R.string.money_prev_month))
                                }
                                Text(
                                    monthTitle,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f).semantics { heading() },
                                )
                                IconButton(onClick = { vm.shiftMonth(1) }, enabled = s.month.isBefore(thisMonth)) {
                                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = stringResource(R.string.money_next_month))
                                }
                                IconButton(onClick = { showArchive = true }) {
                                    Icon(Icons.Rounded.Inventory2, contentDescription = stringResource(R.string.money_archive))
                                }
                                MoreMenu { close ->
                                    MenuItem(stringResource(R.string.money_auto_title), Icons.Rounded.NotificationsActive, onClick = { close(); showSettings = true })
                                    MenuItem(stringResource(R.string.rules_title), Icons.Rounded.AutoFixHigh, onClick = { close(); showRules = true })
                                    MenuItem(stringResource(R.string.money_export_month_pdf), Icons.Rounded.PictureAsPdf, onClick = { close(); exportMonth(pdf = true) })
                                    MenuItem(stringResource(R.string.money_export_month_csv), Icons.Rounded.TableChart, onClick = { close(); exportMonth(pdf = false) })
                                }
                            }
                        }

                        // ---- Lettura automatica autorizzata ma ferma: «riavvia il telefono» (scelta dell'utente del
                        // 21/11/2026, revisione punto 72). Non si chiude: sparisce quando la lettura riparte. ----
                        if (s.listenerStopped) {
                            item(key = "stopped") {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = MaterialTheme.shapes.large,
                                    modifier = Modifier.clickable { showSettings = true },
                                ) {
                                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null)
                                            Spacer(Modifier.width(10.dp))
                                            Text(stringResource(R.string.money_auto_stopped_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        }
                                        Text(stringResource(R.string.money_auto_stopped_desc), style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }

                        // ---- Lettura automatica non ancora attiva (chiudibile: resta nel menu ⋮) ----
                        if ((!s.listenerOn || s.prefs.apps.isEmpty()) && !s.prefs.setupHidden) {
                            item(key = "setup") {
                                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large) {
                                    Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null)
                                            Spacer(Modifier.width(10.dp))
                                            Text(
                                                stringResource(R.string.money_auto_title),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.weight(1f),
                                            )
                                            IconButton(onClick = { vm.hideSetupCard() }) {
                                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.money_auto_dismiss))
                                            }
                                        }
                                        Text(stringResource(R.string.money_auto_teaser), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 12.dp))
                                        FilledTonalButton(onClick = { showSettings = true }) { Text(stringResource(R.string.money_auto_setup)) }
                                    }
                                }
                            }
                        }

                        // ---- Totali (toccandoli si filtra per valuta) ----
                        item(key = "totals") {
                            TotalsCard(
                                totals = totals,
                                filter = f,
                                onTap = { c, k -> filter = f.tap(c, k) },
                                onShowAll = { filter = TotalsFilter() },
                            )
                        }

                        // ---- In arrivo: movimenti con data futura (contano dal loro giorno) ----
                        if (s.upcoming.isNotEmpty() && s.month == thisMonth) {
                            item(key = "upcoming") {
                                MoneyCard(title = stringResource(R.string.money_upcoming), icon = Icons.Rounded.Event) {
                                    Text(stringResource(R.string.money_upcoming_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    s.upcoming.forEach { e -> ExpenseRow(e, s.category(e.categoryId), showDate = true, onClick = { editFor = e.id }) }
                                }
                            }
                        }

                        // ---- Per categoria (e valuta) ----
                        if (cats.isNotEmpty()) {
                            item(key = "cats") { CategoryBars(cats, s::category) }
                        }

                        // ---- Budget del mese e abbonamenti ----
                        item(key = "budget") { BudgetCard(s, onEdit = { showBudgets = true }) }
                        item(key = "subs") { SubscriptionsCard(s, onAdd = { subFor = 0L }, onOpen = { sub -> subFor = sub.id }) }
                        // ---- Spese in comune (liste con altre persone) ----
                        item(key = "splits") { SplitListsCard() }

                        // ---- Movimenti ----
                        // Il filtro «Da assegnare» sta subito sopra i movimenti che filtra (scelta dell'utente del
                        // 21/11/2026): prima era nel riquadro dei totali, in cima, lontano dall'elenco.
                        if (uncategorized > 0 || onlyUncategorized) {
                            item(key = "uncat") {
                                FilterChip(
                                    selected = onlyUncategorized,
                                    onClick = { onlyUncategorized = !onlyUncategorized },
                                    label = { Text(stringResource(R.string.money_uncategorized_n, uncategorized)) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                )
                            }
                        }
                        byDay.forEach { (day, items) ->
                            item(key = "d$day") {
                                Text(
                                    relativeDayLabel(day),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                            items(items, key = { it.id }) { e ->
                                ExpenseRow(e, s.category(e.categoryId), onClick = { editFor = e.id })
                            }
                        }
                    }
                    ExtendedFloatingActionButton(
                        onClick = { editFor = 0L },
                        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                        text = { Text(stringResource(R.string.money_add)) },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 20.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp),
                    )
                }
                MoneyPage.SHOPPING -> LazyColumn(listModifier, contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // ---- Lista della spesa (con storico e diete) ----
                    item(key = "shopping") { ShoppingCard(shoppingVm) }
                    // ---- Carte fedeltà (in cima quella del negozio della spesa di oggi) ----
                    item(key = "loyalty") { LoyaltyCardsCard(shoppingVm) }
                }
                MoneyPage.TRACKING -> LazyColumn(listModifier, contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // ---- Spedizioni seguite e prodotti seguiti (negozi online) ----
                    item(key = "parcels") { ParcelsCard(parcelsVm, offline) }
                    item(key = "prices") { PriceWatchCard(pricesVm, offline) }
                }
            }
        } }
    }

    // Prodotti seguiti: le finestre stanno fuori dall'elenco (un link condiviso si apre anche col riquadro non visibile).
    PriceDialogs(pricesVm, addRequest = priceRequest, onAddRequestHandled = onPriceRequestHandled)
    ParcelDialogs(parcelsVm, request = parcelRequest, onRequestHandled = onParcelRequestHandled)
    ShoppingDialogs(shoppingVm)

    // Riaperto da solo dopo che Android aveva chiuso l'app, l'editor cercava la riga nello stato ancora vuoto e si
    // richiudeva: si aspetta che i dati siano letti (revisione, parte 3 punto 43, come il budget del punto 12).
    editFor?.let { id ->
        val found = if (id == 0L) null else (s.expenses + s.upcoming).firstOrNull { it.id == id }
        // Quando il mese passa da solo (fine mese con la scheda aperta o ritorno nell'app il mese dopo: capitolo 5) la
        // spesa aperta non è più tra i movimenti caricati, e l'editor si chiudeva come per una spesa eliminata,
        // perdendo le modifiche non salvate: si tiene l'ultima riga trovata (consolidamento, capitolo 9). Non è
        // salvabile: dopo che Android ha chiuso l'app vale ancora la regola qui sopra.
        val lastSeen = remember(id) { mutableStateOf<Expense?>(null) }
        SideEffect { if (found != null) lastSeen.value = found }
        val initial = found ?: lastSeen.value
        if (id != 0L && initial == null) {
            if (s.loaded) LaunchedEffect(id) { editFor = null }
        } else {
            ExpenseSheet(
                initial = initial,
                // Un movimento con una categoria eliminata (es. prima del 17/11/2026) la mostra ancora, le altre no.
                categories = s.categories + listOfNotNull(s.category(initial?.categoryId)?.takeIf { it.deleted }),
                symbols = s.prefs.symbols,
                month = s.month,
                onSave = vm::save,
                onDelete = { vm.delete(it.id) },
                onSaveCategory = vm::saveCategory,
                onDeleteCategory = vm::deleteCategory,
                onDismiss = { editFor = null; prefill = null },
                prefill = if (id == 0L) prefill else null,
            )
        }
    }
    if (showSettings) {
        MoneySettingsSheet(
            state = s,
            onApps = vm::setApps,
            onSymbols = vm::setSymbols,
            onSaveCategory = { vm.saveCategory(it) },
            onDeleteCategory = { id -> vm.deleteCategory(id) },
            onDismiss = { showSettings = false },
        )
    }
    // Categoria eliminata con più di 5 movimenti: «vuoi riassegnarli tutti a un'altra categoria?».
    val reassign by vm.reassign.collectAsStateWithLifecycle()
    reassign?.let { r ->
        CategoryReassignDialog(r, s.categories, onSaveCategory = vm::saveCategory, onAnswer = vm::reassignTo)
    }
    // Solo con i dati letti: il pannello copia i budget nei campi quando si apre. Riaperto da solo dopo che Android
    // aveva chiuso l'app, partiva dallo stato ancora vuoto e «Salva» eliminava il budget totale (revisione, parte 3
    // punto 12).
    if (showBudgets && s.loaded) BudgetSheet(s, onSet = vm::setBudget, onDismiss = { showBudgets = false })
    if (showRules) RulesSheet(s.prefs.rules, s.categories, onChange = vm::setRules, onApplyToOld = vm::applyRules, onDismiss = { showRules = false })
    subFor?.let { id ->
        val initial = if (id == 0L) null else s.subscriptions.firstOrNull { it.id == id }
        if (id != 0L && initial == null) {
            if (s.loaded) LaunchedEffect(id) { subFor = null }
        } else {
            SubscriptionSheet(
                initial = initial,
                initialDeadline = initial?.deadlineId?.let { d -> s.subscriptionDeadlines[d] },
                s = s,
                onSave = vm::saveSubscription,
                onDelete = vm::deleteSubscription,
                onDismiss = { subFor = null },
            )
        }
    }
    if (showArchive) {
        ArchiveSheet(
            vm = vm,
            state = s,
            onOpenMonth = { m -> vm.setMonth(m); showArchive = false },
            // Anche PDF e CSV dell'anno in corso si fermano a oggi: le spese future contano dal loro giorno.
            onExportYear = { y, pdf -> export(ExportRequest(LocalDate.of(y, 1, 1), minOf(LocalDate.of(y, 12, 31), LocalDate.now()), pdf, yearly = true, "$exportPrefix · $y", reportFileName(yearFile.format(y)))) },
            onDismiss = { showArchive = false },
        )
    }
}

@Composable
private fun reportLabels(): MoneyReportLabels = MoneyReportLabels(
    title = stringResource(R.string.money_report_title),
    columns = stringArrayResource(R.array.money_report_columns).toList(),
    spent = stringResource(R.string.money_spent),
    income = stringResource(R.string.money_income_total),
    balance = stringResource(R.string.money_balance),
    byCategory = stringResource(R.string.money_by_category),
    byMonth = stringResource(R.string.money_by_month),
    uncategorized = stringResource(R.string.money_uncategorized),
    incomeShort = stringResource(R.string.money_income),
    expenseShort = stringResource(R.string.money_expense),
    footer = stringResource(R.string.money_report_footer),
    byCurrency = stringResource(R.string.money_totals_by_currency),
    byCategoryCurrency = stringResource(R.string.money_by_category_currency),
    months = (1..12).map { java.time.Month.of(it).getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault()).replaceFirstChar { c -> c.titlecase() } },
)

/**
 * Uscite ed entrate del mese per valuta. Con più valute le parole «Uscite totali per valuta» / «Entrate totali per
 * valuta» si scrivono una volta sola in alto. Ogni importo si tocca per filtrare (vedi [onTap]); «Tutte le valute»
 * toglie il filtro.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TotalsCard(
    totals: List<MoneyTotals>,
    filter: TotalsFilter,
    onTap: (currency: String, kind: Int) -> Unit,
    onShowAll: () -> Unit,
) {
    val currency = filter.currency
    val kind = filter.kind
    ElevatedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (totals.isEmpty()) {
                Text(stringResource(R.string.money_empty_month), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val many = totals.size > 1
                Row {
                    Text(
                        stringResource(if (many) R.string.money_spent_by_currency else R.string.money_spent),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                    )
                    Text(
                        stringResource(if (many) R.string.money_income_by_currency else R.string.money_income_total),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f),
                    )
                }
                totals.forEach { t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TotalAmount(
                            Currencies.format(t.spent, t.currency), StatusColors.Expense, big = true,
                            selected = currency == t.currency && kind != ONLY_INCOME,
                            onClick = { onTap(t.currency, ONLY_SPENT) },
                        )
                        Spacer(Modifier.weight(1f))
                        TotalAmount(
                            Currencies.format(t.income, t.currency), StatusColors.Success, big = false,
                            selected = currency == t.currency && kind != ONLY_SPENT,
                            onClick = { onTap(t.currency, ONLY_INCOME) },
                        )
                    }
                }
            }
            if (currency != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = onShowAll,
                        label = { Text(stringResource(R.string.money_all_currencies)) },
                        leadingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                }
            }
        }
    }
}

/** Un importo dei totali che si tocca per filtrare: icona del filtro accanto, sfondo quando è scelto. */
@Composable
private fun TotalAmount(text: String, color: Color, big: Boolean, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = if (big) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
            fontWeight = if (big) FontWeight.Bold else FontWeight.SemiBold,
            color = color,
        )
        Spacer(Modifier.width(4.dp))
        Icon(Icons.Rounded.FilterList, contentDescription = stringResource(R.string.money_filter_by), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
    }
}

/**
 * Barre orizzontali: quanto si è speso in ogni categoria. Con più valute il titolo è «Per categoria e valuta» e la
 * stessa categoria compare una volta per valuta (le valute non si sommano); percentuali sul totale della sua valuta.
 */
@Composable
internal fun CategoryBars(rows: List<CategorySum>, category: (Long?) -> ExpenseCategory?) {
    val totalOf = remember(rows) { rows.groupBy { it.currency }.mapValues { (_, r) -> r.sumOf { it.cents }.coerceAtLeast(1) } }
    ElevatedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(if (totalOf.size > 1) R.string.money_by_category_currency else R.string.money_by_category),
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            )
            rows.forEach { row ->
                val id = row.categoryId
                val cents = row.cents
                val currency = row.currency
                val total = totalOf.getValue(currency)
                val cat = category(id)
                val color = cat?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(cat?.emoji ?: "❔", modifier = Modifier.width(28.dp))
                        Text(
                            cat?.name ?: stringResource(R.string.money_uncategorized),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text("${cents * 100 / total}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(10.dp))
                        Text(Currencies.format(cents, currency), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(color.copy(alpha = 0.15f))) {
                        Box(Modifier.fillMaxWidth(cents.toFloat() / total).fillMaxHeight().clip(CircleShape).background(color))
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpenseRow(e: Expense, cat: ExpenseCategory?, showDate: Boolean = false, onClick: () -> Unit) {
    // L'anno della data si scrive se diverso da quello di oggi, secondo la data dell'app (revisione, punto 102).
    val today = LocalToday.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background((cat?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline).copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) { Text(if (e.income) "💰" else cat?.emoji ?: "❔") }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                e.note.ifBlank { cat?.name ?: if (e.income) stringResource(R.string.money_income) else stringResource(R.string.money_uncategorized) },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(e.at.toLocalDate().takeIf { showDate }?.let { shortDate(it, today) }, hhmm(e.at.hour, e.at.minute), e.sourceApp, cat?.name?.takeIf { e.note.isNotBlank() }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            Currencies.format(if (e.income) e.cents else -e.cents, e.currency, signed = true),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            // Entrate in verde, uscite in rosso.
            color = if (e.income) StatusColors.Success else StatusColors.Expense,
        )
    }
}

/** Una serie di barre dei mesi nell'archivio: uscite o entrate di una valuta. */
private data class MonthSeries(val currency: String, val income: Boolean)

/** Archivio di tutti gli anni: totali, mesi (toccandoli si aprono), categorie ed export del report annuale. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArchiveSheet(
    vm: MoneyViewModel,
    state: MoneyUiState,
    onOpenMonth: (YearMonth) -> Unit,
    onExportYear: (Int, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val today = LocalToday.current
    val thisYear = today.year
    val years = ((state.firstYear ?: thisYear).coerceAtMost(thisYear)..thisYear).toList().reversed()
    var year by rememberSaveable { mutableIntStateOf(state.month.year) }
    // Con il giorno tra le chiavi: l'anno in corso arriva fino a oggi anche dopo una mezzanotte a pannello aperto.
    val list by remember(year, today) { vm.year(year, today) }.collectAsStateWithLifecycle(emptyList())
    val totals = remember(list) { MoneyRepository.totals(list) }
    // Come nella scheda Movimenti (collaudo del 17/11/2026): toccando uscite o entrate di una valuta si filtrano
    // mesi e «Per categoria e valuta»; «Tutte le valute» toglie il filtro.
    var filter by rememberSaveable(stateSaver = TotalsFilterSaver) { mutableStateOf(TotalsFilter()) }
    val f = filter.validIn(totals)
    val cats = remember(list, f) { MoneyRepository.byCategory(list.filter(f::matches)) }
    // Barre dei mesi: le valute non si sommano, quindi una serie per valuta (uscite; con il filtro uscite e/o entrate).
    val series = remember(totals, f) {
        val cur = f.currency
        if (cur == null) {
            totals.filter { it.spent > 0 }.map { MonthSeries(it.currency, income = false) }
                .ifEmpty { totals.map { MonthSeries(it.currency, income = true) } }
        } else when (f.kind) {
            ONLY_SPENT -> listOf(MonthSeries(cur, income = false))
            ONLY_INCOME -> listOf(MonthSeries(cur, income = true))
            else -> listOf(MonthSeries(cur, income = false), MonthSeries(cur, income = true))
        }
    }
    // Importi di ogni mese per serie: calcolati solo quando cambiano i movimenti o il filtro.
    val byMonth = remember(list, series) {
        series.associateWith { sr -> (1..12).map { m -> list.filter { it.at.monthValue == m && it.income == sr.income && it.currency == sr.currency }.sumOf { it.cents } } }
    }
    // Lunghezza delle barre: rispetto al mese più alto della stessa valuta.
    val maxOf = remember(byMonth) {
        byMonth.entries.groupBy { it.key.currency }.mapValues { (_, l) -> l.maxOf { e -> e.value.max() }.coerceAtLeast(1) }
    }

    // L'esito dell'esportazione dell'anno si vede anche qui: il pannello copre la striscia della scheda.
    MoneySheet(onDismiss = onDismiss, spacing = 14.dp, snackbar = LocalAppMessages.current.snackbar) {
        Text(stringResource(R.string.money_archive), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.money_archive_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            years.forEach { y -> FilterChip(selected = y == year, onClick = { year = y }, label = { Text("$y") }) }
        }
        if (totals.isEmpty()) {
            Text(stringResource(R.string.money_empty_year), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // Totali dell'anno per valuta, toccabili come nella scheda Movimenti.
        if (totals.isNotEmpty()) {
            TotalsCard(totals = totals, filter = f, onTap = { c, k -> filter = f.tap(c, k) }, onShowAll = { filter = TotalsFilter() })
        }
        // Mesi dell'anno
        if (list.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                (1..12).forEach { m ->
                    val ym = YearMonth.of(year, m)
                    if (ym.isAfter(YearMonth.from(today))) return@forEach
                    // Con più serie si nascondono le righe a zero (ne resta almeno una, per il mese senza movimenti).
                    val rows = series.filter { byMonth.getValue(it)[m - 1] > 0 }.ifEmpty { series.take(1) }
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onOpenMonth(ym) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            ym.month.getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault()).replaceFirstChar { it.titlecase() },
                            modifier = Modifier.width(52.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            rows.forEach { sr ->
                                val cents = byMonth.getValue(sr)[m - 1]
                                val color = if (sr.income) StatusColors.Success else MaterialTheme.colorScheme.primary
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(color.copy(alpha = 0.12f))) {
                                        if (cents > 0) Box(Modifier.fillMaxWidth(cents.toFloat() / maxOf.getValue(sr.currency)).fillMaxHeight().clip(CircleShape).background(color))
                                    }
                                    Text(
                                        Currencies.format(cents, sr.currency),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (sr.income) StatusColors.Success else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.width(110.dp),
                                        textAlign = TextAlign.End,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (cats.isNotEmpty()) CategoryBars(cats, state::category)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { onExportYear(year, true) }, enabled = list.isNotEmpty(), modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.money_export_year_pdf, year))
            }
            OutlinedButton(onClick = { onExportYear(year, false) }, enabled = list.isNotEmpty(), modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.TableChart, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.money_export_year_csv, year))
            }
        }
    }
}
