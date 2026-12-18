package md.thomas.openoura.data

import java.time.LocalDate

/**
 * Long-term "sleep health": what the last few weeks of nights say about the wearer's
 * sleep as a whole — a typical score, its direction of travel, and how regular the
 * schedule is. Pure aggregation over the stored nightly scores (the live database
 * accumulates them; sleep debt already proves the windowing works). No model, no new
 * sensor data.
 */
object SleepHealth {

    /** The aggregation window, matching the sleep-debt card. */
    const val WINDOW_DAYS = 14

    /** Scored nights needed before a trend/band is reported. */
    const val MIN_SCORED_NIGHTS = 3

    /** The teaser's "Typical sleep score: NN" sub-chip only once enough nights exist. */
    fun typicalChipVisible(scoredNights: Int): Boolean = scoredNights >= MIN_SCORED_NIGHTS

    data class Overview(
        /** Median nightly score over the window; null when nothing was scored. */
        val typicalScore: Int?,
        val scoredNights: Int,
        /** Main sleeps in the window (denominator for the accumulating copy). */
        val windowNights: Int,
        /** Recent-half median minus earlier-half median, in score points; null when thin. */
        val trend: Double?,
        /** Schedule consistency, from [SleepRegularity]; null on thin history. */
        val regularity: SleepRegularity.Rating?,
        /** "Looking good" / "Mixed" / "Needs attention"; null while accumulating. */
        val band: String?,
        val windowDays: Int,
    )

    fun overview(nights: List<NightRow>, regularity: SleepRegularity.Rating?): Overview {
        val windowed = window(nights, WINDOW_DAYS)
        val scores = windowed.mapNotNull { it.scoreOutOf100?.toDouble() }.sorted()
        val typical = scores.takeIf { it.isNotEmpty() }?.let { medianOf(it)!!.toInt() }
        // Trend only once there are at least two halves worth comparing.
        val trend = if (scores.size >= MIN_SCORED_NIGHTS + 1) {
            val half = scores.size / 2
            medianOf(scores.drop(half))!! - medianOf(scores.take(half))!!
        } else {
            null
        }
        val band = when {
            typical == null || scores.size < MIN_SCORED_NIGHTS -> null
            typical >= 80 && regularity?.label != "Irregular" -> "Looking good"
            typical >= 65 -> "Mixed"
            else -> "Needs attention"
        }
        return Overview(typical, scores.size, windowed.mainSleeps().size, trend, regularity, band, WINDOW_DAYS)
    }

    /** Nights whose onset date falls in the [WINDOW_DAYS] days ending at the newest night. */
    internal fun window(nights: List<NightRow>, windowDays: Int): List<NightRow> {
        val dates = nights.mapNotNull { parseYmd(it.ymd ?: it.date?.take(10)) }
        val newest = dates.maxOrNull() ?: return emptyList()
        val oldest = newest.minusDays((windowDays - 1).toLong())
        return nights.filter { n ->
            val d = parseYmd(n.ymd ?: n.date?.take(10))
            d != null && d in oldest..newest
        }
    }

    private fun parseYmd(s: String?): LocalDate? =
        s?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    private fun medianOf(sorted: List<Double>): Double? {
        if (sorted.isEmpty()) return null
        return if (sorted.size % 2 == 1) sorted[sorted.size / 2]
        else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
    }
}