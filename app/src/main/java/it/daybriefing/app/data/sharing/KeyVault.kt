package it.daybriefing.app.data.sharing

import it.daybriefing.app.data.runLogged
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Custodisce la chiave del gruppo sul telefono: la cifra con una chiave dell'Android Keystore, che non esce mai
 * dal telefono (nemmeno dentro un backup). Se il telefono la perde, basta un nuovo invito.
 */
internal object KeyVault {
    private const val ALIAS = "daybriefing_sharing"
    private const val IV_BYTES = 12

    private fun masterKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    fun wrap(secret: ByteArray): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, masterKey())
        return Base64.getEncoder().encodeToString(c.iv + c.doFinal(secret))
    }

    fun unwrap(wrapped: String): ByteArray? = runLogged("Chiave del gruppo non letta") {
        val all = Base64.getDecoder().decode(wrapped)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, all, 0, IV_BYTES))
        c.doFinal(all, IV_BYTES, all.size - IV_BYTES)
    }.getOrNull()
}
