package it.daybriefing.app.data.settings

import android.content.Context
import android.net.Uri
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.data.photo.saveScaledPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Foto dello sfondo del saluto in 'Oggi': una sola, ridotta, nella cartella privata dell'app. Ogni foto nuova ha un
 * nome nuovo, così l'immagine mostrata si aggiorna subito; le vecchie si tolgono.
 */
object BannerPhoto {
    /** Lato più lungo: basta per la larghezza dello schermo e tiene leggero il backup. */
    private const val MAX_SIDE = 1600

    private fun dir(context: Context) = File(context.filesDir, "banner")

    /** Solo il nome del file, niente percorsi. */
    fun file(context: Context, name: String): File = File(dir(context), File(name).name)

    /**
     * [name] solo se il suo file c'è ancora. Il nome salvato da solo non basta: con il file sparito 'Oggi' mostrava
     * il riquadro con il velo scuro e senza foto (punto 50 della revisione, 18/11/2026).
     */
    fun existing(context: Context, name: String?): String? = name?.takeIf { file(context, it).isFile }

    /** Copia la foto scelta. Restituisce il nome del file, null = non riuscito. */
    suspend fun import(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        runLogged("Foto dello sfondo del saluto non salvata") {
            val name = newName()
            if (saveScaledPhoto(context, uri, file(context, name), MAX_SIDE, 85)) name.also { keepOnly(context, it) } else null
        }.getOrNull()
    }

    /** Foto che arriva da un backup. */
    suspend fun restore(context: Context, bytes: ByteArray): String? = withContext(Dispatchers.IO) {
        runLogged("Foto dello sfondo del saluto non ripristinata") {
            val name = newName()
            file(context, name).apply { parentFile?.mkdirs() }.writeBytes(bytes)
            keepOnly(context, name)
            name
        }.getOrNull()
    }

    private fun newName() = "banner-${UUID.randomUUID()}.jpg"

    private fun keepOnly(context: Context, name: String) {
        dir(context).listFiles().orEmpty().filter { it.name != name }.forEach { it.delete() }
    }
}
