package md.thomas.openoura.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.BuildConfig
import md.thomas.openoura.R

/**
 * The left navigation drawer (ticket 13), styled off the official-app capture
 * (local/re-design/1tbgzpl50nbh1.jpeg): a full-height panel over a scrimmed page with the
 * wordmark at the top and rows of icon + label at generous spacing. This app has two
 * destinations, so the panel carries Profile and Sync — the sync-status light from the old
 * header rides the Sync row so the busy/recent state isn't lost — plus the app version
 * pinned to the panel's bottom edge (per user request; not in the capture).
 *
 * Glyphs are the user's Iconify vectors (ticket 26) tinted at the call sites; nothing is
 * drawn by hand here any more.
 */
@Composable
fun HomeDrawer(
    syncBusy: Boolean,
    recentlySynced: Boolean,
    onOpenProfile: () -> Unit,
    onOpenSync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Obs.colors
    Column(
        modifier
            .fillMaxWidth(0.8f)
            .fillMaxHeight()
            .background(colors.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 24.dp),
    ) {
        Text(
            "Open Oura",
            fontFamily = Obs.serif,
            fontSize = 26.sp,
            fontWeight = FontWeight.Medium,
            color = colors.ink,
        )
        Spacer(Modifier.height(32.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DrawerRow(
                // Ticket 26: majesticons user-line vector, tinted ink at the same 22dp.
                icon = {
                    Image(
                        painterResource(R.drawable.ic_user), "profile",
                        Modifier.size(22.dp),
                        colorFilter = ColorFilter.tint(colors.ink),
                    )
                },
                label = "Profile",
                onClick = onOpenProfile,
            )
            DrawerRow(
                // Ticket 20: the user's sync artwork as a vector drawable, tinted ink;
                // the status dot beside the row is unchanged.
                icon = {
                    Image(
                        painterResource(R.drawable.nav_sync), "sync",
                        Modifier.size(22.dp),
                        colorFilter = ColorFilter.tint(colors.ink),
                    )
                },
                label = "Sync",
                onClick = onOpenSync,
                // The status light from the old header: ink while busy, green when a sync
                // landed recently, otherwise a quiet outline.
                trailing = {
                    Box(
                        Modifier.size(8.dp).background(
                            when {
                                syncBusy -> colors.ink
                                recentlySynced -> colors.good
                                else -> colors.rule
                            },
                            CircleShape,
                        )
                    )
                },
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            BuildConfig.VERSION_NAME,
            fontFamily = Obs.ui,
            fontSize = 11.sp,
            color = colors.muted,
        )
    }
}

/** One drawer row: drawn glyph, label, optional trailing status. */
@Composable
private fun DrawerRow(
    icon: @Composable () -> Unit,
    label: String,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Spacer(Modifier.width(18.dp))
        Text(label, fontFamily = Obs.ui, fontSize = 16.sp, color = Obs.colors.ink)
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
    }
}



