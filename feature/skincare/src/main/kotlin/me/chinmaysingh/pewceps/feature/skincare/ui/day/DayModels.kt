package me.chinmaysingh.pewceps.feature.skincare.ui.day

import androidx.compose.runtime.Immutable
import me.chinmaysingh.pewceps.feature.skincare.data.CheckIn
import me.chinmaysingh.pewceps.feature.skincare.data.Feel
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Product
import me.chinmaysingh.pewceps.feature.skincare.data.UsageLog
import me.chinmaysingh.pewceps.feature.skincare.data.UsageStatus
import me.chinmaysingh.pewceps.feature.skincare.ui.common.dayLabel
import java.time.LocalDate

/** One product's line in the day sheet. */
@Immutable
data class DayRow(val name: String, val status: String)

/** One routine of the day sheet: its products with their status, and its skin check-in. */
@Immutable
data class DaySection(
    val period: Period,
    val title: String,
    /** "2 of 3 used", "3 planned", or "Nothing planned". */
    val summary: String,
    val rows: List<DayRow>,
    /** "Normal", "Changes: Dryness, Redness", "Not recorded". Null for a future day. */
    val checkIn: String?,
    val note: String,
)

/** Everything the day sheet shows for [date]. A future day carries the plan only. */
@Immutable
data class DayDetail(
    val date: LocalDate,
    val title: String,
    val subtitle: String,
    val sections: List<DaySection>,
)

/**
 * The products a routine covers on [date]: the ones planned that day under the plan then in force, plus any that
 * were logged (a plan edited after logging must not hide what was used).
 */
internal fun routineProducts(date: LocalDate, period: Period, products: List<Product>, logs: Map<Pair<LocalDate, String>, UsageStatus>): List<Product> =
    products.filter { it.isPlanned(date, period) || logs.containsKey(date to it.id) }.sortedBy { it.rank }

/** Logs of one routine by day and product, so lookups are cheap. */
internal fun List<UsageLog>.forPeriod(period: Period): Map<Pair<LocalDate, String>, UsageStatus> =
    filter { it.period == period }.associate { (it.date to it.productId) to it.status }

internal fun checkInSummary(checkIn: CheckIn?): String {
    if (checkIn == null || checkIn.isEmpty) return "Not recorded"
    val feel = checkIn.feel?.label
    val symptoms = checkIn.symptoms.sortedBy { it.ordinal }.joinToString(", ") { it.label }
    return when {
        feel == null -> "Note only"
        checkIn.feel == Feel.CHANGES && symptoms.isNotEmpty() -> "$feel: $symptoms"
        else -> feel
    }
}

/** Builds the day sheet. Pure. [logs] and [checkIns] must cover [date]. */
internal fun buildDayDetail(
    date: LocalDate,
    today: LocalDate,
    products: List<Product>,
    logs: List<UsageLog>,
    checkIns: List<CheckIn>,
): DayDetail {
    val future = date.isAfter(today)
    val sections = Period.entries.map { period ->
        val logged = logs.forPeriod(period)
        val rows = routineProducts(date, period, products, logged).map { product ->
            val status = when {
                future -> "Planned"
                else -> when (logged[date to product.id]) {
                    UsageStatus.USED -> "Used"
                    UsageStatus.SKIPPED -> "Skipped"
                    null -> if (date == today) "Not yet" else "Not logged"
                }
            }
            DayRow(product.name, status)
        }
        val used = rows.count { it.status == "Used" }
        val checkIn = checkIns.firstOrNull { it.date == date && it.period == period }
        DaySection(
            period = period,
            title = period.label,
            summary = when {
                rows.isEmpty() -> "Nothing planned"
                future -> "${rows.size} planned"
                else -> "$used of ${rows.size} used"
            },
            rows = rows,
            checkIn = if (future) null else checkInSummary(checkIn),
            note = checkIn?.note.orEmpty(),
        )
    }
    return DayDetail(
        date = date,
        title = dayLabel(date),
        subtitle = when {
            future -> "Planned routines. Nothing logged yet"
            date == today -> "Today"
            else -> "Daily record"
        },
        sections = sections,
    )
}
