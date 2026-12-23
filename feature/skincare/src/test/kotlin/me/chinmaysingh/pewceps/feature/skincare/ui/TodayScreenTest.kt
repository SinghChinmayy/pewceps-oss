package me.chinmaysingh.pewceps.feature.skincare.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.skincare.Today
import me.chinmaysingh.pewceps.feature.skincare.data.CheckIn
import me.chinmaysingh.pewceps.feature.skincare.data.Feel
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Symptom
import me.chinmaysingh.pewceps.feature.skincare.data.UsageLog
import me.chinmaysingh.pewceps.feature.skincare.data.UsageStatus
import me.chinmaysingh.pewceps.feature.skincare.ui.today.MyProductsSection
import me.chinmaysingh.pewceps.feature.skincare.ui.today.TodayActions
import me.chinmaysingh.pewceps.feature.skincare.ui.today.TodayScreen
import me.chinmaysingh.pewceps.feature.skincare.ui.today.TodayUiState
import me.chinmaysingh.pewceps.feature.skincare.ui.today.buildTodayState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class TodayScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private class Calls {
        val toggles = mutableListOf<Pair<Period, String>>()
        val skips = mutableListOf<Triple<Period, String, Boolean>>()
        val feels = mutableListOf<Pair<Period, Feel>>()
        val markAll = mutableListOf<Period>()
        val openDays = mutableListOf<LocalDate>()
        val periods = mutableListOf<Period>()
        val products = mutableListOf<String>()
        var retries = 0
        var checkInSettings = 0
        var adds = 0
        var plans = 0
        var history = 0
        var previous = 0
        var next = 0
        var thisWeek = 0
        var closeDay = 0
    }

    private fun show(state: TodayUiState, calls: Calls = Calls(), fontScale: Float? = null, photos: (LocalDate) -> Unit = {}): Calls {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides if (fontScale == null) density else Density(density.density, fontScale)) {
                PewcepsTheme(darkTheme = false) {
                    TodayScreen(
                        state = state,
                        noteTexts = Period.entries.associateWith { TextFieldState() },
                        actions = TodayActions(
                            onAddProduct = { calls.adds++ },
                            onOpenProduct = { calls.products += it },
                            onRetry = { calls.retries++ },
                            onSelectPeriod = { calls.periods += it },
                            onOpenCheckInSettings = { calls.checkInSettings++ },
                            onEditPlan = { calls.plans++ },
                            onOpenCheckIns = { calls.history++ },
                            onPreviousWeek = { calls.previous++ },
                            onNextWeek = { calls.next++ },
                            onThisWeek = { calls.thisWeek++ },
                            onOpenDay = { calls.openDays += it },
                            onCloseDay = { calls.closeDay++ },
                            onToggle = { period, id -> calls.toggles += period to id },
                            onMarkAll = { calls.markAll += it },
                            onSkip = { period, id, skip -> calls.skips += Triple(period, id, skip) },
                            onFeel = { period, feel -> calls.feels += period to feel },
                        ),
                        skinPhotos = { date ->
                            photos(date)
                        },
                    )
                }
            }
        }
        return calls
    }

    private fun state(
        logs: List<UsageLog> = emptyList(),
        checkIns: List<CheckIn> = emptyList(),
        offset: Int = 0,
        selected: LocalDate? = null,
        period: Period = Period.MORNING,
    ) = buildTodayState(Today, SampleProducts, logs, checkIns, offset, selected, skinPeriod = period)

    private fun used(period: Period, vararg products: me.chinmaysingh.pewceps.feature.skincare.data.Product) =
        products.map { UsageLog(Today, period, it.id, UsageStatus.USED) }

    @Test
    fun `the page reads top to bottom as week strip, routine, skin check-in, my products`() {
        show(state())
        val strip = compose.onNode(hasContentDescription("Mon 14 Dec", substring = true)).fetchSemanticsNode().positionInRoot.y
        val toggle = compose.onNodeWithContentDescription("Routine").fetchSemanticsNode().positionInRoot.y
        val rows = compose.onNodeWithContentDescription("Gentle face wash, Cleanse").fetchSemanticsNode().positionInRoot.y
        val card = compose.onNodeWithText("Skin check-in").fetchSemanticsNode().positionInRoot.y
        val products = compose.onNodeWithText("My products").fetchSemanticsNode().positionInRoot.y
        assertTrue(strip < toggle && toggle < rows && rows < card && card < products, "$strip $toggle $rows $card $products")
    }

    @Test
    fun `the page has no long day names, time ranges or captions`() {
        show(state())
        listOf("Monday", "Wednesday", "a.m.", "p.m.", "Used / planned", "Tap a day", "Product-by-product schedule", "Morning", "Evening").forEach { text ->
            compose.onAllNodesWithText(text, substring = true).assertCountEquals(0)
        }
    }

    @Test
    fun `the switch shows one routine at a time and starts on the one the state picks`() {
        show(state(period = Period.MORNING))
        compose.onNode(hasText("AM") and hasClickAction()).assertIsSelected()
        compose.onNode(hasText("PM") and hasClickAction()).assertIsNotSelected()
        compose.onNodeWithText("1/3 used").assertDoesNotExist()
        compose.onNodeWithText("0/3 used").assertExists()
        compose.onNodeWithContentDescription("Retinol cream, Treat").assertDoesNotExist()
    }

    @Test
    fun `the evening state shows the evening checklist, and PM is selected`() {
        show(state(used(Period.EVENING, FaceWash), period = Period.EVENING))
        compose.onNode(hasText("PM") and hasClickAction()).assertIsSelected()
        compose.onNodeWithText("1/4 used").assertExists()
        compose.onNodeWithContentDescription("Retinol cream, Treat").assertExists()
    }

    @Test
    fun `tapping PM asks for the evening routine`() {
        val calls = show(state())
        compose.onNode(hasText("PM") and hasClickAction()).performClick()
        assertEquals(listOf(Period.EVENING), calls.periods)
    }

    @Test
    fun `tapping a row ticks it and mark all marks that routine`() {
        val calls = show(state(used(Period.EVENING, FaceWash), period = Period.EVENING))
        compose.onNodeWithContentDescription("Gentle face wash, Cleanse").performScrollTo().assertIsOn()
        compose.onNodeWithContentDescription("Retinol cream, Treat").performScrollTo().assertIsOff().performClick()
        compose.onNodeWithContentDescription("Mark all evening products used").performScrollTo().performClick()
        assertEquals(listOf(Period.EVENING to Retinol.id), calls.toggles)
        assertEquals(listOf(Period.EVENING), calls.markAll)
    }

    @Test
    fun `every row has a visible Skip button`() {
        val calls = show(state(period = Period.EVENING))
        compose.onNodeWithContentDescription("Skip today: Retinol cream").performScrollTo().performClick()
        assertEquals(listOf(Triple(Period.EVENING, Retinol.id, true)), calls.skips)
        assertEquals(4, compose.onAllNodesWithText("Skip").fetchSemanticsNodes().size)
    }

    @Test
    fun `a skipped row hides its checkbox, says Skipped today and Undo skip returns it to pending`() {
        val calls = show(state(listOf(UsageLog(Today, Period.EVENING, Retinol.id, UsageStatus.SKIPPED)), period = Period.EVENING))
        compose.onNodeWithContentDescription("Retinol cream, Treat, skipped today").performScrollTo().assert(isToggleable().not())
        compose.onNodeWithText("Skipped today").assertExists()
        compose.onNodeWithContentDescription("Skip today: Retinol cream").assertDoesNotExist()
        compose.onNodeWithContentDescription("Undo skip: Retinol cream").performScrollTo().performClick()
        assertEquals(listOf(Triple(Period.EVENING, Retinol.id, false)), calls.skips)
        compose.onNodeWithContentDescription("Eye cream, Eye care").performScrollTo().assertIsOff()
    }

    @Test
    fun `mark all is disabled once a routine is fully used`() {
        show(state(used(Period.MORNING, FaceWash, Moisturizer, Sunscreen)))
        compose.onNodeWithContentDescription("Mark all morning products used").assertIsNotEnabled()
    }

    @Test
    fun `a routine with nothing planned says so briefly`() {
        show(buildTodayState(Today, listOf(Sunscreen), emptyList(), emptyList(), skinPeriod = Period.EVENING))
        compose.onNodeWithText("Nothing planned this evening").assertExists()
    }

    @Test
    fun `with no products the screen points at Add product`() {
        val calls = show(buildTodayState(Today, emptyList(), emptyList(), emptyList()))
        compose.onNodeWithText("No products yet").assertExists()
        compose.onNodeWithContentDescription("Mon 14 Dec", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Add product").performClick()
        assertEquals(1, calls.adds)
    }

    @Test
    fun `before the first read the app bar and a progress indicator show`() {
        show(TodayUiState())
        compose.onNodeWithText("Skincare").assertExists()
        compose.onNodeWithContentDescription("Loading").assertExists()
        compose.onNodeWithText("No products yet").assertDoesNotExist()
        compose.onNodeWithText("AM").assertDoesNotExist()
    }

    @Test
    fun `a failed read says so and Retry tries again`() {
        val calls = show(TodayUiState(loaded = true, failed = true))
        compose.onNodeWithText("Couldn't load your routine.").assertExists()
        compose.onNodeWithText("Retry").performClick()
        assertEquals(1, calls.retries)
    }

    @Test
    fun `the strip has a cell per day, and tapping one opens it`() {
        val calls = show(state())
        compose.onNode(hasContentDescription("Mon 14 Dec", substring = true)).performClick()
        compose.onNode(hasContentDescription("Wed 16 Dec, today", substring = true)).assertExists()
        compose.onNode(hasContentDescription("Sun 20 Dec", substring = true)).performClick()
        assertEquals(listOf(Today.minusDays(2), Today.plusDays(4)), calls.openDays)
        compose.onNodeWithText("This week").assertDoesNotExist()
    }

    @Test
    fun `the week arrows follow their limits and Today appears off the current week`() {
        val calls = show(state(offset = 1))
        compose.onNodeWithContentDescription("Next week").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Previous week").performClick()
        compose.onNode(hasText("Today") and hasClickAction()).performClick()
        assertEquals(1, calls.previous)
        assertEquals(1, calls.thisWeek)
    }

    @Test
    fun `on this week there is no Today button, and Next week moves ahead`() {
        val calls = show(state())
        compose.onNode(hasText("Today") and hasClickAction()).assertDoesNotExist()
        compose.onNodeWithContentDescription("Next week").performClick()
        assertEquals(1, calls.next)
    }

    @Test
    fun `history, plan and check-in settings live in the overflow menu`() {
        val calls = show(state())
        compose.onNodeWithText("Check-in history").assertDoesNotExist()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Check-in history").performClick()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Edit plan").performClick()
        assertEquals(1, calls.history)
        assertEquals(1, calls.plans)
    }

    @Test
    fun `my products lists each product, and tapping one opens it`() {
        val calls = show(state())
        compose.onNodeWithText("My products").performScrollTo().assertExists()
        compose.onNodeWithContentDescription("Product: Retinol cream").performScrollTo().performClick()
        assertEquals(listOf(Retinol.id), calls.products)
    }

    @Test
    fun `my products has an Add action`() {
        val calls = show(state())
        compose.onNodeWithContentDescription("Add product").performScrollTo().performClick()
        assertEquals(1, calls.adds)
    }

    @Test
    fun `the my products section on its own handles an empty list`() {
        var adds = 0
        compose.setContent {
            PewcepsTheme(darkTheme = false) { MyProductsSection(emptyList(), onOpenProduct = {}, onAddProduct = { adds++ }) }
        }
        compose.onNodeWithText("No products yet").assertExists()
        compose.onNodeWithContentDescription("Add product").performClick()
        assertEquals(1, adds)
    }

    @Test
    fun `selecting a day opens the day sheet with its routines and skin check-in, and Close closes it`() {
        val monday = Today.minusDays(2)
        val logs = listOf(
            UsageLog(monday, Period.MORNING, FaceWash.id, UsageStatus.USED),
            UsageLog(monday, Period.EVENING, Retinol.id, UsageStatus.SKIPPED),
        )
        val checkIns = listOf(
            CheckIn(monday, Period.MORNING, Feel.NORMAL),
            CheckIn(monday, Period.EVENING, Feel.CHANGES, setOf(Symptom.DRYNESS), "Cheeks dry"),
        )
        val opened = mutableListOf<LocalDate>()
        val calls = show(state(logs, checkIns, selected = monday), photos = { opened += it })
        compose.onNodeWithText("Mon 14 Dec").assertExists()
        compose.onNodeWithText("Daily record").assertExists()
        compose.onNodeWithText("Used").assertExists()
        compose.onNodeWithText("Skipped").assertExists()
        compose.onNodeWithText("Changes: Dryness").assertExists()
        compose.onNodeWithText("Cheeks dry").assertExists()
        compose.onAllNodesWithText("Normal").assertCountEquals(2)
        assertEquals(listOf(monday), opened.distinct(), "the photo slot is offered the day")
        compose.onNodeWithText("Close").performClick()
        compose.waitForIdle()
        assertTrue(calls.closeDay >= 1)
    }

    @Test
    fun `a future day sheet shows the plan only`() {
        show(state(offset = 1, selected = Today.plusDays(7)))
        compose.onNodeWithText("Planned routines. Nothing logged yet").assertExists()
        compose.onAllNodesWithText("Planned").assertCountAtLeast(1)
        compose.onAllNodesWithText("Skin check-in").assertCountEquals(1)
    }

    @Test
    fun `at twice the font size the week, the rows and the Skip buttons are all still there`() {
        show(state(), fontScale = 2f)
        compose.onNode(hasContentDescription("Mon 14 Dec", substring = true)).assertExists()
        compose.onNodeWithContentDescription("Skip today: Moisturizer").performScrollTo().assertExists()
        compose.onNodeWithContentDescription("Mark all morning products used").performScrollTo().assertExists()
    }
}

private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.assertCountAtLeast(minimum: Int) {
    assertTrue(fetchSemanticsNodes().size >= minimum, "expected at least $minimum nodes")
}
