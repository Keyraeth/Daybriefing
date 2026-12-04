package it.daybriefing.app.news

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.sheetPadding
import it.daybriefing.app.dashboard.components.OfflineNote
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.relativeDayLabel
import it.daybriefing.app.dashboard.components.Pill
import it.daybriefing.app.dashboard.components.ReadingChoice
import it.daybriefing.app.dashboard.tabs.EmptyText
import it.daybriefing.app.data.settings.ReadingPrefs
import it.daybriefing.app.data.news.TopicCatalog
import it.daybriefing.app.data.news.SiteCatalog
import it.daybriefing.app.data.news.NewsMute
import it.daybriefing.app.data.news.SavedArticle
import it.daybriefing.app.model.NewsItem
import it.daybriefing.app.model.NewsSourceType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId


/**
 * Scheda Notizie: tutte le notizie salvate (non solo le prime 20), filtri per genere e sottogenere,
 * ricerca, solo nuove / tutte, e scelta dei siti da cui riceverle.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NewsTab(
    onOpen: (NewsItem) -> Unit,
    onFollow: (NewsSourceType) -> Unit,
    onManageSources: () -> Unit,
    onSuggested: () -> Unit = {},
    /** Passate di lato su una notizia: verso destra salva, verso sinistra ignora. */
    onSave: (NewsItem) -> Unit = {},
    onIgnore: (NewsItem) -> Unit = {},
    offline: Boolean = false,
    /** Notizie in scaricamento (anche quello partito da solo). */
    refreshing: Boolean = false,
    /** «Trascina per aggiornare»: scarica subito, senza aspettare i 30 minuti. */
    onRefresh: () -> Unit = {},
    vm: NewsTabViewModel = viewModel(factory = NewsTabViewModel.Factory),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    // Come in 'Oggi': l'indicatore in alto compare solo quando è l'utente a trascinare verso il basso, resta almeno un
    // attimo e si chiude quando lo scaricamento è finito (richiesta dell'utente del 17/11/2026: prima nella scheda
    // Notizie non c'era modo di aggiornare a mano).
    var pulled by remember { mutableStateOf(false) }
    val loading by rememberUpdatedState(refreshing)
    LaunchedEffect(pulled) {
        if (pulled) {
            delay(350)
            snapshotFlow { loading }.first { busy -> !busy }
            pulled = false
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var onlyNew by rememberSaveable { mutableStateOf(false) }
    // Filtri a scelta multipla: nessuno scelto = tutto.
    var pickedGenres by rememberSaveable { mutableStateOf(listOf<String>()) }
    var pickedSubs by rememberSaveable { mutableStateOf(listOf<String>()) }
    fun clearPicks() {
        pickedGenres = emptyList()
        pickedSubs = emptyList()
    }
    var showSites by rememberSaveable { mutableStateOf(false) }
    var showReading by rememberSaveable { mutableStateOf(false) }
    var showSaved by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var followMenu by remember { mutableStateOf(false) }

    val pagesLabel = stringResource(R.string.news_genre_pages)
    val otherLabel = stringResource(R.string.news_genre_other)
    // Genere e sottogenere di una fonte: dal catalogo per i topic, "Siti seguiti" per i siti RSS fuori catalogo.
    fun genreOf(type: NewsSourceType, feedUrl: String?, query: String?, title: String): SourceGenre = when (type) {
        // I siti del catalogo stanno nel loro genere (Everyeye.it → Videogiochi), gli altri in "Siti seguiti".
        NewsSourceType.PAGE -> SiteCatalog.genreOfFeed(feedUrl)
            ?.let { (g, sub) -> TopicCatalog.labelsOf(g, sub) }
            ?.let { (g, sub) -> SourceGenre(g, sub ?: g) }
            ?: SourceGenre(pagesLabel, title)
        NewsSourceType.TOPIC -> TopicCatalog.genreOf(query)?.let { (g, sg) -> SourceGenre(g, sg ?: title) } ?: SourceGenre(otherLabel, title)
    }
    val genres: Map<Long, SourceGenre> = remember(s.sources, pagesLabel, otherLabel) {
        s.sources.associate { src -> src.id to genreOf(src.type, src.feedUrl, src.query, src.title) }
    }
    // Storico: le categorie si ritrovano dalle fonti ricordate (anche se ora non le si segue più).
    val historyGenres: Map<String, List<SourceGenre>> = remember(s.history, pagesLabel, otherLabel) {
        s.history.associate { h -> h.item.link to h.sources.map { k -> genreOf(k.type, k.feedUrl, k.query, k.title) } }
    }
    // Salvate: come lo storico, dalle fonti ricordate al momento del salvataggio.
    val savedGenres: Map<String, List<SourceGenre>> = remember(s.saved, pagesLabel, otherLabel) {
        s.saved.associate { a -> a.item.link to a.sources.map { k -> genreOf(k.type, k.feedUrl, k.query, k.title) } }
    }
    val allGenres: List<SourceGenre> = remember(genres, historyGenres, savedGenres, showHistory, showSaved) {
        when {
            showHistory -> historyGenres.values.flatten()
            showSaved -> savedGenres.values.flatten()
            else -> genres.values.toList()
        }
    }
    val genreNames = remember(allGenres) { allGenres.map { it.genre }.distinct().sorted() }
    // Sottogeneri dei generi scelti (o di tutti, se non se ne è scelto nessuno).
    val subNames = remember(allGenres, pickedGenres) {
        allGenres.filter { pickedGenres.isEmpty() || it.genre in pickedGenres }.map { it.sub }.distinct().sorted()
    }
    fun matches(gs: List<SourceGenre>, n: NewsItem) =
        (pickedGenres.isEmpty() || gs.any { it.genre in pickedGenres }) &&
            (pickedSubs.isEmpty() || gs.any { it.sub in pickedSubs }) &&
            (query.isBlank() || n.title.contains(query, true) || n.site.contains(query, true))
    val shown = remember(s.items, query, onlyNew, pickedGenres, pickedSubs, genres) {
        s.items.filter { n ->
            // Un articolo arrivato da più fonti (doppioni uniti) vale per i generi di tutte.
            (!onlyNew || n.isNew) && matches((listOf(n.sourceId) + n.alsoIn).mapNotNull { genres[it] }, n)
        }
    }
    val shownHistory = remember(s.history, query, pickedGenres, pickedSubs, historyGenres) {
        s.history.filter { h -> matches(historyGenres[h.item.link].orEmpty(), h.item) }
    }
    val shownSaved = remember(s.saved, query, pickedGenres, pickedSubs, savedGenres) {
        s.saved.filter { a -> matches(savedGenres[a.item.link].orEmpty(), a.item) }
    }
    val newCount = remember(s.items) { s.items.count { it.isNew } }

    // Ricerca: chiusa la tastiera o toccato fuori dal campo, il campo si disattiva (prima restava attivo e la
    // tastiera si riapriva tornando da un articolo o dalle impostazioni). Il fuoco passa al contenitore della scheda:
    // con un semplice clearFocus() Android 8/9 lo ridà subito al primo campo, cioè di nuovo alla ricerca.
    val keyboard = LocalSoftwareKeyboardController.current
    val parking = remember { FocusRequester() }
    var searchFocused by remember { mutableStateOf(false) }
    fun leaveSearch() { if (searchFocused) { parking.requestFocus(); keyboard?.hide() } }
    val imeVisible = WindowInsets.isImeVisible
    LaunchedEffect(imeVisible) { if (!imeVisible) leaveSearch() }
    var searchBounds by remember { mutableStateOf(Rect.Zero) }
    var boxOffset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(parking)
            .focusable()
            .onGloballyPositioned { boxOffset = it.positionInRoot() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (!searchBounds.contains(down.position + boxOffset)) leaveSearch()
                }
            },
    ) {
      PullToRefreshBox(
        isRefreshing = pulled,
        onRefresh = { pulled = true; onRefresh() },
        modifier = Modifier.fillMaxSize(),
      ) {
        LazyColumn(
            Modifier.fillMaxSize().widthIn(max = 680.dp).align(Alignment.TopCenter),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Senza internet: le notizie sono quelle già scaricate (avviso come nella scheda Meteo).
            if (offline) item(key = "offline") { OfflineNote(stringResource(R.string.news_offline)) }
            item(key = "search") {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true, shape = CircleShape,
                    placeholder = { Text(stringResource(R.string.news_search)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, stringResource(R.string.notes_clear_search)) } },
                    modifier = Modifier.fillMaxWidth().onGloballyPositioned { searchBounds = it.boundsInRoot() }.onFocusChanged { searchFocused = it.isFocused },
                )
            }
            item(key = "tools") {
                // Solo nuove, Salvate e Storico (uno alla volta) con testo piccolo per stare su una riga senza scorrere
                // (richiesta dell'utente del 17/11/2026); sugli schermi stretti vanno a capo. Gli strumenti stanno sotto a destra.
                Column {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val small = MaterialTheme.typography.labelMedium
                        FilterChip(onlyNew && !showSaved && !showHistory, {
                            // Uscendo da Salvate o Storico i loro filtri non restano attivi (le categorie possono essere altre).
                            if (showSaved || showHistory) clearPicks()
                            onlyNew = !onlyNew; showSaved = false; showHistory = false
                        }, label = { Text(stringResource(R.string.news_only_new, newCount), style = small, maxLines = 1) })
                        FilterChip(
                            showSaved, { showSaved = !showSaved; showHistory = false; clearPicks() },
                            label = { Text(stringResource(R.string.news_saved_n, s.saved.size), style = small, maxLines = 1) },
                            leadingIcon = { Icon(Icons.Rounded.Bookmark, contentDescription = null, modifier = Modifier.size(14.dp)) },
                        )
                        FilterChip(
                            showHistory, { showHistory = !showHistory; showSaved = false; clearPicks() },
                            label = { Text(stringResource(R.string.news_history_n, s.history.size), style = small, maxLines = 1) },
                            leadingIcon = { Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(14.dp)) },
                        )
                    }
                    // Gli strumenti restano insieme, a destra.
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        IconButton(onClick = { showSites = true }) { Icon(Icons.Rounded.Language, stringResource(R.string.news_sites)) }
                        IconButton(onClick = onManageSources) { Icon(Icons.Rounded.Tune, stringResource(R.string.news_manage)) }
                        IconButton(onClick = { showReading = true }) { Icon(Icons.Rounded.Settings, stringResource(R.string.news_settings)) }
                        IconButton(onClick = { vm.markRead(shown) }, enabled = !showHistory && !showSaved && shown.any { it.isNew }) { Icon(Icons.Rounded.DoneAll, stringResource(R.string.news_mark_shown_read)) }
                    }
                }
            }
            // Generi (solo se ce n'è più di uno) e sottogeneri: si possono sceglierne uno, alcuni o tutti.
            // Valgono per le notizie nuove, per le salvate e per lo storico.
            if (genreNames.size > 1) item(key = "genres") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(pickedGenres.isEmpty(), ::clearPicks, label = { Text(stringResource(R.string.news_all_genres)) })
                    genreNames.forEach { g ->
                        FilterChip(g in pickedGenres, {
                            pickedGenres = if (g in pickedGenres) pickedGenres - g else pickedGenres + g
                            // I sottogeneri di generi tolti non restano scelti.
                            pickedSubs = pickedSubs.filter { x -> allGenres.any { it.sub == x && (pickedGenres.isEmpty() || it.genre in pickedGenres) } }
                        }, label = { Text(g) })
                    }
                }
            }
            if (subNames.size > 1) item(key = "subs") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(pickedSubs.isEmpty(), { pickedSubs = emptyList() }, label = { Text(stringResource(R.string.news_all_subs)) })
                    subNames.forEach { x -> FilterChip(x in pickedSubs, { pickedSubs = if (x in pickedSubs) pickedSubs - x else pickedSubs + x }, label = { Text(x) }) }
                }
            }
            // Salvati per dopo: elenco a parte (non si cancellano mai da soli, solo togliendoli a mano).
            if (showSaved) {
                if (shownSaved.isEmpty()) item(key = "savedEmpty") {
                    EmptyText(stringResource(if (s.saved.isEmpty()) R.string.news_saved_empty else R.string.news_none_found))
                }
                items(shownSaved, key = { a -> "saved-" + a.item.link }) { a -> SavedRow(a, onOpen = { onOpen(a.item) }, onRemove = { vm.unsave(a.item.link) }) }
                return@LazyColumn
            }
            // Storico: le notizie aperte, per giorno di apertura, con gli stessi filtri di categoria.
            if (showHistory) {
                if (shownHistory.isEmpty()) item(key = "historyEmpty") {
                    EmptyText(stringResource(if (s.history.isEmpty()) R.string.news_history_empty else R.string.news_none_found))
                }
                var lastOpened: LocalDate? = null
                shownHistory.forEach { h ->
                    val day = Instant.ofEpochMilli(h.openedAt).atZone(ZoneId.systemDefault()).toLocalDate()
                    if (day != lastOpened) {
                        lastOpened = day
                        item(key = "hd-$day-${h.item.link}") { DayHeader(day) }
                    }
                    item(key = "history-" + h.item.link) {
                        NewsRowFull(h.item, historyGenres[h.item.link]?.firstOrNull(), onClick = { onOpen(h.item) })
                    }
                }
                if (s.history.isNotEmpty()) item(key = "historyClear") {
                    TextButton(onClick = { confirmClearHistory = true }, modifier = Modifier.padding(top = 8.dp)) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.news_history_clear))
                    }
                }
                return@LazyColumn
            }
            if (s.loaded && shown.isEmpty()) item(key = "empty") {
                EmptyText(stringResource(if (s.sources.isEmpty()) R.string.news_tab_empty else R.string.news_none_found))
            }
            var lastDay: LocalDate? = null
            shown.forEach { n ->
                val day = n.published.atZone(ZoneId.systemDefault()).toLocalDate()
                if (day != lastDay) {
                    lastDay = day
                    item(key = "d-$day-${n.id}") { DayHeader(day) }
                }
                item(key = n.id) {
                    NewsSwipe(onSave = { onSave(n) }, onIgnore = { onIgnore(n) }) {
                        NewsRowFull(n, genres[n.sourceId], onClick = { vm.markRead(n); onOpen(n) })
                    }
                }
            }
        }
      }
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 16.dp)) {
            ExtendedFloatingActionButton(
                onClick = { followMenu = true },
                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.news_follow)) },
            )
            DropdownMenu(followMenu, { followMenu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.news_suggested)) }, leadingIcon = { Icon(Icons.Rounded.Recommend, null) }, onClick = { followMenu = false; onSuggested() })
                DropdownMenuItem(text = { Text(stringResource(R.string.add_topic)) }, leadingIcon = { Icon(Icons.Rounded.Tag, null) }, onClick = { followMenu = false; onFollow(NewsSourceType.TOPIC) })
                DropdownMenuItem(text = { Text(stringResource(R.string.add_page)) }, leadingIcon = { Icon(Icons.Rounded.RssFeed, null) }, onClick = { followMenu = false; onFollow(NewsSourceType.PAGE) })
            }
        }
    }

    if (confirmClearHistory) {
        ConfirmDialog(
            title = stringResource(R.string.news_history_clear_title),
            text = stringResource(R.string.news_history_clear_text),
            confirmLabel = stringResource(R.string.news_history_clear),
            onConfirm = { vm.clearHistory(); confirmClearHistory = false },
            onDismiss = { confirmClearHistory = false },
        )
    }

    if (showSites) {
        SitesSheet(s.sites, onChange = vm::setHidden, onAddPage = { showSites = false; onFollow(NewsSourceType.PAGE) }, onDismiss = { showSites = false })
    }
    if (showReading) {
        val reading = vm.reading.collectAsStateWithLifecycle(initialValue = null).value
        if (reading != null) NewsReadingSheet(reading, vm, onDismiss = { showReading = false })
    }
}

/** Impostazioni delle notizie a portata di mano: anteprima nell'elenco, apertura in Testo o Pagina, immagini. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewsReadingSheet(reading: ReadingPrefs, vm: NewsTabViewModel, onDismiss: () -> Unit) {
    AppSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .sheetPadding()
                // Spazio per la tastiera del campo «Parola o frase»: su Android 8 il campo restava sotto la tastiera.
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.news_settings), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            ReadingChoice(reading, vm::setReadMode, vm::setReaderImages, vm::setNewsPreview)
            Text(
                stringResource(R.string.news_settings_where),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val words by vm.mutedWords.collectAsStateWithLifecycle(initialValue = emptyList())
            val count by vm.mutedCount.collectAsStateWithLifecycle(initialValue = 0)
            MutedWordsChoice(words, count, onAdd = vm::addMutedWord, onRemove = vm::removeMutedWord)
        }
    }
}

/**
 * Parole da nascondere (richiesta dell'utente del 23/11/2026): le notizie che ne contengono una, intera, nel titolo o
 * nel testo del feed spariscono dagli elenchi e dai conteggi (`NewsRepository.all`); Salvate e Storico restano.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MutedWordsChoice(words: List<String>, count: Int, onAdd: (String) -> Unit, onRemove: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val canAdd = NewsMute.clean(text) != null
    fun add() {
        if (!canAdd) return
        onAdd(text)
        text = ""
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.news_muted_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            stringResource(R.string.news_muted_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Parole e conteggio sopra il campo: sotto, con la tastiera aperta, non si vedeva la parola appena aggiunta.
        if (words.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                words.forEach { w ->
                    InputChip(
                        selected = false,
                        onClick = { onRemove(w) },
                        label = { Text(w) },
                        trailingIcon = {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.news_muted_remove, w),
                                modifier = Modifier.size(18.dp),
                            )
                        },
                    )
                }
            }
            Text(
                pluralStringResource(R.plurals.news_muted_count, count, count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(NewsMute.MAX_WORD) },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.news_muted_hint)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                modifier = Modifier.weight(1f),
            )
            FilledTonalButton(onClick = ::add, enabled = canAdd) { Text(stringResource(R.string.news_muted_add)) }
        }
    }
}

@Composable
private fun DayHeader(day: LocalDate) {
    Text(
        relativeDayLabel(day),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
    )
}

/** Articolo salvato: sito, se il testo è sul telefono (leggibile senza internet), e "togli". */
@Composable
private fun SavedRow(a: SavedArticle, onOpen: () -> Unit, onRemove: () -> Unit) {
    Surface(onClick = onOpen, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    a.item.site + " · " + stringResource(if (a.hasText) R.string.news_saved_offline else R.string.news_saved_online),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(a.item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onRemove) { Icon(Icons.Rounded.BookmarkRemove, contentDescription = stringResource(R.string.reader_unsave)) }
        }
    }
}

@Composable
private fun NewsRowFull(n: NewsItem, g: SourceGenre?, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (n.isNew) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
          NewsWithPreview(n, caption = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOfNotNull(g?.sub ?: n.source, n.site.takeIf { it != (g?.sub ?: n.source) }).joinToString(" · ") +
                        " · " + newsAgo(n.published),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (n.isNew) Pill(stringResource(R.string.news_new_badge), MaterialTheme.colorScheme.error)
            }
          }, title = {
            Text(
                n.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (n.isNew) FontWeight.Medium else null,
                color = if (n.isNew) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
          })
        }
    }
}

/** Da quali siti ricevere le notizie: spento = le sue notizie non compaiono (né qui né nel cruscotto). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SitesSheet(sites: List<NewsSite>, onChange: (Set<String>) -> Unit, onAddPage: () -> Unit, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val hidden = sites.filter { it.hidden }.map { it.name }.toSet()
    AppSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 20.dp)) {
            Text(stringResource(R.string.news_sites), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.news_sites_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            OutlinedTextField(q, { q = it }, singleLine = true, leadingIcon = { Icon(Icons.Rounded.Search, null) }, placeholder = { Text(stringResource(R.string.news_sites_search)) }, modifier = Modifier.fillMaxWidth(), shape = CircleShape)
            Row {
                TextButton(onClick = { onChange(emptySet()) }) { Text(stringResource(R.string.news_sites_all_on)) }
                TextButton(onClick = { onChange(sites.map { it.name }.toSet()) }) { Text(stringResource(R.string.news_sites_all_off)) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onAddPage) { Text(stringResource(R.string.add_page)) }
            }
            // Righe semplici separate da una linea sottile (niente riquadri attaccati che sembrano uno dentro l'altro).
            LazyColumn(Modifier.weight(1f)) {
                val shown = sites.filter { q.isBlank() || it.name.contains(q, true) }
                items(shown, key = { it.name }) { site ->
                    Column {
                        ListItem(
                            headlineContent = { Text(site.name) },
                            supportingContent = {
                                Text(
                                    if (site.count == 0) stringResource(R.string.news_site_none_recent)
                                    else pluralStringResource(R.plurals.news_n, site.count, site.count),
                                )
                            },
                            trailingContent = { Switch(checked = !site.hidden, onCheckedChange = null) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable {
                                onChange(if (site.hidden) hidden - site.name else hidden + site.name)
                            },
                        )
                        if (site != shown.last()) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}
