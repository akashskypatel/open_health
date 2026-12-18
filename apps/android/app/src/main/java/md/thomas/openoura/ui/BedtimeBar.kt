package md.thomas.openoura.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import md.thomas.openoura.R

// The ideal-bedtime time bar (ticket 27, refined by ticket 28): a flat horizontal band with
// hour + quarter-hour ticks, the bed+sparkle marker riding centered ON the band inside a
// rounded translucent pill (the old dial knob-pill grammar), and hour labels below it. The
// scale re-centers itself whenever the recommended bedtime changes; the band keeps ticket
// 25's soft end-fade as a horizontal alpha ramp.

/** Band height — the ticket's 28–36dp range, mid-pick. */
internal val BAR_BAND_HEIGHT = 32.dp

/** Horizontal scale: 90dp per hour puts ~7–8 hours across a phone width (ticket's example). */
internal const val BAR_PX_PER_HOUR_DP = 90

/** Marker pill riding on the band — the old dial knob-pill grammar (ticket 28). */
internal val BAR_MARKER_PILL_WIDTH = 40.dp
internal val BAR_MARKER_PILL_HEIGHT = 30.dp
internal val BAR_BED_GLYPH_SIZE = 16.dp
internal val BAR_SHINE_SIZE = 10.dp

/** Tick stroke width; heights carry the hierarchy: hour 10dp, :30 7dp, :15/:45 4dp. */
internal val BAR_TICK_STROKE = 2.dp

/** End-fade fraction (ticket 25's idea, reused as the band's horizontal alpha ramp). */
internal const val BAR_END_FADE = 0.15f

/**
 * One hour tick on the bar: x in px from the left edge, its 12-hour label (no leading zero),
 * and the day offset (-1 / 0 / +1) relative to the bedtime's own day — hours across midnight
 * read quieter on the bar.
 */
internal data class HourTick(val x: Float, val label: String, val dayOffset: Int)

/** One sub-hour tick: x in px and its quarter minute (15 / 30 / 45). */
internal data class MinorTick(val x: Float, val minute: Int)

/**
 * Tick placement for the time bar (ticket 27): one tick per whole hour whose x lands inside
 * [0, widthPx], at center + (hour − bedtimeDecimal) · pxPerHour, with the clock's 24-hour
 * wrap taken the short way round so windows crossing midnight (23:15, 01:30) have no gaps or
 * duplicates. Pure — unit-tested in BedtimeBarTest.
 */
internal fun hourTicks(bedtimeMin: Int, widthPx: Float, pxPerHour: Float): List<HourTick> {
    val center = widthPx / 2f
    val bedtimeDecimal = ((bedtimeMin % 1440) + 1440) % 1440 / 60.0
    val out = ArrayList<HourTick>()
    for (h in 0 until 24) {
        val raw = h - bedtimeDecimal
        val d = ((raw + 12.0) % 24.0 + 24.0) % 24.0 - 12.0
        val x = center + (d * pxPerHour).toFloat()
        if (x < 0f || x > widthPx) continue
        val abs = bedtimeDecimal + d
        val dayOffset = when {
            abs >= 24.0 -> 1
            abs < 0.0 -> -1
            else -> 0
        }
        out.add(HourTick(x, ((h + 11) % 12 + 1).toString(), dayOffset))
    }
    return out.sortedBy { it.x }
}

/**
 * Sub-hour ticks (ticket 28): :15/:30/:45 of every hour whose x lands inside the window, on
 * the same center + (decimal − bedtimeDecimal) · pxPerHour placement as [hourTicks], so the
 * quarter grid slides with the bedtime and stays clean across midnight. Pure — unit-tested.
 */
internal fun minorTicks(bedtimeMin: Int, widthPx: Float, pxPerHour: Float): List<MinorTick> {
    val center = widthPx / 2f
    val bedtimeDecimal = ((bedtimeMin % 1440) + 1440) % 1440 / 60.0
    val out = ArrayList<MinorTick>()
    for (h in 0 until 24) {
        for (q in listOf(15, 30, 45)) {
            val raw = (h + q / 60.0) - bedtimeDecimal
            val d = ((raw + 12.0) % 24.0 + 24.0) % 24.0 - 12.0
            val x = center + (d * pxPerHour).toFloat()
            if (x < 0f || x > widthPx) continue
            out.add(MinorTick(x, q))
        }
    }
    return out.sortedBy { it.x }
}

/**
 * The horizontal time bar: flat rule-colored band (end-faded) with hour ticks (10dp) and
 * quarter-hour ticks (:30 7dp, :15/:45 4dp), the bed+sparkle pill riding centered ON the
 * band on top of them, and hour labels below. Copy and gating live in BedtimeHero
 * (BedtimeDial.kt).
 */
@Composable
fun BedtimeBar(bedtimeMin: Int, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // BoxWithConstraints scope is not a Density, so convert through density.density.
        val widthPx = maxWidth.value * density.density
        val pxPerHour = BAR_PX_PER_HOUR_DP * density.density
        val ticks = remember(bedtimeMin, widthPx, pxPerHour) { hourTicks(bedtimeMin, widthPx, pxPerHour) }
        val minors = remember(bedtimeMin, widthPx, pxPerHour) { minorTicks(bedtimeMin, widthPx, pxPerHour) }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(BAR_BAND_HEIGHT)) {
                Canvas(Modifier.fillMaxSize()) {
                    val cy = size.height / 2f
                    val bandH = BAR_BAND_HEIGHT.toPx()
                    // Flat band with the ticket-25 end-fade as a horizontal alpha ramp.
                    drawRect(
                        brush = object : ShaderBrush() {
                            override fun createShader(size: Size): Shader = LinearGradientShader(
                                from = Offset(0f, cy),
                                to = Offset(size.width, cy),
                                colors = listOf(
                                    colors.rule.copy(alpha = 0f),
                                    colors.rule,
                                    colors.rule,
                                    colors.rule.copy(alpha = 0f),
                                ),
                                colorStops = listOf(0f, BAR_END_FADE, 1f - BAR_END_FADE, 1f),
                            )
                        },
                        topLeft = Offset(0f, cy - bandH / 2f),
                        size = Size(size.width, bandH),
                    )
                    val stroke = BAR_TICK_STROKE.toPx()
                    // Hour ticks tallest, then the quarter grid under them (ticket 28).
                    val hourHalf = 5.dp.toPx()
                    val midHalf = 3.5.dp.toPx()
                    val quarterHalf = 2.dp.toPx()
                    for (t in ticks) {
                        drawLine(colors.ink2, Offset(t.x, cy - hourHalf), Offset(t.x, cy + hourHalf), stroke, cap = StrokeCap.Round)
                    }
                    for (t in minors) {
                        val half = if (t.minute == 30) midHalf else quarterHalf
                        drawLine(colors.ink2, Offset(t.x, cy - half), Offset(t.x, cy + half), stroke, cap = StrokeCap.Round)
                    }
                }
                // The marker rides centered ON the band, drawn on top so the band and any
                // nearest tick underlap it and it stays readable. The align is required:
                // a Box child defaults to TopStart (device-pass defect, round 6).
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(BAR_MARKER_PILL_WIDTH, BAR_MARKER_PILL_HEIGHT)
                        .background(colors.quiet.copy(alpha = 0.75f), RoundedCornerShape(999.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painterResource(R.drawable.ic_bed), "bedtime",
                        Modifier.size(BAR_BED_GLYPH_SIZE),
                        colorFilter = ColorFilter.tint(colors.ink),
                    )
                    Image(
                        painterResource(R.drawable.ic_sparkle), "shine",
                        Modifier.align(Alignment.TopEnd).size(BAR_SHINE_SIZE),
                    )
                }
            }
            // Hour labels below the band, centered on their tick; same-day hours ink2,
            // hours across midnight muted.
            Box(Modifier.fillMaxWidth().height(18.dp)) {
                for (t in ticks) {
                    val style = hourLabelStyle(if (t.dayOffset == 0) colors.ink2 else colors.muted)
                    val measured = measurer.measure(t.label, style)
                    Text(
                        t.label,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .offset {
                                val maxX = (widthPx - measured.size.width).coerceAtLeast(0f)
                                IntOffset((t.x - measured.size.width / 2f).toInt().coerceIn(0, maxX.toInt()), 0)
                            },
                        style = style,
                    )
                }
            }
        }
    }
}