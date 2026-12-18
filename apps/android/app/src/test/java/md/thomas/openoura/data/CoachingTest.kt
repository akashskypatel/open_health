package md.thomas.openoura.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The coaching rules layer: which conditions fire which tip, in what order, capped at
 * [SleepCoaching.MAX_TIPS]. Pure functions — no Compose, no DB.
 */
class CoachingTest {

    private fun metrics(
        asleepMin: Double = 400.0,
        solMin: Double = 8.0,
        wasoMin: Double = 10.0,
        fragIndex: Double = 2.0,
    ) = SleepMetrics(
        asleepMin = asleepMin,
        solMin = solMin,
        remLatencyMin = null,
        wasoMin = wasoMin,
        awakenings = 2,
        cycles = 4,
        fragIndex = fragIndex,
        deepFirstHalfPct = null,
        remFirstHalfPct = null,
    )

    private fun contrib(key: String, score: Double, weight: Double = 0.2) =
        Contributor(key, key, score.toInt(), weight, score * weight, "—")

    private fun night(
        score: Int? = 70,
        efficiency: Double? = 90.0,
        inBedH: Double? = 7.5,
        restlessSeconds: Int? = 300,
    ) = NightRow(
        sleepScore = score?.let { SleepScore(it.toDouble()) },
        efficiency = efficiency,
        inBedH = inBedH,
        restlessSeconds = restlessSeconds,
    )

    @Test
    fun `a good night with nothing to fix gets the reinforcement tip`() {
        val tips = SleepCoaching.tips(night(score = 88), metrics(asleepMin = 460.0), null, emptyList())
        assertEquals(listOf("Bank it"), tips.map { it.title })
    }

    @Test
    fun `no metrics means no tips and no crash`() {
        assertTrue(SleepCoaching.tips(night(), null, null, emptyList()).isEmpty())
    }

    @Test
    fun `short sleep with good efficiency protects the window`() {
        val tips = SleepCoaching.tips(
            night(score = 55, efficiency = 90.0),
            metrics(asleepMin = 5.5 * 60),
            null,
            listOf(contrib("duration", 40.0)),
        )
        assertEquals(listOf("Protect your sleep window"), tips.map { it.title })
    }

    @Test
    fun `low efficiency tightens the window and never also extends it`() {
        val tips = SleepCoaching.tips(
            night(score = 67, efficiency = 76.0, inBedH = 9.0),
            metrics(asleepMin = 6.75 * 60),
            null,
            listOf(contrib("duration", 79.0), contrib("efficiency", 45.0)),
        )
        val titles = tips.map { it.title }
        assertTrue("efficiency tip must fire: $titles", "Tighten the window" in titles)
        assertTrue("contradictory duration tip must NOT fire: $titles", "Protect your sleep window" !in titles)
        assertTrue(tips.first { it.title == "Tighten the window" }.body.contains("2h 15m"))
    }

    @Test
    fun `long onset latency and choppy middle nights each get their tip`() {
        val tips = SleepCoaching.tips(
            night(score = 60, efficiency = 90.0, restlessSeconds = 30 * 60),
            metrics(solMin = 45.0, wasoMin = 70.0),
            null,
            emptyList(),
        )
        val titles = tips.map { it.title }
        assertTrue(titles.contains("Wind down earlier"))
        assertTrue(titles.contains("Calm the middle of the night"))
        assertTrue(titles.contains("Settle the night"))
    }

    @Test
    fun `off-baseline physiology is the don't-force-it night`() {
        val tips = SleepCoaching.tips(
            night(score = 60, efficiency = 90.0),
            metrics(asleepMin = 460.0),
            null,
            listOf(contrib("physiology", 40.0)),
        )
        assertEquals(listOf("Don't force it"), tips.map { it.title })
    }

    @Test
    fun `debt outranks everything and the list is capped`() {
        val debt = SleepDebtSummary(
            debtMin = 180.0, valid = true, needH = 8.0, windowDays = 14,
        )
        val tips = SleepCoaching.tips(
            night(score = 40, efficiency = 70.0),
            metrics(asleepMin = 5.0 * 60, solMin = 40.0, wasoMin = 60.0),
            debt,
            listOf(contrib("physiology", 30.0), contrib("duration", 30.0)),
        )
        assertEquals(SleepCoaching.MAX_TIPS, tips.size)
        assertEquals("Repay the deficit", tips.first().title)
    }

    @Test
    fun `invalid or small debt does not fire`() {
        val small = SleepDebtSummary(debtMin = 30.0, valid = true)
        val invalid = SleepDebtSummary(debtMin = 500.0, valid = false)
        assertTrue(SleepCoaching.tips(night(score = 85), metrics(), small, emptyList()).none { it.title == "Repay the deficit" })
        assertTrue(SleepCoaching.tips(night(score = 85), metrics(), invalid, emptyList()).none { it.title == "Repay the deficit" })
    }

    // ── ticket 5: serif headline mapping ─────────────────────────────────────

    @Test
    fun `every coaching rule maps to a short serif headline`() {
        assertEquals("Bank more sleep", headlineForRule("Repay the deficit"))
        assertEquals("Protect your window", headlineForRule("Protect your sleep window"))
        assertEquals("Tighten the window", headlineForRule("Tighten the window"))
        assertEquals("Wind down earlier", headlineForRule("Wind down earlier"))
        assertEquals("Calm the night", headlineForRule("Calm the middle of the night"))
        assertEquals("Don't force it", headlineForRule("Don't force it"))
        assertEquals("Settle the night", headlineForRule("Settle the night"))
        assertEquals("Bank it", headlineForRule("Bank it"))
        assertEquals("Unknown rule", headlineForRule("Unknown rule"))
    }

    @Test
    fun `band fallback headlines cover every score band`() {
        assertEquals("Keep it up", bandHeadline(90))
        assertEquals("Hold the rhythm", bandHeadline(75))
        assertEquals("Steady the week", bandHeadline(55))
        assertEquals("Start tonight", bandHeadline(30))
        assertEquals("Tonight's plan", bandHeadline(null))
    }

    @Test
    fun `headline follows the dominant tip and falls back to the band`() {
        val tips = listOf(CoachingTip("Don't force it", "body"), CoachingTip("Bank it", "body2"))
        assertEquals("Don't force it", interpretationHeadline(tips, 80))
        assertEquals("Hold the rhythm", interpretationHeadline(emptyList(), 75))
    }

    @Test
    fun `lead and long-form split the interpretation`() {
        val tips = listOf(CoachingTip("Tighten the window", "lead body"), CoachingTip("Bank it", "more"))
        val lines = listOf("line one", "line two")
        assertEquals("lead body", interpretationLead(tips, lines))
        assertEquals(listOf("Bank it — more", "line one", "line two"), interpretationLongForm(tips, lines))
        assertEquals("line one", interpretationLead(emptyList(), lines))
        assertEquals(emptyList<String>(), interpretationLongForm(emptyList(), emptyList()))
    }
}