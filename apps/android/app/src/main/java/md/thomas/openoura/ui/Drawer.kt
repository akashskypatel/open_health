package md.thomas.openoura.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.BuildConfig
import kotlin.math.cos
import kotlin.math.sin

/**
 * The left navigation drawer (ticket 13), styled off the official-app capture
 * (local/re-design/1tbgzpl50nbh1.jpeg): a full-height panel over a scrimmed page with the
 * wordmark at the top and rows of icon + label at generous spacing. This app has two
 * destinations, so the panel carries Profile and Sync — the sync-status light from the old
 * header rides the Sync row so the busy/recent state isn't lost — plus the app version
 * pinned to the panel's bottom edge (per user request; not in the capture).
 *
 * Glyphs are drawn here in the house stroke style (Canvas/DrawScope) rather than added to
 * the nav pill's hand-drawn vector set, which stays untouched.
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
                icon = { PersonGlyph(Modifier.size(22.dp)) },
                label = "Profile",
                onClick = onOpenProfile,
            )
            DrawerRow(
                icon = { SyncGlyph(Modifier.size(22.dp)) },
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

/** The three-bar menu glyph, the capture's top-left hamburger (stroke style). */
@Composable
fun HamburgerGlyph(modifier: Modifier = Modifier, color: Color = Obs.colors.ink) {
    Canvas(modifier) {
        val stroke = 1.8.dp.toPx()
        for (f in listOf(0.28f, 0.5f, 0.72f)) {
            val y = size.height * f
            drawLine(color, Offset(0f, y), Offset(size.width, y), stroke, cap = StrokeCap.Round)
        }
    }
}

/** Outline person: head circle over a shoulder dome, the drawer's Profile glyph. */
@Composable
fun PersonGlyph(modifier: Modifier = Modifier, color: Color = Obs.colors.ink) {
    Canvas(modifier) {
        val stroke = 1.7.dp.toPx()
        val style = Stroke(stroke, cap = StrokeCap.Round)
        val w = size.width
        val h = size.height
        val headR = w * 0.21f
        drawCircle(color, headR, Offset(w / 2f, h * 0.30f), style = style)
        val shoulderR = w * 0.34f
        drawArc(
            color,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w / 2f - shoulderR, h * 0.98f - shoulderR),
            size = Size(shoulderR * 2, shoulderR * 2),
            style = style,
        )
    }
}

/** Open ring with a clockwise arrowhead at the gap: the drawer's Sync glyph. */
@Composable
fun SyncGlyph(modifier: Modifier = Modifier, color: Color = Obs.colors.ink) {
    Canvas(modifier) {
        val stroke = 1.7.dp.toPx()
        val style = Stroke(stroke, cap = StrokeCap.Round)
        val rad = (minOf(size.width, size.height) - stroke) / 2f
        val cx = size.width / 2f
        val cy = size.height / 2f
        // Ring open across the top (240°..300°); the arrowhead sits at the arc's end
        // (240°) pointing along the clockwise tangent, into the gap.
        drawArc(
            color,
            startAngle = 300f,
            sweepAngle = 300f,
            useCenter = false,
            topLeft = Offset(cx - rad, cy - rad),
            size = Size(rad * 2, rad * 2),
            style = style,
        )
        val a = Math.toRadians(240.0)
        val ex = cx + (rad * cos(a)).toFloat()
        val ey = cy + (rad * sin(a)).toFloat()
        // Clockwise tangent and outward radial at 240°, for the two arrowhead barbs.
        val tx = (-sin(a)).toFloat()
        val ty = (cos(a)).toFloat()
        val nx = (cos(a)).toFloat()
        val ny = (sin(a)).toFloat()
        val ah = rad * 0.45f
        val o = Offset(ex, ey)
        drawLine(color, o, o + Offset(tx - nx * 0.6f, ty - ny * 0.6f) * ah, stroke, cap = StrokeCap.Round)
        drawLine(color, o, o + Offset(tx + nx * 0.6f, ty + ny * 0.6f) * ah, stroke, cap = StrokeCap.Round)
    }
}