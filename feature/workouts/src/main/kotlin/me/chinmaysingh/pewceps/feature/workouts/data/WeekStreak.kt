package me.chinmaysingh.pewceps.feature.workouts.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * Consecutive weeks (weeks start on [firstDayOfWeek]) that have at least one day in [days], ending with the week of [today], or with
 * the week before it when this week has none yet. 0 when neither has one. Days after [today] are ignored.
 */
fun weekStreak(days: Collection<LocalDate>, today: LocalDate, firstDayOfWeek: DayOfWeek): Int {
    fun weekStart(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
    val weeks = days.filter { !it.isAfter(today) }.mapTo(HashSet()) { weekStart(it) }
    var week = weekStart(today)
    if (week !in weeks) week = week.minusWeeks(1)
    var count = 0
    while (week in weeks) {
        count++
        week = week.minusWeeks(1)
    }
    return count
}
