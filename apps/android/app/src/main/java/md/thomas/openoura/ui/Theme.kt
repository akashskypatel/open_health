package md.thomas.openoura.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.R

// Oura dark palette, pixel-sampled from the official-app captures in local/re-design
// (design spec §1). This file deliberately DIVERGES from its iOS origin: the iOS app
// keeps the thomas.md "Quiet Ink" palette in apps/ios/OuraApp/Theme.swift, so a palette
// change here does NOT belong in the iOS file.
//
// Color is semantic, not decorative: warm-white ink for content, mint when something is
// genuinely good, coral when there is a problem, yellow for moderate debt, gold for
// coach labels. The app is dark-pinned — OpenOuraTheme ignores the system light mode.

@Immutable
data class ObsColors(
    // Surfaces. paper is the page; the header gradient fades pageTop → paper (used by
    // the home/report headers). surface is the raised tile (obsCard's default fill),
    // quiet the recessed callout card, rule the unlit bar / hairline track.
    val paper: Color,
    val pageTop: Color,
    val surface: Color,
    val quiet: Color,
    val rule: Color,
    // Ink ladder: ink is warm white — text AND lit bars — ink2 is secondary, muted is
    // the label gray for eyebrows and axis text. The spec has no separate link hue:
    // links render as ink.
    val ink: Color,
    val ink2: Color,
    val muted: Color,
    val link: Color,
    // Diagrams sit in the muted family; status uses mint / coral / yellow / gold.
    // chart stays the neutral "nothing to report" gray (same value as muted, as before).
    val chart: Color,
    val good: Color,
    val bad: Color,
    val alert: Color,
    val moderate: Color,
    val coach: Color,
    val fab: Color,
    // Sleep stages: the Oura hypnogram blues plus cream awake. The four must stay
    // visually distinct — callers go through stage()/semantic names only, never hue
    // assumptions (rem used to be green and wake amber; both are now blue/cream).
    val deep: Color,
    val light: Color,
    val rem: Color,
    val wake: Color,
) {
    fun stage(s: Int): Color = when (s) {
        1 -> deep
        2 -> light
        3 -> rem
        else -> wake
    }

    /** Color a delta only when it is large enough to be worth noticing. */
    fun tone(delta: Double?, goodWhenPositive: Boolean = true, threshold: Double = 8.0): Color {
        if (delta == null) return chart
        if (kotlin.math.abs(delta) < threshold) return chart
        val isGood = if (delta >= 0) goodWhenPositive else !goodWhenPositive
        return if (isGood) good else bad
    }

    fun debt(state: String): Color = when (state) {
        "none" -> good
        "low" -> chart
        "moderate" -> moderate
        "high" -> alert
        else -> chart
    }
}

/**
 * RETIRED — the old thomas.md "Quiet Ink" light palette. Oura is dark-only (design spec
 * §5, "Theme decision — pin to dark"), so OpenOuraTheme no longer provides it. It stays
 * here so a future light mode is one object away; the values for the tokens that did not
 * exist in the old palette are best-effort mappings, not a design.
 */
@Suppress("unused")
private val LightColors = ObsColors(
    paper = Color(0xFFFBFAF6),
    pageTop = Color(0xFFFBFAF6),
    surface = Color(0xFFFBFAF6),
    quiet = Color(0xFFE7E3DA),
    rule = Color(0xFFE7E3DA),
    ink = Color(0xFF26231E),
    ink2 = Color(0xFF57534B),
    muted = Color(0xFF6E695F),
    link = Color(0xFF2E2B26),
    chart = Color(0xFF6E695F),
    good = Color(0xFF1BAF7A),
    bad = Color(0xFFEB6834),
    alert = Color(0xFFC4472C),
    moderate = Color(0xFFEB6834),
    coach = Color(0xFF6E695F),
    fab = Color(0xFF1BAF7A),
    deep = Color(0xFF104281),
    light = Color(0xFF6DA7EC),
    rem = Color(0xFF1BAF7A),
    wake = Color(0xFFEDA100),
)

// Sampled from local/re-design captures (design spec §1 + §5 evidence): page column
// scan for the background fade, most-common-color inside card/pill/FAB boxes, and a
// histogram over the hypnogram region for the stage blues.
private val DarkColors = ObsColors(
    paper = Color(0xFF19191C),
    pageTop = Color(0xFF202D2D),
    surface = Color(0xFF252427),
    quiet = Color(0xFF1A1B1E),
    rule = Color(0xFF202B2B),
    ink = Color(0xFFF4ECE8),
    ink2 = Color(0xFFB0AA9F),
    muted = Color(0xFF8B918C),
    link = Color(0xFFF4ECE8),
    chart = Color(0xFF8B918C),
    good = Color(0xFF67BFA8),
    bad = Color(0xFFCA8F75),
    alert = Color(0xFFCA8F75),
    moderate = Color(0xFFD5D795),
    coach = Color(0xFFCBB979),
    fab = Color(0xFF2A433F),
    deep = Color(0xFF4D7FAE),
    light = Color(0xFF6AB0E2),
    rem = Color(0xFFA2CFEE),
    wake = Color(0xFFF4ECE8),
)

val LocalObsColors = staticCompositionLocalOf { DarkColors }

object Obs {
    val colors: ObsColors
        @Composable @ReadOnlyComposable get() = LocalObsColors.current

    // Oura look: Inter (sans) + Source Serif 4 (serif), bundled as static TTFs in
    // res/font (OFL-licensed; see apps/android/README.md for provenance). The platform
    // serif/sans pairing is retired. `prose` stays as the sans-UI alias.
    val serif = FontFamily(
        Font(R.font.source_serif_4_regular, weight = FontWeight.Normal),
        Font(R.font.source_serif_4_semibold, weight = FontWeight.SemiBold),
    )
    val ui = FontFamily(
        Font(R.font.inter_light, weight = FontWeight.Light),
        Font(R.font.inter_regular, weight = FontWeight.Normal),
        Font(R.font.inter_medium, weight = FontWeight.Medium),
        Font(R.font.inter_semibold, weight = FontWeight.SemiBold),
    )
    val prose = ui

    val cardRadius = 16.dp
    val cardPadding = 18.dp
}

/** The Oura type scale (design spec section 2). Color-free: call sites apply color,
 *  so the palette ticket owns colors. Sizes are Inter/Source Serif 4 static TTFs. */
object ObsText {
    /** Score numeral: Inter Light ~64sp. */
    val scoreNumber = TextStyle(
        fontFamily = Obs.ui,
        fontWeight = FontWeight.Light,
        fontSize = 64.sp,
        lineHeight = 64.sp,
    )

    /** Band word beside the score: 15sp SemiBold, uppercase, +0.12em tracking. */
    val scoreBand = TextStyle(
        fontFamily = Obs.ui,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        letterSpacing = 1.8.sp,
    )

    /** 11sp SemiBold uppercase, +0.14em tracking - tile labels / eyebrows. */
    val eyebrow = TextStyle(
        fontFamily = Obs.ui,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        letterSpacing = 1.54.sp,
    )

    /** Narrative headline: Source Serif 4 ~26sp Regular. */
    val displaySerif = TextStyle(
        fontFamily = Obs.serif,
        fontWeight = FontWeight.Normal,
        fontSize = 26.sp,
        lineHeight = 34.sp,
    )

    /** Page title (ticket 36): Source Serif 4 22sp Medium, Proper Case, centered.
     * Every full-page destination renders its title with this style; see the
     * title-consistency ticket for the rule. */
    val pageTitle = TextStyle(
        fontFamily = Obs.serif,
        fontWeight = FontWeight.Medium,
        fontSize = 22.sp,
    )

    /** Inter ~15.5sp, line-height ~1.45. */
    val body = TextStyle(
        fontFamily = Obs.ui,
        fontWeight = FontWeight.Normal,
        fontSize = 15.5.sp,
        lineHeight = 22.5.sp,
    )

    /** Metric tile value: 19sp Regular. */
    val tileValue = TextStyle(
        fontFamily = Obs.ui,
        fontWeight = FontWeight.Normal,
        fontSize = 19.sp,
    )

    /** Tile label: same as eyebrow. */
    val tileLabel = eyebrow
}

/**
 * Oura is dark-only: the theme is pinned to dark and ignores the system light mode
 * (design spec §5, "Theme decision — pin to dark"). The retired light palette stays one
 * object away in this file, but nothing provides it.
 */
@Composable
fun OpenOuraTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalObsColors provides DarkColors, content = content)
}

/**
 * The card surface: a filled raised tile with no hairline border — the Oura grammar is
 * borderless cards and full-width bars — at 16dp radius. `quiet = true` gives the
 * recessed callout surface instead of the raised tile.
 */
@Composable
fun Modifier.obsCard(
    padding: Dp = Obs.cardPadding,
    radius: Dp = Obs.cardRadius,
    quiet: Boolean = false,
): Modifier {
    val c = Obs.colors
    val shape = RoundedCornerShape(radius)
    return this
        .background(if (quiet) c.quiet else c.surface, shape)
        .padding(padding)
}
