package md.thomas.openoura.ui

import md.thomas.openoura.data.VitalKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ticket 3 (app-shell): the nav pill's route<->tab mapping is pure logic; these pin it
 * down the same way the data tests pin the metrics.
 */
class NavPillTest {

    @Test
    fun dayReportLightsTheTabMatchingItsStartTab() {
        assertEquals(NavTab.Sleep, tabFor(Route.DayReport("2026-12-16", true)))
        assertEquals(NavTab.Activity, tabFor(Route.DayReport("2026-12-16", false)))
    }

    @Test
    fun vitalRoutesLightHeartAndHrv_otherVitalsLightNothing() {
        assertEquals(NavTab.Heart, tabFor(Route.Vital(VitalKind.HEART_RATE)))
        assertEquals(NavTab.Hrv, tabFor(Route.Vital(VitalKind.HRV)))
        assertNull(tabFor(Route.Vital(VitalKind.TEMP)))
        assertNull(tabFor(Route.Vital(VitalKind.OXYGEN)))
    }

    @Test
    fun homeAllDaysDebtShowNoActiveTab() {
        assertNull(tabFor(Route.Home))
        assertNull(tabFor(Route.AllDays))
        assertNull(tabFor(Route.SleepDebt))
    }

    @Test
    fun sleepAndActivityTabsOpenTheLatestDay_fallingHomeWithoutOne() {
        assertEquals(Route.DayReport("2026-12-16", true), routeFor(NavTab.Sleep, "2026-12-16"))
        assertEquals(Route.DayReport("2026-12-16", false), routeFor(NavTab.Activity, "2026-12-16"))
        assertEquals(Route.Home, routeFor(NavTab.Sleep, null))
        assertEquals(Route.Home, routeFor(NavTab.Activity, null))
    }

    @Test
    fun heartAndHrvTabsGoToTheirDestinations() {
        assertEquals(Route.Vital(VitalKind.HEART_RATE), routeFor(NavTab.Heart, null))
        assertEquals(Route.Vital(VitalKind.HRV), routeFor(NavTab.Hrv, "2026-12-16"))
    }

    @Test
    fun pillShowsOnPrimaryDestinationsOnly() {
        assertTrue(pillVisible(Route.Home))
        assertTrue(pillVisible(Route.DayReport("2026-12-16", true)))
        assertTrue(pillVisible(Route.AllDays))
        assertTrue(pillVisible(Route.SleepDebt))
        assertTrue(pillVisible(Route.Vital(VitalKind.HRV)))
        assertFalse(pillVisible(Route.Sync))
        assertFalse(pillVisible(Route.Profile))
    }
}
