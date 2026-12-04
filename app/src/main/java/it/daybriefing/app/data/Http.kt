package it.daybriefing.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset
import java.util.Locale

// ---------------- Richieste HTTP (meteo, allerte, feed, anteprime) ----------------

/**
 * GET di [url] fuori dal thread principale, seguendo i reindirizzamenti: errore se la risposta non è 2xx,
 * altrimenti [read] legge il corpo. La connessione si chiude sempre.
 */
internal suspend fun <T> httpGet(
    url: String,
    readTimeout: Int,
    connectTimeout: Int = 8_000,
    headers: Map<String, String> = emptyMap(),
    read: (HttpURLConnection) -> T,
): T = withContext(Dispatchers.IO) {
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
        conn.connectTimeout = connectTimeout
        conn.readTimeout = readTimeout
        conn.instanceFollowRedirects = true
        headers.forEach { (name, value) -> conn.setRequestProperty(name, value) }
        if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
        read(conn)
    } finally {
        conn.disconnect()
    }
}

/** Come l'app si presenta ai siti quando ne legge le pagine (notizie, prodotti, Cainiao): un browser Android qualsiasi. */
internal const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

/**
 * Pagina web scaricata come farebbe un browser, fuori dal thread principale. Segue a mano fino a 6 reindirizzamenti
 * (anche da http a https); errore se la risposta non è 2xx. [read] riceve la connessione, l'indirizzo finale e il
 * charset della pagina (UTF-8 se manca o è sconosciuto). Null se un reindirizzamento non ha destinazione o se sono
 * troppi. La connessione si chiude sempre.
 */
internal suspend fun <T : Any> fetchPage(url: String, read: CoroutineScope.(HttpURLConnection, String, Charset) -> T): T? =
    withContext(Dispatchers.IO) {
        var current = url
        repeat(6) {
            val c = URL(current).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 8_000
                c.readTimeout = 12_000
                c.setRequestProperty("User-Agent", BROWSER_UA)
                c.setRequestProperty("Accept", "text/html,application/xhtml+xml")
                c.setRequestProperty("Accept-Language", Locale.getDefault().toLanguageTag() + ",en;q=0.5")
                val code = c.responseCode
                if (code in 300..399) {
                    val next = c.getHeaderField("Location") ?: return@withContext null
                    current = URL(URL(current), next).toString()
                    return@repeat
                }
                if (code !in 200..299) throw IOException("HTTP $code")
                val charset = c.contentType?.substringAfter("charset=", "")?.trim()?.ifEmpty { null }
                    ?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8
                return@withContext read(c, current, charset)
            } finally {
                c.disconnect()
            }
        }
        null
    }

/** Un indirizzo web dentro un testo condiviso o incollato (prodotti seguiti, spedizioni). */
internal val WEB_LINK = Regex("""https?://[^\s<>"']+""")

/** Il primo indirizzo web nel testo, senza la punteggiatura che lo segue nella frase. */
internal fun findWebLink(text: String): String? = WEB_LINK.find(text)?.value?.trimEnd('.', ',', ')', ';')

/** Tutto il corpo della risposta come testo UTF-8. */
internal fun HttpURLConnection.bodyText(): String = inputStream.bufferedReader().use { it.readText() }

/**
 * Legge a blocchi di [bufferSize] byte finché non arriva ad almeno [limit] byte (o prima, appena [enough] è vero):
 * i byte letti.
 */
internal fun InputStream.readUpTo(limit: Int, bufferSize: Int, enough: (ByteArrayOutputStream) -> Boolean = { false }): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(bufferSize)
    while (out.size() < limit) {
        val n = read(buf)
        if (n < 0) break
        out.write(buf, 0, n)
        if (enough(out)) break
    }
    return out.toByteArray()
}

/** Come [readUpTo], ma il testo letto, in UTF-8. */
internal fun InputStream.readUtf8(limit: Int, bufferSize: Int, enough: (ByteArrayOutputStream) -> Boolean = { false }): String =
    String(readUpTo(limit, bufferSize, enough), Charsets.UTF_8)
