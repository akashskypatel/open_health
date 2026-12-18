package md.thomas.openoura.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.DisposableEffect
import md.thomas.openoura.ble.RingSync
import md.thomas.openoura.ble.RingSyncWorker
import md.thomas.openoura.ble.SyncScheduler
import md.thomas.openoura.data.VitalKind
import md.thomas.openoura.health.HealthExport
import md.thomas.openoura.store.ProfileStore

/**
 * The floating nav's clearance band (ticket 29): scroll content on pill screens pads past
 * this plus the system bar inset, so the last card clears the nav at max scroll while the
 * page background runs edge-to-edge behind it.
 */
internal val NAV_PILL_CLEARANCE = 96.dp

/** The system bar's bottom inset in Dp (ticket 29): scroll content pads past this. */
@Composable
internal fun systemBottomInset(): Dp =
    WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()

/**
 * Destinations. iOS presents these as sheets over a single root; here they are
 * full-screen destinations with system-back wired up, which is the platform's idiom for
 * the same "drill in and come back" shape.
 */
sealed interface Route {
    data object Home : Route
    data class DayReport(val day: String, val sleep: Boolean) : Route
    data object AllDays : Route
    data object Sync : Route
    data object Profile : Route
    data object SleepDebt : Route
    data class Vital(val kind: VitalKind) : Route
}

@Composable
fun AppNav(vm: SummaryViewModel, ring: RingSync, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    val context = LocalContext.current
    var route by remember { mutableStateOf<Route>(Route.Home) }
    var healthNote by remember { mutableStateOf<String?>(null) }
    var healthExportEnabled by remember { mutableStateOf(HealthExport.isEnabled(context)) }

    // The left drawer (ticket 13) lives with the nav: the Home header's hamburger opens it,
    // its rows route and close it, and system back closes it before any route back would.
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val openDrawer: () -> Unit = { scope.launch { drawerState.open() } }
    val closeAndRoute: (Route) -> Unit = { r ->
        scope.launch { drawerState.close() }
        route = r
    }

    // One coherent back order, one handler: an open drawer closes first; otherwise the
    // existing route→Home pop. Nothing else registers against the dispatcher here, so
    // there is no second drawer back-handler to compete with.
    BackHandler(
        enabled = drawerState.currentValue != DrawerValue.Closed || route != Route.Home
    ) {
        if (drawerState.currentValue != DrawerValue.Closed) scope.launch { drawerState.close() }
        else route = Route.Home
    }

    // Opportunistic refresh on launch and when returning to the app — the same policy as
    // iOS's scenePhase hook, now routed through the same WorkManager worker as every other
    // sync. The worker applies the cooldown / eager-resume decision, and the KEEP policy
    // plus the engine's process lock make it a no-op when a background sync is already
    // running.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                SyncScheduler.syncNow(context, RingSyncWorker.SOURCE_AUTOMATIC)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // A sync that lands while a screen is open should refresh the rendered summary.
    LaunchedEffect(ring.lastSummary) {
        if (ring.lastSummary != null) vm.reload()
    }

    val s = vm.summary
    // enableEdgeToEdge() lets the Quiet Ink paper fill the window, but then EVERY
    // destination must keep its controls out from under the system bars — a header drawn
    // there is not merely ugly, it is untappable, because the system consumes the touch.
    // Applying it once here covers destinations that take no modifier of their own.
    // The nav pill (ticket 3) floats over the same edge, so primary destinations also
    // give their scroll content a bottom clearance band (utility screens take all of it).
    // Ticket 29: the pill no longer pads the screens themselves — each screen's scroll
    // content pads past NAV_PILL_CLEARANCE + the system bar inset, so page backgrounds run
    // edge-to-edge while content still clears the floating nav.
    val showPill = pillVisible(route)
    val base = Modifier.fillMaxSize()

    // Default Material scrim: half-opaque black over the content, which the modal drawer
    // keeps untappable while open (a scrim tap closes it).
    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = route == Route.Home,
        drawerContent = {
            HomeDrawer(
                syncBusy = ring.busy,
                recentlySynced = ring.wasRecentlySynced(),
                onOpenProfile = { closeAndRoute(Route.Profile) },
                onOpenSync = { closeAndRoute(Route.Sync) },
            )
        },
    ) {
    // Ticket 29: edge-to-edge — the paper fills the physical window (no flat band under the
    // content), while the content keeps top/horizontal safeDrawing padding so the status bar
    // and landscape notches stay clear. Screen backgrounds reach the physical bottom.
    Box(modifier.fillMaxSize().background(colors.paper)) {
    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            )
    ) {
    when (val r = route) {
        Route.Home -> RootScreen(
            vm = vm,
            onOpenDrawer = openDrawer,
            onOpenDay = { day, sleep -> route = Route.DayReport(day, sleep) },
            onOpenAllDays = { route = Route.AllDays },
            onOpenSleepDebt = { route = Route.SleepDebt },
            onOpenVital = { route = Route.Vital(it) },
            modifier = base,
        )

        is Route.DayReport -> if (s == null) route = Route.Home else DayReportScreen(
            s = s,
            day = r.day,
            startOnSleep = r.sleep,
            onBack = { route = Route.Home },
            onOpenDebt = { route = Route.SleepDebt },
            modifier = base,
        )

        Route.AllDays -> if (s == null) route = Route.Home else Box(base) { AllDaysScreen(
            s = s,
            onOpenDay = { route = Route.DayReport(it, true) },
            onBack = { route = Route.Home },
        ) }

        Route.SleepDebt -> {
            val debt = s?.sleepDebt
            if (debt == null) route = Route.Home
            else Box(base) { SleepDebtScreen(debt) { route = Route.Home } }
        }

        is Route.Vital -> if (s == null) route = Route.Home else Box(base) { VitalTrendScreen(
            s = s,
            kind = r.kind,
            onBack = { route = Route.Home },
        ) }

        Route.Sync -> SyncScreen(
            ring = ring,
            onBack = { route = Route.Home },
            onSynced = { vm.reload() },
        )

        Route.Profile -> ProfileScreen(
            initial = s?.profile ?: ProfileStore.load(context),
            onSave = {
                ProfileStore.save(context, it)
                // profile.json feeds build_summary (BMR, VO₂max, the CVA demographics),
                // so a change means the summary has to be rebuilt.
                vm.reload()
            },
            onImportHealth = {
                HealthExport.importProfile(context) { imported, note ->
                    healthNote = note
                    imported?.let { ProfileStore.save(context, it); vm.reload() }
                }
            },
            healthExportEnabled = healthExportEnabled,
            onHealthExportChange = {
                healthExportEnabled = it
                HealthExport.setEnabled(context, it)
                healthNote = if (it) "Ring data will be written to Health Connect after each load."
                else "Health Connect export is off."
            },
            onRemoveHealthSamples = {
                HealthExport.removeAll(context) { note -> healthNote = note }
            },
            healthNote = healthNote,
            onBack = { route = Route.Home },
        )
    }

    if (showPill) {
        // Round-9 fix (physical device, 3-button OS navigation): the pill's old fixed
        // 12dp bottom padding let the system nav bar draw over the pill and swallow
        // taps meant for Back/Recents. The pill now rises ABOVE the system bar when
        // one is shown, and keeps its design position (12dp) under gesture nav, where
        // the inset is smaller than the margin anyway.
        NavPill(
            selected = tabFor(route),
            onSelect = { route = routeFor(it, s?.days?.firstOrNull()) },
            onFab = { route = Route.Sync },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 8.dp)
                .padding(bottom = maxOf(12.dp, systemBottomInset())),
        )
    }
    }
    }
    }
}
