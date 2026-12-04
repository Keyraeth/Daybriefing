package it.daybriefing.app.data.sharing

import it.daybriefing.app.model.enumOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Le parti dell'app che una persona può mostrare agli altri del gruppo. I nomi sono salvati (profilo cifrato e
 * impostazioni): valori nuovi in fondo, mai rinominare.
 */
enum class SharedArea(val health: Boolean = false) {
    // I nomi sono salvati (impostazioni, profilo sul server, percorso dei documenti): valori nuovi in fondo, mai rinominare.
    DEADLINES, TASKS, MONEY, NOTES, MEDICINES(health = true), MOOD(health = true), CYCLE(health = true),
    SHOPPING, DIET, PARCELS, PRICES, LOYALTY, RECIPES;

    companion object {
        fun byName(n: String) = enumOrNull<SharedArea>(n)
    }
}

/**
 * Quanto del diario del ciclo parte con la sezione Ciclo (scelta dell'utente del 23/11/2026: la decide chi condivide).
 * I nomi sono salvati nelle impostazioni e nel pacchetto: mai rinominare.
 */
enum class CycleDiaryShare { NONE, TODAY, ALL }

/** Quello che ogni persona pubblica di sé nel gruppo (cifrato): il nome e cosa lascia vedere. */
@Serializable
data class ShareProfile(
    @SerialName("name") val name: String,
    @SerialName("areas") val areas: List<String> = emptyList(),
)

/** A cosa porta un invito: il gruppo della giornata o una lista di spese in comune. */
enum class InviteKind(val prefix: String) { GROUP("DB1"), SPLIT("DS1") }

/** Invito: gruppo (o lista), biglietto d'ingresso (usa e getta) e chiave. La chiave non passa mai dal server. */
data class Invite(val groupId: String, val inviteId: String, val key: ByteArray, val kind: InviteKind = InviteKind.GROUP) {
    fun code(): String = "${kind.prefix}-$groupId-$inviteId-${b64.encodeToString(key)}"

    companion object {
        private val b64 = Base64.getUrlEncoder().withoutPadding()
        private val regex = Regex("""(DB1|DS1)-([A-Za-z0-9]{20})-([A-Za-z0-9]{20})-([A-Za-z0-9_-]{43})""")

        /** Trova il codice anche dentro un messaggio incollato per intero ("Unisciti... DB1-..."). */
        fun parse(text: String): Invite? {
            val m = regex.find(text) ?: return null
            val key = runCatching { Base64.getUrlDecoder().decode(m.groupValues[4]) }.getOrNull() ?: return null
            if (key.size != ShareCrypto.KEY_BYTES) return null
            val kind = InviteKind.entries.first { it.prefix == m.groupValues[1] }
            return Invite(m.groupValues[2], m.groupValues[3], key, kind)
        }
    }
}

/**
 * Cifratura di tutto ciò che va su Firebase: AES-256-GCM con la chiave del gruppo. Il "luogo" del documento
 * (es. gruppo/profilo/persona) entra nel calcolo, così un dato non può essere spostato in un altro posto senza
 * che ce ne si accorga. Google conserva solo testo illeggibile.
 */
object ShareCrypto {
    const val KEY_BYTES = 32
    private const val IV_BYTES = 12
    private val random = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true }

    fun newKey(): ByteArray = ByteArray(KEY_BYTES).also(random::nextBytes)

    /** Identificativo casuale di 20 lettere/cifre (come quelli di Firestore). */
    fun newId(): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        return String(CharArray(20) { chars[random.nextInt(chars.length)] })
    }

    fun seal(key: ByteArray, place: String, plain: ByteArray): String {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(place.toByteArray())
        return Base64.getEncoder().encodeToString(iv + c.doFinal(plain))
    }

    /** null se il testo è stato alterato, la chiave è sbagliata o il dato viene da un altro posto. */
    fun open(key: ByteArray, place: String, sealed: String): ByteArray? = runCatching {
        val all = Base64.getDecoder().decode(sealed)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, all, 0, IV_BYTES))
        c.updateAAD(place.toByteArray())
        c.doFinal(all, IV_BYTES, all.size - IV_BYTES)
    }.getOrNull()

    fun profilePlace(groupId: String, uid: String) = "groups/$groupId/profiles/$uid"

    fun sealProfile(key: ByteArray, groupId: String, uid: String, p: ShareProfile): String =
        seal(key, profilePlace(groupId, uid), json.encodeToString(ShareProfile.serializer(), p).toByteArray())

    fun openProfile(key: ByteArray, groupId: String, uid: String, sealed: String): ShareProfile? =
        open(key, profilePlace(groupId, uid), sealed)?.let { bytes ->
            runCatching { json.decodeFromString(ShareProfile.serializer(), String(bytes)) }.getOrNull()
        }
}
