package it.daybriefing.app.data.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File

/**
 * Copia una foto scelta (galleria o fotocamera) in [dest] come JPEG, raddrizzata e ridotta a [maxSide] pixel sul lato
 * più lungo. false = non è un'immagine leggibile. Da chiamare fuori dal thread principale.
 */
fun saveScaledPhoto(context: Context, uri: Uri, dest: File, maxSide: Int, quality: Int): Boolean {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val longest = maxOf(bounds.outWidth, bounds.outHeight)
    if (longest <= 0) return false
    var sample = 1
    while (longest / (sample * 2) >= maxSide) sample *= 2
    val decoded = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return false
    val rotation = resolver.openInputStream(uri)?.use { s ->
        when (ExifInterface(s).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    } ?: 0f
    val scale = (maxSide.toFloat() / maxOf(decoded.width, decoded.height)).coerceAtMost(1f)
    val bitmap = if (rotation != 0f || scale < 1f) {
        val m = Matrix().apply { postScale(scale, scale); postRotate(rotation) }
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true).also { if (it !== decoded) decoded.recycle() }
    } else {
        decoded
    }
    dest.parentFile?.mkdirs()
    dest.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
    bitmap.recycle()
    return true
}
