package md.thomas.openoura.ui

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * Ticket 16 (bed glyph): the silhouette's relations, not its raw numbers — head circle
 * touching the body line, body lying on the mattress stroke, one short leg at a mattress
 * end, everything inside the unit box. Pure geometry, no Compose.
 */
class BedGlyphTest {

    private val g = bedGlyphStrokes()

    /** Distance from [p] to the segment [a]→[b]. */
    private fun distToSegment(p: Offset, a: Offset, b: Offset): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lenSq = dx * dx + dy * dy
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
        val cx = a.x + t * dx
        val cy = a.y + t * dy
        return sqrt((p.x - cx) * (p.x - cx) + (p.y - cy) * (p.y - cy)).toDouble()
    }

    @Test
    fun `head circle touches the body line`() {
        // The body line starts on the head circle's edge and runs from there, so the
        // head's distance to the segment is exactly the head radius.
        assertEquals(g.headRadius.toDouble(), distToSegment(g.headCenter, g.bodyStart, g.bodyEnd), 1e-4)
        // Collinear: head center, body start and body end on one slanted line.
        val cross = (g.bodyEnd.x - g.bodyStart.x) * (g.headCenter.y - g.bodyStart.y) -
            (g.bodyEnd.y - g.bodyStart.y) * (g.headCenter.x - g.bodyStart.x)
        assertEquals(0.0, cross.toDouble(), 1e-4)
    }

    @Test
    fun `body lies on the mattress stroke mid-span`() {
        assertEquals(g.mattressStart.y, g.bodyEnd.y, 1e-6f)
        assertTrue(g.bodyEnd.x > g.mattressStart.x)
        assertTrue(g.bodyEnd.x < g.mattressEnd.x)
    }

    @Test
    fun `single short leg hangs from one mattress end`() {
        assertEquals(g.mattressStart.y, g.legStart.y, 1e-6f)
        assertTrue(g.legStart.x in g.mattressStart.x..g.mattressEnd.x)
        // At the right end, and short: it is a leg, not a post.
        assertTrue(g.legStart.x > (g.mattressStart.x + g.mattressEnd.x) / 2f)
        assertTrue(g.legEnd.y > g.legStart.y)
        assertTrue(g.legEnd.y - g.legStart.y <= 0.25f)
        assertEquals(g.legStart.x, g.legEnd.x, 1e-6f)
    }

    @Test
    fun `everything stays inside the unit box`() {
        for (p in listOf(
            g.headCenter, g.bodyStart, g.bodyEnd,
            g.mattressStart, g.mattressEnd, g.legStart, g.legEnd,
        )) {
            assertTrue("x out of box: ${p.x}", p.x in 0f..1f)
            assertTrue("y out of box: ${p.y}", p.y in 0f..1f)
        }
        // Head circle plus its stroke stays inside too.
        assertTrue(g.headCenter.x - g.headRadius >= 0f)
        assertTrue(g.headCenter.y + g.headRadius <= 1f)
    }
}