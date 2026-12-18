package md.thomas.openoura.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import md.thomas.openoura.data.IdealBedtime

// The Today-home ideal-bedtime hero (redesign ticket 4, capture Screenshot_20261216-194335):
// the serif "Around 10:00 PM" copy and its provenance line. The circular arc gauge that
// used to live here is gone (ticket 27) — BedtimeBar.kt draws the horizontal time bar the
// hero now shows above this copy.

/** The serif headline copy: "Around 10:00 PM" — 12-hour, like Oura. */
fun bedtimeHeadline(minutesSinceMidnight: Int): String = "Around ${formatClock12(minutesSinceMidnight)}"

/** The wind-down sentence the capture shows, over the recommendation's own wind-down time. */
fun windDownCopy(rec: IdealBedtime.Recommendation): String =
    "If you can, start winding down around ${formatClock12(rec.windDownMin)} " +
        "to relax your body and mind."

/** The provenance line the old IdealBedtimeCard carried, kept as the explanation body. */
fun bedtimeProvenance(rec: IdealBedtime.Recommendation): String =
    "From ${rec.nightsUsed} main ${if (rec.nightsUsed == 1) "night" else "nights"}: " +
        "usual wake ${IdealBedtime.label(rec.wakeMin)}, need ${"%.1f".format(rec.needH)} h, " +
        "plus a 15-minute falling-asleep allowance."

/** The capture's eyebrow: tracked uppercase, label gray, ~11sp. Built inline per ticket 4. */
fun dialEyebrowStyle(color: Color): TextStyle = TextStyle(
    fontFamily = Obs.prose,
    fontSize = 11.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = 0.14.em,
    color = color,
)

internal fun hourLabelStyle(color: Color): TextStyle =
    TextStyle(fontFamily = Obs.prose, fontSize = 11.sp, color = color)

/**
 * The home hero block: the time bar (ticket 27), eyebrow, serif headline, wind-down
 * sentence and the provenance line the old card carried. The "+ Adjust guidance" pill is
 * deliberately NOT rendered — ticket 4 hides it until guidance settings exist.
 */
@Composable
fun BedtimeHero(rec: IdealBedtime.Recommendation, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BedtimeBar(rec.bedtimeMin)
        Text("IDEAL BEDTIME", style = dialEyebrowStyle(colors.muted))
        Text(
            bedtimeHeadline(rec.bedtimeMin),
            fontFamily = Obs.serif,
            fontSize = 28.sp,
            color = colors.ink,
        )
        Text(
            windDownCopy(rec),
            fontFamily = Obs.prose,
            fontSize = 14.sp,
            color = colors.ink2,
            textAlign = TextAlign.Center,
        )
        Text(
            bedtimeProvenance(rec),
            fontFamily = Obs.prose,
            fontSize = 12.sp,
            color = colors.muted,
            textAlign = TextAlign.Center,
        )
    }
}