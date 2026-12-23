package me.chinmaysingh.pewceps.core.common.reminder

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class NextFireTimeTest {
    private val zone = ZoneId.of("Asia/Kolkata")

    @Test
    fun `same weekday in future returns today at target time`() {
        val now = ZonedDateTime.of(2026, 4, 13, 8, 30, 0, 0, zone) // Monday
        val next = nextFireTime(DayOfWeek.MONDAY, LocalTime.of(9, 0), now)
        assertEquals(ZonedDateTime.of(2026, 4, 13, 9, 0, 0, 0, zone), next)
    }

    @Test
    fun `same weekday at or past target time jumps to next week`() {
        val now = ZonedDateTime.of(2026, 4, 13, 9, 0, 0, 0, zone) // Monday
        val next = nextFireTime(DayOfWeek.MONDAY, LocalTime.of(9, 0), now)
        assertEquals(ZonedDateTime.of(2026, 4, 20, 9, 0, 0, 0, zone), next)
    }

    @Test
    fun `later weekday returns that day in current week`() {
        val now = ZonedDateTime.of(2026, 4, 13, 18, 0, 0, 0, zone) // Monday
        val next = nextFireTime(DayOfWeek.SUNDAY, LocalTime.of(9, 0), now)
        assertEquals(ZonedDateTime.of(2026, 4, 19, 9, 0, 0, 0, zone), next)
    }

    @Test
    fun `earlier weekday wraps to next week`() {
        val now = ZonedDateTime.of(2026, 4, 17, 8, 0, 0, 0, zone) // Friday
        val next = nextFireTime(DayOfWeek.WEDNESDAY, LocalTime.of(20, 15), now)
        assertEquals(ZonedDateTime.of(2026, 4, 22, 20, 15, 0, 0, zone), next)
    }
}
