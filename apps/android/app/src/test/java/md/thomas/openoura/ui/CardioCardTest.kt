package md.thomas.openoura.ui

import md.thomas.openoura.data.Cardio
import md.thomas.openoura.data.Fitness
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ticket 18 (cardio-trim): the Home cardiovascular card is hidden when nothing would
 * remain under its header; these pin the emptiness predicate over every field the card
 * can hold.
 */
class CardioCardTest {

    @Test
    fun nothingAtAllMeansNoCard() {
        assertFalse(cardioHasContent(null, null))
        assertFalse(cardioHasContent(Cardio(), null))
        assertFalse(cardioHasContent(null, Fitness()))
    }

    @Test
    fun chronologicalAgeAloneIsNotContent() {
        // The vs-your-age companion only renders next to a vascular age.
        assertFalse(cardioHasContent(Cardio(chronologicalAge = 40.0), null))
    }

    @Test
    fun anyHeldStatMeansCard() {
        assertTrue(cardioHasContent(Cardio(vascularAge = 42.0), null))
        assertTrue(cardioHasContent(Cardio(pwvMs = 8.4), null))
        assertTrue(cardioHasContent(Cardio(segments = 12), null))
        assertTrue(cardioHasContent(null, Fitness(vo2max = 44.5)))
    }
}