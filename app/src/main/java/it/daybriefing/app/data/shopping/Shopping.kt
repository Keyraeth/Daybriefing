package it.daybriefing.app.data.shopping

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Articolo della lista della spesa. */
data class ShoppingItem(
    val id: Long,
    val listId: Long,
    val name: String,
    /** Nome del file della foto ([ShoppingRepository.photoFile]); null = nessuna. */
    val photo: String?,
    val priceCents: Long?,
    val bought: Boolean,
)

/**
 * Articolo da mettere in una lista nuova (es. un ingrediente di una ricetta). [photo] = foto da copiare per l'articolo
 * (file in [ShoppingRepository.photoFile]); null = nessuna.
 */
data class NewShoppingItem(val name: String, val photo: String? = null)

/** Lista della spesa con i suoi articoli (nell'ordine in cui sono stati aggiunti). */
data class ShoppingList(
    val id: Long,
    val name: String,
    val plannedDay: LocalDate?,
    /** Quando la spesa è stata fatta; null = ancora aperta. */
    val completedAt: Long?,
    val createdAt: Long,
    val items: List<ShoppingItem>,
    /** Foto dello scontrino ([ShoppingRepository.photoFile]); null = nessuna. */
    val receiptPhoto: String? = null,
    /** Negozio ("" = nessuno): la carta fedeltà dello stesso negozio si mostra con la lista ([LoyaltyMath.cardFor]). */
    val store: String = "",
) {
    val completed: Boolean get() = completedAt != null
    val total: PriceTotal get() = ShoppingMath.total(items)
    val boughtCount: Int get() = items.count { it.bought }
}

/**
 * Somma dei prezzi: [priced] articoli su [count] hanno il prezzo. Se solo alcuni ce l'hanno il totale è parziale
 * (lo si dice all'utente); se nessuno, non c'è un totale da mostrare.
 */
data class PriceTotal(val cents: Long, val priced: Int, val count: Int) {
    val none: Boolean get() = priced == 0
    val partial: Boolean get() = priced in 1 until count
    val missing: Int get() = count - priced
}

/** Spese fatte in un mese, dalla più recente, con il totale del mese. */
data class MonthSummary(val month: YearMonth, val lists: List<ShoppingList>, val total: PriceTotal)

/** Conti della lista della spesa (logica pura, provata nei test). */
object ShoppingMath {
    fun total(items: List<ShoppingItem>): PriceTotal = PriceTotal(
        cents = items.sumOf { it.priceCents ?: 0L },
        priced = items.count { it.priceCents != null },
        count = items.size,
    )

    fun sum(totals: List<PriceTotal>): PriceTotal =
        PriceTotal(totals.sumOf { it.cents }, totals.sumOf { it.priced }, totals.sumOf { it.count })

    /** Giorno in cui la spesa è stata fatta. */
    fun doneDay(completedAt: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(completedAt).atZone(zone).toLocalDate()

    /** Giorno di una spesa: quello in cui è stata fatta, altrimenti quello previsto (null = senza data). */
    fun day(l: ShoppingList, zone: ZoneId): LocalDate? = l.completedAt?.let { doneDay(it, zone) } ?: l.plannedDay

    /** Storico: solo le liste completate, raggruppate per mese della spesa (dal più recente). */
    fun history(lists: List<ShoppingList>, zone: ZoneId): List<MonthSummary> =
        lists.filter { it.completedAt != null }
            .sortedByDescending { it.completedAt }
            .groupBy { YearMonth.from(doneDay(it.completedAt!!, zone)) }
            .map { (month, inMonth) -> MonthSummary(month, inMonth, sum(inMonth.map { it.total })) }

    /**
     * Spese di [day] da mostrare in Oggi: quelle da fare previste per quel giorno e quelle fatte quel giorno.
     * Prima le aperte, poi in ordine di creazione.
     */
    fun ofDay(lists: List<ShoppingList>, day: LocalDate, zone: ZoneId): List<ShoppingList> =
        lists.filter { l -> day(l, zone) == day }
            .sortedWith(compareBy<ShoppingList> { it.completed }.thenBy { it.createdAt })

    /**
     * Articoli per una nuova lista (es. dagli alimenti di una dieta o da una ricetta): senza doppioni né righe vuote,
     * nell'ordine dato; di due doppioni resta il primo.
     */
    fun distinctItems(items: List<NewShoppingItem>): List<NewShoppingItem> =
        items.map { it.copy(name = it.name.trim()) }.filter { it.name.isNotEmpty() }.distinctBy { it.name.lowercase() }
}
