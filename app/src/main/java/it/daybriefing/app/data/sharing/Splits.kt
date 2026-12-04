package it.daybriefing.app.data.sharing

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate

// ---------------- Modelli ----------------

/** Nome, simbolo e valuta di una lista (cifrati sul server). */
@Serializable
data class SplitMeta(
    @SerialName("n") val name: String,
    @SerialName("e") val emoji: String = "💶",
    @SerialName("c") val currency: String = "€",
)

/** Una spesa della lista, o un saldo ([settlement]: chi paga restituisce soldi a chi è nelle quote). */
@Serializable
data class SplitEntry(
    @SerialName("t") val title: String,
    @SerialName("c") val cents: Long,
    @SerialName("p") val paidBy: String,
    /** Quanto tocca a ciascuno (centesimi): la somma è [cents]. */
    @SerialName("s") val shares: Map<String, Long>,
    @SerialName("d") val day: Long,
    @SerialName("k") val kind: String = "expense",
) {
    val settlement: Boolean get() = kind == "settle"
}

/** [updatedAt]: quando è stata scritta (null finché il server non conferma): ordina le spese dello stesso giorno. */
data class SplitExpense(val id: String, val author: String, val entry: SplitEntry, val updatedAt: Long? = null) {
    val date: LocalDate get() = LocalDate.ofEpochDay(entry.day)
}

data class SplitMember(val uid: String, val name: String?, val me: Boolean, val owner: Boolean, val lastSeen: Long? = null)

/** Una lista vista dal server. [removed] = non ne faccio più parte. */
data class SplitList(
    val id: String,
    val meta: SplitMeta? = null,
    val members: List<SplitMember> = emptyList(),
    val max: Int = SHARE_MAX_PEOPLE,
    val expenses: List<SplitExpense> = emptyList(),
    val removed: Boolean = false,
) {
    val me: SplitMember? get() = members.firstOrNull { it.me }
    val iAmOwner: Boolean get() = me?.owner == true
    val balances: Map<String, Long> get() = SplitMath.balances(expenses.map { it.entry })
    val debts: List<Debt> get() = SplitMath.settle(balances)
}

/** [from] deve [cents] a [to]. */
data class Debt(val from: String, val to: String, val cents: Long)

/** I conti: tutto in centesimi, così non si perde nemmeno un centesimo per strada. */
object SplitMath {
    /** Divide [total] in parti uguali; i centesimi che avanzano vanno ai primi della lista. */
    fun equalShares(total: Long, uids: List<String>): Map<String, Long> {
        if (uids.isEmpty()) return emptyMap()
        val base = total / uids.size
        val rest = (total % uids.size).toInt()
        return uids.mapIndexed { i, u -> u to base + if (i < rest) 1 else 0 }.toMap()
    }

    /** Saldo di ognuno: positivo = deve ricevere, negativo = deve dare. La somma è sempre zero. */
    fun balances(entries: List<SplitEntry>): Map<String, Long> {
        val b = mutableMapOf<String, Long>()
        entries.forEach { e ->
            b[e.paidBy] = (b[e.paidBy] ?: 0) + e.cents
            e.shares.forEach { (u, c) -> b[u] = (b[u] ?: 0) - c }
        }
        return b.filterValues { it != 0L }
    }

    /** Chi deve quanto a chi, con il minor numero di passaggi possibile (chi deve di più paga chi deve ricevere di più). */
    fun settle(balances: Map<String, Long>): List<Debt> {
        val debtors = balances.filterValues { it < 0 }.map { it.key to -it.value }.sortedByDescending { it.second }.toMutableList()
        val creditors = balances.filterValues { it > 0 }.map { it.key to it.value }.sortedByDescending { it.second }.toMutableList()
        val out = mutableListOf<Debt>()
        while (debtors.isNotEmpty() && creditors.isNotEmpty()) {
            val (d, owe) = debtors.first()
            val (c, due) = creditors.first()
            val pay = minOf(owe, due)
            out += Debt(d, c, pay)
            if (owe == pay) debtors.removeAt(0) else debtors[0] = d to owe - pay
            if (due == pay) creditors.removeAt(0) else creditors[0] = c to due - pay
            debtors.sortByDescending { it.second }
            creditors.sortByDescending { it.second }
        }
        return out
    }
}

