package me.chinmaysingh.pewceps.feature.skincare.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.skincare.data.Category
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Step
import me.chinmaysingh.pewceps.feature.skincare.ui.product.CategoryChip
import me.chinmaysingh.pewceps.feature.skincare.ui.product.ProductActions
import me.chinmaysingh.pewceps.feature.skincare.ui.product.ProductScreen
import me.chinmaysingh.pewceps.feature.skincare.ui.product.ProductUiState
import me.chinmaysingh.pewceps.feature.skincare.ui.product.StepTile
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ProductScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private class Calls {
        var done = 0
        var addAnother = 0
        val steps = mutableListOf<Step>()
    }

    private fun state(editing: Boolean = false) = ProductUiState(
        loaded = true,
        editing = editing,
        steps = Step.entries.map { StepTile(it, it.label, if (it == Step.CLEANSE) "1 added" else "None yet", it == Step.TREAT) },
        stepHint = Step.TREAT.hint,
        categories = Category.entries.map { CategoryChip(it, it.label, false) },
        periods = setOf(Period.EVENING),
        days = java.time.DayOfWeek.entries.toSet(),
        summary = "Every day · Evening",
    )

    private fun show(state: ProductUiState, calls: Calls = Calls()): Calls {
        compose.setContent {
            PewcepsTheme(darkTheme = false) {
                ProductScreen(
                    state = state,
                    nameText = TextFieldState(),
                    actions = ProductActions(
                        onDone = { calls.done++ },
                        onSaveAndAddAnother = { calls.addAnother++ },
                        onStep = { calls.steps += it },
                    ),
                )
            }
        }
        return calls
    }

    @Test
    fun `adding has one save button and Done in the top bar`() {
        val calls = show(state())
        compose.onNodeWithText("Save").assertDoesNotExist()
        compose.onNodeWithText("Save and add another").performClick()
        compose.onNodeWithText("Done").performClick()
        assertEquals(1, calls.addAnother)
        assertEquals(1, calls.done)
    }

    @Test
    fun `editing shows Save and Delete, and no Done`() {
        show(state(editing = true))
        compose.onNodeWithText("Done").assertDoesNotExist()
        compose.onNodeWithText("Save and add another").assertDoesNotExist()
        compose.onNodeWithText("Save").assertExists()
        compose.onNodeWithText("Delete product").assertExists()
    }

    @Test
    fun `the four steps are one-of-many choices with their counts`() {
        val calls = show(state())
        compose.onNodeWithContentDescription("Treat, None yet").assertIsSelected()
        compose.onNodeWithContentDescription("Cleanse, 1 added").assertIsNotSelected().performClick()
        assertEquals(listOf(Step.CLEANSE), calls.steps)
    }
}
