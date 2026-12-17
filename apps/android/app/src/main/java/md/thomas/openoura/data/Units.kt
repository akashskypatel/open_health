package md.thomas.openoura.data

/**
 * Height/weight unit conversion for the profile editor. Storage stays metric —
 * `Profile.heightM` / `Profile.weightKg`, which the Rust summary reads — so the
 * imperial toggle is display-only: it converts on the way in (edit → metric) and
 * on the way out (metric → display) and never changes what is persisted.
 *
 * A single toggle drives both measurements; ring size stays US either way.
 */
object Units {
    const val CM_PER_INCH = 2.54
    const val KG_PER_LB = 0.45359237

    /** cm → (whole feet, remaining inches). 178 cm → (5, 10.08). */
    fun cmToFeetInches(cm: Double): Pair<Int, Double> {
        val totalInches = cm / CM_PER_INCH
        val feet = (totalInches / 12).toInt()
        return feet to (totalInches - feet * 12)
    }

    /** (feet, inches) → cm. */
    fun feetInchesToCm(feet: Double, inches: Double): Double =
        (feet * 12 + inches) * CM_PER_INCH

    fun kgToLb(kg: Double): Double = kg / KG_PER_LB

    fun lbToKg(lb: Double): Double = lb * KG_PER_LB

    /** One-decimal display string, e.g. 10.06 → "10.1". */
    fun fmt1(value: Double): String = "%.1f".format(value)
}