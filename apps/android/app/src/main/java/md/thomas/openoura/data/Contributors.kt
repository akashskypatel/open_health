package md.thomas.openoura.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Presentation layer for the transparent sleep score. [sleep_score::score_night] already
 * emits every component (`key`, `score`, applied `weight`, `detail`); this ranks them by
 * what they actually contributed (score × weight) and derives the human label and
 * one-line caption, so the UI shows *why* the score is what it is without inventing any
 * math of its own. Pure functions — unit-tested without Compose.
 */

data class Contributor(
    val key: String,
    val label: String,
    val score: Int,
    val weight: Double,
    val contribution: Double,
    val caption: String,
)

object ScoreContributors {

    private val labels = mapOf(
        "duration" to "Total sleep",
        "efficiency" to "Efficiency",
        "onset_latency" to "Sleep onset",
        "waso" to "Wake after onset",
        "awakenings" to "Awakenings",
        "architecture" to "Sleep architecture",
        "physiology" to "Physiology vs baseline",
    )

    /** Contributors ordered by real contribution to the total, strongest first. */
    fun of(score: SleepScore?): List<Contributor> =
        score?.components.orEmpty()
            .map { c ->
                val s = c.score ?: 0.0
                val w = c.weight ?: 0.0
                Contributor(
                    key = c.key,
                    label = labels[c.key] ?: c.key,
                    score = s.toInt(),
                    weight = w,
                    contribution = s * w,
                    caption = caption(c),
                )
            }
            .sortedByDescending { it.contribution }

    /**
     * Cosmetic quality label beside the numeric score (Oura shows one; ours is a plain
     * banding of the transparent score, not a second model). Thresholds are ours, not
     * the papers': the score's own scale tops out around 90+ for a genuinely great night.
     */
    fun qualityLabel(score: Int?): String? = when {
        score == null -> null
        score >= 85 -> "Restorative"
        score >= 70 -> "Good"
        score >= 50 -> "Fair"
        else -> "Poor"
    }

    private fun kotlinx.serialization.json.JsonObject?.num(key: String): Double? =
        this?.get(key)?.jsonPrimitive?.doubleOrNull

    private fun kotlinx.serialization.json.JsonObject?.pair(key: String): List<Double> =
        (this?.get(key) as? JsonArray)?.mapNotNull { it.jsonPrimitive.doubleOrNull }.orEmpty()

    private fun signed(v: Double): String = (if (v >= 0) "+" else "") + "%.1f".format(v)

    private fun caption(c: ScoreComponent): String {
        val d = c.detail
        return when (c.key) {
            "duration" -> {
                val h = d.num("value_h")
                val rec = d.pair("recommended_h")
                if (h != null && rec.size == 2) {
                    "%.1f h vs %d–%d h recommended".format(h, rec[0].toInt(), rec[1].toInt())
                } else "—"
            }
            "efficiency" -> {
                val v = d.num("value_pct")
                val ok = d.num("appropriate_at_or_above")
                if (v != null && ok != null) "%d%% · %d%%+ is appropriate".format(v.toInt(), ok.toInt()) else "—"
            }
            "onset_latency", "waso" -> {
                val v = d.num("value_min")
                val ok = d.num("appropriate_at_or_below")
                if (v != null && ok != null) "%d min · ≤%d min is appropriate".format(v.toInt(), ok.toInt()) else "—"
            }
            "awakenings" -> d.num("value")?.let { "${it.toInt()}" } ?: "—"
            "architecture" -> buildString {
                d.num("deep_pct")?.let { append("deep ${it.toInt()}%") }
                d.num("rem_pct")?.let {
                    if (isNotEmpty()) append(" · ")
                    append("rem ${it.toInt()}%")
                }
            }.ifEmpty { "—" }
            "physiology" -> buildString {
                d.num("rhr_z")?.let { append("rhr z ${signed(it)}") }
                d.num("hrv_z")?.let {
                    if (isNotEmpty()) append(" · ")
                    append("hrv z ${signed(it)}")
                }
            }.ifEmpty { "—" }
            else -> "—"
        }
    }
}