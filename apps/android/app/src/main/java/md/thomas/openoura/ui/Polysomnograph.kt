package md.thomas.openoura.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import md.thomas.openoura.R
import md.thomas.openoura.data.NightRow
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// The polysomnograph: hypnogram + aligned signal lanes + a scrubber. Port of the
// `Polysomnograph` / `HypnoCanvas` / `SignalCanvas` views in apps/ios/OuraApp/Reports.swift.
//
// One deliberate divergence, already noted in docs/clients.md: the web has a hover
// crosshair, while touch clients use a drag scrubber. Same idea, adapted to the input.

private val GUTTER_W = 76.dp
private val HYP_H = 84.dp
private val LANE_H = 44.dp
// 8dp of tick marks + the 12-hour label row under them (capture 1000029898).
private val AXIS_H = 26.dp

/**
 * Ticket 41: a time-true lane's drawing data. `points` are the lane's samples on the night
 * window's plot-fraction axis (0 = window start, 1 = window end); `runs` are the plotted
 * segments — `points` split at the lane's real gaps by the standalone charts' break
 * mechanism, so the line breaks exactly where the gap icon says data is missing.
 */
private class TimedSignal(val points: List<SignalPoint>, val runs: List<List<SignalPoint>>)
private class SignalLane(val v: List<Double>, val color: Color, val dp: Int, val span: List<Double>, val timed: TimedSignal? = null)
private class Lane(val label: String, val unit: String, val signal: SignalLane?, val stages: List<Int>?)

@Composable
fun Polysomnograph(night: NightRow, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    val lanes = remember(night) { buildLanes(night, colors.chart) }
    if (lanes.isEmpty()) return

    val win = remember(night) { nightWindow(night) }
    var cursorF by remember { mutableStateOf<Float?>(null) }

    val totalH = lanes.fold(0.dp) { acc, l -> acc + if (l.stages != null) HYP_H else LANE_H } + AXIS_H
    val density = LocalDensity.current
    var plotWidthPx by remember { mutableFloatStateOf(1f) }
    val bubbleHalfWidthPx = with(density) { 18.dp.toPx() }

    // Ticket 34 follow-up: the section's gap union — every lane's real gaps (time-true
    // series_t lanes + the hypnogram's unclassified epochs), merged onto one axis.
    // Ticket 38 overlays the alert at the plot's top-right; hidden when the night is clean.
    val gaps = remember(night) { overnightGaps(night, win) }
    // Ticket 42: the popup gains a coverage line — when the ring actually sampled signals —
    // so the interior-only gap numbers read as bounded by that window. Null without series_t.
    val coverageLabel = remember(night) {
        val cov = signalCoverageWindow(night)
        val anchor = night.startUnix?.let { it / 60.0 }
        if (cov != null && anchor != null) {
            "${unixMinuteClockLabel(cov.first, anchor, win)} – ${unixMinuteClockLabel(cov.second, anchor, win)}"
        } else {
            null
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(totalH)
            .onSizeChanged { plotWidthPx = max(1f, it.width - with(density) { GUTTER_W.toPx() }) }
            .pointerInput(lanes.size) {
                val gutterPx = with(density) { GUTTER_W.toPx() }
                val plotPx = max(1f, size.width - gutterPx)
                // Horizontal-only: the cursor is purely a time scrubber, and a vertical
                // swipe starting on the plot must scroll the page, not move the cursor.
                detectHorizontalDragGestures(
                    onDragStart = { pos ->
                        cursorF = ((pos.x - gutterPx) / plotPx).coerceIn(0f, 1f)
                    },
                    onHorizontalDrag = { change, _ ->
                        cursorF = ((change.position.x - gutterPx) / plotPx).coerceIn(0f, 1f)
                    },
                    onDragEnd = { cursorF = null },
                    onDragCancel = { cursorF = null },
                )
            }
    ) {
        Column(Modifier.fillMaxSize()) {
            lanes.forEachIndexed { i, lane ->
                LaneRow(lane, cursorF)
                if (i < lanes.size - 1) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .background(colors.rule.copy(alpha = 0.25f))
                    )
                }
            }
            AxisRow(win)
        }

        cursorF?.let { f ->
            // The scrubber overlay sits above the lanes, inset past the label gutter so
            // its x maps 1:1 onto the plot area the lanes draw into.
            Box(Modifier.padding(start = GUTTER_W).fillMaxSize()) {
                Canvas(Modifier.fillMaxSize()) {
                    val x = size.width * f
                    val h = size.height - with(density) { AXIS_H.toPx() }
                    drawLine(colors.ink.copy(alpha = 0.85f), Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                }
                Text(
                    text = clockAt(win, f.toDouble()),
                    modifier = Modifier
                        .offset {
                            // centre the bubble on the cursor, clamped inside the plot
                            val half = bubbleHalfWidthPx
                            IntOffset(
                                ((plotWidthPx * f) - half).toInt().coerceIn(0, (plotWidthPx - half * 2).toInt().coerceAtLeast(0)),
                                0,
                            )
                        }
                        .background(colors.ink, RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    fontFamily = Obs.prose,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.paper,
                )
            }
        }

        // Ticket 38: the gap alert overlays the plot's top-right corner — drawn ON TOP of
        // the lanes so the plot never reflows when gaps exist. Tap opens a floating popup.
        if (gaps.isNotEmpty()) {
            GapAlertOverlay(gaps, coverageLabel)
        }
    }
}

/**
 * Ticket 38: the gap alert — a circled-exclamation icon overlaid at the plot's top-right
 * corner (drawn on top of the lanes, so the plot never reflows when gaps exist), tinted
 * coach gold. Tapping it opens a floating popup card with the existing [gapExplanationText];
 * tap outside or Close to dismiss. The caller gates on gaps being non-empty, so this never
 * renders on a clean night. `coverage` (ticket 42) is the pre-formatted "sampled X – Y" line,
 * null when there's no series_t.
 */
@Composable
private fun BoxScope.GapAlertOverlay(gaps: List<SignalGap>, coverage: String? = null) {
    val colors = Obs.colors
    var open by remember { mutableStateOf(false) }
    Box(
        Modifier.align(Alignment.TopEnd).clickable { open = true }.padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(R.drawable.ic_alert), "gaps in data",
            Modifier.size(20.dp),
            colorFilter = ColorFilter.tint(colors.coach),
        )
    }
    if (open) {
        // The house card grammar (DetailsInfoDialog): surface fill, 16dp radius, ~86% of
        // the screen width, the existing explanation copy, and a Close affordance; tapping
        // outside dismisses via onDismissRequest. The popup floats — the page never reflows.
        Dialog(onDismissRequest = { open = false }) {
            Column(
                Modifier.fillMaxWidth(0.86f)
                    .background(colors.surface, RoundedCornerShape(16.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(gapExplanationText(gaps, coverage), fontFamily = Obs.prose, fontSize = 12.sp, color = colors.ink2)
                Text(
                    "Close",
                    modifier = Modifier.clickable { open = false }.padding(vertical = 6.dp),
                    fontFamily = Obs.ui,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.ink,
                )
            }
        }
    }
}

// ── ticket 34 follow-up: real gaps for the section affordance — pure, unit-tested ──

/** The core buckets each time-true lane into this many equal-time buckets (SERIES_MAX). */
private const val TIMED_BUCKETS = 240

/**
 * The real gaps in one time-true lane: `[unix_s, value]` points from `series_t`. The core
 * buckets them into [TIMED_BUCKETS] equal-time buckets, so a stretch with no samples shows
 * up as an interval wider than the bucket. Consecutive points further apart than
 * [gapFactor] × bucketSeconds are a gap; the window spans the two samples. Pure.
 *
 * Interior-only (ticket 42): a lane's gaps are holes BETWEEN its first and last real sample.
 * Head/tail stretches (before the first / after the last sample) hold no samples, so they are
 * coverage, not gaps — the windows are clamped to the lane's sample range.
 *
 * The SignalGap coordinates here are epoch-minutes (unix/60), not minutes-from-midnight:
 * the affordance only reads durations and counts, and unix differences never wrap across
 * midnight the way clock minutes do.
 */
internal fun timedLaneGaps(points: List<List<Double>>, bucketSeconds: Double, gapFactor: Double = 1.5): List<SignalGap> {
    if (points.size < 2 || bucketSeconds <= 0.0) return emptyList()
    val threshold = bucketSeconds * gapFactor
    // Interior-only clamp: windows already span consecutive samples, so for the time-ordered
    // series_t the core emits this is a no-op; it makes the invariant explicit and guards
    // partial/unsorted input so a head/tail stretch can never count as a gap.
    val lo = points.firstOrNull()?.firstOrNull()?.let { it / 60.0 } ?: return emptyList()
    val hi = points.lastOrNull()?.firstOrNull()?.let { it / 60.0 } ?: return emptyList()
    val out = ArrayList<SignalGap>()
    for (i in 1 until points.size) {
        val prev = points[i - 1].firstOrNull() ?: continue
        val cur = points[i].firstOrNull() ?: continue
        if (cur - prev > threshold) {
            val s = max(prev / 60.0, lo)
            val e = min(cur / 60.0, hi)
            if (e > s) out.add(SignalGap(s, e))
        }
    }
    return out
}

/**
 * The hypnogram's gap source: runs of unclassified epochs (stage codes outside 1..4) —
 * the same epochs HypnoCanvas leaves empty and breaks. Epochs are 30 s, so a run from
 * epoch i to epoch j-1 is the window [base + i·0.5, base + j·0.5], where base is the
 * night's start on the lanes' unix-minute axis (start_unix/60) — ticket 34 follow-up 3
 * puts the hypnogram on the same axis the time-true lanes use so the merge is meaningful.
 * The stage origin is approximated by start_unix, so a ±1 min rounding nicety is fine.
 *
 * Interior-only (ticket 42): only runs STRICTLY BETWEEN classified epochs count as gaps. A
 * leading run (before the first classified epoch) or a trailing run (after the last) is
 * coverage — the ring hadn't started or had stopped staging — not a hole inside the recorded
 * window. Pure.
 */
internal fun hypnogramGaps(stages: List<Int>, startUnixMinute: Double): List<SignalGap> {
    val firstClassified = stages.indexOfFirst { it in 1..4 }
    if (firstClassified < 0) return emptyList() // nothing classified at all
    val out = ArrayList<SignalGap>()
    var runStart = -1
    for (i in stages.indices) {
        val unclassified = stages[i] !in 1..4
        if (unclassified && runStart < 0) runStart = i
        if (!unclassified && runStart >= 0) {
            // The run ended on a classified epoch at i; it is interior iff a classified epoch
            // precedes it (runStart > firstClassified), so it sits between two classified runs.
            if (runStart > firstClassified) {
                out.add(SignalGap(startUnixMinute + runStart * 0.5, startUnixMinute + i * 0.5))
            }
            runStart = -1
        }
    }
    // A trailing run (runStart >= 0 at the end) has no classified epoch after it, so it is
    // coverage and is never emitted.
    return out
}

/**
 * The overnight-signals section's gaps (ticket 34 follow-up): the union of every lane's
 * real gaps — the time-true `series_t` lanes (bucketed at [TIMED_BUCKETS] over the night)
 * plus the hypnogram's unclassified epochs. ONE affordance for the whole section: a
 * per-lane icon would fight the polysomnograph's 76dp gutter and scrubber overlay.
 */
internal fun overnightGaps(night: NightRow, win: NightWindow): List<SignalGap> {
    val out = ArrayList<SignalGap>()
    val bucketSeconds = win.span * 60.0 / TIMED_BUCKETS
    night.seriesT?.let { t ->
        out += timedLaneGaps(t.hr, bucketSeconds)
        out += timedLaneGaps(t.hrv, bucketSeconds)
        out += timedLaneGaps(t.spo2, bucketSeconds)
        out += timedLaneGaps(t.temp, bucketSeconds)
        out += timedLaneGaps(t.motion, bucketSeconds)
    }
    // Ticket 34 follow-up 3: put the hypnogram's epochs on the lanes' unix-minute axis
    // (start_unix/60 + epoch offset) so mergeGapWindows is meaningful across both. Without
    // start_unix there is no anchor, so the hypnogram stays off-axis and is left out.
    val startUnixMinute = night.startUnix?.let { it / 60.0 }
    if (startUnixMinute != null) {
        night.reportStages()?.let { out += hypnogramGaps(it, startUnixMinute) }
    }
    // Safety clamp: the union can never exceed the night's own span [start_unix, end_unix].
    val hi = night.endUnix?.let { it / 60.0 }
    val bounded = if (startUnixMinute != null && hi != null) {
        out.mapNotNull { g ->
            val s = max(g.startMinute, startUnixMinute)
            val e = min(g.endMinute, hi)
            if (e > s) SignalGap(s, e) else null
        }
    } else {
        out
    }
    return mergeGapWindows(bounded)
}

/**
 * The overnight section's signal coverage window, in unix minutes: from the earliest first
 * sample to the latest last sample across the time-true lanes. This is when the ring actually
 * recorded signals — the window the interior gaps live inside (ticket 42), so the popup can
 * say "sampled X – Y" and keep its gap numbers bounded by that window. Null when there's no
 * `series_t` (older core) or no samples, so the caller skips the coverage line. Pure.
 */
internal fun signalCoverageWindow(night: NightRow): Pair<Double, Double>? {
    val t = night.seriesT ?: return null
    var lo: Double? = null
    var hi: Double? = null
    for (lane in listOf(t.hr, t.hrv, t.spo2, t.temp, t.motion)) {
        val times = lane.mapNotNull { it.firstOrNull() }
        if (times.isEmpty()) continue
        val f = times.min() / 60.0
        val l = times.max() / 60.0
        if (lo == null || f < lo) lo = f
        if (hi == null || l > hi) hi = l
    }
    if (lo == null || hi == null) return null
    return lo to hi
}

/**
 * Coalesce overlapping or adjacent gap windows (ticket 34 follow-up 2). The section copy
 * sums count/total/longest over this list, so without coalescing a minute missing from
 * several lanes counts several times — the reported "24h42m of a 10h night". Sort by start,
 * then fold: a window starting at or before the running window's end widens it instead of
 * starting a new one. Pure — unit-tested.
 */
internal fun mergeGapWindows(gaps: List<SignalGap>): List<SignalGap> {
    if (gaps.size < 2) return gaps
    val sorted = gaps.sortedBy { it.startMinute }
    val out = ArrayList<SignalGap>()
    var cur = sorted.first()
    for (g in sorted.drop(1)) {
        if (g.startMinute <= cur.endMinute) {
            cur = SignalGap(cur.startMinute, max(cur.endMinute, g.endMinute))
        } else {
            out.add(cur)
            cur = g
        }
    }
    out.add(cur)
    return out
}

// ── ticket 41: time-true lane drawing — pure, unit-tested ──

/**
 * Map one time-true lane's `[unix_s, value]` points onto the night window's plot axis —
 * the same fraction the scrubber and the time axis use (0 = window start, 1 = window end):
 * `minute = (unix_s/60 - anchorUnixMinute) / spanMinutes`. The anchor is the night's start
 * on the unix-minute axis (`start_unix/60`), so a point's fraction lines up with the gap
 * windows and the clock bubble. Pure.
 */
internal fun timedLanePoints(points: List<List<Double>>, anchorUnixMinute: Double, spanMinutes: Double): List<SignalPoint> {
    if (spanMinutes <= 0.0) return emptyList()
    val out = ArrayList<SignalPoint>(points.size)
    for (p in points) {
        val unix = p.firstOrNull() ?: continue
        val value = p.getOrNull(1) ?: continue
        out.add(SignalPoint((unix / 60.0 - anchorUnixMinute) / spanMinutes, value))
    }
    return out
}

/**
 * The lane's gap windows ([timedLaneGaps] epoch-minutes) onto the same plot-fraction axis
 * as [timedLanePoints], so the split and the points share one axis. Pure.
 */
internal fun timedGapFractions(gaps: List<SignalGap>, anchorUnixMinute: Double, spanMinutes: Double): List<SignalGap> {
    if (spanMinutes <= 0.0) return emptyList()
    return gaps.map {
        SignalGap((it.startMinute - anchorUnixMinute) / spanMinutes, (it.endMinute - anchorUnixMinute) / spanMinutes)
    }
}

/**
 * The plotted runs of a time-true lane: the standalone charts' break mechanism
 * ([splitRunsByGaps], ticket 8 grammar) over the lane's time-true points and its
 * [timedLaneGaps] windows, mapped onto the plot axis. The SAME windows feed the section's
 * gap icon ([overnightGaps]), so the icon's gaps and the line's breaks can never disagree —
 * single source of truth. Pure.
 */
internal fun timedLaneRuns(points: List<List<Double>>, gaps: List<SignalGap>, anchorUnixMinute: Double, spanMinutes: Double): List<List<SignalPoint>> {
    val pts = timedLanePoints(points, anchorUnixMinute, spanMinutes)
    if (pts.isEmpty()) return emptyList()
    return splitRunsByGaps(pts, timedGapFractions(gaps, anchorUnixMinute, spanMinutes))
}

@Composable
private fun LaneRow(lane: Lane, cursorF: Float?) {
    val colors = Obs.colors
    val h = if (lane.stages != null) HYP_H else LANE_H
    Row(Modifier.fillMaxWidth().height(h)) {
        Column(Modifier.width(GUTTER_W)) {
            // Quiet gutter: the capture's lane labels sit back from the plot, so the
            // label drops to muted and the value to secondary ink.
            Text(lane.label, fontFamily = Obs.prose, fontSize = 10.sp, color = colors.muted)
            Text(
                gutterValue(lane, cursorF),
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.ink2,
            )
        }
        Box(Modifier.weight(1f).height(h)) {
            when {
                lane.stages != null -> HypnoCanvas(lane.stages, colors)
                lane.signal != null -> SignalCanvas(lane.signal, colors.rule)
            }
        }
    }
}

/** Tick marks plus the capture's 12-hour label row ("10:10 PM … 8:46 AM") in label gray. */
@Composable
private fun AxisRow(win: NightWindow) {
    val colors = Obs.colors
    Column(Modifier.fillMaxWidth().height(AXIS_H)) {
        Row(Modifier.fillMaxWidth().height(8.dp)) {
            Box(Modifier.width(GUTTER_W))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val ticks = hourTicks(win)
                Canvas(Modifier.fillMaxSize()) {
                    for (t in ticks) {
                        val x = size.width * ((t - win.a).toFloat() / win.span)
                        drawLine(
                            colors.rule.copy(alpha = 0.5f),
                            Offset(x, 0f),
                            Offset(x, size.height),
                            strokeWidth = 0.5f,
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().weight(1f)) {
            Box(Modifier.width(GUTTER_W))
            TimeAxis(axisLabels(win.a, win.b), Modifier.weight(1f))
        }
    }
}

/**
 * Stepped clinical hypnogram: y = stage level (Awake top → Deep bottom), each run filled
 * as a block inside its stage band — the capture's blocky read — with a thin vertical
 * connector so transitions still step. Unclassified epochs (code outside 1..4) leave the
 * band empty and break the connector, so gaps read as breaks, not fill.
 */
@Composable
private fun HypnoCanvas(stages: List<Int>, colors: ObsColors) {
    Canvas(Modifier.fillMaxSize()) {
        val n = stages.size
        if (n <= 1) return@Canvas
        val padT = size.height * 0.08f
        val plotH = size.height - 2 * padT
        fun lvl(c: Int) = when (c) { 1 -> 3f; 2 -> 2f; 3 -> 1f; else -> 0f }
        fun yOf(l: Float) = padT + l / 3f * plotH
        fun xOf(i: Int) = size.width * i / (n - 1).toFloat()
        val bandH = plotH / 3f

        for (l in 0..3) {
            val y = yOf(l.toFloat())
            drawLine(colors.rule.copy(alpha = 0.25f), Offset(0f, y), Offset(size.width, y), strokeWidth = 0.5f)
        }

        var i = 0
        var prev: Pair<Float, Color>? = null
        while (i < n) {
            val code = stages[i]
            var j = i
            while (j < n && stages[j] == code) j++
            if (code !in 1..4) {
                prev = null
                i = j
                continue
            }
            val x1 = xOf(i)
            val x2 = xOf(min(j, n - 1))
            val y = yOf(lvl(code))
            val c = colors.stage(code)
            prev?.let { (py, pc) ->
                drawLine(pc.copy(alpha = 0.85f), Offset(x1, py), Offset(x1, y), strokeWidth = 1f)
            }
            val top = (y - bandH * 0.45f).coerceAtLeast(0f)
            val bottom = (y + bandH * 0.45f).coerceAtMost(size.height)
            drawRect(c.copy(alpha = 0.92f), topLeft = Offset(x1, top), size = Size(x2 - x1 + 0.5f, bottom - top))
            prev = y to c
            i = j
        }
    }
}

/**
 * The capture's hypnogram legend: dot + label, Awake → Deep sleep, dots in the stage
 * tokens (after ticket 1 those are the blues family plus warm-white awake). Public so the
 * sleep report can drop its private bar-style legend; the report owns placement.
 */
@Composable
fun SleepStageLegend(modifier: Modifier = Modifier) {
    val colors = Obs.colors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        for ((code, name) in listOf(4 to "Awake", 3 to "REM", 2 to "Light", 1 to "Deep sleep")) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(7.dp).background(colors.stage(code), CircleShape))
                Text(name, fontFamily = Obs.prose, fontSize = 11.sp, color = colors.muted)
            }
        }
    }
}

/** Auto-scaled polyline + faint fill + dashed mean for one signal lane. */
@Composable
private fun SignalCanvas(s: SignalLane, ruleColor: Color) {
    Canvas(Modifier.fillMaxSize()) {
        val v = s.v
        if (v.size <= 1) return@Canvas
        val lo = v.min()
        val hi = v.max()
        val rng = max(hi - lo, 1e-6)
        val pad = 5f
        fun yOf(value: Double) = pad + (1f - ((value - lo) / rng).toFloat()) * (size.height - 2 * pad)
        val timed = s.timed
        if (timed != null) {
            // Ticket 41: time-true drawing — each run is a polyline at its real x positions,
            // so the line breaks at the lane's real gaps instead of inventing values.
            fun xOf(p: SignalPoint) = (size.width * p.minute.toFloat()).coerceIn(0f, size.width)
            val lines = ArrayList<Path>()
            for (run in timed.runs) {
                if (run.size < 2) continue
                val line = Path().apply {
                    moveTo(xOf(run[0]), yOf(run[0].value))
                    for (i in 1 until run.size) lineTo(xOf(run[i]), yOf(run[i].value))
                }
                val area = Path().apply {
                    addPath(line)
                    lineTo(xOf(run.last()), size.height)
                    lineTo(xOf(run[0]), size.height)
                    close()
                }
                drawPath(area, s.color.copy(alpha = 0.10f))
                lines.add(line)
            }
            val mean = v.sum() / v.size
            val my = yOf(mean)
            val x0 = (size.width * s.span[0].toFloat()).coerceIn(0f, size.width)
            val x1 = (size.width * s.span[1].toFloat()).coerceIn(0f, size.width)
            drawLine(
                s.color.copy(alpha = 0.4f),
                Offset(x0, my),
                Offset(x1, my),
                strokeWidth = 0.6f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 3f)),
            )
            for (line in lines) drawPath(line, s.color, style = Stroke(1.3f))
        } else {
            // Flat fallback (unchanged): evenly-spread index mapping.
            fun pt(i: Int) = Offset(
                (size.width * (s.span[0] + (s.span[1] - s.span[0]) * i / (v.size - 1).toDouble())).toFloat(),
                yOf(v[i]),
            )
            val line = Path().apply {
                moveTo(pt(0).x, pt(0).y)
                for (i in 1 until v.size) lineTo(pt(i).x, pt(i).y)
            }
            val x0 = (size.width * s.span[0]).toFloat()
            val x1 = (size.width * s.span[1]).toFloat()
            val area = Path().apply {
                addPath(line)
                lineTo(x1, size.height)
                lineTo(x0, size.height)
                close()
            }
            drawPath(area, s.color.copy(alpha = 0.10f))

            val mean = v.sum() / v.size
            val my = pad + (1f - ((mean - lo) / rng).toFloat()) * (size.height - 2 * pad)
            drawLine(
                s.color.copy(alpha = 0.4f),
                Offset(x0, my),
                Offset(x1, my),
                strokeWidth = 0.6f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 3f)),
            )
            drawPath(line, s.color, style = Stroke(1.3f))
        }
    }
}

private fun buildLanes(night: NightRow, chart: Color): List<Lane> {
    val out = ArrayList<Lane>()
    night.reportStages()?.let {
        out.add(Lane("Hypnogram", "", null, it))
    }
    // Ticket 41: the time-true lanes draw from series_t on the night window's minute axis
    // — the same axis the gap windows use — and break at the lane's real gaps. The anchor
    // (start_unix/60) places them; the per-lane gaps come from the SAME timedLaneGaps the
    // section's gap icon reports, so the icon and the visuals can't disagree.
    val win = nightWindow(night)
    val t = night.seriesT
    val anchor = night.startUnix?.let { it / 60.0 }
    val spanMin = win.span.toDouble()
    val bucketSeconds = win.span * 60.0 / TIMED_BUCKETS
    fun sig(label: String, unit: String, v: List<Double>?, dp: Int = 0, span: List<Double>? = null, timedPts: List<List<Double>>? = null) {
        // Time-true path: series_t present for this lane and an anchor to place it. A run
        // of at least two points is required to draw a line; otherwise fall through to flat.
        if (anchor != null && timedPts != null && timedPts.size > 1) {
            val gaps = timedLaneGaps(timedPts, bucketSeconds)
            val pts = timedLanePoints(timedPts, anchor, spanMin)
            val runs = timedLaneRuns(timedPts, gaps, anchor, spanMin)
            if (runs.any { it.size >= 2 }) {
                val f0 = pts.minOf { it.minute }
                val f1 = pts.maxOf { it.minute }
                out.add(Lane(label, unit, SignalLane(pts.map { it.value }, chart, dp, listOf(f0, f1), TimedSignal(pts, runs)), null))
                return
            }
        }
        // Flat fallback (ticket 41): no series_t (older core) or nothing drawable from it —
        // the current evenly-spread rendering; never blank a lane.
        if (v == null || v.size <= 1) return
        // `temp_span` records the actual coverage inside an extended sleep window, so we
        // leave a visible gap after the last trustworthy sample rather than stretching the
        // series across the whole night. See docs/clients.md.
        val coverage = span?.takeIf { it.size == 2 } ?: listOf(0.0, 1.0)
        out.add(Lane(label, unit, SignalLane(v, chart, dp, coverage, null), null))
    }
    val s = night.series
    sig("Heart rate", "bpm", s?.hr, timedPts = t?.hr)
    sig("HRV", "ms", s?.hrv, timedPts = t?.hrv)
    sig("Blood O₂", "%", s?.spo2, timedPts = t?.spo2)
    sig("Skin temp", "°C", s?.temp, dp = 1, span = s?.tempSpan, timedPts = t?.temp)
    sig("Motion", "s", s?.motion, timedPts = t?.motion)
    return out
}

private fun gutterValue(lane: Lane, cursorF: Float?): String {
    lane.stages?.let { st ->
        val f = cursorF ?: return ""
        val code = st[(f * (st.size - 1)).toInt().coerceIn(0, st.size - 1)]
        return stageName(code)
    }
    val s = lane.signal ?: return ""
    fun format(x: Double) = if (s.dp > 0) "%.${s.dp}f".format(x) else "${x.roundToInt()}"
    if (cursorF != null) {
        val f = cursorF.toDouble()
        if (f < s.span[0] || f > s.span[1]) return "—"
        val timed = s.timed
        if (timed != null) {
            // Ticket 41: the nearest time-true sample to the cursor's position.
            val v = timed.points.minByOrNull { abs(it.minute - f) }?.value ?: return "—"
            return "${format(v)} ${lane.unit}"
        }
        val local = (f - s.span[0]) / max(1e-9, s.span[1] - s.span[0])
        val v = s.v[(local * (s.v.size - 1)).toInt().coerceIn(0, s.v.size - 1)]
        return "${format(v)} ${lane.unit}"
    }
    return "${format(s.v.sum() / s.v.size)} ${lane.unit}"
}

// ── time helpers (ports of the private helpers in Reports.swift) ─────────────

internal class NightWindow(val a: Int, val b: Int, val span: Int)

internal fun hm2min(s: String?): Int {
    val p = (s ?: "0:0").split(":").map { it.toIntOrNull() ?: 0 }
    return (p.firstOrNull() ?: 0) * 60 + (if (p.size > 1) p[1] else 0)
}

internal fun nightWindow(n: NightRow): NightWindow {
    val a = hm2min(n.start)
    var b = hm2min(n.end)
    if (b <= a) b += 1440
    return NightWindow(a, b, max(1, b - a))
}

internal fun clockAt(win: NightWindow, f: Double): String {
    val t = (win.a + (win.span * f).roundToInt()) % 1440
    return "%02d:%02d".format(t / 60, t % 60)
}

/**
 * The night window's 12-hour clock label for a unix-minute timestamp (ticket 42's coverage
 * line). The anchor (`start_unix/60`) maps the night's start onto the unix-minute axis, so a
 * sample's clock minute is `win.a + (unixMinute - anchor)`; [formatClock12] handles the wrap.
 * Pure.
 */
internal fun unixMinuteClockLabel(unixMinute: Double, anchorUnixMinute: Double, win: NightWindow): String {
    val minuteOfDay = (win.a + (unixMinute - anchorUnixMinute)).roundToInt()
    return formatClock12(minuteOfDay)
}

internal fun hourTicks(win: NightWindow): List<Int> {
    var t = ((win.a + 59) / 60) * 60
    val out = ArrayList<Int>()
    while (t <= win.b) {
        out.add(t)
        t += 60
    }
    return out
}

internal fun stageName(c: Int): String = when (c) {
    1 -> "Deep"
    2 -> "Light"
    3 -> "REM"
    4 -> "Awake"
    else -> "Unscored"
}
