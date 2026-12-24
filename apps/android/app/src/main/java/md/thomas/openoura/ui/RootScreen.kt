package md.thomas.openoura.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.BuildConfig
import md.thomas.openoura.R
import md.thomas.openoura.data.IdealBedtime
import md.thomas.openoura.data.SleepHealth
import md.thomas.openoura.data.SleepRegularity
import md.thomas.openoura.data.sleepScoreTrend
import md.thomas.openoura.data.Summary
import md.thomas.openoura.data.VitalKind
import kotlin.math.roundToInt

/**
 * The home screen: one scrolling column under the floating nav pill (NavPill.kt,
 * ticket 3). The hero is the score-circle row + ideal-bedtime dial (BedtimeDial.kt,
 * ticket 4); "show all N days" opens the rest.
 */
@Composable
fun RootScreen(
    vm: SummaryViewModel,
    onOpenDrawer: () -> Unit,
    onOpenDay: (String, Boolean) -> Unit,
    onOpenAllDays: () -> Unit,
    onOpenSleepDebt: () -> Unit,
    onOpenVital: (VitalKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Obs.colors
    val s = vm.summary

    // The night-sky photo is licensed, so the page sits on the spec's vertical gradient:
    // green-tinted top fading to the near-black page color (design spec §1). Painted on a
    // viewport-sized Box so it stays put while the column scrolls.
    Box(
        modifier.background(Brush.verticalGradient(listOf(colors.pageTop, colors.paper))),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            // Ticket 29: the last card scrolls clear of the floating nav — pill clearance
            // plus the system bar inset — while the page gradient runs to the physical bottom.
            contentPadding = PaddingValues(
                start = 20.dp,
                top = 20.dp,
                end = 20.dp,
                bottom = NAV_PILL_CLEARANCE + systemBottomInset(),
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item {
                Header(
                    loading = vm.loading,
                    progress = vm.modelProgress,
                    onOpenDrawer = onOpenDrawer,
                )
            }

            // Score circles + the ideal-bedtime dial are the capture's hero, directly
            // under the header. The dial replaces the old IdealBedtimeCard row.
            if (s != null) {
                item {
                    ScoreCircles(
                        s = s,
                        // Ticket 30: the chips navigate like the pill — Sleep opens the
                        // latest night's sleep report, Heart rate the heart-rate trend.
                        onOpenSleep = { s.days.firstOrNull()?.let { onOpenDay(it, true) } },
                        onOpenHeart = { onOpenVital(VitalKind.HEART_RATE) },
                    )
                }
                IdealBedtime.recommend(s.nights, s.sleepDebt?.takeIf { it.valid }?.needH)?.let { rec ->
                    item { BedtimeHero(rec) }
                }
            }

            if (s == null) {
                item { EmptyNote("Loading…") }
                return@LazyColumn
            }

        s.error?.let { error ->
            item {
                Column(
                    Modifier.fillMaxWidth().obsCard(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ObsTag("no data yet")
                    Text(error, fontFamily = Obs.prose, fontSize = 14.sp, color = colors.ink2)
                    Text(
                        "Pair the ring and run a sync to populate the local database.",
                        fontFamily = Obs.prose,
                        fontSize = 13.sp,
                        color = colors.muted,
                    )
                }
            }
        }

        // The one-line digest is gone (ticket 17): the recovery cards below say the same
        // thing with structured data. The field stays in the model for other clients.

        val days = s.days
        days.firstOrNull()?.let { today ->
            item {
                TodayCard(
                    s = s,
                    day = today,
                    onSleep = { onOpenDay(today, true) },
                    onActivity = { onOpenDay(today, false) },
                )
            }
        }

        // Ticket 53: sleep-score trend, one dot per wake-morning. Reads only the summary
        // cache's nightly scores — no per-night payload is touched to draw it.
        sleepScoreTrend(s.nights).let { trend ->
            item {
                SleepScoreTrendCard(trend, onOpenDay = { onOpenDay(it, true) })
            }
        }

        item { VitalsGrid(s, onOpenVital) }

        s.sleepDebt?.let { debt ->
            item { SleepDebtCard(debt, onOpenSleepDebt) }
        }

        val regularity = SleepRegularity.rating(s.nights)
        item { SleepHealthCard(SleepHealth.overview(s.nights, regularity)) }

        // Recovery trio (ticket 17), beside the debt/health cards: the two vital deltas
        // against baseline, then the behavioural note over both. Each metric card omits
        // itself when its Trend carries no latest value; the note omits when either
        // delta is missing.
        s.vitals.hrv.takeIf { it.latest != null }?.let { trend ->
            item { VitalDeltaCard("hrv", trend, "ms", goodWhenPositive = true) }
        }
        s.vitals.rhr.takeIf { it.latest != null }?.let { trend ->
            item { VitalDeltaCard("resting heart rate", trend, "bpm", goodWhenPositive = false) }
        }
        recoveryNote(s.vitals.hrv.deltaPct, s.vitals.rhr.deltaPct)?.let { note ->
            item { RecoveryNoteCard(note) }
        }

        s.illness?.let { illness ->
            item { IllnessCard(illness) }
        }

        // Ticket 18: the cardiovascular card only appears when it would hold something
        // besides its header; the lite build often carries just vo₂max or nothing.
        if (cardioHasContent(s.cardio, s.fitness)) {
            item { CardioCard(s.cardio, s.fitness) }
        }

        if (days.size > 1) {
            item {
                Text(
                    "show all ${days.size} days ›",
                    modifier = Modifier.clickable(onClick = onOpenAllDays),
                    fontFamily = Obs.ui,
                    fontSize = 13.sp,
                    color = colors.link,
                )
            }
        }

        if (s.modelErrors.isNotEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().obsCard(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Rule("on-device models")
                    for (e in s.modelErrors) {
                        Text(e, fontFamily = Obs.ui, fontSize = 11.sp, color = colors.bad)
                    }
                }
            }
        }

        s.device?.let { device ->
            item {
                Column(
                    Modifier.fillMaxWidth().obsCard(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Rule("device & data health")
                    ObsStat("serial", device.serial ?: "—")
                    ObsStat("firmware", device.firmware ?: "—")
                    // The one place the home page states which build is running; same
                    // source as the drawer's bottom line (ticket 15).
                    ObsStat("version", BuildConfig.VERSION_NAME)
                    ObsStat(
                        "battery",
                        device.batteryPct?.let { "$it%" } ?: "—",
                        accent = if ((device.batteryPct ?: 100) < 20) colors.bad else colors.ink,
                    )
                    ObsStat("synced", listOfNotNull(device.synced, device.syncedHm).joinToString(" "))
                    ObsStat("days of data", fmt(device.daysOfData))
                    ObsStat("nights", device.nights?.toString() ?: "—")
                }
            }
        }
        }
    }
}

/** One hero chip: the metric's vector icon over its value, caption under the circle. */
private data class HeroChip(val icon: Int, val value: String, val caption: String, val onClick: () -> Unit)

/**
 * The capture's score-circle row: dark translucent chips with the metric's vector icon
 * over the value (ticket 23 — crescent over the sleep score, heart over the rate, like
 * the official circles) and a caption under each. Only the two metrics this build
 * actually measures remain (ticket 14) — Resilience/Readiness were permanent em-dashes
 * in lite — so the pair is centered instead of scroll-packed: two 88dp chips always fit.
 * Ticket 30: each whole cell navigates — Sleep to the latest night's sleep report,
 * Heart rate to its trend — matching the pill's destinations.
 */
@Composable
private fun ScoreCircles(
    s: Summary,
    onOpenSleep: () -> Unit,
    onOpenHeart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Obs.colors
    val latest = s.nightForDay(s.days.firstOrNull() ?: "") ?: s.nights.firstOrNull()
    val hr = s.vitals.hr?.latest ?: latest?.avgHr
    val chips = listOf(
        HeroChip(R.drawable.nav_moon, latest?.scoreOutOf100?.toString() ?: "—", "Sleep", onOpenSleep),
        HeroChip(R.drawable.nav_heart, hr?.roundToInt()?.toString() ?: "—", "Heart rate", onOpenHeart),
    )
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            for (chip in chips) {
                // Ticket 30: the whole cell (circle + caption) navigates; no-op without days.
                Column(
                    Modifier.clickable(enabled = s.days.isNotEmpty(), onClick = chip.onClick),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier.size(88.dp).background(colors.quiet.copy(alpha = 0.78f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            // Quiet ink2 under the ink value, like the capture's circles.
                            Image(
                                painterResource(chip.icon),
                                chip.caption,
                                Modifier.size(18.dp),
                                colorFilter = ColorFilter.tint(colors.ink2),
                            )
                            Text(chip.value, fontFamily = Obs.prose, fontSize = 24.sp, color = colors.ink)
                        }
                    }
                    Text(chip.caption, fontFamily = Obs.prose, fontSize = 13.sp, color = colors.ink2)
                }
            }
        }
    }
}

@Composable
private fun Header(
    loading: Boolean,
    progress: String?,
    onOpenDrawer: () -> Unit,
) {
    val colors = Obs.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Hamburger top-left of the title block (capture Screenshot_20261216-194335):
            // opens the left drawer (ticket 13). The old profile/sync text links and the
            // status light moved into the drawer (Drawer.kt).
            Box(
                Modifier.size(44.dp).clickable(onClick = onOpenDrawer),
                contentAlignment = Alignment.Center,
            ) {
                // Ticket 26: majesticons menu-line vector replaces the drawn hamburger.
                Image(
                    painterResource(R.drawable.ic_menu), "menu",
                    Modifier.size(20.dp),
                    colorFilter = ColorFilter.tint(colors.ink),
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                "Open Oura",
                fontFamily = Obs.serif,
                fontSize = 26.sp,
                fontWeight = FontWeight.Medium,
                color = colors.ink,
            )
            Spacer(Modifier.width(10.dp))
            ObsTag("beta")
        }
        val note = progress ?: if (loading) "reading ring data…" else null
        if (note != null) {
            Text(note, fontFamily = Obs.ui, fontSize = 11.sp, color = colors.muted)
        }
    }
}

/** The 2×2 vitals grid: nightly HRV, heart rate, skin temp, blood O₂. */
@Composable
private fun VitalsGrid(s: Summary, onOpenVital: (VitalKind) -> Unit) {
    val kinds = listOf(VitalKind.HRV, VitalKind.HEART_RATE, VitalKind.TEMP, VitalKind.OXYGEN)
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        for (row in kinds.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                for (kind in row) {
                    val points = kind.series(s)
                    VitalCell(
                        tag = kind.title,
                        value = fmt(points.lastOrNull()?.value, kind.decimals),
                        unit = kind.unit,
                        modifier = Modifier.weight(1f),
                        delta = when (kind) {
                            VitalKind.HRV -> s.vitals.hrv.deltaPct
                            VitalKind.HEART_RATE -> s.vitals.rhr.deltaPct
                            else -> null
                        },
                        series = points.map { it.value },
                        baseline = kind.baseline(s),
                        deltaGoodWhenPositive = kind.goodWhenPositive,
                        onClick = { onOpenVital(kind) },
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
