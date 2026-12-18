package md.thomas.openoura.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import md.thomas.openoura.R
import md.thomas.openoura.data.BreathDisturbance
import md.thomas.openoura.data.IdealBedtime
import md.thomas.openoura.data.NightRow
import md.thomas.openoura.data.ScoreContributors
import md.thomas.openoura.data.Sleep
import md.thomas.openoura.data.SleepCoaching
import md.thomas.openoura.data.SleepHealth
import md.thomas.openoura.data.SleepRegularity
import md.thomas.openoura.data.breathDotFractions
import md.thomas.openoura.data.breathHeadline
import md.thomas.openoura.data.Summary
import md.thomas.openoura.data.WakingActivityTimeline
import md.thomas.openoura.data.clockLabel
import md.thomas.openoura.data.interpretationHeadline
import md.thomas.openoura.data.interpretationLead
import md.thomas.openoura.data.interpretationLongForm
import md.thomas.openoura.data.wakingActivityTimeline
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

// Full-page, research-grade sleep & activity reports — the Android counterpart to
// apps/ios/OuraApp/Reports.swift and the web dashboard's `sleepReport`/`activityReport`.


/** A big sans datum with a tiny uppercase caption — the readout atom. */
@Composable
fun Readout(value: String, caption: String, accent: Color = Obs.colors.ink, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(value, fontFamily = Obs.ui, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = accent)
        Text(
            caption.uppercase(),
            fontFamily = Obs.ui,
            fontSize = 9.sp,
            letterSpacing = 1.2.sp,
            color = Obs.colors.ink2,
        )
    }
}

@Composable
private fun ReadoutRow(items: List<Pair<String, String>>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((value, caption) in items) {
            Readout(value, caption, modifier = Modifier.weight(1f))
        }
    }
}

/** Sleep ⇄ Activity, the two halves of one day. Port of `DayReportView`. */
@Composable
fun DayReportScreen(
    s: Summary,
    day: String,
    startOnSleep: Boolean,
    onBack: () -> Unit,
    onOpenDebt: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = Obs.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Ticket 35: the report's MODE follows the route — startOnSleep is the single source
    // of truth (the old internal flag was keyed on the day alone, which broke same-day
    // bottom-nav Sleep↔Activity switching).
    // Ticket 37: the pager runs OLDEST→NEWEST (s.days.reversed()) so swipe-left (pager
    // advances) lands on the NEXT/newer day and swipe-right on the PREVIOUS/older day —
    // the user's explicit correction. The day tabs below animate between pages.
    val days = s.days
    val pages = days.reversed()
    val pagerState = rememberPagerState(
        initialPage = dayPageIndex(days, day).coerceAtLeast(0),
    ) { pages.size }
    val currentDay = pages.getOrNull(pagerState.currentPage) ?: day

    Column(modifier.fillMaxSize().background(colors.paper)) {
        // Top bar: back arrow, centered page title, share — the capture's minimal header.
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.align(Alignment.CenterStart).clickable(onClick = onBack).padding(8.dp),
            ) {
                // Ticket 26: majesticons arrow-left-line vector replaces the drawn arrow.
                Image(
                    painterResource(R.drawable.ic_back), "back",
                    Modifier.size(22.dp),
                    colorFilter = ColorFilter.tint(colors.ink),
                )
            }
            // Ticket 36: shared page-title style (serif 22 Medium, Proper Case, centered).
            Text(
                if (startOnSleep) "Sleep" else "Activity",
                style = ObsText.pageTitle,
                color = colors.ink,
            )
            Box(
                Modifier.align(Alignment.CenterEnd).clickable {
                    val night = s.nightForDay(currentDay)
                    val text = night?.let { nightShareText(it) } ?: "Open Oura — sleep day $currentDay"
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "Sleep — $currentDay")
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share night summary"))
                }.padding(8.dp),
            ) {
                // Ticket 26: fa7-solid share-nodes (3-node share) replaces the drawn glyph.
                Image(
                    painterResource(R.drawable.ic_share), "share",
                    Modifier.size(20.dp),
                    colorFilter = ColorFilter.tint(colors.ink),
                )
            }
        }
        // Ticket 37: official-style day tabs — the adjacent days as tappable labels around
        // the active one (older neighbor left, newer neighbor right, both muted), the
        // current day ink + the 2dp underline (house active grammar). Tap animates the
        // pager to that day. No Sleep/Activity segment (ticket 32); the route flag drives
        // which report each page shows.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val pageIndex = pagerState.currentPage
            val olderIdx = pageIndex - 1
            if (olderIdx >= 0) {
                DayTab(dayHeaderLabel(pages[olderIdx], days), active = false) {
                    scope.launch { pagerState.animateScrollToPage(olderIdx) }
                }
            }
            DayTab(dayHeaderLabel(currentDay, days), active = true) {}
            val newerIdx = pageIndex + 1
            if (newerIdx < pages.size) {
                DayTab(dayHeaderLabel(pages[newerIdx], days), active = false) {
                    scope.launch { pagerState.animateScrollToPage(newerIdx) }
                }
            }
        }
        // Ticket 37: pages run oldest→newest — swipe left advances to the newer day, swipe
        // right back to the older one. Each page is that day's report; vertical scroll
        // stays inside the page.
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val d = pages[page]
            LazyColumn(
                // Ticket 29: clear the floating nav at max scroll (pill band + system inset).
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    bottom = NAV_PILL_CLEARANCE + systemBottomInset(),
                ),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (startOnSleep) {
                    val night = s.nightForDay(d)
                    if (night == null) {
                        item { EmptyNote("No sleep recorded for this morning.") }
                    } else {
                        item { SleepReport(s, night, onOpenDebt) }
                    }
                } else {
                    item { ActivityReport(s, d) }
                }
            }
        }
    }
}

/** One day-tab slot: label over a 2dp underline; the active tab carries the ink underline
 *  (house active grammar, ticket 37). */
@Composable
private fun DayTab(label: String, active: Boolean, onClick: () -> Unit) {
    val colors = Obs.colors
    // IntrinsicSize.Min pins the column to its label's width: the underline's
    // fillMaxWidth() would otherwise resolve against the Row's remaining width and
    // stretch the active tab past the screen edge (emulator defect, redesign 5b).
    Column(
        Modifier.width(IntrinsicSize.Min).clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            label,
            fontFamily = Obs.prose,
            fontSize = 14.sp,
            color = if (active) colors.ink else colors.muted,
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(if (active) colors.ink else Color.Transparent),
        )
    }
}


@Composable
fun SleepReport(s: Summary, night: NightRow, onOpenDebt: () -> Unit = {}, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    val times = remember(night) { night.sleepTimes }
    val stages = remember(night) { night.reportStages() }
    val metrics = remember(night, stages) {
        // Stage-0 epochs are missing data, not disqualifiers — Sleep.metrics skips them
        // (onset measured from the first classified epoch, fragmentation across gaps
        // only). Anything outside 0..4 would be a contract violation, so still gate on it.
        stages?.takeIf { codes -> codes.all { it in 0..4 } }?.let {
            Sleep.metrics(it, if (times != null) it.size * 30.0 else (night.inBedH ?: 0.0) * 3600)
        }
    }
    val autonomic = remember(night, stages) {
        stages?.let {
            Sleep.autonomic(
                hr = night.series?.hr ?: emptyList(),
                hrv = night.series?.hrv ?: emptyList(),
                stages = it,
            )
        }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        // Score hero: the big light numeral with the band word beside it on the same
        // baseline — mint for good bands, yellow for fair, coral for poor (spec §3).
        // Type scale from ObsText (ticket 2), color mapping from bandAccent (ticket 5).
        val band = ScoreContributors.qualityLabel(night.scoreOutOf100)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                night.scoreOutOf100?.toString() ?: "—",
                style = ObsText.scoreNumber,
                color = colors.ink,
            )
            band?.let {
                Text(
                    it.uppercase(),
                    modifier = Modifier.padding(start = 10.dp, bottom = 12.dp),
                    style = ObsText.scoreBand,
                    color = bandAccent(it),
                )
            }
        }
        // redesign 7: the top readout rows are gone — every value they carried (asleep,
        // time in bed, lowest HR, breathing) now lives in the "Details" section below,
        // which also absorbs the old `clinical` Rule list. The capture's page has no
        // readouts between the score and the stages (1000029897).
        if (stages != null) {
            Rule("sleep stages")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (times != null && times.unclassified > 0) {
                    ObsStat("Unclassified", durationLabel(times.unclassified))
                }
                ObsStat("Restless sleep", night.restlessSeconds?.let(::durationLabel) ?: "—")
            }
            Text(
                "Restless sleep counts recorded movement during sleep. It overlaps the sleep stages." +
                    if (times != null && times.unclassified > 0) {
                        " Gaps show missing data. Percentages use classified time."
                    } else "",
                fontFamily = Obs.prose, fontSize = 13.sp, color = colors.muted,
            )
            Rule("overnight signals")
            Polysomnograph(night)
            SleepStageLegend()
            night.series?.motion?.takeIf { it.size > 1 }?.let { motion ->
                Spacer(Modifier.height(10.dp))
                // Quiet caption in the polysomnograph's lane-label style, so the ridge
                // isn't an unlabeled orphan strip.
                Text("Movement", fontFamily = Obs.prose, fontSize = 10.sp, color = colors.muted)
                MovementRidge(motion, height = 40.dp)
            }
            Spacer(Modifier.height(10.dp))
            StageSummaryBars(stageSummaryRows(times, night.deepPct, night.lightPct, night.remPct, night.wakePct))
        } else {
            EmptyNote("Sleep staging needs more overnight heartbeat, motion and temperature data.")
            night.series?.let { if (it.hr.size > 1) Polysomnograph(night) }
        }

        // Ticket 8: the captures' standalone HR/HRV curves (dashed mean baseline,
        // min/max pins, 12h axis). Sample x positions spread evenly across the night
        // window, exactly like the polysomnograph lanes; gap windows break the line
        // once a gap source exists (none recorded yet — ticket 34 hides the gap
        // affordance entirely until real gaps can exist, so these charts carry none).
        night.series?.let { ser ->
            val win = remember(night) { nightWindow(night) }
            fun seriesFor(values: List<Double>) = SignalSeries(
                values.mapIndexed { i, v ->
                    SignalPoint((win.a + win.span * i / (values.size - 1)).toDouble(), v)
                },
            )
            if (ser.hr.size > 1) {
                Rule("heart rate")
                SignalChart(seriesFor(ser.hr), height = 110.dp)
            }
            if (ser.hrv.size > 1) {
                Rule("hrv")
                SignalChart(seriesFor(ser.hrv), height = 110.dp)
            }
        }

        val contributors = remember(night) { ScoreContributors.of(night.sleepScore) }
        val attention = remember(contributors) { ScoreContributors.attentionKey(contributors) }
        if (contributors.isNotEmpty()) {
            SectionTitle("Sleep contributors")
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                for (c in contributors) {
                    // The night's weak point reads "Pay attention" with a coral value and
                    // bar fill, the way the capture flags one contributor per night.
                    val weak = c.key == attention
                    val rowStyle = ObsText.body.copy(fontSize = 14.5.sp)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.label, style = rowStyle, color = colors.ink)
                            Spacer(Modifier.weight(1f))
                            Text(
                                if (weak) "Pay attention" else c.value,
                                style = rowStyle,
                                color = if (weak) colors.bad else colors.ink,
                            )
                            // Chevron: visual affordance only — no drill-down in this ticket.
                            Text(" ›", style = rowStyle, color = colors.muted)
                        }
                        // Thin rounded bar under the row: ink fill on the rule track,
                        // coral for the weak point. Fill fraction = the component score.
                        val frac = (c.score.coerceIn(0, 100)) / 100f
                        Box(
                            Modifier.fillMaxWidth().height(4.dp)
                                .background(colors.rule, RoundedCornerShape(2.dp)),
                        ) {
                            if (frac > 0f) {
                                Box(
                                    Modifier.fillMaxWidth(frac).fillMaxHeight()
                                        .background(
                                            if (weak) colors.bad else colors.ink,
                                            RoundedCornerShape(2.dp),
                                        ),
                                )
                            }
                        }
                        // Caption stays visible (documented deviation: the capture hides
                        // it behind the chevron); it keeps the transparent-scoring ethos.
                        // Suppressed when it would just repeat the row's value (polish 10).
                        ScoreContributors.displayCaption(c)?.let { caption ->
                            Text(
                                caption,
                                fontFamily = Obs.ui, fontSize = 11.sp, color = colors.muted,
                            )
                        }
                    }
                }
                night.sleepScore?.basis?.let {
                    Text(
                        "Scored against $it — every threshold traces to a paper.",
                        fontFamily = Obs.prose, fontSize = 12.sp, color = colors.muted,
                    )
                }
            }
        }

        // Key metrics: the six headline vitals as raised tiles, 2 per row.
        val tiles = remember(night) { keyMetricTiles(night) }
        if (tiles.isNotEmpty()) {
            SectionTitle("Key metrics")
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (pair in tiles.chunked(2)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for ((label, value) in pair) {
                            Column(
                                Modifier.weight(1f).obsCard(padding = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(label.uppercase(), style = ObsText.tileLabel, color = colors.muted)
                                Text(value, style = ObsText.tileValue, color = colors.ink)
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        // redesign 7: the capture's flow (1000029897) puts the debt card and Today's
        // plan right after Key metrics — hero → contributors → key metrics → debt →
        // plan → details. The card is the home's (restyled) SleepDebtCard; its
        // "Past N days ›" caption drills into the existing debt page.
        s.sleepDebt?.let { debt -> SleepDebtCard(debt, onOpen = onOpenDebt) }
        val bedRec = remember(s) {
            IdealBedtime.recommend(s.nights, s.sleepDebt?.takeIf { it.valid }?.needH)
        }
        if (bedRec != null) {
            SectionTitle("Today's plan")
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // The capture's LIGHT EXPOSURE card is deliberately absent: the lite
                // build has no ambient-light feed, and an empty card would pretend
                // otherwise (documented deviation, ticket 7). The second card carries
                // the plan's other real input — the nightly need the debt engine uses.
                PlanCard("ideal bedtime", formatClock12(bedRec.bedtimeMin))
                PlanCard("sleep need", "${"%.1f".format(bedRec.needH)} h")
            }
        }

        // Exploratory, and labelled as such: the ring's own per-window breathing
        // estimate is coarse (one value per sleep window), so this is a hint, not a
        // measurement — and emphatically not a medical signal. Ticket 9 restyles it to
        // the capture's narrative grammar; the data gate (no breath events → hidden)
        // is unchanged.
        night.breathDisturbance?.let { bd ->
            val headline = breathHeadline(bd.level)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("NIGHTTIME BREATHING", style = ObsText.eyebrow, color = colors.muted)
                Text(headline, style = ObsText.displaySerif, color = colors.ink)
                Text(
                    "From the ring's own per-sleep-window breathing estimate — an experimental " +
                        "exploration over a coarse signal, not a medical measurement. Windows the " +
                        "ring did not score as sleep are excluded.",
                    style = ObsText.body, color = colors.ink2,
                )
                Text(
                    "BREATHING DISTURBANCES",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    style = ObsText.eyebrow,
                    color = colors.muted,
                )
                BreathTimeline(bd, night)
                BreathLegend()
                // Prevailing pattern: raised tile, label left, band word in a pill right.
                Row(
                    Modifier.fillMaxWidth().obsCard(padding = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Prevailing pattern", style = ObsText.body, color = colors.ink)
                    Spacer(Modifier.weight(1f))
                    Text(
                        headline,
                        modifier = Modifier
                            .background(colors.surface, RoundedCornerShape(999.dp))
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        style = ObsText.body.copy(fontSize = 13.sp),
                        color = colors.ink,
                    )
                    Text(" ›", style = ObsText.body, color = colors.muted)
                }
            }
        }

        // redesign 7: the capture's Details section replaces both the old top readout
        // rows and the `clinical` Rule list — every value they carried is in
        // detailsRows(), as Oura rows (eyebrow + ⓘ + ›, big value, quiet caption).
        val details = remember(night, metrics, times) { detailsRows(night, metrics, times) }
        if (details.isNotEmpty()) {
            SectionTitle("Details")
            var info by remember(night) { mutableStateOf<DetailsRow?>(null) }
            Column(Modifier.fillMaxWidth().obsCard(padding = 6.dp)) {
                details.forEachIndexed { i, row ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.rule))
                    DetailsRowView(row) { info = row }
                }
            }
            info?.let { row -> DetailsInfoDialog(row) { info = null } }
        }

        if (autonomic?.any == true) {
            Rule("autonomic recovery")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ObsStat("hrv · deep", fmt(autonomic.hrvDeep) + " ms")
                ObsStat("hrv · light", fmt(autonomic.hrvLight) + " ms")
                ObsStat("hrv · rem", fmt(autonomic.hrvRem) + " ms")
                ObsStat("hr · deep", fmt(autonomic.hrDeep) + " bpm")
                ObsStat("hr · light", fmt(autonomic.hrLight) + " bpm")
                ObsStat("hr · rem", fmt(autonomic.hrRem) + " bpm")
            }
            Text(
                "Deep-sleep HRV is the recovery-relevant number. A single overnight HRV " +
                    "trend is deliberately not shown: nocturnal HRV is stage-driven, so a " +
                    "slope tracks stage order rather than recovery.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )
        }

        // Coaching fires off whatever exists (debt, contributors, efficiency, restlessness
        // all work without full staging metrics); the descriptive interpretation lines
        // still need the staging-derived metrics. Ticket 5: serif headline over the lead
        // prose, long-form advice in a quiet info callout with a Show more/less toggle.
        val tips = remember(night, metrics, s.sleepDebt) {
            SleepCoaching.tips(night, metrics, s.sleepDebt, ScoreContributors.of(night.sleepScore))
        }
        val interpLines = remember(night, metrics) {
            metrics?.let { sleepInterpretation(night, it) } ?: emptyList()
        }
        if (tips.isNotEmpty() || interpLines.isNotEmpty()) {
            val headline = remember(tips, night.scoreOutOf100) {
                interpretationHeadline(tips, night.scoreOutOf100)
            }
            Text(headline, fontFamily = Obs.serif, fontSize = 26.sp, color = colors.ink)
            interpretationLead(tips, interpLines)?.let {
                Text(it, fontFamily = Obs.prose, fontSize = 15.5.sp, color = colors.ink)
            }
            val longForm = interpretationLongForm(tips, interpLines)
            if (longForm.isNotEmpty()) {
                var expanded by remember(night) { mutableStateOf(true) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (expanded) {
                        Row(
                            Modifier.fillMaxWidth().obsCard(quiet = true),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // Ticket 26: majesticons info-circle-line vector replaces the
                            // drawn ⓘ marker.
                            Image(
                                painterResource(R.drawable.ic_info), "info",
                                Modifier.size(16.dp),
                                colorFilter = ColorFilter.tint(colors.ink2),
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (line in longForm) {
                                    Text(line, fontFamily = Obs.prose, fontSize = 13.sp, color = colors.ink2)
                                }
                            }
                        }
                    }
                    Text(
                        if (expanded) "Show less" else "Show more",
                        modifier = Modifier.clickable { expanded = !expanded },
                        fontFamily = Obs.prose,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.ink,
                    )
                }
            }
        }

        // (The old one-line sleep-debt sentence is gone: the debt card above, with its
        // slider, is the report's debt entry now.)

        // Ticket 11: the capture's report-tail Sleep Health lead-in (1000029900/901) —
        // serif headline + explainer, then the same teaser card home shows. The overview
        // comes from the same shared pure functions home uses (SleepRegularity.rating →
        // SleepHealth.overview); no duplicated math, and overview is never null so the
        // card renders exactly like home's.
        val regularity = remember(s) { SleepRegularity.rating(s.nights) }
        val health = remember(s) { SleepHealth.overview(s.nights, regularity) }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Sleep Health", style = ObsText.displaySerif, color = colors.ink)
            Text(
                "Take a look at Sleep Health to learn more about your long-term sleep " +
                    "health and find ways to improve it.",
                style = ObsText.body,
                color = colors.ink2,
            )
            SleepHealthCard(health)
        }
    }
}

@Composable
fun ActivityReport(s: Summary, day: String, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    val daily = s.activityDaily[day]
    val timeline = remember(s, day) { s.wakingActivityTimeline(day) }
    val sessions = s.workoutsOn(day)

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        ReadoutRow(
            listOf(
                fmtSteps(daily?.steps) to "steps",
                fmt(daily?.activeKcal) to "active kcal",
                fmt(daily?.totalKcal) to "total kcal",
                fmtKm(daily?.distanceM) to "distance",
            )
        )

        Rule("waking day")
        MetProfile(timeline)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(timeline.startCaption, fontFamily = Obs.ui, fontSize = 10.sp, color = colors.ink2)
            Text(timeline.endCaption, fontFamily = Obs.ui, fontSize = 10.sp, color = colors.ink2)
        }

        val points = timeline.points.map { it.met }
        if (points.isNotEmpty()) {
            // 3 MET above rest is the conventional moderate-intensity threshold; 1.5 is
            // the light/sedentary boundary. Bucket width comes from the profile's own
            // resolution (96 × 15 min in the shared summary).
            val bucketMin = if (points.size > 1) 24.0 * 60 / (s.activityProfile[day]?.size ?: 96) else 15.0
            ReadoutRow(
                listOf(
                    "${(points.count { it >= 3.0 } * bucketMin).roundToInt()}m" to "active",
                    "${(points.count { it in 1.5..3.0 } * bucketMin).roundToInt()}m" to "lightly active",
                    "%.1f".format(points.max()) to "peak met",
                )
            )
        }

        Rule("detected sessions")
        if (sessions.isEmpty()) {
            EmptyNote(
                "No sessions detected for this day. Automatic activity detection needs the " +
                    "on-device model build."
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (w in sessions) SessionRow(w.label, w.durationMin, w.startHM)
            }
        }
    }
}

/**
 * The waking-day MET curve. Unlike the calendar-day ridge on the home card, this one
 * runs wake → bed and crosses midnight when it needs to.
 */
@Composable
fun MetProfile(timeline: WakingActivityTimeline, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    Canvas(modifier.fillMaxWidth().height(120.dp)) {
        val pts = timeline.points
        if (pts.size < 2) return@Canvas
        val span = max(timeline.endHour - timeline.startHour, 1e-6)
        val peak = max(pts.maxOf { it.met }, 1.0)

        drawHGrid(colors.rule)

        fun pt(i: Int) = Offset(
            (size.width * ((pts[i].hour - timeline.startHour) / span)).toFloat().coerceIn(0f, size.width),
            (size.height * (1 - min(1.0, pts[i].met / peak))).toFloat(),
        )

        val line = Path().apply {
            moveTo(pt(0).x, pt(0).y)
            for (i in 1 until pts.size) lineTo(pt(i).x, pt(i).y)
        }
        val area = Path().apply {
            addPath(line)
            lineTo(pt(pts.size - 1).x, size.height)
            lineTo(pt(0).x, size.height)
            close()
        }
        drawPath(area, colors.chart.copy(alpha = 0.14f))
        drawPath(line, colors.chart.copy(alpha = 0.9f), style = Stroke(1.3f, join = StrokeJoin.Round))
    }
}

/** A small segmented control in the Quiet Ink idiom (Material's is far too loud). */
@Composable
fun Segmented(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    Row(
        modifier.background(colors.paper, RoundedCornerShape(6.dp)),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { i, label ->
            val selected = i == selectedIndex
            Text(
                label,
                modifier = Modifier
                    .clickable { onSelect(i) }
                    .background(
                        if (selected) colors.ink.copy(alpha = 0.08f) else Color.Transparent,
                        RoundedCornerShape(6.dp),
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                fontFamily = Obs.ui,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                color = if (selected) colors.ink else colors.muted,
            )
        }
    }
}

@Composable
fun EmptyNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.fillMaxWidth(),
        fontFamily = Obs.prose,
        fontSize = 13.sp,
        color = Obs.colors.muted,
    )
}

internal fun durationLabel(seconds: Int): String {
    val hours = seconds / 3600
    val minutes = seconds / 60 % 60
    val rest = seconds % 60
    return listOfNotNull(
        if (hours > 0) "${hours}h" else null,
        if (minutes > 0 || seconds == 0) "${minutes}m" else null,
        if (rest > 0) "${rest}s" else null,
    ).joinToString(" ")
}

internal fun NightRow.timeInBedLabel(): String {
    val startTime = startDs ?: return fmtHours(inBedH)
    val endTime = endDs ?: return fmtHours(inBedH)
    return if (endTime > startTime) fmtMinutes((endTime - startTime) / 600.0) else fmtHours(inBedH)
}

private fun pct(v: Double?): String = v?.let { "${it.roundToInt()}%" } ?: "—"

internal fun fmtSteps(steps: Double?): String {
    if (steps == null || !steps.isFinite()) return "—"
    return if (steps >= 10_000) "%.1fk".format(steps / 1000) else "${steps.roundToInt()}"
}

internal fun fmtKm(metres: Double?): String {
    if (metres == null || !metres.isFinite()) return "—"
    return "%.1f km".format(metres / 1000)
}

/**
 * Plain-language reading of one night. Deliberately conservative: it describes what the
 * hypnogram shows rather than scoring it, matching the tone of the web report.
 */
internal fun sleepInterpretation(night: NightRow, m: md.thomas.openoura.data.SleepMetrics): List<String> {
    val out = ArrayList<String>()
    out.add(
        "You were in bed for ${night.timeInBedLabel()} and asleep for ${fmtMinutes(m.asleepMin)}, " +
            "falling asleep in ${fmtMinutes(m.solMin)}."
    )
    m.remLatencyMin?.let {
        out.add("First REM arrived ${fmtMinutes(it)} after sleep onset, across ${m.cycles} cycle(s).")
    }
    out.add(
        "You were awake for ${fmtMinutes(m.wasoMin)} after first falling asleep, " +
            "in ${m.awakenings} awakening(s)."
    )
    m.deepFirstHalfPct?.let {
        val where = if (it >= 60) "front-loaded, as it usually is" else "spread through the night"
        out.add("Deep sleep was $where (${it.roundToInt()}% of it in the first half).")
    }
    m.remFirstHalfPct?.let {
        if (it <= 40) out.add("REM was concentrated in the second half, the normal pattern.")
    }
    return out
}

// ── ticket 5/33/37: day labels, share copy and band color — pure, unit-tested ───

/**
 * Ticket 37: page index of [day] when the pager pages OLDEST→NEWEST (s.days.reversed()).
 * Higher index = newer day, so swipe-left (pager advances) moves toward newer days.
 */
internal fun dayPageIndex(days: List<String>, day: String): Int =
    days.reversed().indexOf(day)

/**
 * Ticket 33: the centered day-report header label — "Today"/"Yesterday" beside the newest
 * day, else a Proper-Case "Mon, Dec 15" (weekday + short date). One consistent format.
 * (The old dayStep/dayTabLabel tab math retired with the day strip — the pager walks days.)
 */
internal fun dayHeaderLabel(day: String, days: List<String>): String {
    val newest = days.firstOrNull() ?: return day
    if (day == newest) return "Today"
    if (day == days.getOrNull(1)) return "Yesterday"
    return weekdayShortDate(day)
}

/** "2026-12-15" → "Mon, Dec 15"; unparseable input passes through untouched. */
internal fun weekdayShortDate(ymd: String): String {
    val parts = ymd.split("-")
    if (parts.size != 3) return ymd
    val year = parts[0].toIntOrNull() ?: return ymd
    val month = parts[1].toIntOrNull() ?: return ymd
    val dom = parts[2].toIntOrNull() ?: return ymd
    return try {
        LocalDate.of(year, month, dom).format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US))
    } catch (_: Exception) {
        ymd
    }
}

/** "2026-12-16" → "Dec 16"; unparseable input passes through untouched. */
internal fun shortDate(ymd: String): String {
    val parts = ymd.split("-")
    if (parts.size != 3) return ymd
    val month = parts[1].toIntOrNull() ?: return ymd
    val dom = parts[2].toIntOrNull() ?: return ymd
    val names = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    return "${names[(month - 1).coerceIn(0, 11)]} $dom"
}

/** Plain-text night summary for the share intent: score, band, asleep, efficiency, window. */
internal fun nightShareText(night: NightRow): String {
    val score = night.scoreOutOf100
    val band = ScoreContributors.qualityLabel(score)
    val asleep = night.sleepTimes?.let { durationLabel(it.asleep) } ?: "—"
    val eff = night.efficiency?.let { "${it.roundToInt()}%" } ?: "—"
    return buildString {
        append("Sleep ")
        append(score?.let { "$it/100" } ?: "—")
        band?.let { append(" · $it") }
        append(" · asleep $asleep")
        append(" · efficiency $eff")
        append(" · in bed ${night.start ?: "?"} – ${night.end ?: "?"}")
    }
}

/** Band word color: mint for the good bands, yellow for fair, coral for poor. */
@Composable
private fun bandAccent(label: String?): Color = when (label) {
    "Restorative", "Good" -> Obs.colors.good
    "Fair" -> Obs.colors.moderate
    "Poor" -> Obs.colors.bad
    else -> Obs.colors.muted
}

/**
 * Sentence-case section header for the ticket-6 sections (capture: "Sleep contributors",
 * "Key metrics"). Local on purpose — Atoms' global Rule() is off-limits this ticket.
 */
@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = TextStyle(
            fontFamily = Obs.ui,
            fontWeight = FontWeight.Normal,
            fontSize = 18.sp,
        ),
        color = Obs.colors.ink,
    )
}

/**
 * The six key-metric tiles, in the capture's order: resting HR, average HR, blood oxygen,
 * skin temp, time in bed, sleep efficiency. Each tile appears only when the night carries
 * the value, so a sparse night simply shows fewer tiles (and no section when none).
 */
internal fun keyMetricTiles(night: NightRow): List<Pair<String, String>> {
    val out = ArrayList<Pair<String, String>>()
    night.rhr?.let { out.add("Resting heart rate" to "${it.roundToInt()} bpm") }
    night.avgHr?.let { out.add("Average heart rate" to "${it.roundToInt()} bpm") }
    night.spo2Mean?.let { out.add("Blood oxygen" to "${it.roundToInt()}%") }
    night.skinTemp?.let { out.add("Skin temp" to "%.1f °C".format(it)) }
    night.inBedH?.takeIf { it > 0 }?.let { out.add("Time in bed" to ScoreContributors.formatHM(it)) }
    night.efficiency?.let { out.add("Sleep efficiency" to "${it.roundToInt()}%") }
    return out
}

// ── redesign 7: Details rows + plan card — pure part unit-tested ────────────────

/** One Details-section row: the capture's grammar (eyebrow + ⓘ + ›, value, caption). */
internal data class DetailsRow(
    val label: String,
    val value: String,
    val caption: String?,
    val definition: String,
)

/**
 * Every value the pre-redesign readout rows and the `clinical` list carried, in the
 * capture's order: asleep (captioned with the in-bed total, like the capture's "Total:
 * duration …"), in-bed window, efficiency, then the staging-derived clinical set, then
 * lowest HR and breathing. Rows whose source is absent simply drop out, so a sparse
 * night still shows what it has and nothing crashes.
 */
internal fun detailsRows(
    night: NightRow,
    metrics: md.thomas.openoura.data.SleepMetrics?,
    times: md.thomas.openoura.data.SleepTimes?,
): List<DetailsRow> {
    val out = ArrayList<DetailsRow>()
    val asleep = times?.let { durationLabel(it.asleep) } ?: fmtMinutes(metrics?.asleepMin)
    out.add(
        DetailsRow(
            "time asleep", asleep, "Total: duration ${night.timeInBedLabel()}",
            "Minutes spent in any sleep stage inside the in-bed window. Epochs the " +
                "stager could not classify are excluded.",
        )
    )
    out.add(
        DetailsRow(
            "time in bed", night.timeInBedLabel(),
            night.start?.let { "$it – ${night.end ?: "—"}" },
            "The ring's in-bed window: first to last sample between the bedtime markers.",
        )
    )
    night.efficiency?.let {
        out.add(DetailsRow("sleep efficiency", "${it.roundToInt()}%", "Asleep ÷ in bed",
            "The share of time in bed actually spent asleep."))
    }
    metrics?.let { m ->
        out.add(
            DetailsRow("sleep onset", fmtMinutes(m.solMin), "≤15 min is typical",
                "Minutes from the start of the in-bed window to the first classified " +
                    "sleep epoch.")
        )
        m.remLatencyMin?.let {
            out.add(DetailsRow("rem latency", fmtMinutes(it), null,
                "Minutes from sleep onset to the first REM epoch."))
        }
        out.add(DetailsRow("wake after sleep onset", fmtMinutes(m.wasoMin), null,
            "Total minutes awake after first falling asleep."))
        out.add(DetailsRow("awakenings", "${m.awakenings}", null,
            "Transitions from sleep to wake during the night."))
        out.add(DetailsRow("cycles", "${m.cycles}", null,
            "Approximate count of full NREM→REM cycles in the hypnogram."))
        out.add(DetailsRow("fragmentation", "%.1f /h".format(m.fragIndex), null,
            "Sleep-to-wake and wake-to-sleep transitions per hour of sleep; higher " +
                "means more broken sleep."))
    }
    night.lowestHr?.let {
        out.add(DetailsRow("lowest heart rate", "${it.roundToInt()} bpm", null,
            "The overnight minimum of the sampled heart rate."))
    }
    night.breathRate?.let {
        out.add(DetailsRow("breathing", "%.1f /min".format(it), null,
            "Average of the ring's per-window breathing rate over windows it scored " +
                "as sleep."))
    }
    return out
}

/** One raised plan card: eyebrow label, big value, no chevron (no destinations yet). */
@Composable
private fun PlanCard(label: String, value: String) {
    val colors = Obs.colors
    Column(
        Modifier.fillMaxWidth().obsCard(padding = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label.uppercase(), style = ObsText.eyebrow, color = colors.muted)
        Text(value, fontFamily = Obs.ui, fontSize = 22.sp, color = colors.ink)
    }
}

@Composable
private fun DetailsRowView(row: DetailsRow, onInfo: () -> Unit) {
    val colors = Obs.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(row.label.uppercase(), style = ObsText.eyebrow, color = colors.muted)
            Spacer(Modifier.weight(1f))
            Box(Modifier.clickable(onClick = onInfo).padding(4.dp)) {
                Image(
                    painterResource(R.drawable.ic_info), "info",
                    Modifier.size(16.dp),
                    colorFilter = ColorFilter.tint(colors.muted),
                )
            }
            Text(
                "›",
                modifier = Modifier.padding(start = 2.dp),
                fontFamily = Obs.ui,
                fontSize = 15.sp,
                color = colors.muted,
            )
        }
        Text(row.value, fontFamily = Obs.ui, fontSize = 22.sp, color = colors.ink)
        row.caption?.let { Text(it, fontFamily = Obs.ui, fontSize = 11.sp, color = colors.muted) }
    }
}

/** The ⓘ sheet: one row's definition, on the card surface, tap-out or Close to leave. */
@Composable
private fun DetailsInfoDialog(row: DetailsRow, onClose: () -> Unit) {
    val colors = Obs.colors
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth()
                .background(colors.surface, RoundedCornerShape(16.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(row.label.uppercase(), style = ObsText.eyebrow, color = colors.muted)
            Text(row.definition, style = ObsText.body, color = colors.ink)
            Text(
                "Close",
                modifier = Modifier.clickable(onClick = onClose).padding(vertical = 6.dp),
                fontFamily = Obs.ui,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = colors.ink,
            )
        }
    }
}

/**
 * The breathing disturbances timeline: ticks at the disturbed windows over the night's
 * first→last timestamp axis (the chart grammar's TimeAxis/axisLabels). The core carries
 * counts, not per-window flags, so [breathDotFractions] spreads them evenly — a density
 * read, documented in its KDoc.
 */
@Composable
private fun BreathTimeline(bd: BreathDisturbance, night: NightRow) {
    val colors = Obs.colors
    val win = remember(night) { nightWindow(night) }
    val dots = remember(bd) { breathDotFractions(bd.disturbed, bd.total) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().height(10.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                for (f in dots) {
                    val x = f * size.width
                    drawLine(colors.light, Offset(x, 0f), Offset(x, size.height), 2f)
                }
            }
        }
        TimeAxis(axisLabels(win.a, win.b), Modifier.fillMaxWidth())
    }
}

/** Legend for the disturbance scale: three gray intensities, Few → Frequent. */
@Composable
private fun BreathLegend() {
    val colors = Obs.colors
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for ((name, alpha) in listOf("Few" to 0.35f, "Occasional" to 0.65f, "Frequent" to 1.0f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(Modifier.size(7.dp).background(colors.muted.copy(alpha = alpha), CircleShape))
                Text(name, fontFamily = Obs.ui, fontSize = 11.sp, color = colors.muted)
            }
        }
    }
}
