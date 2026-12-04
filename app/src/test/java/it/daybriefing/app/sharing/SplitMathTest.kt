package it.daybriefing.app.sharing

import it.daybriefing.app.data.sharing.Debt
import it.daybriefing.app.data.sharing.Invite
import it.daybriefing.app.data.sharing.InviteKind
import it.daybriefing.app.data.sharing.ShareCrypto
import it.daybriefing.app.data.sharing.SplitEntry
import it.daybriefing.app.data.sharing.SplitMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitMathTest {
    private fun expense(cents: Long, paidBy: String, among: List<String>) =
        SplitEntry("x", cents, paidBy, SplitMath.equalShares(cents, among), day = 0)

    @Test
    fun equalSharesNeverLoseACent() {
        val s = SplitMath.equalShares(1000, listOf("a", "b", "c"))
        assertEquals(mapOf("a" to 334L, "b" to 333L, "c" to 333L), s)
        assertEquals(1000L, s.values.sum())
        assertEquals(emptyMap<String, Long>(), SplitMath.equalShares(500, emptyList()))
    }

    @Test
    fun coupleBalanceAndSettle() {
        // Marco paga la spesa (58,20 €) e Giulia la bolletta (41,00 €), divise a metà.
        val entries = listOf(expense(5820, "marco", listOf("marco", "giulia")), expense(4100, "giulia", listOf("marco", "giulia")))
        val b = SplitMath.balances(entries)
        assertEquals(mapOf("marco" to 860L, "giulia" to -860L), b)
        assertEquals(listOf(Debt("giulia", "marco", 860)), SplitMath.settle(b))

        // Giulia salda: i conti tornano pari.
        val settle = SplitEntry("", 860, "giulia", mapOf("marco" to 860L), day = 1, kind = "settle")
        assertTrue(SplitMath.balances(entries + settle).isEmpty())
        assertTrue(SplitMath.settle(SplitMath.balances(entries + settle)).isEmpty())
    }

    @Test
    fun groupOfFourNeedsFewTransfersAndAddsUp() {
        val people = listOf("a", "b", "c", "d")
        val entries = listOf(
            expense(12000, "a", people), // cena
            expense(4000, "b", people), // benzina
            expense(3000, "c", listOf("c", "d")), // solo in due
        )
        val b = SplitMath.balances(entries)
        assertEquals(0L, b.values.sum())
        val debts = SplitMath.settle(b)
        assertTrue(debts.size <= people.size - 1)
        // Applicando i pagamenti suggeriti tutti tornano a zero.
        val after = b.toMutableMap()
        debts.forEach { d ->
            after[d.from] = (after[d.from] ?: 0) + d.cents
            after[d.to] = (after[d.to] ?: 0) - d.cents
        }
        assertTrue(after.values.all { it == 0L })
    }

    @Test
    fun inviteCodesKnowWhereTheyLead() {
        val split = Invite(ShareCrypto.newId(), ShareCrypto.newId(), ShareCrypto.newKey(), InviteKind.SPLIT)
        assertTrue(split.code().startsWith("DS1-"))
        assertEquals(InviteKind.SPLIT, Invite.parse("Dividiamo le spese: ${split.code()}")?.kind)
        val group = Invite(ShareCrypto.newId(), ShareCrypto.newId(), ShareCrypto.newKey())
        assertEquals(InviteKind.GROUP, Invite.parse(group.code())?.kind)
    }
}
