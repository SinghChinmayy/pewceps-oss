package me.chinmaysingh.pewceps.feature.photos.ui

import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExifDateTest {
    @Test
    fun `reads the day from an EXIF date time`() {
        assertEquals(LocalDate.of(2026, 12, 8), parseExifDate("2026:12:08 10:11:12"))
    }

    @Test
    fun `null, blank, garbage and impossible days are null`() {
        assertNull(parseExifDate(null))
        assertNull(parseExifDate(""))
        assertNull(parseExifDate("not a date"))
        assertNull(parseExifDate("2026:13:40 00:00:00"))
        assertNull(parseExifDate("0000:00:00 00:00:00"))
    }
}
