package it.daybriefing.app.news

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.content.Context
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollDispatcher
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import it.daybriefing.app.dashboard.components.AppMessagesHost
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.shareText
import it.daybriefing.app.dashboard.components.sharedTitle
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import coil.compose.AsyncImage
import it.daybriefing.app.R
import it.daybriefing.app.data.news.ArticleReader
import it.daybriefing.app.data.news.ConsentScript
import it.daybriefing.app.data.web.ContentFilter
import it.daybriefing.app.data.web.HidingBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import it.daybriefing.app.data.news.ReaderArticle
import it.daybriefing.app.data.news.ReaderBlock
import it.daybriefing.app.data.news.speakable
import it.daybriefing.app.data.settings.ReadMode
import it.daybriefing.app.data.settings.ReadingPrefs
import it.daybriefing.app.model.NewsItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayInputStream

/**
 * L'articolo si legge dentro Daybriefing, in un pannello alto quasi quanto lo schermo:
 * - "Testo": solo il contenuto (modalità lettura), con immagini a scelta e testo ridimensionabile;
 * - "Pagina": la pagina completa, in una WebView senza pubblicità né tracciatori, senza popup né accesso ai file,
 *   con i banner dei cookie rifiutati quando possibile.
 * Se il testo non si riesce a estrarre, si passa da soli alla pagina completa.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArticleSheet(
    item: NewsItem,
    prefs: ReadingPrefs,
    darkTheme: Boolean,
    onModeChange: (ReadMode) -> Unit,
    onImagesChange: (Boolean) -> Unit,
    onTextScaleChange: (Int) -> Unit,
    onDismiss: () -> Unit,
    /** Articolo salvato per dopo? */
    saved: Boolean = false,
    /** Salva (con il testo già estratto, se c'è) o toglie dai salvati. */
    onToggleSave: (ReaderArticle?) -> Unit = {},
    /** Testo salvato (per leggere senza internet), se c'è. */
    loadSaved: suspend (String) -> ReaderArticle? = { null },
    /** Voce "Crea nota" nel menu del testo selezionato: riceve titolo e testo della nota (null = nessuna voce). */
    onCreateNote: ((title: String, text: String) -> Unit)? = null,
    /** Voce "Crea scadenza": riceve il testo selezionato, che diventa il titolo di una scadenza dell'app. */
    onCreateDeadline: (String) -> Unit = {},
) {
    val context = LocalContext.current
    // Modalità mostrata ora (può passare a "Pagina" da sola, senza cambiare la preferenza dell'utente).
    var mode by remember { mutableStateOf(prefs.mode) }
    var article by remember { mutableStateOf<ReaderArticle?>(null) }
    var textFailed by remember { mutableStateOf(false) }
    var resolvedUrl by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val isGoogleNews = remember(item.link) { item.link.toUri().host?.endsWith("news.google.com") == true }
    // La lettura continua anche chiudendo il lettore, con il lettore nella tendina (scelta dell'utente del 25/11/2026).
    val voice = rememberReadAloud("news:${item.link}", SpeechVoice.of(prefs))
    var savedChecked by remember { mutableStateOf(false) }
    // Indirizzo migliore che si conosce dell'articolo (quello vero, se già scoperto).
    fun articleLink() = article?.url ?: resolvedUrl ?: item.link

    // Articolo salvato con il testo: si legge subito, anche senza internet.
    LaunchedEffect(item.link) {
        loadSaved(item.link)?.let { a -> article = a; if (mode == ReadMode.FULL) mode = ReadMode.TEXT }
        savedChecked = true
    }

    // Modalità testo: scarica ed estrae. Per i link di Google News serve prima l'indirizzo vero dell'articolo.
    LaunchedEffect(mode, resolvedUrl, savedChecked) {
        if (!savedChecked || mode != ReadMode.TEXT || article != null || textFailed) return@LaunchedEffect
        val url = if (isGoogleNews) resolvedUrl ?: return@LaunchedEffect else item.link
        val result = runCatching { ArticleReader.read(url) }.getOrNull()
        // Passando a «Pagina» mentre il testo carica, l'effetto viene annullato: non è un testo non estraibile
        // (prima compariva «Il testo di questa notizia non si può estrarre»).
        ensureActive()
        if (result != null && result.readable) article = result else {
            textFailed = true
            mode = ReadMode.FULL
        }
    }
    // Se l'indirizzo vero non arriva in tempo, si mostra la pagina completa.
    LaunchedEffect(isGoogleNews, mode) {
        if (isGoogleNews && mode == ReadMode.TEXT && resolvedUrl == null) {
            delay(15_000)
            if (resolvedUrl == null && article == null) {
                textFailed = true
                mode = ReadMode.FULL
            }
        }
    }

    // Testo selezionato → nuova scadenza dell'app (non del calendario del telefono: scelta dell'utente del 16/11/2026).
    val onCreateEvent: (String) -> Unit = onCreateDeadline
    // Testo selezionato → nuova nota: il brano tra virgolette, poi la fonte e il link; titolo = titolo dell'articolo.
    val onCreateNoteFromText: ((String) -> Unit)? = onCreateNote?.let { create ->
        { text: String ->
            val title = article?.title?.takeIf { t -> t.isNotBlank() } ?: item.title
            create(sharedTitle(null, title), readerNoteText(text, item.publisher ?: article?.site ?: item.source, articleLink()))
        }
    }

    // Chiusura trascinando in giù solo se voluta (vedi ReaderCloseGuard).
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    val closeDragPx = with(LocalDensity.current) { READER_CLOSE_DRAG.toPx() }
    val closeGuard = remember(sheetState, closeDragPx) {
        ReaderCloseGuard(sheetState, closeDragPx) { mode == ReadMode.FULL || !listState.canScrollBackward }
    }

    AppSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxSize()) {
            // Barra: fonte, Testo/Pagina, immagini, dimensione testo, altro.
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                    SegmentedButton(
                        selected = mode == ReadMode.TEXT,
                        onClick = {
                            mode = ReadMode.TEXT
                            textFailed = false
                            onModeChange(ReadMode.TEXT)
                        },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        icon = {},
                        label = { Text(stringResource(R.string.reader_text)) },
                    )
                    SegmentedButton(
                        selected = mode == ReadMode.FULL,
                        onClick = {
                            mode = ReadMode.FULL
                            onModeChange(ReadMode.FULL)
                        },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        icon = {},
                        label = { Text(stringResource(R.string.reader_page)) },
                    )
                }
                // Ascolta: legge il testo con la voce scelta. C'è anche senza sintesi vocale: il tocco lo spiega con una
                // striscia (scelta dell'utente del 26/11/2026, revisione 120).
                val readable = article
                if (mode == ReadMode.TEXT && readable != null) {
                    IconButton(onClick = {
                        // Nella tendina: titolo e giornale (scelta dell'utente del 25/11/2026).
                        voice.toggle {
                            ReadAloudRequest(
                                title = readable.title.ifBlank { item.title },
                                subtitle = item.publisher ?: readable.site ?: item.source,
                                text = readable.speakable(item.title),
                            )
                        }
                    }) {
                        Icon(
                            if (voice.playing) Icons.Rounded.StopCircle else Icons.Rounded.Headphones,
                            contentDescription = stringResource(if (voice.playing) R.string.reader_listen_stop else R.string.reader_listen),
                        )
                    }
                }
                // Salva per dopo (con il testo, per leggerlo anche senza internet).
                IconButton(onClick = { onToggleSave(article) }) {
                    Icon(
                        if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = stringResource(if (saved) R.string.reader_unsave else R.string.reader_save),
                    )
                }
                if (mode == ReadMode.TEXT) {
                    IconButton(onClick = { onImagesChange(!prefs.images) }) {
                        Icon(
                            if (prefs.images) Icons.Rounded.Image else Icons.Rounded.HideImage,
                            contentDescription = stringResource(if (prefs.images) R.string.reader_hide_images else R.string.reader_show_images),
                        )
                    }
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.weather_more))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (mode == ReadMode.TEXT) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.reader_text_bigger)) },
                                leadingIcon = { Icon(Icons.Rounded.TextIncrease, contentDescription = null) },
                                onClick = { onTextScaleChange(prefs.textScale + 10) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.reader_text_smaller)) },
                                leadingIcon = { Icon(Icons.Rounded.TextDecrease, contentDescription = null) },
                                onClick = { onTextScaleChange(prefs.textScale - 10) },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.reader_share)) },
                            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                shareText(context, "${item.title}\n${articleLink()}")
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.reader_open_browser)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                // Solo pagine web: niente app esterne aperte da un link strano (revisione, punto 36).
                                articleLink().takeIf(ArticleReader::isWebLink)?.let { openArticle(context, it) }
                            },
                        )
                    }
                }
            }
            if (textFailed && mode == ReadMode.FULL) {
                Text(
                    stringResource(R.string.reader_text_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }

            Box(Modifier.fillMaxSize().nestedScroll(closeGuard)) {
                when (mode) {
                    ReadMode.TEXT -> {
                        val a = article
                        if (a == null) {
                            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(12.dp))
                                Text(stringResource(R.string.reader_loading), style = MaterialTheme.typography.bodyMedium)
                            }
                            // Link di Google News: la pagina si apre di nascosto solo per scoprire l'indirizzo vero.
                            if (isGoogleNews && resolvedUrl == null) {
                                SafeWebView(
                                    url = item.link,
                                    darkTheme = darkTheme,
                                    onLeaveGoogle = { real -> resolvedUrl = real },
                                    modifier = Modifier.size(1.dp),
                                )
                            }
                        } else {
                            ReaderContent(
                                item, a, prefs, listState,
                                onOpenFull = { mode = ReadMode.FULL },
                                onCreateEvent = onCreateEvent,
                                onCreateNote = onCreateNoteFromText,
                            )
                        }
                    }
                    ReadMode.FULL -> {
                        var progress by remember { mutableIntStateOf(0) }
                        SafeWebView(
                            // http bloccato da Android: si apre in https (come il testo, ArticleReader.secure).
                            url = ArticleReader.secure(articleLink()),
                            darkTheme = darkTheme,
                            onProgress = { progress = it },
                            onCreateEvent = onCreateEvent,
                            onCreateNote = onCreateNoteFromText,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (progress in 1..99) {
                            LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter))
                        }
                    }
                }
                // «Nota creata in Note» e la lettura ad alta voce non riuscita come striscia in basso, anche sopra
                // l'articolo (prima Toast; capitolo 3 del consolidamento).
                AppMessagesHost(Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

@Composable
private fun ReaderContent(
    item: NewsItem,
    a: ReaderArticle,
    prefs: ReadingPrefs,
    listState: LazyListState,
    onOpenFull: () -> Unit,
    onCreateEvent: (String) -> Unit,
    onCreateNote: ((String) -> Unit)?,
) {
    val scale = prefs.textScale / 100f
    val body = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp * scale, lineHeight = 27.sp * scale)
    // Ogni blocco tiene il suo posto nell'articolo intero, che fa da chiave della lista: con «Nascondi immagini» a metà
    // articolo la lettura resta sullo stesso paragrafo. Prima la lista non aveva chiavi e la posizione poteva saltare
    // (revisione, punto 100).
    val blocks = remember(a, prefs.images) { a.blocks.withIndex().filter { prefs.images || it.value !is ReaderBlock.Image } }
    SelectableText(onCreateEvent, onCreateNote) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Text(
                    listOfNotNull(item.publisher ?: a.site ?: item.source, a.byline).joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    a.title.ifBlank { item.title },
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = MaterialTheme.typography.headlineSmall.fontSize * scale),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
            }
            items(blocks, key = { it.index }) { (_, b) ->
                when (b) {
                    is ReaderBlock.Heading -> Text(
                        b.text,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp * scale),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { heading() },
                    )
                    is ReaderBlock.Paragraph -> Text(b.text, style = body)
                    is ReaderBlock.Quote -> Row {
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.small) {
                            Text(b.text, style = body, fontStyle = FontStyle.Italic, modifier = Modifier.padding(12.dp))
                        }
                    }
                    is ReaderBlock.Bullet -> Row {
                        Text(if (b.number != null) "${b.number}." else "•", style = body, modifier = Modifier.width(24.dp))
                        Text(b.text, style = body)
                    }
                    is ReaderBlock.Image -> Column {
                        AsyncImage(
                            model = b.url,
                            contentDescription = b.caption,
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium),
                        )
                        b.caption?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
            // La fonte resta sempre visibile, con l'originale a un tocco.
            item {
                HorizontalDivider()
                TextButton(onClick = onOpenFull) {
                    Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.reader_source, a.site ?: item.source))
                }
            }
        }
    }
}

/**
 * WebView di Daybriefing con le protezioni: pubblicità e tracciatori bloccati, niente popup, niente accesso
 * a file o posizione, niente app esterne o download, cookie di terze parti rifiutati, banner dei cookie rifiutati
 * quando possibile, Navigazione sicura di Google attiva, tema scuro rispettato.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SafeWebView(
    url: String,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
    onProgress: (Int) -> Unit = {},
    /** Per i link di Google News: chiamato con il primo indirizzo fuori da Google (l'articolo vero). */
    onLeaveGoogle: ((String) -> Unit)? = null,
    /** Voce "Crea scadenza" nel menu del testo selezionato (null = nessuna). */
    onCreateEvent: ((String) -> Unit)? = null,
    /** Voce "Crea nota" nel menu del testo selezionato (null = nessuna). */
    onCreateNote: ((String) -> Unit)? = null,
) {
    var web by remember { mutableStateOf<WebView?>(null) }
    // Pubblicità e tracciatori bloccati per tutti (dal 02/12/2026; prima la pubblicità solo con il Premium).
    val blockAds = true
    val appContext = LocalContext.current.applicationContext
    // Le liste dei filtri si leggono subito, fuori dal thread principale (la prima volta ci vuole circa un secondo).
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { ContentFilter.get(appContext) } }
    // Il trascinamento in giù a inizio pagina passa al pannello attraverso lo scorrimento annidato di Compose.
    val dispatcher = remember { NestedScrollDispatcher() }
    val sheetDrag = remember {
        object : SheetDrag {
            override fun drag(delta: Float) {
                val d = Offset(0f, delta)
                val pre = dispatcher.dispatchPreScroll(d, NestedScrollSource.UserInput)
                dispatcher.dispatchPostScroll(pre, d - pre, NestedScrollSource.UserInput)
            }

            override fun release(velocity: Float) {
                dispatcher.coroutineScope.launch {
                    val v = Velocity(0f, velocity)
                    val pre = dispatcher.dispatchPreFling(v)
                    dispatcher.dispatchPostFling(pre, v - pre)
                }
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            web?.apply {
                stopLoading()
                destroy()
            }
        }
    }
    AndroidView(
        modifier = modifier.nestedScroll(remember { object : NestedScrollConnection {} }, dispatcher),
        factory = { ctx ->
            ReaderWebView(ctx, onCreateEvent, onCreateNote, if (onLeaveGoogle == null) sheetDrag else null).apply {
                with(settings) {
                    javaScriptEnabled = true // la maggior parte dei giornali non funziona senza
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    setGeolocationEnabled(false)
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false) // i link "nuova finestra" restano qui; niente popup
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    mediaPlaybackRequiresUserGesture = true
                    loadWithOverviewMode = true
                    useWideViewPort = true
                    builtInZoomControls = true
                    displayZoomControls = false
                }
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
                    WebSettingsCompat.setSafeBrowsingEnabled(settings, true)
                }
                if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                    WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, darkTheme)
                }
                val docStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                // Riquadri pubblicitari nascosti con il CSS delle liste (chiamato dallo script a inizio pagina).
                addJavascriptInterface(HidingBridge { host -> ContentFilter.get(appContext).hidingCss(host, blockAds) }, ContentFilter.BRIDGE)
                if (docStart) {
                    WebViewCompat.addDocumentStartJavaScript(this, ConsentScript.JS, setOf("*"))
                    WebViewCompat.addDocumentStartJavaScript(this, ContentFilter.HIDE_JS, setOf("*"))
                }
                setDownloadListener { _, _, _, _, _ -> } // nessun download
                webViewClient = object : WebViewClient() {
                    /** Sito della pagina aperta: serve alle regole "di terze parti" e "solo su questi siti". */
                    @Volatile private var pageHost: String? = url.toUri().host

                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        if (request.isForMainFrame) {
                            pageHost = request.url.host
                            return null
                        }
                        return if (ContentFilter.get(appContext).shouldBlock(request, pageHost, blockAds)) WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))) else null
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val u = request.url
                        // Solo pagine web: niente app esterne, telefonate, store, intent.
                        if (u.scheme != "https" && u.scheme != "http") return true
                        if (onLeaveGoogle != null && request.isForMainFrame && !isGoogle(u.host)) {
                            onLeaveGoogle(u.toString())
                            return true
                        }
                        return false
                    }

                    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                        val host = url.toUri().host
                        pageHost = host
                        if (onLeaveGoogle != null && !isGoogle(host)) {
                            view.stopLoading()
                            onLeaveGoogle(url)
                        }
                    }

                    override fun onPageFinished(view: WebView, url: String) {
                        if (!docStart) {
                            view.evaluateJavascript(ConsentScript.JS, null)
                            view.evaluateJavascript(ContentFilter.HIDE_JS, null)
                        }
                    }

                    // Se il motore della pagina si chiude, non si chiude l'app.
                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean = true
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView, newProgress: Int) = onProgress(newProgress)
                    override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) =
                        callback.invoke(origin, false, false)
                    override fun onPermissionRequest(request: PermissionRequest) = request.deny()
                }
                // Solo pagine web anche all'apertura (shouldOverrideUrlLoading non vale per il primo indirizzo): un link
                // salvato prima della revisione del punto 36 o arrivato da un backup può essere javascript: o file:. Al
                // suo posto una pagina vuota: senza caricare niente, su Android 8 il WebView copriva di bianco i pulsanti.
                loadUrl(if (ArticleReader.isWebLink(url)) url else "about:blank")
                web = this
            }
        },
    )
}

private fun isGoogle(host: String?): Boolean {
    val h = host ?: return true
    return h == "google.com" || h.endsWith(".google.com") || h.endsWith(".google.it") || h.endsWith(".gstatic.com") ||
        h.endsWith(".googleusercontent.com")
}

/** Testo della nota creata da un brano dell'articolo: il brano tra virgolette, poi la fonte e il link. */
private fun readerNoteText(selected: String, source: String?, link: String): String = buildString {
    append('“').append(selected.trim()).append('”')
    append("\n\n")
    source?.trim()?.takeIf { it.isNotEmpty() }?.let { append("— ").append(it).append('\n') }
    append(link)
}

/** Quanto trascinare in giù il pannello (partendo con l'articolo già in cima) perché si chiuda. */
private val READER_CLOSE_DRAG = 120.dp

/**
 * Chiusura del lettore trascinando in giù, solo quando è voluta:
 * - il pannello si muove solo se il gesto è iniziato con l'articolo GIÀ in cima ([atTop] letto all'inizio del gesto),
 *   non se l'articolo ci arriva durante lo scorrimento;
 * - lo slancio (fling) che riporta l'articolo all'inizio non passa mai al pannello;
 * - al rilascio si chiude solo dopo un trascinamento deciso ([closeDragPx]); altrimenti il pannello torna su,
 *   anche se il gesto era veloce.
 * La freccia in alto e il gesto/tasto indietro chiudono sempre.
 */
@OptIn(ExperimentalMaterial3Api::class)
private class ReaderCloseGuard(
    private val sheetState: SheetState,
    private val closeDragPx: Float,
    private val atTop: () -> Boolean,
) : NestedScrollConnection {
    private var inGesture = false
    private var startedAtTop = false
    private var startOffset = 0f

    private fun offset(): Float? = runCatching { sheetState.requireOffset() }.getOrNull()

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && !inGesture) {
            // Primo movimento del gesto: l'articolo non è ancora stato spostato da questo gesto.
            inGesture = true
            startedAtTop = atTop()
            startOffset = offset() ?: 0f
        }
        return Offset.Zero
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        // Gesto iniziato a metà articolo: quello che avanza verso il basso non sposta il pannello.
        if (source == NestedScrollSource.UserInput && inGesture && !startedAtTop) Offset(0f, available.y.coerceAtLeast(0f)) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity {
        inGesture = false // il dito si è alzato: il prossimo movimento è un gesto nuovo
        return Velocity.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        val fromTop = startedAtTop
        startedAtTop = false
        // Slancio di uno scorrimento: non chiude mai il pannello.
        if (!fromTop) return available
        val before = offset() ?: startOffset
        val pulled = before - startOffset
        if (pulled >= closeDragPx) {
            // Trascinato giù e poi lanciato verso l'alto: il pannello sta già risalendo (lo ha avviato lui), resta aperto.
            if (available.y <= 0f) {
                delay(48)
                if ((offset() ?: before) < before - 1f) {
                    sheetState.show()
                    return available
                }
            }
            // Trascinamento deciso: decide il pannello (si chiude).
            return Velocity.Zero
        }
        // Trascinamento breve: il pannello torna su, qualunque sia la velocità.
        if (pulled > 0f) sheetState.show()
        return available
    }
}

/** Il pannello che contiene la pagina: si trascina (delta in px, positivo = in giù) e si rilascia (velocità px/s). */
private interface SheetDrag {
    fun drag(delta: Float)
    fun release(velocity: Float)
}

private const val MENU_EVENT = 0x7E01
private const val MENU_COPY = 0x7E02
private const val MENU_SHARE = 0x7E03
private const val MENU_SELECT_ALL = 0x7E04
private const val MENU_NOTE = 0x7E05

/** Chi riceve il prossimo testo "copiato" al posto degli appunti (per "Crea scadenza", "Crea nota" e "Condividi"). */
private class SelectionCapture {
    var pending: ((String) -> Unit)? = null
    fun take(): ((String) -> Unit)? = pending.also { pending = null }
}

/**
 * Testo selezionabile della modalità lettura, con il menu: Crea scadenza (primo), Crea nota, Copia, Condividi, Seleziona tutto.
 * Il testo selezionato si legge "intercettando" la copia: per Crea scadenza, Crea nota e Condividi non finisce negli appunti.
 */
@Composable
private fun SelectableText(onCreateEvent: (String) -> Unit, onCreateNote: ((String) -> Unit)?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val capture = remember { SelectionCapture() }
    // SelectionContainer copia solo attraverso LocalClipboard (il vecchio ClipboardManager non lo usa più).
    val realClipboard = LocalClipboard.current
    val clipboard = remember(realClipboard) {
        object : Clipboard by realClipboard {
            override suspend fun setClipEntry(clipEntry: ClipEntry?) {
                val target = capture.take()
                if (target != null) {
                    target(clipEntry?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty())
                } else {
                    realClipboard.setClipEntry(clipEntry)
                }
            }
        }
    }
    val labels = listOf(
        stringResource(R.string.reader_create_event),
        stringResource(android.R.string.copy),
        stringResource(R.string.reader_share),
        stringResource(android.R.string.selectAll),
        stringResource(R.string.reader_create_note),
    )
    val toolbar = remember(view, labels) {
        ReaderTextToolbar(view, labels) { target, copy ->
            capture.pending = target
            copy()
        }.also { tb -> tb.onShare = { text -> shareText(context, text) } }
    }
    // Le azioni leggono sempre l'articolo attuale (il menu resta lo stesso).
    SideEffect {
        toolbar.onEvent = onCreateEvent
        toolbar.onNote = onCreateNote
    }
    CompositionLocalProvider(
        LocalClipboard provides clipboard,
        LocalTextToolbar provides toolbar,
    ) {
        SelectionContainer { content() }
    }
}

/** Il menu flottante del testo selezionato, con "Crea scadenza" e "Crea nota" come prime voci. */
private class ReaderTextToolbar(
    private val view: View,
    private val labels: List<String>,
    private val captureVia: (target: (String) -> Unit, copy: () -> Unit) -> Unit,
) : TextToolbar {
    var onEvent: (String) -> Unit = {}
    /** null = niente voce "Crea nota". */
    var onNote: ((String) -> Unit)? = null
    var onShare: (String) -> Unit = {}
    private var mode: ActionMode? = null
    private var rect = androidx.compose.ui.geometry.Rect.Zero
    private var copy: (() -> Unit)? = null
    private var selectAll: (() -> Unit)? = null

    override var status: TextToolbarStatus = TextToolbarStatus.Hidden
        private set

    private val callback = object : ActionMode.Callback2() {
        override fun onCreateActionMode(m: ActionMode, menu: Menu): Boolean {
            menu.add(Menu.NONE, MENU_EVENT, 0, labels[0])
            menu.add(Menu.NONE, MENU_NOTE, 1, labels[4])
            menu.add(Menu.NONE, MENU_COPY, 2, labels[1])
            menu.add(Menu.NONE, MENU_SHARE, 3, labels[2])
            menu.add(Menu.NONE, MENU_SELECT_ALL, 4, labels[3])
            return true
        }

        override fun onPrepareActionMode(m: ActionMode, menu: Menu): Boolean {
            menu.findItem(MENU_NOTE)?.isVisible = onNote != null
            menu.findItem(MENU_SELECT_ALL)?.isVisible = selectAll != null
            return true
        }

        override fun onActionItemClicked(m: ActionMode, item: MenuItem): Boolean {
            val c = copy ?: return false
            when (item.itemId) {
                MENU_EVENT -> captureVia(onEvent, c)
                MENU_NOTE -> onNote?.let { note -> captureVia(note, c) } ?: return false
                MENU_SHARE -> captureVia(onShare, c)
                MENU_COPY -> c()
                MENU_SELECT_ALL -> selectAll?.invoke()
                else -> return false
            }
            return true
        }

        override fun onDestroyActionMode(m: ActionMode) {
            mode = null
            status = TextToolbarStatus.Hidden
        }

        override fun onGetContentRect(m: ActionMode, v: View, outRect: android.graphics.Rect) {
            outRect.set(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
        }
    }

    override fun showMenu(
        rect: androidx.compose.ui.geometry.Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        this.rect = rect
        copy = onCopyRequested
        selectAll = onSelectAllRequested
        status = TextToolbarStatus.Shown
        val current = mode
        if (current == null) mode = view.startActionMode(callback, ActionMode.TYPE_FLOATING) else current.invalidate()
    }

    override fun hide() {
        status = TextToolbarStatus.Hidden
        mode?.finish()
        mode = null
    }
}

/**
 * WebView che convive con il pannello:
 * - la pagina scorre sempre lei (il pannello non le "ruba" il gesto);
 * - se la pagina è GIÀ in cima quando il dito si appoggia, trascinare in giù sposta il pannello (che si chiude solo
 *   con un trascinamento deciso, vedi ReaderCloseGuard); se ci arriva scorrendo, il gesto resta alla pagina;
 * - nel menu del testo selezionato ci sono "Crea scadenza" e "Crea nota" come prime voci.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
private class ReaderWebView(
    context: Context,
    private val onCreateEvent: ((String) -> Unit)?,
    private val onCreateNote: ((String) -> Unit)?,
    private val sheet: SheetDrag?,
) : WebView(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPress = ViewConfiguration.getLongPressTimeout()
    private var downRawY = 0f
    private var lastRawY = 0f
    private var sheetDrag = false
    /** La pagina era già in cima quando il dito si è appoggiato? */
    private var topAtDown = false
    private var tracker: VelocityTracker? = null

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // La pagina tiene il gesto: il pannello non lo intercetta più.
                parent?.requestDisallowInterceptTouchEvent(true)
                downRawY = ev.rawY
                lastRawY = ev.rawY
                sheetDrag = false
                topAtDown = !canScrollVertically(-1)
                tracker?.recycle()
                tracker = VelocityTracker.obtain()
            }
            MotionEvent.ACTION_MOVE -> if (
                !sheetDrag && sheet != null && ev.pointerCount == 1 && topAtDown &&
                ev.rawY - downRawY > slop && !canScrollVertically(-1) &&
                ev.eventTime - ev.downTime < longPress // dopo una pressione lunga si sta selezionando del testo
            ) {
                sheetDrag = true
                lastRawY = downRawY + slop
                val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                super.onTouchEvent(cancel)
                cancel.recycle()
            }
        }
        // Coordinate dello schermo: il pannello si muove sotto il dito, la velocità deve restare giusta.
        MotionEvent.obtain(ev).also { it.setLocation(ev.rawX, ev.rawY); tracker?.addMovement(it); it.recycle() }

        if (!sheetDrag) return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val delta = ev.rawY - lastRawY // > 0: il dito scende
                lastRawY = ev.rawY
                if (delta != 0f) sheet?.drag(delta)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val v = tracker?.let { it.computeCurrentVelocity(1000); it.yVelocity } ?: 0f
                sheet?.release(v)
                sheetDrag = false
            }
        }
        return true
    }
    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? =
        super.startActionMode(wrap(callback), type)

    override fun startActionMode(callback: ActionMode.Callback?): ActionMode? =
        super.startActionMode(wrap(callback))

    private fun wrap(cb: ActionMode.Callback?): ActionMode.Callback? {
        // Voci aggiunte in cima al menu: id → (testo, azione sul testo selezionato).
        val extra = buildList<Triple<Int, String, (String) -> Unit>> {
            onCreateEvent?.let { f -> add(Triple(MENU_EVENT, context.getString(R.string.reader_create_event), f)) }
            onCreateNote?.let { f -> add(Triple(MENU_NOTE, context.getString(R.string.reader_create_note), f)) }
        }
        if (cb == null || extra.isEmpty()) return cb
        return object : ActionMode.Callback2() {
            private fun addItems(menu: Menu) {
                extra.forEachIndexed { i, (id, label, _) -> if (menu.findItem(id) == null) menu.add(Menu.NONE, id, i, label) }
            }

            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean =
                cb.onCreateActionMode(mode, menu).also { addItems(menu) }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean =
                cb.onPrepareActionMode(mode, menu).also { addItems(menu) }

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                val action = extra.firstOrNull { e -> e.first == item.itemId }?.third ?: return cb.onActionItemClicked(mode, item)
                // Prima si legge la selezione, poi si chiude il menu (chiudendolo la selezione sparisce).
                evaluateJavascript("(function(){var s=window.getSelection().toString();if(!s&&document.activeElement&&document.activeElement.contentWindow){try{s=document.activeElement.contentWindow.getSelection().toString()}catch(e){}}return s})()") { json ->
                    val text = runCatching { org.json.JSONTokener(json).nextValue() as? String }.getOrNull().orEmpty()
                    mode.finish()
                    if (text.isNotBlank()) action(text)
                }
                return true
            }

            override fun onDestroyActionMode(mode: ActionMode) = cb.onDestroyActionMode(mode)

            override fun onGetContentRect(mode: ActionMode, view: View, outRect: android.graphics.Rect) {
                if (cb is ActionMode.Callback2) cb.onGetContentRect(mode, view, outRect) else super.onGetContentRect(mode, view, outRect)
            }
        }
    }

    override fun onDetachedFromWindow() {
        tracker?.recycle()
        tracker = null
        super.onDetachedFromWindow()
    }
}