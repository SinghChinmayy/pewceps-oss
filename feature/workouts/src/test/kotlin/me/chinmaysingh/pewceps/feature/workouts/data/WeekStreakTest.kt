package me.chinmaysingh.pewceps.feature.workouts.data

import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.assertEquals

class WeekStreakTest {
    // 2026-12-16 is a Wednesday. Monday weeks: 14 Dec, 7 Dec, 30 Nov, 23 Nov.
    private val today = LocalDate.of(2026, 12, 16)

    private fun streak(vararg days: LocalDate, first: DayOfWeek = DayOfWeek.MONDAY, now: LocalDate = today) =
        weekStreak(days.toList(), now, first)

    @Test
    fun `no workouts is zero`() = assertEquals(0, streak())

    @Test
    fun `this week only is one`() = assertEquals(1, streak(LocalDate.of(2026, 12, 14)))

    @Test
    fun `three weeks in a row is three, several days in a week count once`() = assertEquals(
        3,
        streak(
            LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 16),
            LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 8),
            LocalDate.of(2026, 12, 1),
        ),
    )

    @Test
    fun `a missed week breaks the streak`() = assertEquals(
        2,
        streak(LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 8), LocalDate.of(2026, 11, 24)),
    )

    @Test
    fun `an empty this week still counts last week and the weeks before it`() = assertEquals(
        2,
        streak(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 2)),
    )

    @Test
    fun `neither this week nor last week is zero`() = assertEquals(0, streak(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 11, 25)))

    @Test
    fun `workouts in the future do not count`() = assertEquals(0, streak(LocalDate.of(2026, 12, 20)))

    @Test
    fun `weeks start on the chosen day`() {
        // Sunday 13 Dec and Wednesday 16 Dec: one week when it starts on Sunday, two when it starts on Monday.
        val days = arrayOf(LocalDate.of(2026, 12, 13), LocalDate.of(2026, 12, 16))
        assertEquals(1, streak(*days, first = DayOfWeek.SUNDAY))
        assertEquals(2, streak(*days, first = DayOfWeek.MONDAY))
    }

    @Test
    fun `a Sunday start week crosses the Monday boundary`() = assertEquals(
        3,
        streak(LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 6), LocalDate.of(2026, 11, 29), first = DayOfWeek.SUNDAY),
    )
}
