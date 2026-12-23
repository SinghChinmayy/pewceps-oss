package me.chinmaysingh.pewceps.feature.body.ui.format

import me.chinmaysingh.pewceps.core.common.LengthUnit
import me.chinmaysingh.pewceps.core.common.WeightUnit
import me.chinmaysingh.pewceps.core.common.fromCm
import me.chinmaysingh.pewceps.core.common.fromKg
import me.chinmaysingh.pewceps.core.common.toCm
import me.chinmaysingh.pewceps.core.common.toKg
import me.chinmaysingh.pewceps.core.profile.Profile
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.data.SiteKind
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Direction of a change, for the arrow icon. Never coloured. */
enum class Trend { UP, DOWN, FLAT }

/** All display and input text rules (design spec 0.3). Pure functions, no Android. */
object MeasurementFormat {
    private const val MINUS = '−'
    private const val MAX_INPUT_LENGTH = 7

    private val numberPattern = Regex("""\d+[.,]?\d*|[.,]\d+""")
    private val weekdayDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    /** "80.0 kg", "176.4 lb", "85.0 cm", "33.5 in", "18.2%". */
    fun display(site: Site, valueSi: Double, profile: Profile): String {
        val number = oneDecimal(fromSi(site, valueSi, profile))
        return if (site.kind == SiteKind.PERCENT) "$number%" else "$number ${unitLabel(site, profile)}"
    }

    /** The stored value as a number in the display unit, unrounded, for plotting. */
    fun displayValue(site: Site, valueSi: Double, profile: Profile): Double = fromSi(site, valueSi, profile)

    /** The typed number, or null on anything that is not digits with at most one `.` or `,`. */
    fun parse(input: String): Double? {
        val text = input.trim()
        if (!numberPattern.matches(text)) return null
        return text.replace(',', '.').toDoubleOrNull()
    }

    /** Typed value in the display unit to SI (kg, percent, cm). */
    fun toSi(site: Site, value: Double, profile: Profile): Double = when (site.kind) {
        SiteKind.MASS -> profile.weightUnit.toKg(value)
        SiteKind.PERCENT -> value
        SiteKind.LENGTH -> profile.lengthUnit.toCm(value)
    }

    /** "−1.0 kg", "+0.5 cm", "−0.4 pt", or "No change" when it rounds to zero. */
    fun delta(site: Site, deltaSi: Double, profile: Profile): String {
        val number = signedNumber(site, deltaSi, profile) ?: return "No change"
        val unit = if (site.kind == SiteKind.PERCENT) "pt" else unitLabel(site, profile)
        return "$number $unit"
    }

    /** "Today", "Yesterday", "Tue 8 Dec", or "8 Dec 2025" when the year differs. */
    fun dateLabel(date: LocalDate, clock: Clock): String {
        val today = LocalDate.now(clock)
        return when (ChronoUnit.DAYS.between(date, today)) {
            0L -> "Today"
            1L -> "Yesterday"
            else -> if (date.year == today.year) weekdayDay.format(date) else dayMonthYear.format(date)
        }
    }

    /** "Sat 12 Dec" or "8 Dec 2025": the date itself, never "Today" (for sentences like "80.0 kg on Sat 12 Dec"). */
    fun fullDate(date: LocalDate, clock: Clock): String =
        if (date.year == LocalDate.now(clock).year) weekdayDay.format(date) else dayMonthYear.format(date)

    /** "28 Nov", with the year when it is not the current one. */
    fun shortDate(date: LocalDate, clock: Clock): String =
        if (date.year == LocalDate.now(clock).year) dayMonth.format(date) else dayMonthYear.format(date)

    /** Bare number in the display unit with one decimal, for input fields and hints: "176.4". */
    fun inputText(site: Site, valueSi: Double, profile: Profile): String =
        oneDecimal(fromSi(site, valueSi, profile))

    /** "kg", "lb", "%", "cm" or "in". */
    fun unitLabel(site: Site, profile: Profile): String = when (site.kind) {
        SiteKind.MASS -> if (profile.weightUnit == WeightUnit.KG) "kg" else "lb"
        SiteKind.PERCENT -> "%"
        SiteKind.LENGTH -> if (profile.lengthUnit == LengthUnit.CM) "cm" else "in"
    }

    /** "kilograms", "pounds", "percent", "centimetres" or "inches". */
    fun spokenUnit(site: Site, profile: Profile): String = when (site.kind) {
        SiteKind.MASS -> if (profile.weightUnit == WeightUnit.KG) "kilograms" else "pounds"
        SiteKind.PERCENT -> "percent"
        SiteKind.LENGTH -> if (profile.lengthUnit == LengthUnit.CM) "centimetres" else "inches"
    }

    /** Unit for a spoken change: body fat changes in points. */
    fun spokenDeltaUnit(site: Site, profile: Profile): String =
        if (site.kind == SiteKind.PERCENT) "points" else spokenUnit(site, profile)

    /** The accepted range in the display unit, rounded inward: "20–400 kg", "44.1–881.8 lb", "2–70%". */
    fun rangeText(site: Site, profile: Profile): String {
        val converted = fromSi(site, 1.0, profile) != 1.0
        val low = fromSi(site, site.range.start, profile)
        val high = fromSi(site, site.range.endInclusive, profile)
        val lowText = bound(ceil(low * 10 - EPSILON) / 10, converted)
        val highText = bound(floor(high * 10 + EPSILON) / 10, converted)
        val unit = unitLabel(site, profile)
        return if (site.kind == SiteKind.PERCENT) "$lowText–$highText%" else "$lowText–$highText $unit"
    }

    /** Signed one-decimal number in the display unit without a unit, null when it rounds to zero. */
    fun signedNumber(site: Site, deltaSi: Double, profile: Profile): String? {
        val magnitude = oneDecimal(abs(fromSi(site, deltaSi, profile)))
        if (magnitude == "0.0") return null
        return (if (deltaSi > 0) "+" else "$MINUS") + magnitude
    }

    fun trend(site: Site, deltaSi: Double, profile: Profile): Trend = when {
        signedNumber(site, deltaSi, profile) == null -> Trend.FLAT
        deltaSi > 0 -> Trend.UP
        else -> Trend.DOWN
    }

    /** Keeps digits and the first `.` or `,`, drops everything else, caps the length at 7. */
    fun sanitize(input: String): String {
        val out = StringBuilder()
        var hasSeparator = false
        for (char in input) {
            if (out.length == MAX_INPUT_LENGTH) break
            when {
                char in '0'..'9' -> out.append(char)
                (char == '.' || char == ',') && !hasSeparator -> {
                    hasSeparator = true
                    out.append(char)
                }
            }
        }
        return out.toString()
    }

    private const val EPSILON = 1e-9

    private fun fromSi(site: Site, valueSi: Double, profile: Profile): Double = when (site.kind) {
        SiteKind.MASS -> profile.weightUnit.fromKg(valueSi)
        SiteKind.PERCENT -> valueSi
        SiteKind.LENGTH -> profile.lengthUnit.fromCm(valueSi)
    }

    private fun oneDecimal(value: Double): String = String.format(Locale.ROOT, "%.1f", value)

    /** Whole numbers stay whole in native units ("20"), converted units always show a decimal ("4.0"). */
    private fun bound(value: Double, converted: Boolean): String =
        if (!converted && value == floor(value)) value.toLong().toString() else oneDecimal(value)
}
