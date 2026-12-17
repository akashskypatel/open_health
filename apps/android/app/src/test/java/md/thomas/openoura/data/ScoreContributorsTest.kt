package md.thomas.openoura.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the contributor presentation layer: the ranking is contribution (score × applied
 * weight), the captions trace to each component's `detail` (so a rename in
 * crates/oura-summary/src/sleep_score.rs fails here instead of silently rendering "—").
 */
class ScoreContributorsTest {

    private val seed = SummaryJson.decodeFromString<Summary>(
        """{"nights":[{"sleep_score":{
            "score":67.0,
            "components":[
              {"key":"duration","score":56.0,"weight":0.43,
               "detail":{"value_h":6.7,"recommended_h":[7.0,9.0]}},
              {"key":"efficiency","score":85.0,"weight":0.29,
               "detail":{"value_pct":76.0,"appropriate_at_or_above":85}},
              {"key":"onset_latency","score":100.0,"weight":0.14,
               "detail":{"value_min":9.0,"appropriate_at_or_below":15}},
              {"key":"waso","score":35.0,"weight":0.21,
               "detail":{"value_min":127.0,"appropriate_at_or_below":20}},
              {"key":"architecture","score":61.0,"weight":0.14,
               "detail":{"deep_pct":10.0,"rem_pct":17.0}},
              {"key":"physiology","score":74.0,"weight":0.14,
               "detail":{"rhr_z":0.4,"hrv_z":-0.2}}
            ],
            "basis":"published norms (NSF 2015/2017, Boulos 2019)"}}]}"""
    ).nights.single()

    @Test
    fun `ranks contributors by real contribution, strongest first`() {
        val cs = ScoreContributors.of(seed.sleepScore)
        // contributions: efficiency .29*85=24.65, duration .43*56=24.08,
        // onset_latency .14*100=14.0, physiology .14*74=10.36,
        // architecture .14*61=8.54, waso .21*35=7.35 — ordered by contribution,
        // not by raw score.
        assertEquals(
            listOf("efficiency", "duration", "onset_latency", "physiology", "architecture", "waso"),
            cs.map { it.key },
        )
        assertEquals(24.65, cs.first().contribution, 0.01)
        assertEquals("Efficiency", cs.first().label)
    }

    @Test
    fun `captions trace to the component detail`() {
        val byKey = ScoreContributors.of(seed.sleepScore).associateBy { it.key }
        assertEquals("6.7 h vs 7–9 h recommended", byKey.getValue("duration").caption)
        assertEquals("76% · 85%+ is appropriate", byKey.getValue("efficiency").caption)
        assertEquals("9 min · ≤15 min is appropriate", byKey.getValue("onset_latency").caption)
        assertEquals("127 min · ≤20 min is appropriate", byKey.getValue("waso").caption)
        assertEquals("deep 10% · rem 17%", byKey.getValue("architecture").caption)
        assertEquals("rhr z +0.4 · hrv z -0.2", byKey.getValue("physiology").caption)
    }

    @Test
    fun `missing or partial detail degrades to a placeholder, never a crash`() {
        val night = SummaryJson.decodeFromString<Summary>(
            """{"nights":[{"sleep_score":{"score":50.0,
                "components":[{"key":"duration","score":50.0,"weight":1.0}]}}]}"""
        ).nights.single()
        val c = ScoreContributors.of(night.sleepScore).single()
        assertEquals("—", c.caption)
        assertEquals(50, c.score)
    }

    @Test
    fun `no score means no contributors and no quality label`() {
        assertTrue(ScoreContributors.of(null).isEmpty())
        assertTrue(ScoreContributors.of(SleepScore()).isEmpty())
        assertNull(ScoreContributors.qualityLabel(null))
    }

    @Test
    fun `quality label bands`() {
        assertEquals("Restorative", ScoreContributors.qualityLabel(85))
        assertEquals("Good", ScoreContributors.qualityLabel(70))
        assertEquals("Fair", ScoreContributors.qualityLabel(50))
        assertEquals("Poor", ScoreContributors.qualityLabel(49))
        assertEquals("Fair", ScoreContributors.qualityLabel(67))
    }
}