package md.thomas.openoura.data

import kotlin.math.min
import kotlin.math.round

/**
 * Rule-based adaptive coaching over metrics the report already shows — the effort-style
 * guidance layer (what Oura's conditional advice does), with no new data and no model.
 *
 * Tone contract: advice is behavioural (bedtime, wind-down, effort), never medical.
 * Each tip is `<title> — <actionable sentence>`; at most [MAX_TIPS] fire per night,
 * ordered by how much they matter to the score (debt and duration first, colour
 * commentary last). Pure functions — unit-tested without Compose.
 */

data class CoachingTip(val title: String, val body: String) {
    val line: String get() = "$title — $body"
}

object SleepCoaching {

    const val MAX_TIPS = 4

    fun tips(
        night: NightRow,
        m: SleepMetrics?,
        debt: SleepDebtSummary?,
        contributors: List<Contributor>,
    ): List<CoachingTip> {
        val out = ArrayList<CoachingTip>()
        fun comp(key: String): Contributor? = contributors.firstOrNull { it.key == key }
        val score = night.scoreOutOf100

        // ── recovery debt (windowed, like the sleep-debt card) ──────────────────────
        // A running deficit is the thing that most changes tomorrow's night.
        if (debt != null && debt.valid && debt.debtMin >= 60.0) {
            out.add(
                CoachingTip(
                    "Repay the deficit",
                    "You're about ${mins(debt.debtMin)} short across the last ${debt.windowDays} days. " +
                        "An earlier night tonight does more than weekend catch-up sleep.",
                )
            )
        }

        // ── duration vs efficiency are mutually exclusive on purpose ────────────────
        // A long time in bed with low efficiency needs a TIGHTER window, not a longer
        // one; firing both would give contradictory advice.
        val eff = night.efficiency
        val dur = comp("duration")
        if (eff == null || eff >= 85.0) {
            val shortNight = dur?.let { it.score < 60 }
                ?: (m != null && m.asleepMin < 7.0 * 60)
            if (shortNight) {
                out.add(
                    CoachingTip(
                        "Protect your sleep window",
                        "You slept ${mins(m?.asleepMin)}; adults need 7–9 h. " +
                            "Sliding bedtime 30 minutes earlier is the cheapest lever there is.",
                    )
                )
            }
        } else if (eff < 85.0) {
            val awakeInBed = night.inBedH?.let { it * 60 - (m?.asleepMin ?: it * 60) }
            out.add(
                CoachingTip(
                    "Tighten the window",
                    "Efficiency was ${eff.toInt()}%" +
                        (awakeInBed?.takeIf { it > 0 }?.let { ", with about ${mins(it)} awake in bed" } ?: "") +
                        ". A slightly shorter window, spent asleep, consolidates the night.",
                )
            )
        }

        // ── onset latency (Ohayon 2017: >30 min is the trouble band) ────────────────
        if (m != null && m.solMin > 30.0) {
            out.add(
                CoachingTip(
                    "Wind down earlier",
                    "Falling asleep took ${mins(m.solMin)}. Dim lights and screens 60 minutes " +
                        "before bed, and if sleep hasn't come after ~20 minutes, get up briefly.",
                )
            )
        }

        // ── middle-of-the-night waking ───────────────────────────────────────────────
        if (m != null && (m.wasoMin > 45.0 || m.fragIndex > 10.0)) {
            out.add(
                CoachingTip(
                    "Calm the middle of the night",
                    "You were awake ${mins(m.wasoMin)} after onset. Keep the room dark and cool, " +
                        "and keep alcohol away from the second half of the night — both fragment it.",
                )
            )
        }

        // ── physiology off baseline: the classic "don't force it" night ─────────────
        val phys = comp("physiology")
        if (phys != null && phys.score < 55.0) {
            out.add(
                CoachingTip(
                    "Don't force it",
                    "Resting heart rate and HRV are off your baseline. Easy movement and an " +
                        "early night today beat training through it.",
                )
            )
        }

        // ── restlessness ─────────────────────────────────────────────────────────────
        val restlessMin = night.restlessSeconds?.let { it / 60.0 }
        if (restlessMin != null && restlessMin > 15.0) {
            out.add(
                CoachingTip(
                    "Settle the night",
                    "You moved for ${mins(restlessMin)} during sleep. A cooler room and an earlier, " +
                        "lighter dinner both calm it.",
                )
            )
        }

        // ── nothing to fix: reinforce what worked ───────────────────────────────────
        if (out.isEmpty() && score != null && score >= 80) {
            out.add(
                CoachingTip(
                    "Bank it",
                    "A solid night at $score/100. Whatever tonight looked like — repeat it.",
                )
            )
        }

        return out.take(MAX_TIPS)
    }

    /** `6h 43m` / `54m` — same shape as the report's clinical readouts. */
    private fun mins(minutes: Double?): String {
        if (minutes == null || !minutes.isFinite()) return "—"
        val total = round(minutes).toInt()
        return if (total >= 60) "${total / 60}h ${"%02d".format(total % 60)}m" else "${total}m"
    }
}

/**
 * Oura-style short imperative serif headline per coaching rule (redesign ticket 5): the
 * dominant — i.e. top — tip decides the night's title; the score band is the fallback when
 * no rule fires. Pure data, unit-tested; the report renders it in `Obs.serif`.
 */
fun headlineForRule(tipTitle: String): String = when (tipTitle) {
    "Repay the deficit" -> "Bank more sleep"
    "Protect your sleep window" -> "Protect your window"
    "Tighten the window" -> "Tighten the window"
    "Wind down earlier" -> "Wind down earlier"
    "Calm the middle of the night" -> "Calm the night"
    "Don't force it" -> "Don't force it"
    "Settle the night" -> "Settle the night"
    "Bank it" -> "Bank it"
    else -> tipTitle
}

/** Fallback headline per score band, for nights no coaching rule fired on. */
fun bandHeadline(score: Int?): String = when {
    score == null -> "Tonight's plan"
    score >= 85 -> "Keep it up"
    score >= 70 -> "Hold the rhythm"
    score >= 50 -> "Steady the week"
    else -> "Start tonight"
}

/** The interpretation block's serif headline: dominant rule first, band fallback. */
fun interpretationHeadline(tips: List<CoachingTip>, score: Int?): String =
    tips.firstOrNull()?.let { headlineForRule(it.title) } ?: bandHeadline(score)

/** Lead prose paragraph: the dominant tip's body, else the first interpretation line. */
fun interpretationLead(tips: List<CoachingTip>, lines: List<String>): String? =
    tips.firstOrNull()?.body ?: lines.firstOrNull()

/** Long-form advice for the info callout: the remaining tips plus the interpretation. */
fun interpretationLongForm(tips: List<CoachingTip>, lines: List<String>): List<String> =
    tips.drop(1).map { it.line } + lines

/**
 * The nighttime-breathing section's serif headline (redesign ticket 9): bucket → the
 * capture's short phrase. Pure — unit-tested.
 */
fun breathHeadline(level: String?): String = when (level) {
    "none" -> "Steady"
    "few", "occasional" -> "Mostly steady"
    "frequent" -> "Varied"
    else -> "Mostly steady"
}

/**
 * X positions (0..1 fractions of the axis) for the breathing timeline's disturbance
 * ticks. The core emits aggregate counts — disturbed out of total windows — not
 * per-window flags, so the ticks spread evenly across the night: a density read, not
 * per-window truth (documented deviation). Pure — unit-tested.
 */
fun breathDotFractions(disturbed: Int, total: Int): List<Float> {
    if (disturbed <= 0 || total <= 0) return emptyList()
    val n = min(disturbed, total)
    return (0 until n).map { i ->
        val index = i.toLong() * total / n
        ((index + 0.5) / total).toFloat()
    }
}