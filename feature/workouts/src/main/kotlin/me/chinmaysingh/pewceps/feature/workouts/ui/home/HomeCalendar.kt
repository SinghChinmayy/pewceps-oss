package me.chinmaysingh.pewceps.feature.workouts.ui.home

import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutHistoryItem
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * One day of the month grid. [label] is the name of the first workout that day (the routine name when its routine still exists),
 * null on rest days. [workoutCount] is above 1 when several workouts share the day.
 */
data class DayCell(
    val date: LocalDate,
    val label: String?,
    val workoutCount: Int,
    val isToday: Boolean,
    val isFuture: Boolean,
) {
    val trained: Boolean get() = workoutCount > 0
}

/** A month ready to draw: [weekdays] in header order, [leadingBlanks] empty cells before day 1, then [days]. */
data class MonthGrid(
    val month: YearMonth,
    val weekdays: List<DayOfWeek>,
    val leadingBlanks: Int,
    val days: List<DayCell>,
) {
    /** Weeks of seven cells; null pads the start of the first week and the end of the last. */
    val rows: List<List<DayCell?>> by lazy {
        (List<DayCell?>(leadingBlanks) { null } + days).chunked(7).map { row -> row + List(7 - row.size) { null } }
    }
}

fun buildMonthGrid(
    month: YearMonth,
    firstDayOfWeek: DayOfWeek,
    today: LocalDate,
    history: List<WorkoutHistoryItem>,
    routineNames: Map<String, String>,
    zone: ZoneId,
): MonthGrid {
    val byDay = history
        .groupBy { it.startedAt.atZone(zone).toLocalDate() }
        .filterKeys { YearMonth.from(it) == month }
    val weekdays = List(7) { firstDayOfWeek.plus(it.toLong()) }
    val first = month.atDay(1)
    val days = (1..month.lengthOfMonth()).map { dayOfMonth ->
        val date = month.atDay(dayOfMonth)
        val workouts = byDay[date].orEmpty().sortedBy { it.startedAt }
        val head = workouts.firstOrNull()
        DayCell(
            date = date,
            label = head?.let { it.routineId?.let(routineNames::get) ?: it.name },
            workoutCount = workouts.size,
            isToday = date == today,
            isFuture = date.isAfter(today),
        )
    }
    return MonthGrid(month, weekdays, weekdays.indexOf(first.dayOfWeek), days)
}

/** The workouts that started on [day] (local time); all of them when [day] is null. */
fun filterHistoryByDay(history: List<WorkoutHistoryItem>, day: LocalDate?, zone: ZoneId): List<WorkoutHistoryItem> =
    if (day == null) history else history.filter { it.startedAt.atZone(zone).toLocalDate() == day }

/** The local days that have at least one workout. */
fun trainedDates(history: List<WorkoutHistoryItem>, zone: ZoneId): Set<LocalDate> =
    history.mapTo(HashSet()) { it.startedAt.atZone(zone).toLocalDate() }
