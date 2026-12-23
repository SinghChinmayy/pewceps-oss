package me.chinmaysingh.pewceps.core.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import org.junit.Test
import kotlin.test.assertEquals

class TypographyTest {
    private fun TextStyle.assertSize(size: Int, lineHeight: Int) {
        assertEquals(size.sp, fontSize)
        assertEquals(lineHeight.sp, this.lineHeight)
    }

    @Test
    fun `slots follow the design system table`() {
        with(PewcepsTypography) {
            displaySmall.assertSize(36, 40)
            headlineMedium.assertSize(28, 34)
            headlineSmall.assertSize(24, 28)
            titleLarge.assertSize(20, 26)
            titleMedium.assertSize(16, 22)
            titleSmall.assertSize(14, 20)
            bodyLarge.assertSize(16, 24)
            bodyMedium.assertSize(14, 20)
            bodySmall.assertSize(13, 18)
            labelLarge.assertSize(14, 20)
            labelMedium.assertSize(13, 16)
            labelSmall.assertSize(12, 16)
        }
    }

    @Test
    fun `every style is tabular with zero letter spacing`() {
        with(PewcepsTypography) {
            listOf(
                displayLarge, displayMedium, displaySmall, headlineLarge, headlineMedium, headlineSmall,
                titleLarge, titleMedium, titleSmall, bodyLarge, bodyMedium, bodySmall,
                labelLarge, labelMedium, labelSmall,
            ).forEach { style ->
                assertEquals("tnum", style.fontFeatureSettings)
                assertEquals(0.sp, style.letterSpacing)
            }
        }
    }

    @Test
    fun `titles and labels are medium weight and body text is regular`() {
        with(PewcepsTypography) {
            assertEquals(500, headlineMedium.fontWeight?.weight)
            assertEquals(500, titleLarge.fontWeight?.weight)
            assertEquals(500, titleSmall.fontWeight?.weight)
            assertEquals(500, labelLarge.fontWeight?.weight)
            assertEquals(400, bodyLarge.fontWeight?.weight)
            assertEquals(400, bodySmall.fontWeight?.weight)
        }
    }

    @Test
    fun `unused slots copy the next size down`() {
        with(PewcepsTypography) {
            displayLarge.assertSize(36, 40)
            displayMedium.assertSize(36, 40)
            headlineLarge.assertSize(28, 34)
        }
    }
}
