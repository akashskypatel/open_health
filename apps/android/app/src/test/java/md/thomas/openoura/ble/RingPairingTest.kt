package md.thomas.openoura.ble

import md.thomas.openoura.store.isValidRingKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pure half of pairing + factory reset (redesign 46/47): the pasted-key validator,
 * the masked key display, the backup file name, the two-step wipe gate's copy, and the
 * pair-failure mapping. The wipe/pair sessions themselves ([RingPairing.pair],
 * [RingPairing.factoryReset]) are session-bound and exercised on the physical ring;
 * everything deciding WHAT THE SCREEN PROMISES before a byte is sent lives here.
 */
class RingPairingTest {

    private val key = "0123456789ABCDEF0123456789ABCDEF"

    // ---- the paste box guards (redesign 46) ----------------------------------

    @Test
    fun `only a 32-char hex key is a candidate ring key`() {
        assertTrue(isValidRingKey(key))
        assertTrue(isValidRingKey(key.lowercase()))
        assertFalse(isValidRingKey(key.dropLast(1))) // 31 chars
        assertFalse(isValidRingKey(key + "0")) // 33 chars
        assertFalse(isValidRingKey(key.replace("ABCDEF", "XYZUVW", true))) // non-hex
        assertFalse(isValidRingKey("")) // the cleared box is not a key
    }

    @Test
    fun `the display keeps the tail visible and masks the rest`() {
        val display = KeyDisplay(key)
        assertFalse(display.revealed)
        assertEquals(28, display.text.count { it == '•' })
        assertTrue(display.text.endsWith("CDEF"))
        // revealing shows the whole key and nothing else changed.
        assertEquals(key, display.reveal().text)
        assertTrue(display.reveal().revealed)
    }

    @Test
    fun `the key card never claims it can be shown again`() {
        val card = KeyRevealed("20160A2507000995", key, minted = true)
        assertTrue(card.headline.contains("save this key"))
        assertTrue(card.warning.contains("cannot show it again in full"))
        // Installing an existing key is a different act; the headline says so.
        assertTrue(KeyRevealed("s", key, minted = false).headline.contains("installed"))
    }

    @Test
    fun `the backup file is named after the ring serial`() {
        assertEquals("oura-ring-20160A2507000995.key", ringKeyFileName("20160A2507000995"))
        // SAF cannot reject these, but junk in a device name must not crash the picker.
        assertEquals("oura-ring-a-b--b.key", ringKeyFileName("a/b\\:b"))
        assertEquals("oura-ring.key", ringKeyFileName(""))
        assertEquals("oura-ring.key", ringKeyFileName(null))
    }

    // ---- the two-step wipe gate (redesign 47) --------------------------------

    @Test
    fun `step one warns about what the wipe destroys and pushes a sync first`() {
        val body = RingPairing.resetWarningBody
        for (promise in listOf("key", "bond", "synced", "deleted", "paired again", "Sync first")) {
            assertTrue("missing warning: $promise", body.contains(promise))
        }
    }

    @Test
    fun `step two names the ring and states every post-reset consequence`() {
        val body = RingPairing.resetNoticeBody("20160A2507000995")
        assertTrue(body.contains("20160A2507000995")) // exactly which ring dies
        assertTrue(body.contains("paired again")) // it must be re-paired
        assertTrue(body.contains("event") || body.contains("counting")) // the cursor keeps running
        assertTrue(body.contains("NOT delete")) // honest: local data survives
        assertTrue(body.contains("32-character hex")) // the key it forgets
    }

    @Test
    fun `step two without a known serial still promises re-pairing`() {
        val body = RingPairing.resetNoticeBody(null)
        assertTrue(body.contains("(serial unknown)"))
        assertTrue(body.contains("paired again"))
    }

    @Test
    fun `the confirm button names the serial it will wipe`() {
        assertEquals(
            "Reset ring 20160A2507000995 now",
            RingPairing.resetConfirmLabel("20160A2507000995"),
        )
        assertEquals("Reset ring now", RingPairing.resetConfirmLabel(null))
    }

    // ---- pair-failure honesty -------------------------------------------------

    @Test
    fun `a ring that still holds a key is told how to become pairable`() {
        val copy = RingPairing.pairFailureCopy(
            "set_auth_key failed (invalid subtag) - is the ring factory-reset?",
        )
        assertTrue(copy.contains("still holds one"))
        assertTrue(copy.contains("factory-reset it first"))
    }

    @Test
    fun `a dead mid-session link is called a link problem not a ring problem`() {
        val copy = RingPairing.pairFailureCopy("reading the ring serial: timed out")
        assertTrue(copy.contains("link died mid-session"))
    }

    @Test
    fun `an installed-but-unverified key says retry`() {
        assertTrue(
            RingPairing.pairFailureCopy("key installed on X but verification failed: auth")
                .contains("try pairing again"),
        )
    }

    @Test
    fun `no response stays honest about what to do`() {
        assertTrue(
            RingPairing.pairFailureCopy(null).contains("put it next to the phone on its charger"),
        )
    }
}
