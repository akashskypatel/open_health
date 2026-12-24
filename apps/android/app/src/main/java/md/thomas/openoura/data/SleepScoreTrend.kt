package md.thomas.openoura.data

import java.time.LocalDate

/**
 * Home-screen sleep-score trend (redesign ticket 53): the per-wake-morning score series
 * the trend card draws, pre-windowed and gap-honest.
 *
 * The chart's domain is the calendar between the oldest kept day and the newest, so a
 * night the app never scored stays VISIBLE as a gap — the line breaks there instead of
 * connecting two scored nights over the hole, which would invent the missing shape.
 */

/** One calendar slot of the trend: [score] null = this morning has no score (a gap). */
data class ScoreTrendDay(val date: String, val score: Int?, val scoredNightId: String?)

/**
 * One entry per wake-morning over the last [maxDays] calendar days of the nights' span:
 * the longest *scored* night of that morning (same rule as [Summary.nightForDay], so the
 * home hero's number and the trend dot for today cannot disagree), null score where the
 * morning has no night or no score. Unscored nights still mark their morning as
 * "present but unscored" — that is what makes the gap honest. Leading and trailing
 * unscored slots are dropped: empty space at the right edge would read as "no trend".
 */
fun sleepScoreTrend(nights: List<NightRow>, maxDays: Int = 14): List<ScoreTrendDay> {
    if (maxDays < 2) return emptyList()
    data class Best(val inBed: Double, val score: Int, val id: String)
    val byDay = HashMap<String, Best>()
    val scoredPresent = HashSet<String>()
    for (n in nights) {
        val day = n.ymd ?: continue
        val ymd = day.split("-").mapNotNull { it.toIntOrNull() }
        if (ymd.size != 3) continue
        // Wake-morning, mirroring Summary.wakeYmd so both home widgets index the same day.
        val morning = if (n.start != null && n.end != null && n.end < n.start) {
            LocalDate.of(ymd[0], ymd[1], ymd[2]).plusDays(1).format(Summary.YMD)
        } else {
            day
        }
        scoredPresent += morning
        val score = n.scoreOutOf100 ?: continue
        val dur = n.inBedH ?: 0.0
        val best = byDay[morning]
        if (best == null || dur > best.inBed) byDay[morning] = Best(dur, score, n.id)
    }
    val days = (byDay.keys + scoredPresent).sorted()
    if (days.isEmpty()) return emptyList()
    val first = LocalDate.parse(days.first(), Summary.YMD)
    val last = LocalDate.parse(days.last(), Summary.YMD)
    val start = last.minusDays((maxDays - 1).toLong()).coerceAtLeast(first)
    val out = ArrayList<ScoreTrendDay>()
    var d = start
    while (d <= last) {
        val k = d.format(Summary.YMD)
        val best = byDay[k]
        out += ScoreTrendDay(k, best?.score, best?.id)
        d = d.plusDays(1)
    }
    while (out.isNotEmpty() && out.last().score == null) out.removeAt(out.lastIndex)
    while (out.isNotEmpty() && out.first().score == null) out.removeAt(0)
    return out
}
