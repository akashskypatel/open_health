package md.thomas.openoura.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import md.thomas.openoura.R
import md.thomas.openoura.data.IdealBedtime
import kotlin.math.cos
import kotlin.math.sin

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
 * Fraction of the sweep, at each end, over which the band's alpha ramps to 0 (ticket 25:
 * the capture's stroke dissolves before both caps). Pure — unit-tested in BedtimeDialTest.
 */
const val ARC_END_FADE = 0.15f

/** Alpha of the arc band at sweep fraction [t] (0..1): 1 in the middle, ramping to 0 at the caps. */
internal fun arcFadeAlpha(t: Float, fade: Float = ARC_END_FADE): Float = when {
    t < fade -> (t / fade).coerceIn(0f, 1f)
    t > 1f - fade -> ((1f - t) / fade).coerceIn(0f, 1f)
    else -> 1f
}

/** Pill box the bed glyph sits in; unchanged by ticket 22's artwork swap (pinned by DialArtTest). */
internal val DIAL_PILL_WIDTH = 40.dp
internal val DIAL_PILL_HEIGHT = 30.dp

/** Bed glyph size inside the pill — ticket 22 keeps the old ~16dp. */
internal val DIAL_BED_GLYPH_SIZE = 16.dp

/** Knob shine size — ticket 22's sparkle, scaled down from the old 11dp glow radius. */
internal val DIAL_SHINE_SIZE = 14.dp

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
 * The arc gauge alone: rule-colored track, hour labels outside it, ink knob at the
 * bedtime with the user's sparkle vector as its shine (ticket 22), and the user's bed
 * vector in a translucent pill beside the knob.
 */
@Composable
fun BedtimeDial(bedtimeMin: Int, modifier: Modifier = Modifier, height: Dp = 340.dp) {
    val colors = Obs.colors
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth().height(height)) {
        // Geometry in Dp; px conversion happens inside the offset/Canvas lambdas, whose
        // receivers are Density (DrawScope is one too).
        val maxWDp = maxWidth
        val maxHDp = maxHeight
        // Ticket 25: the capture's arc is huge — it spans nearly the full width, so the
        // radius is width-driven (0.46·W ≈ 92% of the width across the cap) with the
        // height as the cap. The center sits below the middle so the 180° sweep reads as
        // a rainbow cap while the end labels stay inside the box (redesign 10's defect).
        val cx = maxWDp / 2f
        val cy = maxHDp * 0.72f
        val radiusW = maxWDp * 0.46f
        val radiusH = maxHDp * 0.52f
        val radius = if (radiusW < radiusH) radiusW else radiusH
        val labelR = radius + 16.dp

        fun posDp(angleDeg: Float, r: Dp): Pair<Dp, Dp> {
            val rad = Math.toRadians(angleDeg.toDouble())
            return (cx + (r * cos(rad).toFloat())) to (cy + (r * sin(rad).toFloat()))
        }

        Canvas(Modifier.fillMaxSize()) {
            val ccx = cx.toPx()
            val ccy = cy.toPx()
            val rr = radius.toPx()
            // Ticket 25: the band dissolves before both caps — drawn as segments whose
            // alpha ramps to 0 across the outer ~15% of each end (arcFadeAlpha), like the
            // capture's stroke fading out. Butt caps keep the segments continuous.
            val segments = 36
            for (i in 0 until segments) {
                val t0 = i.toFloat() / segments
                val mid = (t0 + 0.5f / segments)
                drawArc(
                    color = colors.rule.copy(alpha = arcFadeAlpha(mid, ARC_END_FADE)),
                    topLeft = Offset(ccx - rr, ccy - rr),
                    size = Size(rr * 2, rr * 2),
                    startAngle = DIAL_START_DEG + DIAL_SWEEP_DEG * t0,
                    sweepAngle = DIAL_SWEEP_DEG / segments,
                    useCenter = false,
                    style = Stroke(width = 16.dp.toPx(), cap = StrokeCap.Butt),
                )
            }
            val rad = Math.toRadians(arcAngleDeg(bedtimeMin).toDouble())
            val knob = Offset(ccx + (cos(rad) * rr).toFloat(), ccy + (sin(rad) * rr).toFloat())
            // Ticket 22: the old radial glow is replaced by the sparkle vector overlay
            // below; the knob disc itself stays.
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
                    val pillW = DIAL_PILL_WIDTH.toPx()
                    val pillH = DIAL_PILL_HEIGHT.toPx()
                    IntOffset(
                        (kx.toPx() - 4.dp.toPx()).coerceIn(0f, maxWDp.toPx() - pillW).toInt(),
                        (ky.toPx() - pillH / 2f).coerceIn(0f, maxHDp.toPx() - pillH).toInt(),
                    )
                }
                .size(DIAL_PILL_WIDTH, DIAL_PILL_HEIGHT)
                .background(colors.surface.copy(alpha = 0.55f), RoundedCornerShape(999.dp)),
            contentAlignment = Alignment.Center,
        ) {
            // Ticket 22: the user's bed vector (andrsrxn two-tone) replaces the drawn glyph.
            Image(
                painterResource(R.drawable.ic_bed),
                "bedtime",
                Modifier.size(DIAL_BED_GLYPH_SIZE),
                colorFilter = ColorFilter.tint(colors.ink),
            )
        }

        // Knob shine (ticket 22): the user's sparkle vector, scaled down, centered on the
        // knob — same position as the old glow, softer.
        Box(
            Modifier
                .align(Alignment.TopStart)
                .offset {
                    val half = DIAL_SHINE_SIZE.toPx() / 2f
                    IntOffset(
                        (kx.toPx() - half).coerceIn(0f, maxWDp.toPx() - DIAL_SHINE_SIZE.toPx()).toInt(),
                        (ky.toPx() - half).coerceIn(0f, maxHDp.toPx() - DIAL_SHINE_SIZE.toPx()).toInt(),
                    )
                }
                .size(DIAL_SHINE_SIZE),
        ) {
            Image(painterResource(R.drawable.ic_sparkle), "shine", Modifier.size(DIAL_SHINE_SIZE))
        }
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