package it.daybriefing.app.news

import android.content.Context
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import it.daybriefing.app.R
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.LocalSectionCollapse
import it.daybriefing.app.dashboard.components.Pill
import it.daybriefing.app.dashboard.components.SectionCard
import it.daybriefing.app.dashboard.components.sheetPadding
import it.daybriefing.app.data.news.NewsAge
import it.daybriefing.app.data.news.SiteCatalog
import it.daybriefing.app.data.news.SuggestedSite
import it.daybriefing.app.data.news.Topic
import it.daybriefing.app.data.news.TopicCatalog
import androidx.compose.foundation.horizontalScroll
import it.daybriefing.app.model.NewsItem
import it.daybriefing.app.data.settings.NewsPreview
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import it.daybriefing.app.model.NewsSource
import it.daybriefing.app.model.NewsSourceType
import kotlinx.coroutines.launch
import java.time.Instant

val NewsAccent = Color(0xFFD9480F)

/** Apre l'articolo in una scheda del browser dentro l'app. */
fun openArticle(context: Context, url: String) {
    runCatching {
        CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, url.toUri())
    }
}

// ---------------- Card ----------------

/**
 * Prima i nuovi articoli (al massimo 4), poi su richiesta anche quelli già letti.
 * Toccando un articolo si apre e diventa "letto".
 */
@Composable
fun NewsCard(
    items: List<NewsItem>,
    /** Tutte le nuove (come «Solo nuove» della scheda Notizie): [items] sono solo le prime 60. */
    newCount: Int,
    loading: Boolean,
    onOpen: (NewsItem) -> Unit,
    onMarkAllRead: () -> Unit,
    onManage: () -> Unit,
    onSave: (NewsItem) -> Unit,
    onIgnore: (NewsItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    // "Mostra tutti" torna al riassunto quando la sezione si comprime o si aggiornano le notizie.
    val collapsedNow = LocalSectionCollapse.current?.collapsed == true
    LaunchedEffect(collapsedNow) { if (collapsedNow) showAll = false }
    LaunchedEffect(loading) { if (loading) showAll = false }
    val fresh = items.filter { it.isNew }
    val shown = if (showAll) items.take(20) else fresh.take(4)

    SectionCard(
        title = stringResource(R.string.news_title),
        icon = Icons.Rounded.Newspaper,
        accent = NewsAccent,
        modifier = modifier,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                if (newCount > 0) Badge(containerColor = NewsAccent) { Text("$newCount") }
                IconButton(onClick = onManage) {
                    Icon(Icons.Rounded.Tune, contentDescription = stringResource(R.string.news_manage))
                }
            }
        },
    ) {
        if (shown.isEmpty()) {
            Text(
                stringResource(R.string.news_none_new),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        shown.forEach { n -> key(n.id) { NewsSwipe(onSave = { onSave(n) }, onIgnore = { onIgnore(n) }) { NewsRow(n, onOpen) } } }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (items.size > shown.size || showAll) {
                TextButton(onClick = { showAll = !showAll }) {
                    Text(
                        if (showAll) stringResource(R.string.news_show_less)
                        else stringResource(R.string.news_show_all, minOf(items.size, 20)),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (fresh.isNotEmpty()) {
                TextButton(onClick = onMarkAllRead) { Text(stringResource(R.string.news_mark_all_read)) }
            }
        }
    }
}

/** Dove mostrare l'immagine di anteprima delle notizie (scelta in Impostazioni, fornita da MainActivity). */
val LocalNewsPreview = staticCompositionLocalOf { NewsPreview.TOP }

/** Anteprima piccola accanto al testo (a destra o a sinistra): il titolo può andare su 3 righe. */
val NewsPreview.isSide get() = this == NewsPreview.RIGHT || this == NewsPreview.LEFT

/**
 * Notizia con l'immagine di anteprima nella posizione scelta: grande tra la riga del sito e il titolo (predefinita)
 * o sotto il titolo, piccola a destra (come Google News) o a sinistra.
 * Se l'immagine non c'è o non si carica, resta solo il testo (niente riquadri vuoti).
 * Le notizie arrivate senza immagine la cercano una volta nella pagina dell'articolo, solo quando si vedono.
 */
@Composable
fun NewsWithPreview(n: NewsItem, caption: @Composable () -> Unit, title: @Composable () -> Unit) {
    val preview = LocalNewsPreview.current
    val context = LocalContext.current
    LaunchedEffect(n.id, preview) {
        if (preview != NewsPreview.NONE && n.imageUrl == null) {
            (context.applicationContext as DaybriefingApp).container.news.ensureImage(n)
        }
    }
    val url = n.imageUrl?.takeIf { it.isNotEmpty() && preview != NewsPreview.NONE }
    var failed by remember(url) { mutableStateOf(false) }
    @Composable
    fun captionAndTitle() {
        caption()
        Spacer(Modifier.height(2.dp))
        title()
    }
    if (url == null || failed) {
        Column { captionAndTitle() }
        return
    }
    val onError = { failed = true }
    when (preview) {
        NewsPreview.LEFT, NewsPreview.RIGHT -> Row(verticalAlignment = Alignment.Top) {
            val thumb = Modifier.padding(top = 4.dp).size(84.dp)
            if (preview == NewsPreview.LEFT) {
                NewsThumb(url, thumb, onError)
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) { captionAndTitle() }
            if (preview == NewsPreview.RIGHT) {
                Spacer(Modifier.width(12.dp))
                NewsThumb(url, thumb, onError)
            }
        }
        NewsPreview.BOTTOM -> Column {
            captionAndTitle()
            Spacer(Modifier.height(8.dp))
            NewsThumb(url, Modifier.fillMaxWidth().aspectRatio(16f / 9f), onError)
        }
        // NONE non arriva qui (senza anteprima `url` è null: sopra), ma il `when` li scrive tutti.
        NewsPreview.TOP, NewsPreview.NONE -> Column {
            caption()
            Spacer(Modifier.height(6.dp))
            NewsThumb(url, Modifier.fillMaxWidth().aspectRatio(16f / 9f), onError)
            Spacer(Modifier.height(6.dp))
            title()
        }
    }
}

@Composable
private fun NewsThumb(url: String, modifier: Modifier, onError: () -> Unit) {
    val context = LocalContext.current
    coil.compose.AsyncImage(
        model = coil.request.ImageRequest.Builder(context).data(url).crossfade(true).build(),
        contentDescription = null,
        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        onError = { onError() },
        modifier = modifier.clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant),
    )
}

/**
 * Passata di lato su una notizia (scheda Notizie e riquadro di 'Oggi'): verso destra la salva, verso sinistra la
 * ignora; in tutti e due i casi sparisce dagli elenchi. Il messaggio con «Annulla» lo mostra la schermata principale.
 */
@Composable
fun NewsSwipe(onSave: () -> Unit, onIgnore: () -> Unit, content: @Composable () -> Unit) {
    // Non "saveable": tornando con «Annulla», l'elenco ridarebbe alla riga lo stato salvato (spostata a sinistra)
    // e la notizia si ignorerebbe di nuovo da sola. Si conferma oltre il 40% della larghezza.
    val density = LocalDensity.current
    val state = remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, density, positionalThreshold = { it * 0.4f }) }
    val save by rememberUpdatedState(onSave)
    val ignore by rememberUpdatedState(onIgnore)
    LaunchedEffect(state.currentValue) {
        when (state.currentValue) {
            SwipeToDismissBoxValue.StartToEnd -> save()
            SwipeToDismissBoxValue.EndToStart -> ignore()
            SwipeToDismissBoxValue.Settled -> Unit
        }
    }
    SwipeToDismissBox(
        state,
        backgroundContent = {
            val toSave = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val toIgnore = state.dismissDirection == SwipeToDismissBoxValue.EndToStart
            if (toSave || toIgnore) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .clip(MaterialTheme.shapes.medium)
                        .background(if (toSave) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = if (toSave) Arrangement.Start else Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val color = if (toSave) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    Icon(if (toSave) Icons.Rounded.BookmarkAdd else Icons.Rounded.VisibilityOff, contentDescription = null, tint = color)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(if (toSave) R.string.news_swipe_save else R.string.news_swipe_ignore),
                        style = MaterialTheme.typography.labelLarge,
                        color = color,
                    )
                }
            }
        },
    ) { content() }
}

@Composable
private fun NewsRow(n: NewsItem, onOpen: (NewsItem) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            // Colore del riquadro: durante la passata copre lo sfondo con «Salva»/«Ignora».
            .background(CardDefaults.elevatedCardColors().containerColor)
            .clickable { onOpen(n) }
            .padding(vertical = 8.dp),
    ) {
        NewsWithPreview(
            n,
            caption = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Fonte e orario occupano lo spazio disponibile; il bollino resta sempre a destra.
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (n.isTopic) Icons.Rounded.Tag else Icons.Rounded.RssFeed,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            listOfNotNull(n.source, n.publisher?.takeIf { it != n.source }).joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            " · " + newsAgo(n.published),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    if (n.isNew) {
                        Spacer(Modifier.width(8.dp))
                        Pill(stringResource(R.string.news_new_badge), NewsAccent)
                    }
                }
            },
            title = {
                Text(
                    n.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (n.isNew) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (LocalNewsPreview.current.isSide) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        )
    }
}

/** Tempo passato di una notizia, uguale in 'Oggi' e nella scheda Notizie (regola in [NewsAge]). */
@Composable
internal fun newsAgo(at: Instant): String = when (val age = NewsAge.of(at, Instant.now())) {
    NewsAge.JustNow -> stringResource(R.string.news_just_now)
    is NewsAge.Minutes -> stringResource(R.string.news_minutes_ago, age.n)
    is NewsAge.Hours -> stringResource(R.string.news_hours_ago, age.n)
    is NewsAge.Days -> stringResource(R.string.news_days_ago, age.n)
}

// ---------------- Segui una pagina / un topic ----------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FollowSourceSheet(
    type: NewsSourceType,
    follow: suspend (String) -> Result<NewsSource>,
    onFollowed: (NewsSource) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val isTopic = type == NewsSourceType.TOPIC

    fun submit(value: String) {
        if (value.isBlank() || busy) return
        busy = true
        error = false
        scope.launch {
            val r = follow(value)
            busy = false
            r.onSuccess { s ->
                onFollowed(s)
                sheetState.hide()
                onDismiss()
            }.onFailure { error = true }
        }
    }

    AppSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .sheetPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                stringResource(if (isTopic) R.string.news_follow_topic_title else R.string.news_follow_page_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(if (isTopic) R.string.news_topic_desc else R.string.news_page_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; error = false },
                label = { Text(stringResource(if (isTopic) R.string.news_topic_hint else R.string.news_page_hint)) },
                leadingIcon = { Icon(if (isTopic) Icons.Rounded.Tag else Icons.Rounded.Language, contentDescription = null) },
                singleLine = true,
                isError = error,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            )
            AnimatedVisibility(error) {
                Text(
                    stringResource(if (isTopic) R.string.news_topic_error else R.string.news_page_error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (isTopic) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    stringArrayResource(R.array.news_topic_suggestions).forEach { s ->
                        SuggestionChip(onClick = { text = s; submit(s) }, label = { Text(s) }, enabled = !busy)
                    }
                }
            }
            Button(onClick = { submit(text) }, enabled = text.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Text(stringResource(R.string.news_follow))
                }
            }
        }
    }
}

// ---------------- Gestione fonti ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageSourcesSheet(
    sources: List<NewsSource>,
    onRemove: (NewsSource) -> Unit,
    onAddPage: () -> Unit,
    onAddTopic: () -> Unit,
    onDismiss: () -> Unit,
    onSuggested: () -> Unit = {},
) {
    AppSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .sheetPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.news_sources_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            sources.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (s.type == NewsSourceType.TOPIC) Icons.Rounded.Tag else Icons.Rounded.RssFeed,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.title, style = MaterialTheme.typography.bodyLarge)
                        if (s.lastError != null) {
                            Text(
                                stringResource(R.string.news_source_error),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    IconButton(onClick = { onRemove(s) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.news_unfollow, s.title))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton(onClick = onAddPage, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.RssFeed, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.news_add_page))
                }
                OutlinedButton(onClick = onAddTopic, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Tag, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.news_add_topic))
                }
            }
            FilledTonalButton(onClick = onSuggested, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Recommend, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.news_suggested))
            }
        }
    }
}

// ---------------- Siti consigliati ----------------

/**
 * Siti di notizie consigliati, divisi per genere e sottogenere. Si parte dai generi che l'utente segue già;
 * "Segui" aggiunge il sito come pagina (il feed è già verificato), "Seguito" lo toglie.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuggestedSitesSheet(
    sources: List<NewsSource>,
    follow: suspend (SuggestedSite) -> Result<NewsSource>,
    onUnfollow: (NewsSource) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val all = remember { SiteCatalog.all() }
    // Generi nell'ordine del catalogo degli argomenti, solo quelli con siti.
    val genres = remember(all) {
        TopicCatalog.categories(java.util.Locale.ITALIAN).map { it.topic.title }.filter { g -> all.any { it.genre == g } }
    }
    // Generi e sottogeneri già seguiti (dai topic e dai siti del catalogo): si parte da lì.
    val followedKeys = remember(sources) {
        sources.mapNotNull { src ->
            if (src.type == NewsSourceType.TOPIC) src.query?.let { q -> TopicCatalog.keyOf(Topic(src.title, q)) }
            else SiteCatalog.genreOfFeed(src.feedUrl)
        }
    }
    val followedGenres = remember(followedKeys) { followedKeys.map { it.first }.toSet() }
    val followedSubs = remember(followedKeys) { followedKeys.mapNotNull { it.second }.toSet() }
    // Prima i generi seguiti (con la stella), poi gli altri. L'ordine si decide all'apertura: seguendo un sito
    // mentre il pannello è aperto, il genere prende la stella ma non salta in testa (si riordina solo se le fonti
    // arrivano dopo l'apertura).
    val orderedGenres = remember(genres, followedGenres.isEmpty()) { genres.filter { it in followedGenres } + genres.filterNot { it in followedGenres } }
    var genre by rememberSaveable { mutableStateOf(orderedGenres.firstOrNull().orEmpty()) }
    var query by rememberSaveable { mutableStateOf("") }
    val followedByKey = remember(sources) {
        sources.filter { it.feedUrl != null }.associateBy { SiteCatalog.feedKey(it.feedUrl!!) }
    }
    val busy = remember { mutableStateListOf<String>() }
    val failed = remember { mutableStateListOf<String>() }
    val generalLabel = stringResource(R.string.news_suggested_general)

    // Righe: con una ricerca tutti i siti che corrispondono, altrimenti quelli del genere scelto per sottogenere.
    val rows: List<Pair<String, List<SuggestedSite>>> = remember(genre, query, all, followedSubs) {
        if (query.isNotBlank()) {
            val q = query.trim()
            listOf("" to all.filter { it.name.contains(q, true) || it.host.contains(q, true) }.distinctBy { SiteCatalog.feedKey(it.feedUrl) })
        } else {
            val inGenre = all.filter { it.genre == genre }
            inGenre.groupBy { it.sub }.entries
                // Prima i sottogeneri seguiti (es. la propria regione), poi i generali, poi gli altri in ordine alfabetico.
                .sortedBy { (sub, _) -> if (sub in followedSubs) "0$sub" else if (sub == null) "1" else "2$sub" }
                .map { (sub, list) ->
                    val label = if (sub == null) generalLabel else TopicCatalog.labelsOf(genre, sub)?.second ?: sub
                    label to list
                }
        }
    }

    AppSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 20.dp)) {
            Text(stringResource(R.string.news_suggested), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.news_suggested_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text(stringResource(R.string.news_suggested_search)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, stringResource(R.string.notes_clear_search)) }
                },
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.fillMaxWidth(),
            )
            if (query.isBlank()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    orderedGenres.forEach { g ->
                        val label = remember(g) { TopicCatalog.labelsOf(g, null)?.first ?: g }
                        FilterChip(
                            selected = g == genre,
                            onClick = { genre = g },
                            label = { Text(label) },
                            leadingIcon = if (g in followedGenres) {
                                { Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                        )
                    }
                }
            }
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (rows.all { it.second.isEmpty() }) item(key = "none") {
                    Text(
                        stringResource(R.string.news_suggested_none),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
                rows.forEach { (label, list) ->
                    if (label.isNotEmpty() && list.isNotEmpty()) item(key = "h-$label") {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                    }
                    list.forEach { site ->
                        val key = SiteCatalog.feedKey(site.feedUrl)
                        item(key = "s-$label-$key") {
                            val followed = followedByKey[key]
                            SuggestedSiteRow(
                                site = site,
                                followed = followed != null,
                                busy = key in busy,
                                failed = key in failed,
                                onClick = {
                                    if (followed != null) onUnfollow(followed)
                                    else if (key !in busy) {
                                        busy += key
                                        failed -= key
                                        scope.launch {
                                            follow(site).onFailure { failed += key }
                                            busy -= key
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestedSiteRow(site: SuggestedSite, followed: Boolean, busy: Boolean, failed: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.RssFeed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(site.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (failed) stringResource(R.string.news_suggested_error) else site.host,
                style = MaterialTheme.typography.bodySmall,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (followed) {
            FilledTonalButton(onClick = onClick) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.news_suggested_following))
            }
        } else {
            OutlinedButton(onClick = onClick, enabled = !busy) {
                if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.news_follow))
            }
        }
    }
}
