package md.thomas.openoura.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Ticket 17 (recovery cards): the note sentence and the delta caption are pure logic;
 * these pin the variants the cards render — dipping / improving / steady / missing —
 * and the caption's sign + baseline mapping.
 */
class RecoveryCardsTest {

    @Test
    fun dippingWhenHrvFallsOrRestingHrRisesBeyondTheBand() {
        assertEquals("Recovery dipping, take it easy.", recoveryNote(-25.0, 6.0))
        assertEquals("Recovery dipping, take it easy.", recoveryNote(-10.0, 0.0))
        assertEquals("Recovery dipping, take it easy.", recoveryNote(0.0, 10.0))
        assertEquals("Recovery dipping, take it easy.", recoveryNote(-6.0, 0.0))
        assertEquals("Recovery dipping, take it easy.", recoveryNote(0.0, 6.0))
    }

    @Test
    fun dippingWinsWhenTheTwoDirectionsConflict() {
        assertEquals("Recovery dipping, take it easy.", recoveryNote(-10.0, 10.0))
        assertEquals("Recovery dipping, take it easy.", recoveryNote(-6.0, 6.0))
    }

    @Test
    fun improvingWhenHrvRisesOrRestingHrFallsBeyondTheBand() {
        assertEquals("Recovery improving, keep the rhythm.", recoveryNote(10.0, 0.0))
        assertEquals("Recovery improving, keep the rhythm.", recoveryNote(0.0, -10.0))
        assertEquals("Recovery improving, keep the rhythm.", recoveryNote(6.0, -6.0))
    }

    @Test
    fun steadyInsideTheBandInclusiveOfItsEdges() {
        assertEquals("Recovery steady, hold the routine.", recoveryNote(0.0, 0.0))
        assertEquals("Recovery steady, hold the routine.", recoveryNote(3.0, -2.0))
        assertEquals("Recovery steady, hold the routine.", recoveryNote(5.0, -5.0))
    }

    @Test
    fun missingDeltaMeansNoNoteCard() {
        assertNull(recoveryNote(null, 0.0))
        assertNull(recoveryNote(0.0, null))
        assertNull(recoveryNote(null, null))
    }

    @Test
    fun deltaCaptionCarriesSignAndBaseline() {
        assertEquals("+6% vs baseline", deltaCaption(6.0))
        assertEquals("-25% vs baseline", deltaCaption(-25.0))
        assertEquals("+0% vs baseline", deltaCaption(0.0))
        assertNull(deltaCaption(null))
    }
}