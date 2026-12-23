package me.chinmaysingh.pewceps.feature.body.ui

import me.chinmaysingh.pewceps.core.common.LengthUnit
import me.chinmaysingh.pewceps.core.common.WeightUnit
import me.chinmaysingh.pewceps.core.profile.Profile
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.ui.format.MeasurementFormat
import me.chinmaysingh.pewceps.feature.body.ui.format.Trend
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MeasurementFormatTest {
    private val metric = Profile()
    private val imperial = Profile(weightUnit = WeightUnit.LB, lengthUnit = LengthUnit.IN)

    @Test
    fun `parse accepts a decimal comma or point and trims`() {
        assertEquals(72.5, MeasurementFormat.parse("72,5"))
        assertEquals(72.5, MeasurementFormat.parse("72.5"))
        assertEquals(80.0, MeasurementFormat.parse(" 80 "))
        assertEquals(72.0, MeasurementFormat.parse("72."))
    }

    @Test
    fun `parse returns null on junk`() {
        assertNull(MeasurementFormat.parse("abc"))
        assertNull(MeasurementFormat.parse(""))
        assertNull(MeasurementFormat.parse("."))
        assertNull(MeasurementFormat.parse("1.2.3"))
        assertNull(MeasurementFormat.parse("-5"))
    }

    @Test
    fun `display shows one decimal and the unit of the profile`() {
        assertEquals("80.0 kg", MeasurementFormat.display(Site.WEIGHT, 80.0, metric))
        assertEquals("176.4 lb", MeasurementFormat.display(Site.WEIGHT, 80.0, imperial))
        assertEquals("85.0 cm", MeasurementFormat.display(Site.WAIST, 85.0, metric))
        assertEquals("33.5 in", MeasurementFormat.display(Site.WAIST, 85.0, imperial))
        assertEquals("18.2%", MeasurementFormat.display(Site.BODY_FAT, 18.2, metric))
        assertEquals("18.2%", MeasurementFormat.display(Site.BODY_FAT, 18.2, imperial))
    }

    @Test
    fun `toSi converts typed values and leaves metric alone`() {
        assertEquals(83.82, MeasurementFormat.toSi(Site.WAIST, 33.0, imperial), 1e-9)
        assertEquals(80.0, MeasurementFormat.toSi(Site.WEIGHT, 80.0, metric), 0.0)
        assertEquals(18.2, MeasurementFormat.toSi(Site.BODY_FAT, 18.2, imperial), 0.0)
        assertEquals(79.99, MeasurementFormat.toSi(Site.WEIGHT, 176.34, imperial), 0.01)
    }

    @Test
    fun `inputText is a bare one decimal number in the display unit`() {
        assertEquals("80.0", MeasurementFormat.inputText(Site.WEIGHT, 80.0, metric))
        assertEquals("176.4", MeasurementFormat.inputText(Site.WEIGHT, 80.0, imperial))
        assertEquals("33.5", MeasurementFormat.inputText(Site.WAIST, 85.0, imperial))
    }

    @Test
    fun `delta uses a real minus, a plus, the unit and points for body fat`() {
        assertEquals("−1.0 kg", MeasurementFormat.delta(Site.WEIGHT, -1.0, metric))
        assertEquals("+0.5 cm", MeasurementFormat.delta(Site.WAIST, 0.5, metric))
        assertEquals("−0.4 pt", MeasurementFormat.delta(Site.BODY_FAT, -0.4, metric))
        assertEquals("−2.2 lb", MeasurementFormat.delta(Site.WEIGHT, -1.0, imperial))
        assertEquals("+0.2 in", MeasurementFormat.delta(Site.WAIST, 0.5, imperial))
    }

    @Test
    fun `a delta that rounds to zero reads No change`() {
        assertEquals("No change", MeasurementFormat.delta(Site.WEIGHT, 0.04, metric))
        assertEquals("No change", MeasurementFormat.delta(Site.WEIGHT, -0.04, metric))
        assertEquals("No change", MeasurementFormat.delta(Site.WEIGHT, 0.0, metric))
        assertNull(MeasurementFormat.signedNumber(Site.WEIGHT, 0.04, metric))
        assertEquals(Trend.FLAT, MeasurementFormat.trend(Site.WEIGHT, 0.04, metric))
        assertEquals(Trend.DOWN, MeasurementFormat.trend(Site.WEIGHT, -0.4, metric))
        assertEquals(Trend.UP, MeasurementFormat.trend(Site.WEIGHT, 0.4, metric))
        assertEquals("−0.4", MeasurementFormat.signedNumber(Site.WEIGHT, -0.4, metric))
    }

    @Test
    fun `date label says Today, Yesterday, weekday and day, or the year when it differs`() {
        assertEquals("Today", MeasurementFormat.dateLabel(Today, TestClock))
        assertEquals("Yesterday", MeasurementFormat.dateLabel(Today.minusDays(1), TestClock))
        assertEquals("Tue 8 Dec", MeasurementFormat.dateLabel(LocalDate.of(2026, 12, 8), TestClock))
        assertEquals("8 Dec 2025", MeasurementFormat.dateLabel(LocalDate.of(2025, 12, 8), TestClock))
        assertEquals("28 Nov", MeasurementFormat.shortDate(LocalDate.of(2026, 11, 28), TestClock))
        assertEquals("28 Nov 2025", MeasurementFormat.shortDate(LocalDate.of(2025, 11, 28), TestClock))
    }

    @Test
    fun `range text is rounded inward in the display unit`() {
        assertEquals("20–400 kg", MeasurementFormat.rangeText(Site.WEIGHT, metric))
        assertEquals("44.1–881.8 lb", MeasurementFormat.rangeText(Site.WEIGHT, imperial))
        assertEquals("10–250 cm", MeasurementFormat.rangeText(Site.WAIST, metric))
        assertEquals("4.0–98.4 in", MeasurementFormat.rangeText(Site.WAIST, imperial))
        assertEquals("2–70%", MeasurementFormat.rangeText(Site.BODY_FAT, metric))
    }

    @Test
    fun `unit labels and spoken units follow the profile`() {
        assertEquals("kg", MeasurementFormat.unitLabel(Site.WEIGHT, metric))
        assertEquals("lb", MeasurementFormat.unitLabel(Site.WEIGHT, imperial))
        assertEquals("%", MeasurementFormat.unitLabel(Site.BODY_FAT, imperial))
        assertEquals("in", MeasurementFormat.unitLabel(Site.CHEST, imperial))
        assertEquals("kilograms", MeasurementFormat.spokenUnit(Site.WEIGHT, metric))
        assertEquals("pounds", MeasurementFormat.spokenUnit(Site.WEIGHT, imperial))
        assertEquals("percent", MeasurementFormat.spokenUnit(Site.BODY_FAT, metric))
        assertEquals("centimetres", MeasurementFormat.spokenUnit(Site.CHEST, metric))
        assertEquals("inches", MeasurementFormat.spokenUnit(Site.CHEST, imperial))
    }

    @Test
    fun `sanitize keeps digits and one separator and caps at seven characters`() {
        assertEquals("72,5", MeasurementFormat.sanitize("72,5abc"))
        assertEquals("1.23", MeasurementFormat.sanitize("abc1.2.3"))
        assertEquals("1234567", MeasurementFormat.sanitize("123456789"))
        assertEquals("", MeasurementFormat.sanitize("-x "))
    }
}
