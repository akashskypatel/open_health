package md.thomas.openoura.data

/**
 * Circadian-style ideal-bedtime heuristic over the stored bedtime/wake history — no
 * model, no new data. The idea: your body already tells you when to sleep; the
 * recommendation anchors on your own typical wake time and subtracts the sleep you
 * actually need plus a standard onset allowance, then rounds to a 15-minute grid.
 *
 * Pure functions over [NightRow]s — unit-tested without Compose or the DB.
 */
object IdealBedtime {

    /** A night counts as main sleep at this in-bed length; shorter runs are naps. */
    const val MIN_MAIN_SLEEP_H = 3.0

    /**
     * Default sleep-onset allowance in minutes: the top of Ohayon 2017's appropriate
     * band (≤15 min). Per-night SOL would need staging every night up front; the
     * constant keeps the helper pure over raw night rows and errs conservative.
     */
    const val LATENCY_MIN = 15

    /** Wind-down lead time before the ideal bedtime. */
    const val WIND_DOWN_MIN = 60

    data class Recommendation(
        /** Minutes from local midnight (already wrapped and on the 15-min grid). */
        val bedtimeMin: Int,
        val windDownMin: Int,
        val nightsUsed: Int,
        /** Sleep need in hours the recommendation was built from. */
        val needH: Double,
        /** Typical wake time, minutes from midnight — shown for transparency. */
        val wakeMin: Int,
    )

    /**
     * @param needHOverride the sleep-debt engine's nightly need when it is valid;
     *   otherwise the wearer's median in-bed length stands in as the need proxy
     *   (conservative — it includes time awake in bed — but it is their real rhythm).
     */
    fun recommend(nights: List<NightRow>, needHOverride: Double? = null): Recommendation? {
        val mains = nights.mainSleeps()
        if (mains.isEmpty()) return null
        val wakes = mains.mapNotNull { minuteOfDay(it.end) }
        if (wakes.isEmpty()) return null
        val needH = needHOverride?.takeIf { it.isFinite() && it > 0 }
            ?: mains.mapNotNull { it.inBedH }.median().coerceIn(5.0, 10.0)
        val wake = circularMedian(wakes)
        val raw = wake - needH * 60.0 - LATENCY_MIN
        val gridMin = Math.round(raw / 15.0).toInt() * 15
        val bedtime = ((gridMin % 1440) + 1440) % 1440
        val windDown = (bedtime - WIND_DOWN_MIN + 1440) % 1440
        return Recommendation(bedtime, windDown, mains.size, needH, wake)
    }

    /** Minutes from midnight of an "HH:MM" clock string; null when absent/unparsable. */
    fun minuteOfDay(hm: String?): Int? {
        val parts = hm?.split(":")
        if (parts == null || parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    /** `22:15` from minutes-from-midnight. */
    fun label(minOfDay: Int): String {
        val m = ((minOfDay % 1440) + 1440) % 1440
        return "%02d:%02d".format(m / 60, m % 60)
    }

    /**
     * Median on the circle anchored at noon, so times straddling midnight (23:50 vs
     * 00:10) sit 20 minutes apart instead of 23h40m. Even counts take the upper
     * median — a half-grid nudge on a 15-minute recommendation is immaterial.
     */
    internal fun circularMedian(minutes: List<Int>): Int {
        val anchor = 12 * 60
        val shifted = minutes.map { (((it - anchor) % 1440) + 1440) % 1440 }.sorted()
        val med = shifted[shifted.size / 2]
        return (med + anchor) % 1440
    }

    private fun List<Double>.median(): Double {
        if (isEmpty()) return 0.0
        val s = sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }
}

/** Main-sleep nights only: in-bed length at or above [IdealBedtime.MIN_MAIN_SLEEP_H]. */
internal fun List<NightRow>.mainSleeps(): List<NightRow> =
    filter { (it.inBedH ?: 0.0) >= IdealBedtime.MIN_MAIN_SLEEP_H }

/**
 * Sleep-timing consistency — how steady the wearer's bed and wake times are across
 * nights. Regularity is one of the strongest data-backed sleep-health signals (the
 * wind-abacus literature and cohort studies alike link variable schedules to worse
 * outcomes independent of duration), and it needs no model: circular dispersion of
 * clock times, banded.
 */
object SleepRegularity {

    /** Nights of history the rating is computed over. */
    const val WINDOW_DAYS = 14

    /** Below this many main sleeps there is no honest dispersion to report. */
    const val MIN_NIGHTS = 3

    data class Rating(
        val label: String,
        /** Circular SD of bedtime, minutes. */
        val bedtimeSd: Int,
        /** Circular SD of wake time, minutes. */
        val wakeSd: Int,
        val nights: Int,
    )

    /**
     * Bands on the worse of the two dispersions: ≤30 min Optimal, ≤60 Fair, above that
     * Irregular. The thresholds are ours (documented judgement, not a paper's cutoff):
     * a ±30-min SD means the schedule barely moves night to night; ±60 is a weekend
     * shift; beyond that the body is jet-lagging its own clock weekly.
     */
    fun rating(nights: List<NightRow>, windowDays: Int = WINDOW_DAYS): Rating? {
        val mains = nights
            .mainSleeps()
            .sortedBy { it.ymd ?: it.date?.take(10) ?: "" }
            .takeLast(windowDays)
        if (mains.size < MIN_NIGHTS) return null
        val bedSd = circularSd(mains.mapNotNull { IdealBedtime.minuteOfDay(it.start) })
        val wakeSd = circularSd(mains.mapNotNull { IdealBedtime.minuteOfDay(it.end) })
        val worst = maxOf(bedSd, wakeSd)
        val label = when {
            worst <= 30 -> "Optimal"
            worst <= 60 -> "Fair"
            else -> "Irregular"
        }
        return Rating(label, bedSd, wakeSd, mains.size)
    }

    /**
     * Circular SD in minutes, anchored at noon so a cluster straddling midnight
     * (23:50 / 00:10) measures as neighbours. Population SD — the sample is the whole
     * window, not a sample of it.
     */
    internal fun circularSd(minutes: List<Int>): Int {
        if (minutes.size < 2) return 0
        val anchor = 12 * 60
        val shifted = minutes.map { ((((it - anchor) % 1440) + 1440) % 1440).toDouble() }
        val mean = shifted.average()
        val variance = shifted.sumOf { (it - mean) * (it - mean) } / shifted.size
        return kotlin.math.sqrt(variance).toInt()
    }
}