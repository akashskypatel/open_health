package md.thomas.openoura.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.R
import md.thomas.openoura.data.Cardio
import md.thomas.openoura.data.Fitness
import md.thomas.openoura.data.SleepHealth
import md.thomas.openoura.data.Trend
import md.thomas.openoura.data.SleepRegularity
import md.thomas.openoura.data.IllnessResult
import md.thomas.openoura.data.SleepDebtSummary
import md.thomas.openoura.data.Summary
import kotlin.math.abs
import kotlin.math.roundToInt

// The home-screen cards: one day = last night + that day's activity, then sleep debt,
// Symptom Radar and the cardiovascular readout. Ports of `TodayCard`, `SleepDebtCard`,
// `IllnessCard` and the cardio section in apps/ios/OuraApp/OuraApp.swift + Reports.swift.

/**
 * One card = last night's sleep + that day's activity, each half tappable. The day unit
 * is defined by wake date — see "The day is one unit" in docs/clients.md.
 */
@Composable
fun TodayCard(
    s: Summary,
    day: String,
    onSleep: () -> Unit,
    onActivity: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Obs.colors
    val night = s.nightForDay(day)
    val daily = s.activityDaily[day]
    val profile = s.activityProfile[day].orEmpty()
    val sessions = s.workoutsOn(day)

    Column(modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ObsTag("today")
            Text(day, fontFamily = Obs.ui, fontSize = 11.sp, color = colors.muted)
        }

        // ── night half ──
        Column(
            Modifier.fillMaxWidth().clickable(onClick = onSleep),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(
                    night?.timeInBedLabel() ?: "—",
                    fontFamily = Obs.ui,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.ink,
                )
                Spacer(Modifier.width(8.dp))
                Text("in bed", fontFamily = Obs.ui, fontSize = 11.sp, color = colors.ink2)
                Spacer(Modifier.weight(1f))
                if (night != null) {
                    Text(
                        "${night.start ?: "—"} → ${night.end ?: "—"}",
                        fontFamily = Obs.ui,
                        fontSize = 12.sp,
                        color = colors.ink2,
                    )
                }
            }
            night?.scoreOutOf100?.let { ObsStat("sleep score", "$it/100", colors.chart) }
            night?.sleepTimes?.let { ObsStat("time asleep", durationLabel(it.asleep)) }
            val stages = night?.timeline
            if (stages != null && stages.size > 1) {
                Hypnogram(stages, height = 34.dp)
            } else if (night?.efficiency != null) {
                ObsStat("efficiency", "${night.efficiency!!.roundToInt()}%")
            } else if (night == null) {
                EmptyNote("No sleep recorded for this morning.")
            }
        }

        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.rule))

        // ── activity half ──
        Column(
            Modifier.fillMaxWidth().clickable(onClick = onActivity),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(
                    fmtSteps(daily?.steps),
                    fontFamily = Obs.ui,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.ink,
                )
                Spacer(Modifier.width(8.dp))
                Text("steps", fontFamily = Obs.ui, fontSize = 11.sp, color = colors.ink2)
                Spacer(Modifier.weight(1f))
                Text(
                    "${fmt(daily?.activeKcal)} kcal",
                    fontFamily = Obs.ui,
                    fontSize = 12.sp,
                    color = colors.ink2,
                )
            }
            if (profile.size > 1) MovementRidge(profile, height = 40.dp)
            for (w in sessions.take(2)) SessionRow(w.label, w.durationMin, w.startHM)
        }
    }
}

/**
 * The core's "high" debt band floor, in minutes (oura-summary lib.rs bands: none < 180,
 * low < 360, moderate < 540, high ≥ 540). It is the slider's right end — the knob reaching
 * "High" means the debt crossed this floor. Kept here as the visual bound only; the state
 * word itself always comes from the core.
 */
internal const val DEBT_HIGH_MIN = 540.0

/** Slider position: value ÷ ceiling, clamped to 0..1 (redesign 7; unit-tested). */
internal fun fraction(value: Double, ceiling: Double): Float =
    if (!value.isFinite() || !ceiling.isFinite() || ceiling <= 0.0) 0f
    else (value / ceiling).coerceIn(0.0, 1.0).toFloat()

/**
 * The capture's sleep-debt card (1000029897, spec §3 "Debt slider"): eyebrow + "Past N
 * days ›" caption, big ink value with the band WORD colored (never the number — the value
 * stays ink), then a quiet slider track with a band-colored fill and a white knob, None →
 * High. The drill-in caption doubles as the affordance: the whole card opens the debt
 * page, where the valid-day count and per-day breakdown live.
 */
@Composable
fun SleepDebtCard(debt: SleepDebtSummary, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    val band = colors.debt(debt.state)
    Column(
        modifier.fillMaxWidth().obsCard().clickable(onClick = onOpen),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ObsTag("sleep debt")
            Text(
                "Past ${debt.windowDays} days ›",
                fontFamily = Obs.ui,
                fontSize = 10.sp,
                color = colors.muted,
            )
        }
        if (debt.valid) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    fmtMinutes(debt.debtMin),
                    fontFamily = Obs.ui,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.ink,
                )
                Text(
                    debt.state.uppercase(),
                    modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
                    style = ObsText.eyebrow,
                    color = band,
                )
            }
            DebtSlider(fraction = fraction(debt.debtMin, DEBT_HIGH_MIN), band = band)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("None", fontFamily = Obs.ui, fontSize = 11.sp, color = colors.muted)
                Text("High", fontFamily = Obs.ui, fontSize = 11.sp, color = colors.muted)
            }
        } else if (debt.estValid) {
            // Ticket 43 (option 3): no firm figure yet, but the estimated band has one.
            val partials = debt.days.count { it.estimated }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    fmtMinutes(debt.estDebtMin),
                    fontFamily = Obs.ui,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.ink,
                )
                Text(
                    "ESTIMATED",
                    modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
                    style = ObsText.eyebrow,
                    color = colors.muted,
                )
            }
            Text(
                "Incl. $partials partial night" + (if (partials == 1) "" else "s") +
                    " — the firm figure needs five fully staged days.",
                fontFamily = Obs.prose,
                fontSize = 13.sp,
                color = colors.ink2,
            )
        } else {
            Text(
                "—",
                fontFamily = Obs.ui,
                fontSize = 26.sp,
                fontWeight = FontWeight.Medium,
                color = colors.ink,
            )
            Text(
                "Not enough staged nights yet — at least five of the last 14 days are needed.",
                fontFamily = Obs.prose,
                fontSize = 13.sp,
                color = colors.ink2,
            )
        }
    }
}

/** The debt slider: quiet round-capped track, band-colored fill, white knob. */
@Composable
private fun DebtSlider(fraction: Float, band: Color, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    Canvas(modifier.fillMaxWidth().height(16.dp)) {
        val r = (size.height / 2f) - 1f
        val cy = size.height / 2f
        val x = r + fraction * (size.width - 2f * r)
        drawLine(colors.rule, Offset(r, cy), Offset(size.width - r, cy), strokeWidth = 4f, cap = StrokeCap.Round)
        if (fraction > 0f) {
            drawLine(band, Offset(r, cy), Offset(x, cy), strokeWidth = 4f, cap = StrokeCap.Round)
        }
        drawCircle(colors.ink, radius = r, center = Offset(x, cy))
    }
}

// IdealBedtimeCard lived here until redesign ticket 4: the home hero is now the arc dial
// in BedtimeDial.kt (BedtimeHero), which carries the same wind-down and provenance copy.
// Nothing else rendered the card, so it is gone rather than left unused.

/**
 * Long-term sleep health — typical score, direction of travel and schedule consistency
 * over the aggregation window ([SleepHealth]). Restyled to the capture's teaser grammar
 * (ticket 9): moon glyph in a circle, label + colored status word, and the typical-score
 * sub-chip once enough nights are scored. While history is thin it says so honestly.
 */
@Composable
fun SleepHealthCard(health: SleepHealth.Overview, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    Column(
        modifier.fillMaxWidth().obsCard(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(34.dp).background(colors.quiet, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                // Ticket 26: the user's sleep vector (nav_moon) replaces the drawn crescent.
                Image(
                    painterResource(R.drawable.nav_moon), "sleep health",
                    Modifier.size(18.dp),
                    colorFilter = ColorFilter.tint(colors.ink2),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Sleep Health", style = ObsText.body, color = colors.ink)
                val (word, accent) = when (health.band) {
                    "Looking good" -> "LOOKING GOOD" to colors.good
                    "Mixed" -> "MIXED" to colors.moderate
                    "Needs attention" -> "NEEDS ATTENTION" to colors.bad
                    else -> "ACCUMULATING" to colors.muted
                }
                Text(word, style = ObsText.eyebrow, color = accent)
            }
            Spacer(Modifier.weight(1f))
            Text("›", style = ObsText.body, color = colors.muted)
        }
        if (health.band != null && health.typicalScore != null &&
            SleepHealth.typicalChipVisible(health.scoredNights)
        ) {
            Text(
                "Typical sleep score: ${health.typicalScore}",
                modifier = Modifier
                    .background(colors.surface, RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                style = ObsText.body.copy(fontSize = 12.sp),
                color = colors.ink2,
            )
            val trendText = health.trend?.let { t ->
                when {
                    t > 0.5 -> "Trending up ${"+%.0f".format(t)} pts"
                    t < -0.5 -> "Trending down ${"%.0f".format(-t)} pts"
                    else -> "Steady"
                }
            }
            health.regularity?.let { reg ->
                Text(
                    buildString {
                        append("Schedule ${reg.label.lowercase()} — bedtime ±${reg.bedtimeSd}m,")
                        append(" wake ±${reg.wakeSd}m over ${reg.nights} nights")
                        trendText?.let { append(". $it") }
                        append(".")
                    },
                    fontFamily = Obs.prose,
                    fontSize = 12.sp,
                    color = colors.muted,
                )
            } ?: trendText?.let {
                Text(it + ".", fontFamily = Obs.prose, fontSize = 12.sp, color = colors.muted)
            }
        } else {
            // The seed's honest state, in the new grammar: the status word carries
            // "Accumulating", the line carries the scored-night count.
            Text(
                "${health.scoredNights} scored " +
                    (if (health.scoredNights == 1) "night" else "nights") +
                    " so far; ${SleepHealth.MIN_SCORED_NIGHTS} are needed for a trend.",
                style = ObsText.body.copy(fontSize = 13.sp),
                color = colors.ink2,
            )
        }
    }
}

/**
 * The recovery band, in percent (ticket 17): one ±5% noise band drives BOTH the note
 * sentence's variants and the caption's tone colour, so a caption and the sentence can
 * never disagree. It is tighter than the palette's default ±8% noticeability threshold
 * because the ticket's worked example (HRV -25%, resting HR +6%) has to read dipping
 * with both captions coral; ±8% would grey the +6% caption next to a "steady" sentence.
 */
internal const val RECOVERY_BAND_PCT = 5.0

/**
 * The recovery note sentence over the two vital deltas (ticket 17): HRV up or resting
 * HR down beyond the band is recovery improving, the mirror is dipping (dipping wins
 * when the two conflict), anything inside the band is steady. Null when either delta
 * is missing — no card, no sentence. Pure — unit-tested; behavioural tone per
 * data/Coaching.kt, never medical.
 */
internal fun recoveryNote(hrvDeltaPct: Double?, rhrDeltaPct: Double?): String? {
    if (hrvDeltaPct == null || rhrDeltaPct == null) return null
    if (!hrvDeltaPct.isFinite() || !rhrDeltaPct.isFinite()) return null
    val hrvBad = hrvDeltaPct < -RECOVERY_BAND_PCT
    val rhrBad = rhrDeltaPct > RECOVERY_BAND_PCT
    val hrvGood = hrvDeltaPct > RECOVERY_BAND_PCT
    val rhrGood = rhrDeltaPct < -RECOVERY_BAND_PCT
    return when {
        hrvBad || rhrBad -> "Recovery dipping, take it easy."
        hrvGood || rhrGood -> "Recovery improving, keep the rhythm."
        else -> "Recovery steady, hold the routine."
    }
}

/** `+6% vs baseline` / `-25% vs baseline`; null when the delta is missing. */
internal fun deltaCaption(deltaPct: Double?): String? {
    if (deltaPct == null || !deltaPct.isFinite()) return null
    val sign = if (deltaPct >= 0) "+" else ""
    return "$sign${fmt(deltaPct)}% vs baseline"
}

/**
 * One vital-delta card (ticket 17): eyebrow tag, big ink value with its unit, and the
 * delta caption in the band's tone colour — HRV reads goodWhenPositive, resting HR the
 * mirror (a rise is the bad direction). The caller omits the card when the Trend is
 * empty; the caption itself only renders when a delta exists.
 */
@Composable
fun VitalDeltaCard(
    tag: String,
    trend: Trend,
    unit: String,
    goodWhenPositive: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = Obs.colors
    val latest = trend.latest ?: return
    Column(modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ObsTag(tag)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                fmt(latest),
                fontFamily = Obs.ui,
                fontSize = 26.sp,
                fontWeight = FontWeight.Medium,
                color = colors.ink,
            )
            Spacer(Modifier.width(6.dp))
            Text(unit, fontFamily = Obs.ui, fontSize = 11.sp, color = colors.ink2)
        }
        deltaCaption(trend.deltaPct)?.let { caption ->
            Text(
                caption,
                fontFamily = Obs.ui,
                fontSize = 12.sp,
                color = colors.tone(trend.deltaPct, goodWhenPositive, threshold = RECOVERY_BAND_PCT),
            )
        }
    }
}

/** The recovery note card: the behavioural sentence in the narrative serif. */
@Composable
fun RecoveryNoteCard(note: String, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    Column(modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ObsTag("recovery")
        Text(note, fontFamily = Obs.serif, fontSize = 16.sp, color = colors.ink)
    }
}



/** Symptom Radar — the on-device illness detection readout. */
@Composable
fun IllnessCard(illness: IllnessResult, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    val tone = when (illness.trafficLight) {
        "MAJOR_SIGNS" -> colors.alert
        "MINOR_SIGNS" -> colors.bad
        else -> colors.good
    }
    Column(modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ObsTag("symptom radar")
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(8.dp).background(tone, CircleShape))
        }
        Text(illnessCopy(illness), fontFamily = Obs.prose, fontSize = 14.sp, color = colors.ink)
        if (!illness.available) return@Column
        for (b in illness.biomarkers) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        biomarkerName(b.type),
                        fontFamily = Obs.ui,
                        fontSize = 11.sp,
                        color = colors.ink2,
                    )
                    Text(
                        "%.1f".format(b.value) + (b.reason?.let { " · ${it.lowercase()}" } ?: ""),
                        fontFamily = Obs.ui,
                        fontSize = 11.sp,
                        color = if (b.indicatesSymptoms) colors.bad else colors.ink2,
                    )
                }
                RangeTrack(b.value, b.lower, b.upper, b.indicatesSymptoms)
            }
        }
    }
}

/**
 * Whether the cardiovascular card would hold anything besides its header (ticket 18):
 * vascular age (with its vs-your-age companion), pulse-wave velocity, segments, or
 * vo₂max. The caller omits the whole card when this is false — an empty card is exactly
 * what the trim is getting rid of. Pure — unit-tested.
 */
internal fun cardioHasContent(cardio: Cardio?, fitness: Fitness?): Boolean =
    cardio?.vascularAge != null ||
        cardio?.pwvMs != null ||
        cardio?.segments != null ||
        fitness?.vo2max != null

/**
 * The cardiovascular readout: only the stats that exist (ticket 18 dropped the
 * "needs the on-device model build" note, and Home hides the card entirely when nothing
 * would remain under the header). Vascular age carries its vs-your-age companion when a
 * chronological age exists to compare against.
 */
@Composable
fun CardioCard(cardio: Cardio?, fitness: Fitness?, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    Column(modifier.fillMaxWidth().obsCard(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Rule("cardiovascular")
        cardio?.vascularAge?.let { age ->
            ObsStat("vascular age", "%.1f".format(age), accent = colors.ink)
            cardio.chronologicalAge?.let { chrono ->
                val delta = age - chrono
                val years = "%.1f".format(abs(delta))
                ObsStat(
                    "vs your age",
                    if (delta <= 0) "$years yr younger" else "$years yr older",
                    accent = if (delta <= 0) colors.good else colors.bad,
                )
            }
        }
        cardio?.pwvMs?.let { ObsStat("pulse-wave velocity", "%.1f m/s".format(it)) }
        cardio?.segments?.let { ObsStat("segments analysed", "$it") }
        fitness?.vo2max?.let { ObsStat("vo₂max", "%.1f".format(it)) }
    }
}

// debtStateCopy lived here until redesign 7: the restyled debt card states the band
// with the colored band word instead of a sentence, and the same advice already
// fires through SleepCoaching.tips. Nothing else rendered it, so it is gone.

internal fun illnessCopy(illness: IllnessResult): String = when (illness.status) {
    "MAJOR_SIGNS" -> "Several biomarkers are outside your normal range."
    "MINOR_SIGNS" -> "A biomarker or two is drifting from your normal range."
    "NO_SIGNS" -> "Nothing unusual in last night's biomarkers."
    "MISSING_LAST_NIGHT_SLEEP" -> "No sleep recorded last night, so there is nothing to compare."
    else -> "Not enough recent nights to establish your normal range yet."
}

internal fun biomarkerName(type: String): String = when (type) {
    "AverageBreath" -> "respiratory rate"
    "LowestHeartRate" -> "lowest heart rate"
    "AverageHrv" -> "hrv"
    "TemperatureDeviation" -> "skin temp deviation"
    else -> type
}
