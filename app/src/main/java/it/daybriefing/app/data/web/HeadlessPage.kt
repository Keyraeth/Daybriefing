package it.daybriefing.app.data.web

import android.annotation.SuppressLint
import android.content.Context
import android.view.View.MeasureSpec
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebViewClient
import androidx.core.net.toUri
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.coroutines.resume

/**
 * Browser invisibile (WebView senza immagini, con tracciatori e pubblicità bloccati): apre una pagina fatta con
 * JavaScript e la rilegge ogni 2 secondi finché non c'è quello che serve (al massimo 35 s). Lo usano i prodotti seguiti
 * e le spedizioni; uno alla volta, per non tenere aperti più browser insieme.
 */
object HeadlessPage {
    private val lock = Mutex()
    private val json = Json

    /** Script che restituisce tutta la pagina (HTML). */
    const val OUTER_HTML = "document.documentElement.outerHTML"

    /**
     * Solo con un browser di sistema recente: quelli vecchi (es. 69 del 2018) non capiscono le pagine di oggi e, su
     * alcuni telefoni, si bloccano chiudendo l'app. Si aggiorna da solo dal Play Store.
     */
    fun usable(context: Context): Boolean {
        val version = WebViewCompat.getCurrentWebViewPackage(context)?.versionName ?: return false
        return (version.substringBefore('.').toIntOrNull() ?: 0) >= 100
    }

    private const val NO_WEBGL = """(function(){var g=HTMLCanvasElement.prototype.getContext;
HTMLCanvasElement.prototype.getContext=function(t){if(/webgl/i.test(String(t)))return null;return g.apply(this,arguments);};})();"""

    /**
     * Apre [url] e ogni 2 secondi esegue [script] (deve dare una stringa), che [parse] trasforma nel risultato.
     * Si ferma appena [done] è vero; altrimenti, allo scadere del tempo, dà l'ultimo risultato letto (con l'indirizzo
     * in cui si trovava la pagina, dopo i reindirizzamenti).
     */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun <T : Any> poll(
        context: Context,
        url: String,
        script: String,
        parse: (content: String, url: String) -> T?,
        done: (T) -> Boolean,
    ): Pair<String, T>? = lock.withLock {
        withContext(Dispatchers.Main) {
            val appContext = context.applicationContext
            val web = WebView(appContext)
            try {
                web.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    loadsImagesAutomatically = false
                    blockNetworkImage = true
                    mediaPlaybackRequiresUserGesture = true
                    allowFileAccess = false
                    allowContentAccess = false
                    setSupportMultipleWindows(false)
                    // Come Chrome sul telefono: molti siti rifiutano le pagine aperte dentro le app ("; wv").
                    userAgentString = userAgentString.replace("; wv)", ")").replace(Regex("""Version/[\d.]+ """), "")
                }
                CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
                // Niente grafica 3D (WebGL): non serve, e su alcuni telefoni il browser invisibile ci si blocca.
                if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    WebViewCompat.addDocumentStartJavaScript(web, NO_WEBGL, setOf("*"))
                }
                // Il motore della pagina può chiudersi (poca memoria, pagina pesante): senza gestirlo Android chiude
                // tutta l'app. Si smette di leggere e basta (il WebView si distrugge nel finally).
                var gone = false
                web.webViewClient = object : WebViewClient() {
                    @Volatile private var pageHost: String? = url.toUri().host

                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        gone = true
                        return true
                    }

                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        if (request.isForMainFrame) {
                            pageHost = request.url.host
                            return null
                        }
                        return if (ContentFilter.get(appContext).shouldBlock(request, pageHost, blockAds = true)) WebResourceResponse("text/plain", "utf-8", null) else null
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                        request.url.scheme != "https" && request.url.scheme != "http"
                }
                // Una misura da telefono: alcune pagine disegnano i contenuti solo se hanno spazio.
                web.measure(
                    MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(2400, MeasureSpec.EXACTLY),
                )
                web.layout(0, 0, 1080, 2400)
                web.loadUrl(url)
                var last: Pair<String, T>? = null
                withTimeoutOrNull(35_000) {
                    delay(3_000)
                    while (!gone) {
                        val content = run(web, script)
                        val current = web.url ?: url
                        // La lettura del testo si fa fuori dal thread principale (pagine grandi: niente scatti).
                        val result = content?.let { withContext(Dispatchers.Default) { runCatching { parse(it, current) }.getOrNull() } }
                        if (result != null) {
                            last = current to result
                            if (done(result)) return@withTimeoutOrNull
                        }
                        delay(2_000)
                    }
                }
                last
            } finally {
                web.stopLoading()
                web.destroy()
            }
        }
    }

    private suspend fun run(web: WebView, script: String): String? = suspendCancellableCoroutine { cont ->
        web.evaluateJavascript(script) { raw ->
            // Arriva come stringa JSON (tra virgolette, con i caratteri speciali codificati).
            val text = runCatching { (json.parseToJsonElement(raw) as? JsonPrimitive)?.contentOrNull }.getOrNull()
            if (cont.isActive) cont.resume(text)
        }
    }
}
