package it.daybriefing.app.data.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Base64

/**
 * File dentro il backup (note vocali, foto): il testo rovinato deve dare errore, così il ripristino conta il file come
 * non rimesso e non scrive un file che poi non si apre (revisione, punto 118).
 */
class BackupFileBytesTest {

    private val audio = ByteArray(300) { (it * 7).toByte() }
    // Come lo scrive il backup (`android.util.Base64` con NO_WRAP: alfabeto normale, con «=», senza a capo).
    private val text = Base64.getEncoder().encodeToString(audio)

    @Test
    fun readsWhatTheBackupWrites() {
        assertArrayEquals(audio, backupFileBytes(text))
        assertArrayEquals(ByteArray(0), backupFileBytes(""))
    }

    @Test
    fun invalidCharactersAreAnError() {
        // La prova 4.12 del giro 14: caratteri cambiati in «%». Quelli buoni rimasti sono un multiplo di 4, e
        // `android.util.Base64` li saltava scrivendo un file audio rovinato senza errori.
        val damaged = "%%%%" + text.substring(4)
        assertThrows(IllegalArgumentException::class.java) { backupFileBytes(damaged) }
        val inside = text.substring(0, 40) + "%" + text.substring(41)
        assertThrows(IllegalArgumentException::class.java) { backupFileBytes(inside) }
    }

    @Test
    fun missingCharactersAreAnError() {
        assertThrows(IllegalArgumentException::class.java) { backupFileBytes(text.dropLast(1).drop(2)) }
    }
}
