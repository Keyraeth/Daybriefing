package it.daybriefing.app.data.shopping

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import java.time.LocalDate
import java.time.ZoneId

/** Carta fedeltà salvata (Spese › Carte fedeltà). */
data class LoyaltyCard(
    val id: Long = 0,
    val store: String,
    /** Numero della carta, che è anche il contenuto del codice da disegnare. */
    val number: String = "",
    /** Tipo di codice ([LoyaltyBarcode]); null = solo il numero. */
    val format: String? = null,
    val frontPhoto: String? = null,
    val backPhoto: String? = null,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    /** Carta di un'altra persona del gruppo ("gruppo|persona"); null = carta mia. Quelle degli altri si guardano soltanto. */
    val owner: String? = null,
    /** Nome di chi la condivide (solo per le carte degli altri). */
    val ownerName: String? = null,
) {
    val mine: Boolean get() = owner == null

    /** Unica anche tra telefoni diversi: gli id delle carte degli altri possono coincidere con i miei. */
    val key: String get() = keyOf(id, owner)

    companion object {
        fun keyOf(id: Long, owner: String? = null) = "${owner ?: "me"}#$id"
    }
}

/** Carte nell'ordine da mostrare: prima quelle dei negozi delle spese di oggi ([forToday], chiavi), poi le altre per nome. */
data class OrderedCards(val cards: List<LoyaltyCard>, val forToday: Set<String>)

/** Collegamento tra negozi, liste della spesa e carte fedeltà (logica pura, provata nei test). */
object LoyaltyMath {
    /** Lo stesso negozio scritto in modi diversi ("Esselunga", " esselunga ") è uno solo. */
    fun storeKey(store: String): String = store.trim().lowercase().replace(SPACES, " ")

    private val SPACES = Regex("\\s+")

    /** Carta del negozio della lista (prima la mia, poi quelle condivise); null = negozio non scelto o nessuna carta. */
    fun cardFor(store: String, cards: List<LoyaltyCard>): LoyaltyCard? {
        val key = storeKey(store)
        if (key.isEmpty()) return null
        return cards.firstOrNull { storeKey(it.store) == key && it.mine } ?: cards.firstOrNull { storeKey(it.store) == key }
    }

    /**
     * Le mie carte e, dopo, quelle che gli altri dei miei gruppi condividono con me. Una carta uguale (stesso negozio e
     * numero) a una già presente non si ripete: es. la stessa carta di famiglia salvata da tutti e due.
     */
    fun withShared(mine: List<LoyaltyCard>, shared: List<LoyaltyCard>): List<LoyaltyCard> {
        fun same(c: LoyaltyCard) = storeKey(c.store) to c.number.trim()
        val seen = mine.map(::same).toMutableSet()
        return mine + shared.filter { seen.add(same(it)) }
    }

    /**
     * Le carte dei negozi delle spese di [day] (previste o fatte quel giorno, nell'ordine di [ShoppingMath.ofDay])
     * vanno in cima; le altre seguono in ordine alfabetico.
     */
    fun ordered(cards: List<LoyaltyCard>, lists: List<ShoppingList>, day: LocalDate, zone: ZoneId): OrderedCards {
        val keys = ShoppingMath.ofDay(lists, day, zone).map { storeKey(it.store) }.filter { it.isNotEmpty() }.distinct()
        val first = keys.flatMap { k -> cards.filter { storeKey(it.store) == k } }
        val firstKeys = first.map { it.key }.toSet()
        // Ordine stabile: a parità di negozio la mia carta resta prima di quelle condivise.
        val rest = cards.filter { it.key !in firstKeys }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.store.trim() })
        return OrderedCards(first + rest, firstKeys)
    }

    /** Negozi già usati (nelle liste e nelle carte), dal più recente, senza doppioni, scritti come l'ultima volta. */
    fun stores(lists: List<ShoppingList>, cards: List<LoyaltyCard>): List<String> =
        (lists.map { it.store to it.createdAt } + cards.map { it.store to it.createdAt })
            .filter { it.first.isNotBlank() }
            .sortedByDescending { it.second }
            .distinctBy { storeKey(it.first) }
            .map { it.first.trim() }
}

/** Codici delle carte fedeltà, disegnati con ZXing (sul telefono). */
object LoyaltyBarcode {
    /** Codice a barre scelto a mano: accetta lettere e numeri. */
    const val BARCODE = "CODE_128"
    const val QR = "QR_CODE"

    /** Codici quadrati (QR, Data Matrix, Aztec); gli altri sono larghi e bassi. */
    fun isSquare(format: String?): Boolean = format == QR || format == "DATA_MATRIX" || format == "AZTEC"

    /**
     * Matrice del codice (senza margini: lo spazio bianco intorno lo mette chi la disegna). Per i codici a barre ha
     * un'altezza di 1 riga, da allungare. null = nessun codice, tipo sconosciuto o numero non valido per quel tipo
     * (es. un EAN-13 con la cifra di controllo sbagliata).
     */
    fun encode(content: String, format: String?): BitMatrix? {
        val text = content.trim()
        if (format == null || text.isEmpty()) return null
        val f = BarcodeFormat.values().firstOrNull { it.name == format } ?: return null
        val hints = mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.CHARACTER_SET to "UTF-8")
        return runCatching { MultiFormatWriter().encode(text, f, 0, 0, hints) }.getOrNull()
    }
}
