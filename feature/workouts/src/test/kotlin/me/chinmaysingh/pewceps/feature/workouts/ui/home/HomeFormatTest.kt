package me.chinmaysingh.pewceps.feature.workouts.ui.home

import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.test.assertEquals

class HomeFormatTest {
    private val locale = Locale.US

    @Test
    fun `duration shows hours and minutes`() {
        assertEquals("1h 12min", formatDuration(72 * 60L))
        assertEquals("1h", formatDuration(3600))
        assertEquals("45min", formatDuration(45 * 60L))
        assertEquals("0min", formatDuration(10))
    }

    @Test
    fun `volume groups digits and ends in kg`() {
        assertEquals("6,420 kg", formatVolume(6420.0, locale))
        assertEquals("0 kg", formatVolume(0.0, locale))
        assertEquals("1,235 kg", formatVolume(1234.6, locale))
    }

    @Test
    fun `dates follow the locale`() {
        assertEquals("Thu 10 Dec", formatCardDate(LocalDate.of(2026, 12, 10), locale))
        assertEquals("14 Dec", formatChipDate(LocalDate.of(2026, 12, 14), locale))
        assertEquals("December 2026", formatMonth(YearMonth.of(2026, 12), locale))
    }
}
