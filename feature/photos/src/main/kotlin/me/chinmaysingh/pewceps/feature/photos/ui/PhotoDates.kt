package me.chinmaysingh.pewceps.feature.photos.ui

import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Date labels for the photo screens. Same wording as the Measurements screen, kept here so photos stay independent of Body. */
object PhotoDates {
    private val weekdayDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    /** "Today", "Yesterday", "Tue 8 Dec", or "8 Dec 2025" when the year differs. */
    fun dateLabel(date: LocalDate, clock: Clock): String {
        val today = LocalDate.now(clock)
        return when (ChronoUnit.DAYS.between(date, today)) {
            0L -> "Today"
            1L -> "Yesterday"
            else -> if (date.year == today.year) weekdayDay.format(date) else dayMonthYear.format(date)
        }
    }

    /** "Sat 12 Dec" or "8 Dec 2025": the date itself, never "Today". */
    fun fullDate(date: LocalDate, clock: Clock): String =
        if (date.year == LocalDate.now(clock).year) weekdayDay.format(date) else dayMonthYear.format(date)

    /** "28 Nov", with the year when it is not the current one. */
    fun shortDate(date: LocalDate, clock: Clock): String =
        if (date.year == LocalDate.now(clock).year) dayMonth.format(date) else dayMonthYear.format(date)
}
