package it.daybriefing.app.sharing

import it.daybriefing.app.data.sharing.Invite
import it.daybriefing.app.data.sharing.ShareCrypto
import it.daybriefing.app.data.sharing.ShareProfile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShareCodesTest {
    private val invite = Invite(ShareCrypto.newId(), ShareCrypto.newId(), ShareCrypto.newKey())

    @Test
    fun inviteCodeRoundTrips() {
        val back = Invite.parse(invite.code())!!
        assertEquals(invite.groupId, back.groupId)
        assertEquals(invite.inviteId, back.inviteId)
        assertArrayEquals(invite.key, back.key)
    }

    @Test
    fun codeIsFoundInsideAPastedMessage() {
        val msg = "Unisciti a me su Daybriefing: incolla questo codice (vale 24 ore):\n\n${invite.code()}\n"
        assertEquals(invite.groupId, Invite.parse(msg)?.groupId)
    }

    @Test
    fun truncatedOrForeignCodesAreRejected() {
        assertNull(Invite.parse(invite.code().dropLast(5)))
        assertNull(Invite.parse("ciao"))
        assertNull(Invite.parse(""))
    }

    @Test
    fun profileOpensOnlyWithTheRightKeyAndPlace() {
        val key = ShareCrypto.newKey()
        val p = ShareProfile("Giulia", listOf("TASKS", "CYCLE"))
        val sealed = ShareCrypto.sealProfile(key, "g1", "u1", p)
        assertEquals(p, ShareCrypto.openProfile(key, "g1", "u1", sealed))
        // Altra chiave, altro gruppo o altra persona: non si apre.
        assertNull(ShareCrypto.openProfile(ShareCrypto.newKey(), "g1", "u1", sealed))
        assertNull(ShareCrypto.openProfile(key, "g2", "u1", sealed))
        assertNull(ShareCrypto.openProfile(key, "g1", "u2", sealed))
    }

    @Test
    fun alteredTextIsRejectedAndNothingIsInClear() {
        val key = ShareCrypto.newKey()
        val sealed = ShareCrypto.sealProfile(key, "g", "u", ShareProfile("Giulia"))
        val chars = sealed.toCharArray()
        chars[20] = if (chars[20] == 'A') 'B' else 'A'
        assertNull(ShareCrypto.openProfile(key, "g", "u", String(chars)))
        assertEquals(false, sealed.contains("Giulia"))
        // Stesso contenuto cifrato due volte: risultati diversi (nessuno schema riconoscibile).
        assertNotEquals(sealed, ShareCrypto.sealProfile(key, "g", "u", ShareProfile("Giulia")))
    }
}
