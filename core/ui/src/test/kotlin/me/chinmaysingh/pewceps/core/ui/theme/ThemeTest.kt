package me.chinmaysingh.pewceps.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class ThemeTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `dark theme uses the amber primary on a graphite background`() {
        var primary = Color.Unspecified
        var background = Color.Unspecified
        composeRule.setContent {
            PewcepsTheme(darkTheme = true) {
                primary = MaterialTheme.colorScheme.primary
                background = MaterialTheme.colorScheme.background
            }
        }
        composeRule.waitForIdle()
        assertEquals(Color(0xFFF2B33D), primary)
        assertEquals(Color(0xFF121213), background)
    }

    @Test
    fun `light theme uses the dark amber primary`() {
        var primary = Color.Unspecified
        composeRule.setContent {
            PewcepsTheme(darkTheme = false) {
                primary = MaterialTheme.colorScheme.primary
            }
        }
        composeRule.waitForIdle()
        assertEquals(Color(0xFF8A5800), primary)
    }
}
