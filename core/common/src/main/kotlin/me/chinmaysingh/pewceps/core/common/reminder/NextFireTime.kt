package me.chinmaysingh.pewceps.core.common.reminder

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/** Next occurrence of [day] at [time] strictly after [now] (same day next week if today's time has passed). */
fun nextFireTime(day: DayOfWeek, time: LocalTime, now: ZonedDateTime): ZonedDateTime {
    val candidate = now.with(TemporalAdjusters.nextOrSame(day))
        .withHour(time.hour)
        .withMinute(time.minute)
        .withSecond(0)
        .withNano(0)
    return if (candidate.isAfter(now)) candidate else candidate.plusWeeks(1)
}
