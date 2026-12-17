package md.thomas.openoura.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import md.thomas.openoura.data.IdealBedtime
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// The Today-home ideal-bedtime dial (redesign ticket 4, capture Screenshot_20261216-194335):
// a rainbow arc gauge over the evening hours with a glowing knob at the recommended
// bedtime, an hour ring outside it, and the serif "Around 10:00 PM" copy underneath.
//
// Geometry: the arc spans 20:00 → 04:00 (480 min) over 180°, starting at 200° in Compose's
// drawArc convention (0° = 3 o'clock, positive = clockwise), so the ends dip just below the
// horizontal like the capture and midnight sits at the top of the arc.

/** First hour the dial covers: 20:00. */
const val DIAL_START_MIN = 20 * 60

/** How many minutes the dial covers: 20:00 → 04:00 next day. */
const val DIAL_SPAN_MIN = 8 * 60

/** Arc start angle (degrees, Compose drawArc convention). */
const val DIAL_START_DEG = 200f

/** Arc sweep (degrees): a rainbow cap, slightly past horizontal at both ends. */
const val DIAL_SWEEP_DEG = 180f

/**
 * Where a minutes-from-midnight time lands on the dial, in drawArc degrees. Times inside
 * 20:00→04:00 map linearly; anything else clamps to the nearer arc end (the dial only
 * represents evening hours, and a recommendation outside them still needs a knob).
 */
fun arcAngleDeg(minutesSinceMidnight: Int): Float {
    val m = ((minutesSinceMidnight % 1440) + 1440) % 1440
    val off = ((m - DIAL_START_MIN) % 1440 + 1440) % 1440
    val clamped = when {
        off <= DIAL_SPAN_MIN -> off
        (off - DIAL_SPAN_MIN) <= (1440 - off) -> DIAL_SPAN_MIN
        else -> 0
    }
    return DIAL_START_DEG + clamped / DIAL_SPAN_MIN.toFloat() * DIAL_SWEEP_DEG
}

/** The serif headline copy: "Around 10:00 PM" — 12-hour, like Oura. */
fun bedtimeHeadline(minutesSinceMidnight: Int): String = "Around ${formatClock12(minutesSinceMidnight)}"

/** The wind-down sentence the capture shows, over the recommendation's own wind-down time. */
fun windDownCopy(rec: IdealBedtime.Recommendation): String =
    "If you can, start winding down around ${formatClock12(rec.windDownMin)} " +
        "to relax your body and mind."

/** The provenance line the old IdealBedtimeCard carried, kept as the explanation body. */
fun bedtimeProvenance(rec: IdealBedtime.Recommendation): String =
    "From ${rec.nightsUsed} main ${if (rec.nightsUsed == 1) "night" else "nights"}: " +
        "usual wake ${IdealBedtime.label(rec.wakeMin)}, need ${"%.1f".format(rec.needH)} h, " +
        "plus a 15-minute falling-asleep allowance."

/** The capture's eyebrow: tracked uppercase, label gray, ~11sp. Built inline per ticket 4. */
fun dialEyebrowStyle(color: Color): TextStyle = TextStyle(
    fontFamily = Obs.prose,
    fontSize = 11.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = 0.14.em,
    color = color,
)

private fun hourLabelStyle(color: Color): TextStyle =
    TextStyle(fontFamily = Obs.prose, fontSize = 11.sp, color = color)

/**
 * The arc gauge alone: rule-colored track, hour labels outside it, glowing knob (ink dot +
 * soft halo) at the bedtime, and a small bed glyph in a translucent pill beside the knob.
 */
@Composable
fun BedtimeDial(bedtimeMin: Int, modifier: Modifier = Modifier, height: Dp = 200.dp) {
    val colors = Obs.colors
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth().height(height)) {
        // Geometry in Dp; px conversion happens inside the offset/Canvas lambdas, whose
        // receivers are Density (DrawScope is one too).
        val maxWDp = maxWidth
        val maxHDp = maxHeight
        // Center sits below the middle so the 180° sweep reads as a rainbow cap, but
        // high enough that the arc ends AND their hour labels stay inside the box:
        // with cy=1.15h / radius=0.95h the bottom-end labels ("3", "4") fell past the
        // bottom edge (emulator defect, redesign 10). Width caps the radius on wide
        // screens so the cap never outgrows the reserved height.
        val cx = maxWDp / 2f
        val cy = maxHDp * 0.78f
        val radiusW = maxWDp * 0.40f
        val radiusH = maxHDp * 0.52f
        val radius = if (radiusW < radiusH) radiusW else radiusH
        val labelR = radius + 14.dp

        fun posDp(angleDeg: Float, r: Dp): Pair<Dp, Dp> {
            val rad = Math.toRadians(angleDeg.toDouble())
            return (cx + (r * cos(rad).toFloat())) to (cy + (r * sin(rad).toFloat()))
        }

        Canvas(Modifier.fillMaxSize()) {
            val ccx = cx.toPx()
            val ccy = cy.toPx()
            val rr = radius.toPx()
            drawArc(
                color = colors.rule,
                topLeft = Offset(ccx - rr, ccy - rr),
                size = Size(rr * 2, rr * 2),
                startAngle = DIAL_START_DEG,
                sweepAngle = DIAL_SWEEP_DEG,
                useCenter = false,
                style = Stroke(width = 16.dp.toPx(), cap = StrokeCap.Round),
            )
            val rad = Math.toRadians(arcAngleDeg(bedtimeMin).toDouble())
            val knob = Offset(ccx + (cos(rad) * rr).toFloat(), ccy + (sin(rad) * rr).toFloat())
            drawCircle(colors.ink.copy(alpha = 0.22f), radius = 11.dp.toPx(), center = knob)
            drawCircle(colors.ink, radius = 4.5.dp.toPx(), center = knob)
        }

        // Hour ring: bare numerals (8 … 4), label gray, centered on their angle.
        for (h in 20..28) {
            val text = ((h % 24 + 11) % 12 + 1).toString()
            val measured = measurer.measure(text, hourLabelStyle(colors.muted))
            val (xDp, yDp) = posDp(arcAngleDeg(h * 60), labelR)
            Text(
                text,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset {
                        // Clamped inside the box as a safety net: a label can never be
                        // cut by the edge even if geometry changes later.
                        val maxX = (maxWDp.toPx() - measured.size.width).coerceAtLeast(0f)
                        val maxY = (maxHDp.toPx() - measured.size.height).coerceAtLeast(0f)
                        IntOffset(
                            (xDp.toPx() - measured.size.width / 2f).toInt().coerceIn(0, maxX.toInt()),
                            (yDp.toPx() - measured.size.height / 2f).toInt().coerceIn(0, maxY.toInt()),
                        )
                    },
                style = hourLabelStyle(colors.muted),
            )
        }

        // Bed pill beside the knob, clamped inside the box.
        val (kx, ky) = posDp(arcAngleDeg(bedtimeMin), radius)
        Box(
            Modifier
                .align(Alignment.TopStart)
                .offset {
                    val pillW = 40.dp.toPx()
                    val pillH = 30.dp.toPx()
                    IntOffset(
                        (kx.toPx() - 4.dp.toPx()).coerceIn(0f, maxWDp.toPx() - pillW).toInt(),
                        (ky.toPx() - pillH / 2f).coerceIn(0f, maxHDp.toPx() - pillH).toInt(),
                    )
                }
                .size(40.dp, 30.dp)
                .background(colors.surface.copy(alpha = 0.55f), RoundedCornerShape(999.dp)),
            contentAlignment = Alignment.Center,
        ) {
            BedGlyph(color = colors.ink)
        }
    }
}

/**
 * The bed glyph's strokes in normalized (0..1) box coordinates (ticket 16), matching the
 * official silhouette in local/re-design/bed-icon.png: a reclined person — head circle
 * touching a short slanted body line — lying ON the mattress stroke, which is one rounded
 * horizontal line with a single short leg at its right end. The old glyph (headboard post
 * + floating pillow circle) read as furniture; this reads as a person in bed. Pure so the
 * silhouette's relations are unit-testable (BedGlyphTest); BedGlyph only scales it.
 */
internal data class BedGlyphStrokes(
    val headCenter: Offset,
    val headRadius: Float,
    val bodyStart: Offset,
    val bodyEnd: Offset,
    val mattressStart: Offset,
    val mattressEnd: Offset,
    val legStart: Offset,
    val legEnd: Offset,
)

internal fun bedGlyphStrokes(): BedGlyphStrokes {
    val head = Offset(0.26f, 0.34f)
    val headR = 0.14f
    val mattressY = 0.72f
    // The body line's foot end sits ON the mattress stroke, mid-span; its head end starts
    // exactly on the head circle's edge, aimed along the same line so the two touch.
    val bodyEnd = Offset(0.55f, mattressY)
    val dir = bodyEnd - head
    val len = sqrt(dir.x * dir.x + dir.y * dir.y)
    return BedGlyphStrokes(
        headCenter = head,
        headRadius = headR,
        bodyStart = head + dir * (headR / len),
        bodyEnd = bodyEnd,
        mattressStart = Offset(0.10f, mattressY),
        mattressEnd = Offset(0.88f, mattressY),
        legStart = Offset(0.84f, mattressY),
        legEnd = Offset(0.84f, 0.92f),
    )
}

/**
 * Side-view bed glyph redrawn to the official silhouette (ticket 16): head circle
 * touching the slanted body line, body lying on the mattress stroke, one short leg at
 * the mattress's right end. Strokes come from [bedGlyphStrokes]; color/alpha and the
 * pill around it stay theme-owned.
 */
@Composable
private fun BedGlyph(color: Color) {
    Canvas(Modifier.size(16.dp)) {
        val g = bedGlyphStrokes()
        val w = size.width
        val h = size.height
        fun p(o: Offset) = Offset(o.x * w, o.y * h)
        drawLine(color, p(g.mattressStart), p(g.mattressEnd), 1.4f, cap = StrokeCap.Round)
        drawLine(color, p(g.legStart), p(g.legEnd), 1.4f, cap = StrokeCap.Round)
        drawLine(color, p(g.bodyStart), p(g.bodyEnd), 1.4f, cap = StrokeCap.Round)
        drawCircle(color, radius = g.headRadius * h, center = p(g.headCenter), style = Stroke(1.2f))
    }
}

/**
 * The home hero block: dial, eyebrow, serif headline, wind-down sentence and the
 * provenance line the old card carried. The "+ Adjust guidance" pill is deliberately NOT
 * rendered — ticket 4 hides it until guidance settings exist.
 */
@Composable
fun BedtimeHero(rec: IdealBedtime.Recommendation, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BedtimeDial(rec.bedtimeMin)
        Text("IDEAL BEDTIME", style = dialEyebrowStyle(colors.muted))
        Text(
            bedtimeHeadline(rec.bedtimeMin),
            fontFamily = Obs.serif,
            fontSize = 28.sp,
            color = colors.ink,
        )
        Text(
            windDownCopy(rec),
            fontFamily = Obs.prose,
            fontSize = 14.sp,
            color = colors.ink2,
            textAlign = TextAlign.Center,
        )
        Text(
            bedtimeProvenance(rec),
            fontFamily = Obs.prose,
            fontSize = 12.sp,
            color = colors.muted,
            textAlign = TextAlign.Center,
        )
    }
}