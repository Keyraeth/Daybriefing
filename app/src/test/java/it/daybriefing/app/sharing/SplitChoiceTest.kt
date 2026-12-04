package it.daybriefing.app.sharing

import org.junit.Assert.assertEquals
import org.junit.Test

/** «Da dividere tra» di una spesa in comune (revisione, punti 124 e 126). */
class SplitChoiceTest {

    @Test
    fun newExpenseNotTouchedFollowsTheList() {
        // Revisione 124: chi entra mentre si scrive si seleziona da solo.
        assertEquals(listOf("me", "anna"), splitAmong(isNew = true, touched = false, members = listOf("me", "anna"), chosen = listOf("me"), people = listOf("me", "anna")))
    }

    @Test
    fun personWhoLeftIsNoLongerCounted() {
        // Revisione 126: Anna esce dopo che chi scrive ha toccato le persone; non è più tra le scelte, non conta più.
        assertEquals(listOf("me"), splitAmong(isNew = true, touched = true, members = listOf("me"), chosen = listOf("me", "anna"), people = listOf("me")))
    }

    @Test
    fun onlyPersonWhoLeftLeavesNobody() {
        // Era l'unica selezionata: nessuna persona, così «Salva» resta spento.
        assertEquals(emptyList<String>(), splitAmong(isNew = true, touched = true, members = listOf("me"), chosen = listOf("anna"), people = listOf("me")))
    }

    @Test
    fun editedExpenseKeepsPeopleOfTheOldExpense() {
        // Chi è uscito ma è in una spesa vecchia resta tra le scelte, quindi resta selezionato.
        assertEquals(listOf("me", "anna"), splitAmong(isNew = false, touched = false, members = listOf("me"), chosen = listOf("me", "anna"), people = listOf("me", "anna")))
    }

    @Test
    fun payerWhoLeftIsNoLongerChosen() {
        assertEquals("", shownPayer("anna", people = listOf("me")))
        assertEquals("anna", shownPayer("anna", people = listOf("me", "anna")))
    }
}
