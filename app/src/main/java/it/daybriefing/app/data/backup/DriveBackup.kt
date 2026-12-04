package it.daybriefing.app.data.backup

import it.daybriefing.app.data.runLogged
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Un backup salvato su Drive. [description] = parti contenute ([BackupPart.encode]); null per i backup di prima
 * (le parti si vedono dopo averlo scaricato).
 */
@Serializable
data class DriveFile(val id: String, val name: String, val createdTime: String? = null, val description: String? = null) {
    val parts: Set<BackupPart>? get() = description?.let { BackupPart.decode(it) }?.takeIf { it.isNotEmpty() }
}

@Serializable
private data class DriveList(val files: List<DriveFile> = emptyList())

/**
 * Backup su Google Drive, nella cartella privata dell'app ("appDataFolder"): l'utente la vede solo come spazio
 * occupato, nessun'altra app può leggerla e Daybriefing non vede il resto del Drive.
 * Autorizzazione con Google Identity (nessuna password passa dall'app).
 */
object DriveBackup {

    private const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
    private val json = Json { ignoreUnknownKeys = true }

    private fun request() = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build()

    /** Esito dell'autorizzazione: o il token, o l'intent per chiedere il consenso all'utente. */
    sealed interface Auth {
        data class Granted(val token: String, val email: String?) : Auth
        data class NeedsConsent(val intent: PendingIntent) : Auth
    }

    suspend fun authorize(context: Context): Auth = suspendCancellableCoroutine { cont ->
        Identity.getAuthorizationClient(context).authorize(request())
            .addOnSuccessListener { r -> cont.resume(r.toAuth()) }
            .addOnFailureListener { e -> cont.resumeWithException(e) }
    }

    /** Dopo che l'utente ha dato il consenso nella schermata di Google. */
    fun fromConsent(context: Context, data: Intent?): Auth =
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data).toAuth()

    @Suppress("DEPRECATION")
    private fun AuthorizationResult.toAuth(): Auth {
        val pending = pendingIntent
        return if (hasResolution() && pending != null) {
            Auth.NeedsConsent(pending)
        } else {
            Auth.Granted(accessToken ?: throw IOException("no token"), toGoogleSignInAccount()?.email)
        }
    }

    /** Token senza interazione (per il backup automatico); null se serve di nuovo il consenso. */
    suspend fun silentToken(context: Context): String? =
        (runLogged("Google Drive non autorizzato in background") { authorize(context) }.getOrNull() as? Auth.Granted)?.token

    /**
     * Carica il backup [content] (un file) a flusso; poi si cancellano i vecchi secondo [BackupRetention]. Prima il
     * corpo della richiesta si componeva in memoria, con più copie del backup (revisione del 17/11/2026, punto 14).
     */
    suspend fun upload(token: String, name: String, content: File, description: String) = withContext(Dispatchers.IO) {
        val boundary = "daybriefing${System.currentTimeMillis()}"
        val meta = """{"name":"$name","description":"$description","parents":["appDataFolder"],"mimeType":"application/json"}"""
        val head = buildString {
            append("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n")
            append("--$boundary\r\nContent-Type: application/json\r\n\r\n")
        }.toByteArray()
        val tail = "\r\n--$boundary--\r\n".toByteArray()
        call(
            "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart", token, "POST",
            contentType = "multipart/related; boundary=$boundary",
            length = head.size + content.length() + tail.size,
            write = { out ->
                out.write(head)
                content.inputStream().use { it.copyTo(out) }
                out.write(tail)
            },
        ) { it.readBytes() }
        BackupRetention.toDelete(list(token)) { it.name }.forEach { runLogged("Backup vecchio su Google Drive non cancellato") { delete(token, it.id) } }
    }

    /** Backup su Drive, dal più recente. */
    suspend fun list(token: String): List<DriveFile> = withContext(Dispatchers.IO) {
        val text = request(
            "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&fields=files(id,name,createdTime,description)&orderBy=createdTime%20desc&pageSize=50",
            token,
        ).toString(Charsets.UTF_8)
        json.decodeFromString(DriveList.serializer(), text).files.filter { it.name.startsWith("daybriefing-") }
    }

    /** Scarica il backup [id] a flusso nel file [target] (non in memoria). */
    suspend fun download(token: String, id: String, target: File) = withContext(Dispatchers.IO) {
        call("https://www.googleapis.com/drive/v3/files/$id?alt=media", token) { input ->
            target.outputStream().use { input.copyTo(it) }
        }
    }

    private fun delete(token: String, id: String) {
        request("https://www.googleapis.com/drive/v3/files/$id", token, "DELETE")
    }

    private fun request(url: String, token: String, method: String = "GET"): ByteArray = call(url, token, method) { it.readBytes() }

    /** Una richiesta a Drive: [write] scrive il corpo ([length] byte), [read] legge la risposta. */
    private fun <T> call(
        url: String,
        token: String,
        method: String = "GET",
        contentType: String? = null,
        length: Long = 0,
        write: ((OutputStream) -> Unit)? = null,
        read: (InputStream) -> T,
    ): T {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("Authorization", "Bearer $token")
            if (write != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", contentType ?: "application/json")
                // Lunghezza nota: il corpo parte a pezzi invece di essere tenuto tutto in memoria dalla connessione.
                c.setFixedLengthStreamingMode(length)
                c.outputStream.use(write)
            }
            val code = c.responseCode
            if (code !in 200..299) throw IOException("Drive HTTP $code")
            return if (code == 204) read(ByteArrayInputStream(ByteArray(0))) else c.inputStream.use(read)
        } finally {
            c.disconnect()
        }
    }
}
