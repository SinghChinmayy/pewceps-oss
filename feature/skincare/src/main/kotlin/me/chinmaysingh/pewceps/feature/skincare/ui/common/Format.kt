package me.chinmaysingh.pewceps.feature.skincare.ui.common

import me.chinmaysingh.pewceps.feature.skincare.data.Period
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val dayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

/** "Sun 13 Dec" (content rules, section 5). */
internal fun dayLabel(date: LocalDate): String = dayFormat.format(date)

private val dayYearFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** "Today", "Yesterday", then "Tue 8 Dec"; "8 Dec 2025" for another year (content rules, section 5). */
internal fun relativeDayLabel(date: LocalDate, today: LocalDate): String = when {
    date == today -> "Today"
    date == today.minusDays(1) -> "Yesterday"
    date.year != today.year -> dayYearFormat.format(date)
    else -> dayLabel(date)
}

internal fun DayOfWeek.short(): String = getDisplayName(TextStyle.SHORT, Locale.ENGLISH)

internal fun DayOfWeek.full(): String = getDisplayName(TextStyle.FULL, Locale.ENGLISH)

/** "Every day", "Weekdays", "Weekends", or "Mon, Wed, Fri". Empty set: "No days". */
internal fun daysText(days: Set<DayOfWeek>): String = when {
    days.isEmpty() -> "No days"
    days.size == 7 -> "Every day"
    days == WEEKDAYS -> "Weekdays"
    days == WEEKENDS -> "Weekends"
    else -> days.sorted().joinToString(", ") { it.short() }
}

/** "Morning", "Evening", or "Morning and evening". */
internal fun periodsText(periods: Set<Period>): String = when (periods.size) {
    0 -> ""
    1 -> periods.first().label
    else -> "Morning and evening"
}

private val WEEKDAYS = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
private val WEEKENDS = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
