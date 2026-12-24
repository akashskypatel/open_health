package md.thomas.openoura.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import md.thomas.openoura.R
import md.thomas.openoura.data.ScoreContributors
import md.thomas.openoura.data.SleepTimes
import md.thomas.openoura.data.ScoreTrendDay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Hand-drawn charts, ported from apps/ios/OuraApp/Components.swift. Compose `Canvas`
// stands in for SwiftUI `Canvas`; no charting library, matching the iOS constraint that
// keeps the look bespoke and the app dependency-free offline.

/**
 * Fritsch-Carlson-style monotone cubic interpolation. Sign changes flatten the tangent,
 * and the slope limiter keeps each Bézier segment inside its data interval — smoother
 * than a polyline, but it never invents a peak the data does not contain.
 */
fun monotonePath(points: List<Offset>): Path {
    val path = Path()
    if (points.size < 2) {
        if (points.size == 1) path.moveTo(points[0].x, points[0].y)
        return path
    }

    val deltas = ArrayList<Float>(points.size - 1)
    for (i in 0 until points.size - 1) {
        val dx = points[i + 1].x - points[i].x
        if (abs(dx) <= 1e-6f) {
            // Degenerate spacing: fall back to a polyline rather than divide by ~0.
            path.moveTo(points[0].x, points[0].y)
            for (p in points.drop(1)) path.lineTo(p.x, p.y)
            return path
        }
        deltas.add((points[i + 1].y - points[i].y) / dx)
    }

    val tangents = FloatArray(points.size)
    tangents[0] = deltas.first()
    tangents[points.size - 1] = deltas.last()
    if (points.size > 2) {
        for (i in 1 until points.size - 1) {
            tangents[i] =
                if (deltas[i - 1] * deltas[i] <= 0f) 0f else (deltas[i - 1] + deltas[i]) / 2f
        }
    }
    for (i in deltas.indices) {
        if (deltas[i] == 0f) {
            tangents[i] = 0f
            tangents[i + 1] = 0f
            continue
        }
        val a = tangents[i] / deltas[i]
        val b = tangents[i + 1] / deltas[i]
        val magnitude = a * a + b * b
        if (magnitude > 9f) {
            val scale = 3f / sqrt(magnitude)
            tangents[i] = scale * a * deltas[i]
            tangents[i + 1] = scale * b * deltas[i]
        }
    }

    path.moveTo(points[0].x, points[0].y)
    for (i in 0 until points.size - 1) {
        val width = points[i + 1].x - points[i].x
        path.cubicTo(
            points[i].x + width / 3f, points[i].y + tangents[i] * width / 3f,
            points[i + 1].x - width / 3f, points[i + 1].y - tangents[i + 1] * width / 3f,
            points[i + 1].x, points[i + 1].y,
        )
    }
    return path
}

@Composable
fun Sparkline(
    series: List<Double>,
    accent: Color = Obs.colors.chart,
    baseline: Double? = null,
    trace: Color = Obs.colors.rule,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.fillMaxWidth().height(30.dp)) {
        val values = series.filter { it.isFinite() }
        if (values.size < 2) return@Canvas
        val lo = values.min()
        val hi = values.max()
        val observedSpan = hi - lo
        val padding = max(observedSpan, 1e-6) * 0.12
        val domainLo = lo - padding
        val domainSpan = max(observedSpan + padding * 2, 1e-6)
        val inset = 2.5f
        val chartHeight = max(1f, size.height - inset * 2)
        val points = values.mapIndexed { index, value ->
            val normalized = if (observedSpan <= 1e-6) 0.5 else (value - domainLo) / domainSpan
            Offset(
                inset + (size.width - inset * 2) * index / (values.size - 1).toFloat(),
                inset + chartHeight * (1f - normalized.toFloat()),
            )
        }

        // A reference line is useful when the summary has a real baseline. Keep it inside
        // the observed domain rather than stretching the chart to manufacture visual
        // movement around an off-screen reference.
        if (baseline != null && baseline.isFinite() && baseline >= lo && baseline <= hi) {
            val y = inset + chartHeight * (1f - ((baseline - domainLo) / domainSpan).toFloat())
            drawLine(
                color = trace.copy(alpha = 0.55f),
                start = Offset(inset, y),
                end = Offset(size.width - inset, y),
                strokeWidth = 0.65f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.5f, 3f)),
            )
        }

        val path = monotonePath(points)
        drawPath(path, accent.copy(alpha = 0.10f), style = Stroke(4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(path, accent.copy(alpha = 0.86f), style = Stroke(1.25f, cap = StrokeCap.Round, join = StrokeJoin.Round))

        // Real samples remain visible as quiet solid marks; the smooth path is only
        // interpolation between them. The latest point is slightly stronger so the
        // direction of time stays clear without a separate axis label.
        points.forEachIndexed { index, point ->
            val isLatest = index == points.size - 1
            drawCircle(
                color = accent.copy(alpha = if (isLatest) 0.90f else 0.52f),
                radius = if (isLatest) 2.2f else 1.7f,
                center = point,
            )
        }
    }
}

/**
 * Home-screen sleep-score trend (redesign ticket 53). One dot per wake-morning over the
 * window [days] carries; the y-domain is FIXED 0–100 so the shape cannot lie by
 * autoscaling. A morning without a score is drawn as a hole — segments break there and
 * nothing connects across it. Dots take the existing quality-band colours (Contributors.
 * qualityLabel); a thin hairline marks each Monday, and the first/last dates are printed
 * under the chart so the history shown is explicit, never implied. Tapping a scored dot
 * opens that morning's sleep report; gap days consume the tap as a no-op rather than
 * navigating somewhere misleading. Renders nothing below two drawn slots.
 */
@Composable
fun SleepScoreTrendCard(
    days: List<ScoreTrendDay>,
    onOpenDay: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (days.size < 2) return
    val colors = Obs.colors
    val density = LocalDensity.current
    val scoredCount = days.count { it.score != null }
    // The score's own band colours, so the trend reads in the same grammar as the hero
    // score and the contributors rows (no new palette decisions).
    fun band(score: Int) = when {
        score >= ScoreContributors.GOOD_SCORE -> colors.good
        score >= 50 -> colors.moderate
        else -> colors.bad
    }
    val YMD = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    val MON = DateTimeFormatter.ofPattern("MMM d")
    val firstDate = runCatching { LocalDate.parse(days.first().date, YMD) }.getOrNull()
    val lastDate = runCatching { LocalDate.parse(days.last().date, YMD) }.getOrNull()
    Column(
        modifier.fillMaxWidth().obsCard(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Rule("Sleep score · last ${days.size} nights")
        BoxWithConstraints(Modifier.fillMaxWidth().height(72.dp)) {
            val wPx = with(density) { maxWidth.toPx() }
            val hPx = with(density) { 72.dp.toPx() }
            val slot = wPx / days.size
            fun cx(i: Int) = slot * (i + 0.5f)
            // Fixed domain: 0 at the bottom, 100 at the top, 3px inset for the dot radius.
            val inset = 3.5f
            fun cy(score: Int) = inset + (hPx - inset * 2) * (1f - score / 100f)
            Canvas(Modifier.fillMaxSize()) {
                // Weekly hairlines at each Monday's slot boundary (never at the left edge).
                days.forEachIndexed { i, d ->
                    val day = runCatching { LocalDate.parse(d.date, YMD) }.getOrNull()
                    if (i > 0 && day?.dayOfWeek == DayOfWeek.MONDAY) {
                        drawLine(
                            color = colors.rule.copy(alpha = 0.45f),
                            start = Offset(slot * i, inset),
                            end = Offset(slot * i, size.height - inset),
                            strokeWidth = 0.7f,
                        )
                    }
                }
                // Line segments only between adjacent scored nights — a gap stays a gap.
                for (i in 0 until days.size - 1) {
                    val a = days[i].score
                    val b = days[i + 1].score
                    if (a == null || b == null) continue
                    drawLine(
                        color = band(b).copy(alpha = 0.55f),
                        start = Offset(cx(i), cy(a)),
                        end = Offset(cx(i + 1), cy(b)),
                        strokeWidth = 1.5f,
                        cap = StrokeCap.Round,
                    )
                }
                days.forEachIndexed { i, d ->
                    val s = d.score ?: return@forEachIndexed
                    drawCircle(color = band(s).copy(alpha = 0.90f), radius = 2.6f, center = Offset(cx(i), cy(s)))
                }
            }
            // Tap/score-read targets: one invisible column per slot, ≥40dp wide, matched
            // to the drawn positions via layout (the canvas paints; the boxes receive).
            val half = with(density) { 20.dp.roundToPx() }
            days.forEachIndexed { i, d ->
                val label = "${LocalDate.parse(d.date, YMD).format(MON)}: sleep score ${d.score?.toString() ?: "no score"}"
                Box(
                    Modifier
                        .layout { measurable: Measurable, constraints: Constraints ->
                            val placeable = measurable.measure(
                                Constraints(minWidth = half * 2, minHeight = constraints.minHeight),
                            )
                            val x = (cx(i).roundToInt() - placeable.width / 2).coerceIn(0, (wPx - placeable.width).roundToInt())
                            layout(placeable.width, placeable.height) { placeable.placeRelative(x, 0) }
                        }
                        .fillMaxHeight()
                        .clickable(enabled = d.score != null) { onOpenDay(d.date) }
                        .semantics {
                            contentDescription = label
                            onClick(label = "Open $label") { onOpenDay(d.date); true }
                        },
                ) {}
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                firstDate?.let { "Nights scored $scoredCount of ${days.size}" } ?: "",
                fontFamily = Obs.ui, fontSize = 11.sp, color = colors.muted,
            )
            Text(
                "${firstDate?.format(MON) ?: ""} – ${lastDate?.format(MON) ?: ""}",
                fontFamily = Obs.ui, fontSize = 11.sp, color = colors.muted,
            )
        }
    }
}

/**
 * Sleep-stage hypnogram: one ink hue per stage, height encoding depth (deep full → wake
 * short) so the night reads without a rainbow.
 */
@Composable
fun Hypnogram(stages: List<Int>, height: Dp = 40.dp, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    Canvas(modifier.fillMaxWidth().height(height)) {
        if (stages.isEmpty()) return@Canvas
        val w = size.width / stages.size
        stages.forEachIndexed { i, s ->
            if (s !in 1..4) return@forEachIndexed
            val frac = when (s) {
                1 -> 1.0f
                2 -> 0.72f
                3 -> 0.48f
                else -> 0.28f
            }
            val h = size.height * frac
            drawRect(
                color = colors.stage(s),
                topLeft = Offset(i * w, size.height - h),
                size = Size(w + 0.4f, h),
            )
        }
    }
}

/**
 * Continuous movement ridge from the 96 × 15-min MET-above-rest buckets — the web
 * actogram's ridge, model-free (computed from raw MET). One day's profile.
 *
 * Drawn the way the capture shows it: a subtle strip of thin ink ticks on transparent,
 * one per bucket, height proportional to movement — no filled area, no connecting line.
 */
@Composable
fun MovementRidge(profile: List<Double>, height: Dp = 44.dp, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    Canvas(modifier.fillMaxWidth().height(height)) {
        if (profile.size < 2) return@Canvas
        val peak = max(profile.max(), 0.5)
        val n = profile.size
        val mid = size.height / 2
        for (i in 0 until n) {
            val x = size.width * i / (n - 1).toFloat()
            val half = max(1.5f, size.height * 0.42f * (profile[i] / peak).toFloat())
            drawLine(colors.ink.copy(alpha = 0.8f), Offset(x, mid - half), Offset(x, mid + half), strokeWidth = 1f)
        }
    }
}

/** Proportional deep/light/REM/wake band. */
@Composable
fun StageBar(
    deep: Double?,
    light: Double?,
    rem: Double?,
    wake: Double?,
    height: Dp = 10.dp,
    modifier: Modifier = Modifier,
) {
    val colors = Obs.colors
    val parts = listOf(1 to deep, 2 to light, 3 to rem, 4 to wake)
        .mapNotNull { (code, pct) -> pct?.takeIf { it.isFinite() && it > 0 }?.let { code to it } }
    val total = parts.sumOf { it.second }
    Canvas(modifier.fillMaxWidth().height(height)) {
        if (total <= 0) {
            drawRect(colors.rule, size = size)
            return@Canvas
        }
        var x = 0f
        for ((code, pct) in parts) {
            val w = (size.width * (pct / total)).toFloat()
            drawRect(colors.stage(code), topLeft = Offset(x, 0f), size = Size(w, size.height))
            x += w
        }
    }
}

/**
 * A value against its normal range — the Symptom Radar biomarker track. The band is the
 * reference interval; the mark is where you actually are.
 */
@Composable
fun RangeTrack(
    value: Double,
    lower: Double,
    upper: Double,
    outOfRange: Boolean,
    height: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    val colors = Obs.colors
    Canvas(modifier.fillMaxWidth().height(height)) {
        val span = max(upper - lower, 1e-6)
        // Show a full range-width of headroom either side, so an out-of-range value has
        // somewhere to sit instead of being clamped onto the band's edge.
        val domainLo = lower - span
        val domainSpan = span * 3
        fun x(v: Double) = (size.width * ((v - domainLo) / domainSpan)).toFloat().coerceIn(0f, size.width)

        val midY = size.height / 2
        drawLine(colors.rule, Offset(0f, midY), Offset(size.width, midY), strokeWidth = 1f)
        drawRect(
            color = colors.chart.copy(alpha = 0.18f),
            topLeft = Offset(x(lower), midY - size.height * 0.3f),
            size = Size(x(upper) - x(lower), size.height * 0.6f),
        )
        drawCircle(
            color = if (outOfRange) colors.bad else colors.chart,
            radius = size.height * 0.22f,
            center = Offset(x(value), midY),
        )
    }
}

/** Shared axis/grid helper for the full-page report lanes. */
internal fun DrawScope.drawHGrid(color: Color, fractions: List<Float> = listOf(0f, 0.5f, 1f)) {
    for (f in fractions) {
        val y = size.height * f
        drawLine(color.copy(alpha = 0.4f), Offset(0f, y), Offset(size.width, y), strokeWidth = 0.5f)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Oura chart grammar (redesign ticket 8): captures 1000029898 / 1000029900 and
// spec §1 "stage blues" + §3 "Line charts". Pure helpers first (unit-tested in
// ChartHelpersTest), then the composables that draw them. Everything here is
// self-contained: the sleep report wires these in without owning any of it.
// ─────────────────────────────────────────────────────────────────────────────

/** One plotted sample. `minute` is minutes-from-midnight (wraps are the caller's problem). */
data class SignalPoint(val minute: Double, val value: Double)

/** A window with no data: [startMinute, endMinute). Samples inside never plot. */
data class SignalGap(val startMinute: Double, val endMinute: Double)

/** A signal for [SignalChart]: samples plus the windows that have none. */
data class SignalSeries(val points: List<SignalPoint>, val gaps: List<SignalGap> = emptyList())

/** Mean/min/max of the samples that actually exist. */
data class SignalStats(val mean: Double, val min: Double, val max: Double)

/** One time-axis label; `edge` labels carry minutes ("10:10 PM"), ticks don't ("12 AM"). */
data class AxisLabel(val minute: Int, val edge: Boolean)

/** One row of [StageSummaryBars]: stage code (1 deep … 4 awake), label, duration, percent. */
data class StageSummaryRow(val stage: Int, val label: String, val minutes: Double?, val percent: Double?)

/**
 * The plotted runs of a series, in order. A sample inside a gap window is dropped, and a
 * gap window sitting BETWEEN two plotted samples breaks the run there too — a gap usually
 * holds no samples at all, so dropping-only would let the polyline interpolate straight
 * across the missing window.
 */
fun splitRunsByGaps(points: List<SignalPoint>, gaps: List<SignalGap>): List<List<SignalPoint>> {
    val real = gaps.filter { it.endMinute > it.startMinute }
    val runs = ArrayList<List<SignalPoint>>()
    var run = ArrayList<SignalPoint>()
    var last: Double? = null
    for (p in points) {
        if (real.any { p.minute >= it.startMinute && p.minute < it.endMinute }) {
            if (run.isNotEmpty()) {
                runs.add(run)
                run = ArrayList()
            }
            last = null
            continue
        }
        val lm = last
        if (lm != null && real.any { it.startMinute > lm && it.endMinute <= p.minute }) {
            if (run.isNotEmpty()) {
                runs.add(run)
                run = ArrayList()
            }
        }
        run.add(p)
        last = p.minute
    }
    if (run.isNotEmpty()) runs.add(run)
    return runs
}

/** Stats over the plotted samples only — gap windows contribute nothing. */
fun signalStats(series: SignalSeries): SignalStats? {
    val v = splitRunsByGaps(series.points, series.gaps).flatten().map { it.value }.filter { it.isFinite() }
    if (v.isEmpty()) return null
    return SignalStats(v.sum() / v.size, v.min(), v.max())
}

/** Horizontal plot domain: the span the points AND the gaps cover, so gaps sit in-view. */
fun signalXDomain(series: SignalSeries): Pair<Double, Double> {
    val xs = series.points.map { it.minute } + series.gaps.flatMap { listOf(it.startMinute, it.endMinute) }
    val finite = xs.filter { it.isFinite() }
    if (finite.isEmpty()) return 0.0 to 1.0
    val lo = finite.min()
    val hi = max(finite.max(), lo + 1.0)
    return lo to hi
}

/** Where the mean label sits vertically (0 = top), matching the canvas' padded mapping. */
fun meanLabelYFrac(stats: SignalStats, pad: Float = 0.12f): Float {
    val span = stats.max - stats.min
    if (span <= 1e-9) return 0.5f
    return (pad + (1f - ((stats.mean - stats.min) / span).toFloat()) * (1f - 2f * pad)).coerceIn(0f, 1f)
}

/** "10:10 PM" — 12-hour clock, always with minutes, wraps past midnight. */
fun formatClock12(minuteOfDay: Int): String {
    val m = ((minuteOfDay % 1440) + 1440) % 1440
    val h24 = m / 60
    val h12 = ((h24 + 11) % 12) + 1
    return "%d:%02d %s".format(h12, m % 60, if (h24 < 12) "AM" else "PM")
}

/** "12 AM" — hour ticks drop the minutes, like the capture's axis. */
fun formatHourTick12(minuteOfDay: Int): String {
    val m = ((minuteOfDay % 1440) + 1440) % 1440
    val h24 = m / 60
    val h12 = ((h24 + 11) % 12) + 1
    return "%d %s".format(h12, if (h24 < 12) "AM" else "PM")
}

/** Axis labels: both window edges (with minutes) plus every hour tick strictly between. */
fun axisLabels(startMinute: Int, endMinute: Int): List<AxisLabel> {
    val a = min(startMinute, endMinute)
    val b = max(startMinute, endMinute)
    if (b <= a) return listOf(AxisLabel(a, true))
    val out = ArrayList<AxisLabel>()
    out.add(AxisLabel(a, true))
    var t = ((a + 59) / 60) * 60
    while (t < b) {
        if (t != a) out.add(AxisLabel(t, false))
        t += 60
    }
    out.add(AxisLabel(b, true))
    return out
}

/** "26%" — whole percent; null when there is nothing to show. */
fun formatPercent(pct: Double?): String? {
    if (pct == null || !pct.isFinite() || pct <= 0.0) return null
    return "${pct.roundToInt()}%"
}

/** "2 h 37 min" — the capture's duration style; null when there is nothing to show. */
fun formatDurationHm(minutes: Double?): String? {
    if (minutes == null || !minutes.isFinite() || minutes < 0) return null
    val total = minutes.roundToInt()
    val h = total / 60
    val m = total % 60
    return when {
        h > 0 && m > 0 -> "$h h $m min"
        h > 0 -> "$h h"
        else -> "$m min"
    }
}

/** Whole numbers stay whole on the axis pins; anything else gets one decimal. */
fun formatPin(v: Double): String =
    if (v == v.toLong().toDouble()) v.toLong().toString() else "%.1f".format(v)

/**
 * The "Why the gaps?" sentence. Pure so the report can unit-test the copy. `coverage`
 * (ticket 42) is the pre-formatted "sampled X – Y" line; when present the copy leads with it
 * and reads the gaps as interior to that window. The count/total/longest mechanism and the
 * honesty voice are unchanged.
 */
fun gapExplanationText(gaps: List<SignalGap>, coverage: String? = null): String {
    val real = gaps.filter { it.endMinute > it.startMinute }
    if (real.isEmpty()) {
        return if (coverage != null) "Signals sampled $coverage; no gaps — the ring recorded samples across that whole window."
        else "No gaps — the ring recorded samples across this whole window."
    }
    val total = formatDurationHm(real.sumOf { it.endMinute - it.startMinute })
    val longest = formatDurationHm(real.maxOf { it.endMinute - it.startMinute })
    val n = real.size
    val plural = if (n == 1) "" else "s"
    val body = if (coverage != null) {
        "Signals sampled $coverage. $n gap$plural inside that window cover $total (longest $longest): "
    } else {
        "$n gap$plural cover $total of this night (longest $longest): "
    }
    return body + "the ring was charging, off the finger, or out of range, so those stretches have " +
        "no samples. Charts break the line there instead of inventing values."
}

/**
 * Stage summary rows in the capture's order (Awake, REM, Light, Deep sleep), from the
 * staging totals the core already computes. Percentages pass through as given — the core
 * bases them on classified sleep, which is why Awake's can read high or be omitted.
 */
fun stageSummaryRows(
    times: SleepTimes?,
    deepPct: Double?,
    lightPct: Double?,
    remPct: Double?,
    wakePct: Double?,
): List<StageSummaryRow> {
    if (times == null) return emptyList()
    return listOf(
        StageSummaryRow(4, "Awake", times.awake / 60.0, wakePct),
        StageSummaryRow(3, "REM", times.rem / 60.0, remPct),
        StageSummaryRow(2, "Light", times.light / 60.0, lightPct),
        StageSummaryRow(1, "Deep", times.deep / 60.0, deepPct),
    )
}

/**
 * The capture's line chart: thin ink polyline over a dashed mean baseline, mean pinned at
 * the left axis end on the baseline (the dashes start past the pin so they never strike
 * through the digits), max/min pinned at the right axis ends in label gray, and a 12-hour
 * time axis under. Gap windows break the line — nothing is interpolated across missing
 * data.
 */
@Composable
fun SignalChart(
    series: SignalSeries,
    modifier: Modifier = Modifier,
    height: Dp = 120.dp,
) {
    val colors = Obs.colors
    val runs = remember(series) { splitRunsByGaps(series.points, series.gaps) }
    val stats = remember(series) { signalStats(series) }
    val domain = remember(series) { signalXDomain(series) }
    Column(modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(height)) {
            val plotH = constraints.maxHeight.toFloat()
            Canvas(Modifier.fillMaxSize()) {
                if (runs.isEmpty() && stats == null) return@Canvas
                val pad = 0.12f
                val inset = 2f
                val (xLo, xHi) = domain
                val vLo = stats?.min ?: 0.0
                val vHi = max(stats?.max ?: 1.0, vLo + 1e-9)
                fun X(p: SignalPoint) =
                    inset + (((p.minute - xLo) / (xHi - xLo)) * (size.width - 2 * inset)).toFloat()
                fun Y(v: Double) =
                    pad * size.height + (1f - ((v - vLo) / (vHi - vLo)).toFloat()) * ((1f - 2 * pad) * size.height)
                stats?.let { st ->
                    val y = Y(st.mean)
                    // Start the dashes past the mean pin: it sits TopStart with 4dp of
                    // padding, and a 4-5 char 9.sp label reaches ~27dp at font scale 1
                    // (~35dp at the common 130% accessibility scale) — 36dp clears it so
                    // the baseline never strikes through the digits.
                    val dashStart = 36.dp.toPx()
                    drawLine(
                        colors.muted.copy(alpha = 0.7f),
                        Offset(dashStart, y),
                        Offset(size.width - inset, y),
                        strokeWidth = 0.8f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 4f)),
                    )
                }
                for (run in runs) {
                    val path = Path()
                    run.forEachIndexed { k, p ->
                        if (k == 0) path.moveTo(X(p), Y(p.value)) else path.lineTo(X(p), Y(p.value))
                    }
                    drawPath(path, colors.ink, style = Stroke(1.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            if (stats != null) {
                val pinStyle = Modifier.padding(horizontal = 4.dp)
                Text(
                    formatPin(stats.max),
                    modifier = Modifier.align(Alignment.TopEnd).then(pinStyle),
                    fontFamily = Obs.prose, fontSize = 9.sp, color = colors.muted,
                )
                Text(
                    formatPin(stats.min),
                    modifier = Modifier.align(Alignment.BottomEnd).then(pinStyle),
                    fontFamily = Obs.prose, fontSize = 9.sp, color = colors.muted,
                )
                Text(
                    formatPin(stats.mean),
                    modifier = Modifier.align(Alignment.TopStart).padding(horizontal = 4.dp)
                        .offset {
                            IntOffset(0, (meanLabelYFrac(stats) * plotH).roundToInt().coerceIn(0, plotH.roundToInt()))
                        },
                    fontFamily = Obs.prose, fontSize = 9.sp, color = colors.muted,
                )
            }
        }
        TimeAxis(axisLabels(domain.first.roundToInt(), domain.second.roundToInt()), Modifier.fillMaxWidth())
    }
}

/**
 * The capture's stage rows: colored mini-bar (width proportional to the largest stage's
 * share), ink label, duration, percent. Fed by plain values — [stageSummaryRows] maps the
 * core's staging totals into this shape.
 */
@Composable
fun StageSummaryBars(rows: List<StageSummaryRow>, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    if (rows.isEmpty()) return
    val maxShare = rows.maxOf { max(it.percent ?: 0.0, 0.0) }.let { if (it > 0) it else 1.0 }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        for (row in rows) {
            val frac = ((row.percent ?: 0.0) / maxShare).toFloat().coerceIn(0f, 1f)
            val barWidth = 120.dp * frac
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Spacer(
                    Modifier
                        .width(if (barWidth > 3.dp) barWidth else 3.dp)
                        .height(6.dp)
                        .background(colors.stage(row.stage), RoundedCornerShape(3.dp)),
                )
                Text(row.label, fontFamily = Obs.prose, fontSize = 13.sp, color = colors.ink)
                formatDurationHm(row.minutes)?.let {
                    Text(it, fontFamily = Obs.prose, fontSize = 12.sp, color = colors.ink2)
                }
                formatPercent(row.percent)?.let {
                    Text(it, fontFamily = Obs.prose, fontSize = 11.sp, color = colors.muted)
                }
            }
        }
    }
}

/**
 * The capture's "Why the gaps?" treatment (ticket 34): renders NOTHING when the series
 * has no real gaps; where gaps exist a small circled-exclamation icon in the attention
 * gold sits right-aligned where the pill used to be, and tapping it toggles the inline
 * explanation panel whose copy comes from the pure [gapExplanationText] helper, so the
 * report never owns the sentence.
 */
@Composable
fun GapExplanationPill(gaps: List<SignalGap>, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    if (gaps.filter { it.endMinute > it.startMinute }.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            // Ticket 34: icon-only affordance — circled exclamation, coach gold, tap
            // opens the same explanation. 6dp padding keeps the hit target thumb-sized.
            Box(Modifier.clickable { open = !open }.padding(6.dp)) {
                Image(
                    painterResource(R.drawable.ic_alert), "gaps in data",
                    Modifier.size(20.dp),
                    colorFilter = ColorFilter.tint(colors.coach),
                )
            }
        }
        if (open) {
            Text(
                gapExplanationText(gaps),
                modifier = Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .background(colors.quiet, RoundedCornerShape(16.dp))
                    .padding(12.dp),
                fontFamily = Obs.prose, fontSize = 12.sp, color = colors.ink2,
            )
        }
    }
}

/**
 * 12-hour time axis under a chart: window edges with minutes ("10:10 PM"), hour ticks
 * without ("12 AM"), label gray. Cells are weighted by the gap between labels so the
 * text lands on its tick without measuring anything.
 */
@Composable
internal fun TimeAxis(labels: List<AxisLabel>, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    if (labels.isEmpty()) return
    Row(modifier.height(16.dp)) {
        labels.forEachIndexed { i, l ->
            if (i > 0) Spacer(Modifier.weight((l.minute - labels[i - 1].minute).toFloat() / 2f))
            Text(
                if (l.edge) formatClock12(l.minute) else formatHourTick12(l.minute),
                fontFamily = Obs.prose, fontSize = 9.sp, color = colors.muted,
                fontWeight = FontWeight.Normal,
            )
            if (i < labels.size - 1) Spacer(Modifier.weight((labels[i + 1].minute - l.minute).toFloat() / 2f))
        }
    }
}
