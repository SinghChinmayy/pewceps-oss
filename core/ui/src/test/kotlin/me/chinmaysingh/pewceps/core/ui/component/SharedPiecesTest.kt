package me.chinmaysingh.pewceps.core.ui.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class SharedPiecesTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `checklist row toggles, skips and undoes the skip`() {
        var state by mutableStateOf(ChecklistState.Open)
        composeRule.setContent {
            PewcepsTheme(darkTheme = false) {
                ChecklistRow(
                    name = "Omega-3",
                    detail = "1 capsule",
                    state = state,
                    description = "Omega-3, 1 capsule, ${state.name}",
                    onToggle = { state = if (state == ChecklistState.Done) ChecklistState.Open else ChecklistState.Done },
                    onSkip = { skip -> state = if (skip) ChecklistState.Skipped else ChecklistState.Open },
                )
            }
        }
        composeRule.onNodeWithContentDescription("Omega-3, 1 capsule, Open").assertIsOff().performClick()
        assertEquals(ChecklistState.Done, state)
        composeRule.onNodeWithContentDescription("Omega-3, 1 capsule, Done").assertIsOn().performClick()
        assertEquals(ChecklistState.Open, state)

        composeRule.onNodeWithContentDescription("Skip today: Omega-3").performClick()
        assertEquals(ChecklistState.Skipped, state)
        composeRule.onNodeWithText("Skipped today").assertExists()
        composeRule.onNodeWithContentDescription("Undo skip: Omega-3").performClick()
        assertEquals(ChecklistState.Open, state)
    }

    @Test
    fun `week card draws caller cells and opens the tapped day`() {
        val monday = LocalDate.of(2026, 12, 14)
        val days = (0..6).map { i ->
            val d = monday.plusDays(i.toLong())
            WeekDay(d, "MTWTFSS"[i].toString(), d.dayOfMonth.toString(), isToday = i == 0, description = "Day $i")
        }
        var opened: LocalDate? = null
        var back = 0
        composeRule.setContent {
            PewcepsTheme(darkTheme = false) {
                WeekOverviewCard(
                    title = "This week",
                    isCurrent = false,
                    canGoBack = true,
                    canGoForward = false,
                    onPreviousWeek = { back++ },
                    onNextWeek = {},
                    onThisWeek = {},
                    rows = listOf(WeekRow("Taken")),
                    days = days,
                    onOpenDay = { opened = it },
                    cell = { dayIndex, _ -> WeekTotalText("$dayIndex/3", WeekTotalTone.Partial) },
                )
            }
        }
        composeRule.onNodeWithText("Taken", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Today").assertExists()
        composeRule.onNodeWithContentDescription("Day 2").performClick()
        assertEquals(monday.plusDays(2), opened)
        composeRule.onNodeWithContentDescription("Previous week").performClick()
        assertEquals(1, back)
    }
}
