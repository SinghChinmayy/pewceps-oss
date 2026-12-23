package me.chinmaysingh.pewceps.feature.body.ui.measurements

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToLong

/** How far back the chart looks. All three are free. */
enum class MeasurementRange(val label: String) {
    LAST_3_MONTHS("Last 3 months"),
    YEAR("Year"),
    ALL_TIME("All time"),
    ;

    /** First day shown, or null for everything. Calendar months, counted from [today] (the injected clock's day). */
    fun cutoff(today: LocalDate): LocalDate? = when (this) {
        LAST_3_MONTHS -> today.minusMonths(3)
        YEAR -> today.minusMonths(12)
        ALL_TIME -> null
    }
}

/** Three ascending, evenly spaced tick values. The plot runs from the first to the last. */
data class YAxis(val ticks: List<Double>) {
    val min: Double get() = ticks.first()
    val max: Double get() = ticks.last()

    /** 0 at [min], 1 at [max]. */
    fun fraction(value: Double): Float = ((value - min) / (max - min)).toFloat()
}

private val niceMultipliers = doubleArrayOf(1.0, 2.0, 2.5, 5.0, 10.0)
private const val PAD = 0.1
private const val FLAT_PAD = 0.05
private const val TICK_PRECISION = 1e6

/**
 * Three ticks at clean values that cover [min]..[max] padded by about 10%. A flat series is padded by 5% of its
 * value (at least 1) so it still draws in the middle of a real range.
 */
fun yAxis(min: Double, max: Double): YAxis {
    val span = max - min
    val pad = if (span > 0) span * PAD else max(abs(max) * FLAT_PAD, 1.0)
    val low = min - pad
    val high = max + pad
    val target = (high - low) / 2
    val exponent = floor(log10(target)).toInt()
    var step = 0.0
    var bottom = 0.0
    search@ for (e in exponent..exponent + 1) {
        for (multiplier in niceMultipliers) {
            val candidate = multiplier * 10.0.pow(e)
            if (candidate < target) continue
            val start = floor(low / candidate + 1e-9) * candidate
            if (start + 2 * candidate >= high - 1e-9) {
                step = candidate
                bottom = start
                break@search
            }
        }
    }
    return YAxis(List(3) { tidy(bottom + it * step) })
}

private fun tidy(value: Double) = (value * TICK_PRECISION).roundToLong() / TICK_PRECISION

/** Horizontal position in 0..1 of [day] between the first and last day. One day only: the centre. */
fun xFraction(day: Long, minDay: Long, maxDay: Long): Float =
    if (maxDay == minDay) 0.5f else (day - minDay).toFloat() / (maxDay - minDay)

/** [count] evenly spaced days from [minDay] to [maxDay]; a single day gives one tick. */
fun xTickDays(minDay: Long, maxDay: Long, count: Int = 4): List<Long> =
    if (maxDay == minDay) listOf(minDay) else List(count) { minDay + ((maxDay - minDay) * it.toDouble() / (count - 1)).roundToLong() }

/** Index in [days] (ascending, not empty) closest to [targetDay]; the earlier one on a tie. */
fun nearestIndex(days: List<Long>, targetDay: Double): Int {
    var best = 0
    var bestDistance = Double.MAX_VALUE
    days.forEachIndexed { index, day ->
        val distance = abs(day - targetDay)
        if (distance < bestDistance) {
            best = index
            bestDistance = distance
        }
    }
    return best
}
