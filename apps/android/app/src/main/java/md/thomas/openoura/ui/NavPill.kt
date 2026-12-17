package md.thomas.openoura.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.R
import md.thomas.openoura.data.VitalKind

/**
 * The Oura app's floating bottom-navigation pill + sparkle FAB (design spec §3,
 * captures 1000029895-901): five icon slots in a borderless capsule over the page, the
 * active slot underlined, and a circular green FAB to the right. The slots map onto the
 * app's existing destinations (ticket 3): moon → the latest night's sleep report,
 * flame → its activity report, heart/pulse → the heart-rate / HRV trends, leaf →
 * Readiness (which the lite flavor has no models for — honest placeholder screen),
 * sparkle FAB → Sync.
 *
 * The route<->slot mapping and pill visibility are pure functions (tabFor / routeFor /
 * pillVisible) so they can be unit-tested without Compose.
 */
enum class NavTab { Readiness, Sleep, Activity, Heart, Hrv }

/** The tab lit for [route], or none (Home, AllDays, SleepDebt, Readiness show no underline). */
internal fun tabFor(route: Route): NavTab? = when (route) {
    is Route.DayReport -> if (route.sleep) NavTab.Sleep else NavTab.Activity
    is Route.Vital -> when (route.kind) {
        VitalKind.HEART_RATE -> NavTab.Heart
        VitalKind.HRV -> NavTab.Hrv
        else -> null
    }
    else -> null
}

/** Where tapping [tab] goes given the newest day on record; days-less tabs fall home. */
internal fun routeFor(tab: NavTab, latestDay: String?): Route = when (tab) {
    NavTab.Sleep -> latestDay?.let { Route.DayReport(it, true) } ?: Route.Home
    NavTab.Activity -> latestDay?.let { Route.DayReport(it, false) } ?: Route.Home
    NavTab.Heart -> Route.Vital(VitalKind.HEART_RATE)
    NavTab.Hrv -> Route.Vital(VitalKind.HRV)
    NavTab.Readiness -> Route.Readiness
}

/** The pill floats over the primary destinations; utility screens take the whole window. */
internal fun pillVisible(route: Route): Boolean = when (route) {
    Route.Sync, Route.Profile -> false
    else -> true
}

@Composable
fun NavPill(
    selected: NavTab?,
    onSelect: (NavTab) -> Unit,
    onFab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Obs.colors
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .background(c.surface, RoundedCornerShape(percent = 50))
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            NavSlot(NavTab.Readiness, selected, onSelect)
            NavSlot(NavTab.Sleep, selected, onSelect)
            NavSlot(NavTab.Activity, selected, onSelect)
            NavSlot(NavTab.Heart, selected, onSelect)
            NavSlot(NavTab.Hrv, selected, onSelect)
        }
        // Sparkle FAB — Sync. The capture tints it deep green (#2A433F) with a light glyph.
        Box(
            Modifier
                .size(48.dp)
                .background(c.fab, CircleShape)
                .clickable(onClick = onFab),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painterResource(R.drawable.nav_sparkle), "sync",
                Modifier.size(24.dp),
                colorFilter = ColorFilter.tint(c.ink),
            )
        }
    }
}

@Composable
private fun NavSlot(tab: NavTab, selected: NavTab?, onSelect: (NavTab) -> Unit) {
    val c = Obs.colors
    val on = tab == selected
    Column(
        Modifier
            .width(40.dp)
            .clickable { onSelect(tab) },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Image(
            painterResource(iconRes(tab)), tab.label, Modifier.size(24.dp),
            colorFilter = ColorFilter.tint(if (on) c.ink else c.muted),
        )
        // Oura marks the active slot with a short ink underline, not a filled pill.
        Box(
            Modifier
                .size(width = 18.dp, height = 2.dp)
                .background(if (on) c.ink else Color.Transparent),
        )
    }
}

private val NavTab.label: String
    get() = when (this) {
        NavTab.Readiness -> "readiness"
        NavTab.Sleep -> "sleep"
        NavTab.Activity -> "activity"
        NavTab.Heart -> "heart rate"
        NavTab.Hrv -> "hrv"
    }

@Composable
fun ReadinessPlaceholder(onBack: () -> Unit) {
    Sheet("Readiness", onBack) {
        Text(
            "Readiness is computed by on-device models the lite build does not carry. " +
                "Everything the ring measures is still here — see Sleep, Activity, and the " +
                "heart-rate and HRV tabs.",
            fontSize = 15.sp,
            color = Obs.colors.ink2,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}

// Icons are hand-drawn vector drawables in res/drawable (Oura's own glyphs are
// proprietary, and no icon library is in the dependency set). They ship white and get
// tinted ink/muted per lit/unlit state, so the palette stays a single source.
@androidx.annotation.DrawableRes
private fun iconRes(tab: NavTab): Int = when (tab) {
    NavTab.Readiness -> R.drawable.nav_leaf
    NavTab.Sleep -> R.drawable.nav_moon
    NavTab.Activity -> R.drawable.nav_flame
    NavTab.Heart -> R.drawable.nav_heart
    NavTab.Hrv -> R.drawable.nav_pulse
}
