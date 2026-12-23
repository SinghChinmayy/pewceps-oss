package me.chinmaysingh.pewceps.feature.skincare.ui

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.skincare.EveningClock
import me.chinmaysingh.pewceps.feature.skincare.FakeSkincareRepository
import me.chinmaysingh.pewceps.feature.skincare.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.skincare.Today
import me.chinmaysingh.pewceps.feature.skincare.data.CheckIn
import me.chinmaysingh.pewceps.feature.skincare.data.Feel
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Symptom
import me.chinmaysingh.pewceps.feature.skincare.ui.history.CheckInHistoryScreen
import me.chinmaysingh.pewceps.feature.skincare.ui.history.CheckInHistoryUiState
import me.chinmaysingh.pewceps.feature.skincare.ui.history.CheckInHistoryViewModel
import me.chinmaysingh.pewceps.feature.skincare.ui.history.buildHistoryState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

private val checkIns = listOf(
    CheckIn(Today.minusDays(3), Period.MORNING, Feel.NORMAL),
    CheckIn(Today, Period.EVENING, Feel.CHANGES, setOf(Symptom.DRYNESS, Symptom.REDNESS), "Cheeks dry"),
    CheckIn(Today, Period.MORNING, Feel.NORMAL),
    CheckIn(Today.minusDays(1), Period.EVENING, null, emptySet(), "Only a note"),
    CheckIn(Today.minusDays(40), Period.MORNING),
)

class CheckInHistoryStateTest {
    @Test
    fun `days come newest first with their routines in order and friendly labels`() {
        val s = buildHistoryState(Today, checkIns, SampleProducts, emptyList(), null)
        assertEquals(listOf("Today", "Yesterday", "Sun 13 Dec"), s.days.map { it.label })
        val today = s.days.first()
        assertEquals(listOf("Morning · Normal", "Evening · Changes: Dryness, Redness"), today.entries.map { "${it.routine} · ${it.summary}" })
        assertEquals("Cheeks dry", today.entries[1].note)
        assertEquals("Today. Morning: Normal. Evening: Changes: Dryness, Redness. Cheeks dry", today.description)
        assertEquals("Note only", s.days[1].entries.single().summary)
    }

    @Test
    fun `an empty check-in is not listed and a selected day opens its detail`() {
        val s = buildHistoryState(Today, checkIns, SampleProducts, emptyList(), Today)
        assertEquals(3, s.days.size)
        assertEquals("Wed 16 Dec", s.dayDetail!!.title)
        assertNull(buildHistoryState(Today, checkIns, SampleProducts, emptyList(), null).dayDetail)
    }

    @Test
    fun `another year adds the year to the date`() {
        val s = buildHistoryState(Today, listOf(CheckIn(LocalDate.of(2025, 11, 8), Period.MORNING, Feel.NORMAL)), emptyList(), emptyList(), null)
        assertEquals("8 Nov 2025", s.days.single().label)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CheckInHistoryViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    @Test
    fun `lists saved check-ins live and opens a day`() = runTest {
        val repo = FakeSkincareRepository(SampleProducts)
        val vm = CheckInHistoryViewModel(repo, EveningClock, SavedStateHandle(), mainRule.dispatcher)
        vm.uiState.test {
            skipItems(1)
            assertEquals(emptyList(), vm.uiState.value.days)
            repo.saveCheckIn(CheckIn(Today, Period.MORNING, Feel.NORMAL))
            assertEquals(listOf("Today"), vm.uiState.value.days.map { it.label })
            vm.openDay(Today)
            assertEquals("Wed 16 Dec", vm.uiState.value.dayDetail!!.title)
            vm.closeDay()
            assertNull(vm.uiState.value.dayDetail)
            cancelAndIgnoreRemainingEvents()
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class CheckInHistoryScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(state: CheckInHistoryUiState, opened: MutableList<LocalDate> = mutableListOf(), onBack: () -> Unit = {}) {
        compose.setContent {
            PewcepsTheme(darkTheme = false) {
                CheckInHistoryScreen(state, onBack, onOpenDay = { opened += it }, onCloseDay = {})
            }
        }
    }

    @Test
    fun `entries show their routine, summary and note, and tapping one opens that day`() {
        val opened = mutableListOf<LocalDate>()
        show(buildHistoryState(Today, checkIns, SampleProducts, emptyList(), null), opened)
        compose.onNodeWithText("Check-in history").assertExists()
        compose.onNodeWithText("Evening · Changes: Dryness, Redness", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Cheeks dry", useUnmergedTree = true).assertExists()
        compose.onNode(hasContentDescription("Yesterday", substring = true)).performClick()
        assertEquals(listOf(Today.minusDays(1)), opened)
    }

    @Test
    fun `no check-ins shows an empty state, and before the first read only the app bar`() {
        show(buildHistoryState(Today, emptyList(), emptyList(), emptyList(), null))
        compose.onNodeWithText("No check-ins yet").assertExists()
    }

    @Test
    fun `loading shows only the app bar and back goes back`() {
        var backs = 0
        show(CheckInHistoryUiState(), onBack = { backs++ })
        compose.onNodeWithText("No check-ins yet").assertDoesNotExist()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun `an open day shows its sheet`() {
        show(buildHistoryState(Today, checkIns, SampleProducts, emptyList(), Today))
        compose.onNodeWithText("Wed 16 Dec").assertExists()
        compose.onNodeWithText("Daily record").assertDoesNotExist()
    }
}
