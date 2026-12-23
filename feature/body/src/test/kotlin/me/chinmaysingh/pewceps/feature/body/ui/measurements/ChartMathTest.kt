package me.chinmaysingh.pewceps.feature.body.ui.measurements

import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChartMathTest {
    private val today = LocalDate.of(2026, 12, 12)

    @Test
    fun `range cutoffs come from today`() {
        assertEquals(LocalDate.of(2026, 9, 12), MeasurementRange.LAST_3_MONTHS.cutoff(today))
        assertEquals(LocalDate.of(2025, 12, 12), MeasurementRange.YEAR.cutoff(today))
        assertNull(MeasurementRange.ALL_TIME.cutoff(today))
    }

    @Test
    fun `axis covers the data with padding and has three ascending ticks`() {
        val axis = yAxis(79.5, 80.5)
        assertEquals(3, axis.ticks.size)
        assertTrue(axis.min < 79.5 && axis.max > 80.5, "${axis.ticks} must pad the data")
        assertTrue(axis.ticks.zipWithNext().all { (a, b) -> a < b })
    }

    @Test
    fun `axis ticks are clean numbers`() {
        assertEquals(listOf(70.0, 80.0, 90.0), yAxis(72.0, 88.0).ticks)
        assertEquals(listOf(75.0, 80.0, 85.0), yAxis(80.0, 80.0).ticks)
    }

    @Test
    fun `a flat series still gets a real range`() {
        val axis = yAxis(18.2, 18.2)
        assertTrue(axis.min < 18.2 && axis.max > 18.2)
    }

    @Test
    fun `y fraction maps the axis to zero and one`() {
        val axis = yAxis(72.0, 88.0)
        assertEquals(0f, axis.fraction(70.0))
        assertEquals(1f, axis.fraction(90.0))
        assertEquals(0.5f, axis.fraction(80.0))
    }

    @Test
    fun `x fraction is proportional to the day, not the index`() {
        assertEquals(0f, xFraction(100, 100, 110))
        assertEquals(0.2f, xFraction(102, 100, 110), 1e-6f)
        assertEquals(1f, xFraction(110, 100, 110))
    }

    @Test
    fun `a single day sits in the centre`() {
        assertEquals(0.5f, xFraction(100, 100, 100))
    }

    @Test
    fun `four x ticks spread evenly, one tick for a single day`() {
        assertEquals(listOf(0L, 30L, 60L, 90L), xTickDays(0, 90))
        assertEquals(listOf(100L), xTickDays(100, 100))
    }

    @Test
    fun `nearest index picks the closest day, the earlier on a tie`() {
        val days = listOf(0L, 10L, 40L)
        assertEquals(0, nearestIndex(days, -5.0))
        assertEquals(1, nearestIndex(days, 12.0))
        assertEquals(1, nearestIndex(days, 24.0))
        assertEquals(2, nearestIndex(days, 26.0))
        assertEquals(0, nearestIndex(days, 5.0))
        assertEquals(2, nearestIndex(days, 99.0))
        assertEquals(0, nearestIndex(listOf(7L), 123.0))
    }
}
