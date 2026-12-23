package me.chinmaysingh.pewceps.feature.workouts.ui.home

import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

/** "1h 12min", "1h", "45min". */
fun formatDuration(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = seconds % 3600 / 60
    return when {
        hours > 0 && minutes > 0 -> "${hours}h ${minutes}min"
        hours > 0 -> "${hours}h"
        else -> "${minutes}min"
    }
}

/** "6,420 kg": rounded to whole kilograms, grouped for [locale]. */
fun formatVolume(kg: Double, locale: Locale): String = "${NumberFormat.getIntegerInstance(locale).format(kg.roundToLong())} kg"

/** "Thu 10 Dec". */
fun formatCardDate(date: LocalDate, locale: Locale): String = date.format(DateTimeFormatter.ofPattern("EEE d MMM", locale))

/** "14 Dec". */
fun formatChipDate(date: LocalDate, locale: Locale): String = date.format(DateTimeFormatter.ofPattern("d MMM", locale))

/** "December 2026". */
fun formatMonth(month: YearMonth, locale: Locale): String = month.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
