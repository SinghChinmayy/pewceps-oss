package me.chinmaysingh.pewceps.feature.skincare.ui

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.skincare.FakeSkincareRepository
import me.chinmaysingh.pewceps.feature.skincare.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.skincare.data.Category
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Step
import me.chinmaysingh.pewceps.feature.skincare.ui.product.ProductEvent
import me.chinmaysingh.pewceps.feature.skincare.ui.product.ProductViewModel
import org.junit.Rule
import org.junit.Test
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.WEDNESDAY
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ProductViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val repo = FakeSkincareRepository()

    private fun adding() = ProductViewModel(repo, SavedStateHandle())

    private fun editing(id: String) = ProductViewModel(repo, SavedStateHandle(mapOf(ProductViewModel.ARG_ID to id)))

    @Test
    fun `saving without a name or a time shows errors and writes nothing`() = runTest {
        val vm = adding()
        vm.uiState.test {
            skipItems(1)
            vm.saveAndAddAnother()
            val state = expectMostRecentItem()
            assertEquals("Enter a product name", state.nameError)
            assertEquals("Choose morning, evening or both", state.scheduleError)
        }
        assertTrue(repo.currentProducts.isEmpty())
    }

    @Test
    fun `save and add another clears the name and type and keeps the schedule`() = runTest {
        val vm = adding()
        vm.events.test {
            vm.uiState.test {
                skipItems(1)
                vm.nameText.setTextAndPlaceCursorAtEnd("  Retinol cream ")
                vm.chooseStep(Step.TREAT)
                vm.togglePeriod(Period.EVENING)
                listOf(MONDAY, WEDNESDAY, FRIDAY).let { keep -> java.time.DayOfWeek.entries.filterNot { it in keep }.forEach(vm::toggleDay) }
                vm.saveAndAddAnother()
                runCurrent()
                val state = vm.uiState.value
                assertNull(state.steps.firstOrNull { it.selected })
                assertEquals(setOf(Period.EVENING), state.periods)
                assertEquals(setOf(MONDAY, WEDNESDAY, FRIDAY), state.days)
                assertTrue(state.copiedSchedule)
                assertEquals("Mon, Wed, Fri · Evening", state.summary)
                assertEquals("1 added", state.steps.first { it.step == Step.TREAT }.count)
                assertEquals(listOf("Retinol cream"), state.added.map { it.name })
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(ProductEvent.Added("Retinol cream"), awaitItem())
        }
        assertEquals("", vm.nameText.text.toString())
        val saved = repo.currentProducts.single()
        assertEquals(Category.TREATMENT, saved.category)
        assertEquals(setOf(Period.EVENING), saved.periods)
    }

    @Test
    fun `protect starts on morning, and tapping a step again clears it`() = runTest {
        val vm = adding()
        vm.uiState.test {
            skipItems(1)
            vm.chooseStep(Step.PROTECT)
            assertEquals(setOf(Period.MORNING), vm.uiState.value.periods)
            assertTrue(vm.uiState.value.steps.first { it.step == Step.PROTECT }.selected)
            vm.chooseStep(Step.PROTECT)
            assertTrue(vm.uiState.value.steps.none { it.selected })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `save in add mode validates, saves and closes`() = runTest {
        val vm = adding()
        vm.events.test {
            vm.save()
            expectNoEvents()
            vm.nameText.setTextAndPlaceCursorAtEnd("Moisturizer")
            vm.togglePeriod(Period.MORNING)
            vm.save()
            assertEquals(ProductEvent.Close, awaitItem())
        }
        assertEquals("Moisturizer", repo.currentProducts.single().name)
    }

    @Test
    fun `extra types omit step defaults and show selected label in hint`() = runTest {
        val vm = adding()
        vm.uiState.test {
            skipItems(1)
            val labels = vm.uiState.value.categories.map { it.category }
            assertFalse(Category.CLEANSER in labels)
            assertTrue(Category.SERUM in labels)
            vm.chooseCategory(Category.SERUM)
            assertTrue(vm.uiState.value.stepHint.startsWith("Serum · "))
            assertTrue(vm.uiState.value.steps.first { it.step == Step.TREAT }.selected)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `editing loads the product, tracks changes and saves in place`() = runTest {
        repo.saveProduct(null, me.chinmaysingh.pewceps.feature.skincare.data.ProductDraft("Retinol cream", Category.TREATMENT, setOf(Period.EVENING), setOf(MONDAY)))
        val id = repo.currentProducts.single().id
        val vm = editing(id)
        vm.events.test {
            vm.uiState.test {
                val state = expectMostRecentItem()
                assertTrue(state.editing)
                assertTrue(state.added.isEmpty())
                assertTrue(state.steps.all { it.count == null })
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals("Retinol cream", vm.nameText.text.toString())
            assertFalse(vm.hasUnsavedInput())
            vm.toggleDay(FRIDAY)
            assertTrue(vm.hasUnsavedInput())
            vm.save()
            assertEquals(ProductEvent.Close, awaitItem())
        }
        assertEquals(setOf(MONDAY, FRIDAY), repo.currentProducts.single().days)
    }

    @Test
    fun `done with nothing typed just closes, with a name it saves first`() = runTest {
        val vm = adding()
        vm.events.test {
            vm.done()
            assertEquals(ProductEvent.Close, awaitItem())
            assertTrue(repo.currentProducts.isEmpty())
            vm.nameText.setTextAndPlaceCursorAtEnd("Moisturizer")
            vm.togglePeriod(Period.MORNING)
            vm.done()
            assertEquals(ProductEvent.Close, awaitItem())
        }
        assertEquals("Moisturizer", repo.currentProducts.single().name)
    }

    @Test
    fun `delete takes the product out of the plan`() = runTest {
        val id = repo.saveProduct(null, me.chinmaysingh.pewceps.feature.skincare.data.ProductDraft("Toner", Category.TONER, setOf(Period.MORNING), setOf(MONDAY)))
        val vm = editing(id)
        vm.events.test {
            vm.delete()
            assertEquals(ProductEvent.Close, awaitItem())
        }
        assertTrue(repo.currentProducts.isEmpty())
    }

    @Test
    fun `a typed name counts as unsaved input in add mode`() {
        val vm = adding()
        assertFalse(vm.hasUnsavedInput())
        vm.nameText.setTextAndPlaceCursorAtEnd("Toner")
        assertTrue(vm.hasUnsavedInput())
    }
}
