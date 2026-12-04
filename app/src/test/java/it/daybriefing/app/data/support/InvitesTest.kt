package it.daybriefing.app.data.support

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** Quando compaiono in 'Oggi' l'invito alla recensione (versione Play) e quello a donare (versione GitHub). */
class InvitesTest {
    private val first = LocalDate.of(2026, 12, 2)

    private fun play(today: LocalDate, prefs: InvitePrefs = InvitePrefs()) = Invites.due(donations = false, first, today, prefs)
    private fun github(today: LocalDate, prefs: InvitePrefs = InvitePrefs()) = Invites.due(donations = true, first, today, prefs)

    @Test fun reviewAfterTwoWeeksOnly() {
        assertEquals(TodayInvite.NONE, play(first))
        assertEquals(TodayInvite.NONE, play(first.plusDays(13)))
        assertEquals(TodayInvite.REVIEW, play(first.plusDays(14)))
        assertEquals(TodayInvite.REVIEW, play(first.plusDays(400)))
    }

    @Test fun reviewNeverAgainAfterAnswer() {
        assertEquals(TodayInvite.NONE, play(first.plusDays(14), InvitePrefs(reviewDone = true)))
        assertEquals(TodayInvite.NONE, play(first.plusDays(400), InvitePrefs(reviewDone = true)))
    }

    @Test fun playNeverAsksToDonate() {
        assertEquals(TodayInvite.REVIEW, play(first.plusDays(60), InvitePrefs(donateDismissedDay = null)))
    }

    @Test fun donateAfterAMonthThenMonthly() {
        assertEquals(TodayInvite.NONE, github(first.plusDays(29)))
        assertEquals(TodayInvite.DONATE, github(first.plusDays(30)))
        val closed = first.plusDays(31).toEpochDay()
        assertEquals(TodayInvite.NONE, github(first.plusDays(31), InvitePrefs(donateDismissedDay = closed)))
        assertEquals(TodayInvite.NONE, github(first.plusDays(60), InvitePrefs(donateDismissedDay = closed)))
        assertEquals(TodayInvite.DONATE, github(first.plusDays(61), InvitePrefs(donateDismissedDay = closed)))
    }

    @Test fun githubNeverAsksForReview() {
        assertEquals(TodayInvite.DONATE, github(first.plusDays(30), InvitePrefs(reviewDone = false)))
        assertEquals(TodayInvite.NONE, github(first.plusDays(14)))
    }

    /** Orologio tornato indietro dopo aver chiuso l'invito: non ricompare prima del mese. */
    @Test fun clockBackDoesNotBringItBack() {
        val closed = first.plusDays(40).toEpochDay()
        assertEquals(TodayInvite.NONE, github(first.plusDays(35), InvitePrefs(donateDismissedDay = closed)))
    }
}
