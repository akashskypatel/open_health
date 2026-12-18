package md.thomas.openoura.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.data.DatedVital
import md.thomas.openoura.data.Profile
import md.thomas.openoura.data.SleepDebtSummary
import md.thomas.openoura.data.Summary
import md.thomas.openoura.data.Units
import md.thomas.openoura.data.VitalKind
import md.thomas.openoura.store.Prefs
import java.time.LocalDate
import kotlin.math.roundToInt

// The detail destinations: previous-days browser, vital trend, sleep-debt detail, the
// sync screen and the profile editor. Ports of `AllDaysView`, `VitalTrendView`,
// `SleepDebtDetail`, `SyncView` and `ProfileSettingsView` from the iOS app.

/** A full-screen destination with the standard back affordance. Ticket 36: the title
 * uses the shared pageTitle style (serif 22 Medium, Proper Case) and sits CENTERED on
 * the line, with the back affordance pinned left. */
@Composable
fun Sheet(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    val colors = Obs.colors
    Column(Modifier.fillMaxSize().background(colors.paper)) {
        Box(Modifier.fillMaxWidth().padding(20.dp)) {
            Text(
                "‹ back",
                modifier = Modifier.align(Alignment.CenterStart).clickable(onClick = onBack),
                fontFamily = Obs.ui,
                fontSize = 13.sp,
                color = colors.ink2,
            )
            Text(
                title,
                modifier = Modifier.align(Alignment.Center),
                style = ObsText.pageTitle,
                color = colors.ink,
            )
        }
        content()
    }
}

/** Every day, newest first — mini hypnogram plus steps/kcal, opening the full report. */
@Composable
fun AllDaysScreen(s: Summary, onOpenDay: (String) -> Unit, onBack: () -> Unit) {
    val colors = Obs.colors
    Sheet("All Days", onBack) {
        LazyColumn(
            // Ticket 29: clear the floating nav at max scroll (pill band + system inset).
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                bottom = NAV_PILL_CLEARANCE + systemBottomInset(),
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(s.days.size) { index ->
                val day = s.days[index]
                val night = s.nightForDay(day)
                val daily = s.activityDaily[day]
                Column(
                    Modifier.fillMaxWidth().obsCard().clickable { onOpenDay(day) },
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(day, fontFamily = Obs.ui, fontSize = 13.sp, color = colors.ink)
                        Text(
                            night?.timeInBedLabel() ?: "—",
                            fontFamily = Obs.ui,
                            fontSize = 13.sp,
                            color = colors.ink2,
                        )
                    }
                    night?.scoreOutOf100?.let { ObsStat("sleep score", "$it/100", colors.chart) }
                    night?.timeline?.takeIf { it.size > 1 }?.let { Hypnogram(it, height = 26.dp) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(
                            "${fmtSteps(daily?.steps)} steps",
                            fontFamily = Obs.ui,
                            fontSize = 11.sp,
                            color = colors.muted,
                        )
                        Text(
                            "${fmt(daily?.activeKcal)} kcal",
                            fontFamily = Obs.ui,
                            fontSize = 11.sp,
                            color = colors.muted,
                        )
                    }
                }
            }
        }
    }
}

enum class VitalPeriod(val label: String, val days: Int?) {
    D7("7d", 7), D14("14d", 14), D30("30d", 30), D90("90d", 90), ALL("all", null)
}

@Composable
fun VitalTrendScreen(s: Summary, kind: VitalKind, onBack: () -> Unit) {
    val colors = Obs.colors
    var period by remember { mutableStateOf(VitalPeriod.D30) }
    val all = remember(s, kind) { kind.series(s) }

    // Inclusive window ending on the latest SAMPLE, not wall-clock today — so a ring that
    // last synced weeks ago still has a 7d/30d chart to look at.
    val points = remember(all, period) {
        val end = all.lastOrNull()?.date ?: return@remember emptyList<DatedVital>()
        val days = period.days ?: return@remember all
        val start = try {
            LocalDate.parse(end).minusDays((days - 1).toLong()).toString()
        } catch (_: Exception) {
            return@remember all
        }
        all.filter { it.date in start..end }
    }

    Sheet(kind.title, onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                // Ticket 29: clear the floating nav at max scroll (pill band + system inset).
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    bottom = NAV_PILL_CLEARANCE + systemBottomInset(),
                ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(kind.caption, fontFamily = Obs.prose, fontSize = 14.sp, color = colors.ink2)
            Segmented(
                options = VitalPeriod.entries.map { it.label },
                selectedIndex = VitalPeriod.entries.indexOf(period),
                onSelect = { period = VitalPeriod.entries[it] },
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    fmt(points.lastOrNull()?.value, kind.decimals),
                    fontFamily = Obs.ui,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.ink,
                )
                Spacer(Modifier.width(6.dp))
                Text(kind.unit, fontFamily = Obs.ui, fontSize = 12.sp, color = colors.ink2)
            }
            if (points.size > 1) {
                Sparkline(
                    series = points.map { it.value },
                    accent = colors.chart,
                    baseline = kind.baseline(s),
                    trace = colors.rule,
                    modifier = Modifier.height(160.dp),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(points.first().date, fontFamily = Obs.ui, fontSize = 10.sp, color = colors.ink2)
                    Text(points.last().date, fontFamily = Obs.ui, fontSize = 10.sp, color = colors.ink2)
                }
                val values = points.map { it.value }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ObsStat("average", fmt(values.average(), kind.decimals))
                    ObsStat("low", fmt(values.min(), kind.decimals))
                    ObsStat("high", fmt(values.max(), kind.decimals))
                    ObsStat("nights", "${values.size}")
                }
            } else {
                EmptyNote("Not enough nights in this window yet.")
            }
        }
    }
}

@Composable
fun SleepDebtScreen(debt: SleepDebtSummary, onBack: () -> Unit) {
    val colors = Obs.colors
    var cumulative by remember { mutableStateOf(true) }
    // Ticket 43: how many of the window's days reach the ledger only via the band.
    val estOnlyDays = debt.days.count { it.estimated }
    Sheet("Sleep Debt", onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                // Ticket 29: clear the floating nav at max scroll (pill band + system inset).
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    bottom = NAV_PILL_CLEARANCE + systemBottomInset(),
                ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    when {
                        debt.valid -> fmtMinutes(debt.debtMin)
                        debt.estValid -> fmtMinutes(debt.estDebtMin)
                        else -> "—"
                    },
                    fontFamily = Obs.ui,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.debt(if (debt.valid) debt.state else debt.estState),
                )
                // Ticket 43 (option 3): the estimated subtotal, shown apart from the firm one.
                if (debt.estValid && (!debt.valid || debt.estDebtMin != debt.debtMin)) {
                    Text(
                        if (debt.valid) {
                            "Estimated incl. $estOnlyDays partial night" +
                                (if (estOnlyDays == 1) "" else "s") + ": ${fmtMinutes(debt.estDebtMin)}"
                        } else {
                            "Estimated from ${debt.estValidDays} days — $estOnlyDays had staging holes"
                        },
                        fontFamily = Obs.prose,
                        fontSize = 13.sp,
                        color = colors.muted,
                    )
                }
            }
            Segmented(
                options = listOf("Cumulative debt", "Total sleep"),
                selectedIndex = if (cumulative) 0 else 1,
                onSelect = { cumulative = it == 0 },
            )
            val series = debt.days.map {
                if (cumulative) it.cumulativeDebtMin ?: 0.0 else it.totalSleepMin ?: 0.0
            }
            // Ticket 43: when the firm ledger is empty (only the estimated band has
            // data), the firm series is a flat zero line - showing it under an
            // ESTIMATED headline just contradicts itself. Stay silent instead.
            if (series.size > 1 && series.any { it != 0.0 }) {
                Sparkline(
                    series = series,
                    accent = if (cumulative) colors.debt(debt.state) else colors.chart,
                    baseline = if (cumulative) null else debt.days.lastOrNull()?.sleepNeedMin,
                    trace = colors.rule,
                    modifier = Modifier.height(140.dp),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        debt.days.first().date,
                        fontFamily = Obs.ui,
                        fontSize = 10.sp,
                        color = colors.ink2,
                    )
                    Text(
                        debt.days.last().date,
                        fontFamily = Obs.ui,
                        fontSize = 10.sp,
                        color = colors.ink2,
                    )
                }
            }
            Rule("how it works")
            Text(
                "Every sleep session is grouped by the morning you woke on — naps included — " +
                    "and compared against a nightly need personalised from your own last 90 " +
                    "days (outlier-filtered, clamped to 7–9 h, rounded to 15 minutes). A night " +
                    "never sets its own need. The window is the last ${debt.windowDays} days " +
                    "and needs at least five with data; right now ${debt.validDays} qualify." +
                    // Ticket 43: name the band only when it carries anything.
                    if (debt.estValid && estOnlyDays > 0) {
                        " Nights with unclassified stretches are kept out of the firm figure; " +
                            "$estOnlyDays of them ${if (estOnlyDays == 1) "is" else "are"} scorable " +
                            "and feed the separate estimated subtotal."
                    } else "",
                fontFamily = Obs.prose,
                fontSize = 14.sp,
                color = colors.ink2,
            )
        }
    }
}

/** The profile editor. `profile.json` sits beside the DB, where the Rust summary reads it. */
@Composable
fun ProfileScreen(
    initial: Profile?,
    onSave: (Profile) -> Unit,
    onImportHealth: () -> Unit,
    healthExportEnabled: Boolean,
    onHealthExportChange: (Boolean) -> Unit,
    onRemoveHealthSamples: () -> Unit,
    healthNote: String?,
    onBack: () -> Unit,
) {
    val colors = Obs.colors
    val context = LocalContext.current
    var sex by remember { mutableStateOf(initial?.sex ?: "M") }
    var age by remember { mutableStateOf((initial?.age ?: 30.0).roundToInt().toString()) }
    // Metric text is what gets persisted; the imperial text is a display layer over
    // the same profile. Both are seeded from `initial` so opening straight into
    // imperial shows real values, and switchUnits() re-derives whichever side the
    // toggle lands on from the side being left.
    var heightCm by remember {
        mutableStateOf(((initial?.heightM ?: 1.78) * 100).roundToInt().toString())
    }
    var weightKg by remember { mutableStateOf((initial?.weightKg ?: 75.0).roundToInt().toString()) }
    var heightFt by remember {
        mutableStateOf(Units.cmToFeetInches((initial?.heightM ?: 1.78) * 100).first.toString())
    }
    var heightIn by remember {
        mutableStateOf(Units.fmt1(Units.cmToFeetInches((initial?.heightM ?: 1.78) * 100).second))
    }
    var weightLb by remember { mutableStateOf(Units.fmt1(Units.kgToLb(initial?.weightKg ?: 75.0))) }
    var ringSize by remember { mutableStateOf((initial?.ringSize ?: 10.0).roundToInt().toString()) }
    var imperial by remember {
        mutableStateOf(Prefs.of(context).getBoolean(Prefs.PROFILE_IMPERIAL, false))
    }

    fun commit() {
        val heightM = if (imperial) {
            val feet = heightFt.toDoubleOrNull() ?: 0.0
            val inches = heightIn.toDoubleOrNull() ?: 0.0
            if (feet * 12 + inches > 0) Units.feetInchesToCm(feet, inches) / 100 else 1.78
        } else {
            (heightCm.toDoubleOrNull() ?: 178.0) / 100
        }
        val weightKgValue = if (imperial) {
            val lb = weightLb.toDoubleOrNull() ?: 0.0
            if (lb > 0) Units.lbToKg(lb) else 75.0
        } else {
            weightKg.toDoubleOrNull() ?: 75.0
        }
        onSave(
            Profile(
                sex = sex,
                age = age.toDoubleOrNull() ?: 30.0,
                heightM = heightM,
                weightKg = weightKgValue,
                ringSize = ringSize.toDoubleOrNull() ?: 10.0,
            )
        )
    }

    // Display-only: switching rewrites the incoming side's text from the side being
    // left, then remembers the choice. Nothing is committed here — the stored profile
    // is numerically identical in either system, so a toggle never rewrites it. A
    // cleared/invalid source field leaves the target field on its last valid value
    // rather than writing a degenerate zero.
    fun switchUnits(toImperial: Boolean) {
        if (toImperial == imperial) return
        if (toImperial) {
            val (ft, inches) = Units.cmToFeetInches(heightCm.toDoubleOrNull() ?: 178.0)
            heightFt = ft.toString()
            heightIn = Units.fmt1(inches)
            weightLb = Units.fmt1(Units.kgToLb(weightKg.toDoubleOrNull() ?: 75.0))
        } else {
            val feet = heightFt.toDoubleOrNull() ?: 0.0
            val inches = heightIn.toDoubleOrNull() ?: 0.0
            if (feet * 12 + inches > 0) {
                heightCm = Units.feetInchesToCm(feet, inches).roundToInt().toString()
            }
            val lb = weightLb.toDoubleOrNull()
            if (lb != null && lb > 0) weightKg = Units.fmt1(Units.lbToKg(lb))
        }
        imperial = toImperial
        Prefs.of(context).edit().putBoolean(Prefs.PROFILE_IMPERIAL, toImperial).apply()
    }

    Sheet("Profile", onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                // Ticket 29: utility screen — keep content clear of the system bar inset.
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    bottom = systemBottomInset(),
                ),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(
                "These feed the cardiovascular-age and energy-expenditure models, and the " +
                    "Schofield BMR behind total calories.",
                fontFamily = Obs.prose,
                fontSize = 13.sp,
                color = colors.muted,
            )
            Rule("you")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("units", fontFamily = Obs.ui, fontSize = 13.sp, color = colors.ink2)
                Spacer(Modifier.weight(1f))
                Segmented(
                    options = listOf("metric", "imperial"),
                    selectedIndex = if (imperial) 1 else 0,
                    onSelect = { switchUnits(it == 1) },
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("sex", fontFamily = Obs.ui, fontSize = 13.sp, color = colors.ink2)
                Spacer(Modifier.weight(1f))
                Segmented(
                    options = listOf("M", "F", "O"),
                    selectedIndex = listOf("M", "F", "O").indexOf(sex).coerceAtLeast(0),
                    onSelect = { sex = listOf("M", "F", "O")[it]; commit() },
                )
            }
            NumberField("age", age, "years") { age = it; commit() }
            if (imperial) {
                HeightImperialField(heightFt, heightIn, { heightFt = it; commit() }, { heightIn = it; commit() })
                NumberField("weight", weightLb, "lb") { weightLb = it; commit() }
            } else {
                NumberField("height", heightCm, "cm") { heightCm = it; commit() }
                NumberField("weight", weightKg, "kg") { weightKg = it; commit() }
            }
            NumberField("ring size", ringSize, "us") { ringSize = it; commit() }

            Rule("health connect")
            ActionRow("Import height & weight from Health Connect", onImportHealth)
            Text(
                // An honest divergence: Health Connect has no date-of-birth or biological-sex
                // record, so unlike iOS we cannot prefill those. Documented in docs/clients.md.
                "Health Connect stores no date of birth or biological sex, so age and sex stay " +
                    "manual entry here.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "write ring data to Health Connect",
                    fontFamily = Obs.ui,
                    fontSize = 13.sp,
                    color = colors.ink2,
                    modifier = Modifier.weight(1f),
                )
                Segmented(
                    options = listOf("off", "on"),
                    selectedIndex = if (healthExportEnabled) 1 else 0,
                    onSelect = { onHealthExportChange(it == 1) },
                )
            }
            ActionRow("Remove Open Oura records from Health Connect", onRemoveHealthSamples)
            healthNote?.let {
                Text(it, fontFamily = Obs.ui, fontSize = 11.sp, color = colors.ink2)
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, unit: String, onChange: (String) -> Unit) {
    val colors = Obs.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontFamily = Obs.ui, fontSize = 13.sp, color = colors.ink2)
        Spacer(Modifier.weight(1f))
        NumberInput(value, Modifier.width(70.dp), onChange)
        Spacer(Modifier.width(8.dp))
        Text(unit, fontFamily = Obs.ui, fontSize = 11.sp, color = colors.muted)
    }
}

/** Height in imperial: two inputs, whole feet and remaining inches. */
@Composable
private fun HeightImperialField(
    feet: String,
    inches: String,
    onChangeFeet: (String) -> Unit,
    onChangeInches: (String) -> Unit,
) {
    val colors = Obs.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("height", fontFamily = Obs.ui, fontSize = 13.sp, color = colors.ink2)
        Spacer(Modifier.weight(1f))
        NumberInput(feet, Modifier.width(46.dp), onChangeFeet)
        Spacer(Modifier.width(6.dp))
        Text("ft", fontFamily = Obs.ui, fontSize = 11.sp, color = colors.muted)
        Spacer(Modifier.width(10.dp))
        NumberInput(inches, Modifier.width(46.dp), onChangeInches)
        Spacer(Modifier.width(6.dp))
        Text("in", fontFamily = Obs.ui, fontSize = 11.sp, color = colors.muted)
    }
}

/** A digits-and-dot numeric field with the profile editor's quiet-ink styling. */
@Composable
private fun NumberInput(value: String, modifier: Modifier, onChange: (String) -> Unit) {
    val colors = Obs.colors
    BasicTextField(
        value = value,
        onValueChange = { new -> onChange(new.filter { it.isDigit() || it == '.' }) },
        singleLine = true,
        textStyle = TextStyle(
            fontFamily = Obs.ui,
            fontSize = 15.sp,
            color = colors.ink,
        ),
        cursorBrush = SolidColor(colors.ink),
        modifier = modifier
            .background(colors.rule.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

@Composable
internal fun ActionRow(label: String, onClick: () -> Unit) {
    val colors = Obs.colors
    Text(
        label,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(colors.rule.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        fontFamily = Obs.ui,
        fontSize = 13.sp,
        color = colors.ink,
    )
}
