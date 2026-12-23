package me.chinmaysingh.pewceps.feature.skincare.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.skincare.Today
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.ui.today.TodayActions
import me.chinmaysingh.pewceps.feature.skincare.ui.today.TodayScreen
import me.chinmaysingh.pewceps.feature.skincare.ui.today.buildTodayState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertTrue

/** The skincare page on a small phone (360 x 800 dp, 3x): the whole page should nearly fit without scrolling. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h800dp-xxhdpi")
class TodayScreenFitTest {
    @get:Rule
    val compose = createComposeRule()

    private fun bottomDp(node: androidx.compose.ui.test.SemanticsNodeInteraction): Float {
        val n = node.fetchSemanticsNode()
        return (n.positionInRoot.y + n.size.height) / 3f
    }

    @Test
    fun `week strip, checklist, check-in card and my products all fit the first screen`() {
        compose.setContent {
            PewcepsTheme(darkTheme = false) {
                TodayScreen(
                    state = buildTodayState(Today, SampleProducts, emptyList(), emptyList(), skinPeriod = Period.EVENING),
                    noteTexts = Period.entries.associateWith { TextFieldState() },
                    actions = TodayActions(),
                )
            }
        }
        val screenDp = 800f
        assertTrue(bottomDp(compose.onNodeWithContentDescription("Eye cream, Eye care")) < screenDp, "checklist fits")
        assertTrue(bottomDp(compose.onNodeWithText("Skin check-in")) < screenDp, "check-in card header on screen")
        val products = bottomDp(compose.onNodeWithText("My products"))
        assertTrue(products < screenDp - 48f, "my products header at $products dp")
    }
}
