package it.daybriefing.app.money

import it.daybriefing.app.data.money.MoneyRule
import it.daybriefing.app.data.money.MoneyRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyRulesTest {
    private val rules = listOf(MoneyRule("Esselunga", 1), MoneyRule("  netflix ", 2), MoneyRule("", 3))

    @Test
    fun matchesNoteOrNotificationIgnoringCase() {
        assertEquals(1L, MoneyRules.match(rules, "Pagamento di 23,40 € presso ESSELUNGA MILANO"))
        assertEquals(2L, MoneyRules.match(rules, null, "Addebito Netflix.com", "Intesa"))
        // Nome dell'app come ultima possibilità.
        assertEquals(1L, MoneyRules.match(rules, "", "", "Esselunga Pay"))
    }

    @Test
    fun noMatchAndEmptyKeywordsAreIgnored() {
        assertNull(MoneyRules.match(rules, "Caffè al bar"))
        assertNull(MoneyRules.match(listOf(MoneyRule("", 3)), "qualsiasi testo"))
        assertNull(MoneyRules.match(rules))
    }
}
