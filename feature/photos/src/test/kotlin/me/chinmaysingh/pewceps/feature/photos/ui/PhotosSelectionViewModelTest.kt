package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.photos.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.photos.TestClock
import me.chinmaysingh.pewceps.feature.photos.Today
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PhotosSelectionViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val yesterday = Today.minusDays(1)
    private val dec8 = LocalDate.of(2026, 12, 8)

    private fun viewModel(
        repository: FakePhotoRepository,
        handle: SavedStateHandle = SavedStateHandle(),
    ) = PhotosViewModel(handle, repository, TestClock, mainRule.dispatcher)

    private suspend fun PhotosViewModel.state(): PhotosUiState {
        var state: PhotosUiState? = null
        uiState.test { state = expectMostRecentItem() }
        return state!!
    }

    /** The screen is always collecting, so selection resolves what the grid shows: load it first. */
    private suspend fun loaded(repository: FakePhotoRepository, handle: SavedStateHandle = SavedStateHandle()) =
        viewModel(repository, handle).also { it.state() }

    private suspend fun PhotosViewModel.content() = assertIs<PhotosBody.Content>(state().body)

    private suspend fun PhotosViewModel.selection() = state().selection

    /** a, b today; c yesterday; d, e on 8 Dec. Front: a, d. Back: c. No pose: b, e. */
    private fun seeded() = FakePhotoRepository().apply {
        photo(Pose.FRONT, Today, "a")
        photo(null, Today, "b")
        photo(Pose.BACK, yesterday, "c")
        photo(Pose.FRONT, dec8, "d")
        photo(null, dec8, "e")
    }

    @Test
    fun `a long-press enters selection mode with that photo selected`() = runTest {
        val vm = loaded(seeded())
        vm.startSelecting("a")
        val selection = vm.selection()
        assertTrue(selection.active)
        assertEquals(setOf("a"), selection.ids)
        assertEquals(1, selection.count)
    }

    @Test
    fun `a tap while selecting adds a photo and a second tap removes it`() = runTest {
        val vm = loaded(seeded())
        vm.startSelecting("a")
        vm.toggleSelected("c")
        assertEquals(setOf("a", "c"), vm.selection().ids)
        vm.toggleSelected("c")
        assertEquals(setOf("a"), vm.selection().ids)
    }

    @Test
    fun `deselecting the last photo keeps selection mode open`() = runTest {
        val vm = loaded(seeded())
        vm.startSelecting("a")
        vm.toggleSelected("a")
        val selection = vm.selection()
        assertTrue(selection.active)
        assertEquals(emptySet(), selection.ids)
    }

    @Test
    fun `leaving selection mode forgets the selection`() = runTest {
        val vm = loaded(seeded())
        vm.startSelecting("a")
        vm.toggleSelected("c")
        vm.exitSelection()
        assertEquals(PhotoSelection(), vm.selection())
    }

    private val frontToday = StackItem.stackKey(Today.toEpochDay(), Pose.FRONT)

    /** Front photos a and f share Today, so Stack mode folds them into one tile. */
    private fun seededWithStack() = seeded().apply { photo(Pose.FRONT, Today, "f") }

    @Test
    fun `a long-press on a stack selects all its photos`() = runTest {
        val vm = loaded(seededWithStack(), SavedStateHandle(mapOf("stacked" to true)))
        vm.startSelecting(frontToday)
        assertEquals(setOf("a", "f"), vm.selection().ids)
    }

    @Test
    fun `a tap on a stack toggles all its photos`() = runTest {
        val vm = loaded(seededWithStack(), SavedStateHandle(mapOf("stacked" to true)))
        vm.startSelecting("c")
        vm.toggleSelected(frontToday)
        assertEquals(setOf("c", "a", "f"), vm.selection().ids)
        vm.toggleSelected(frontToday)
        assertEquals(setOf("c"), vm.selection().ids)
    }

    @Test
    fun `a stack reads as selected only when all its photos are`() = runTest {
        val vm = loaded(seededWithStack())
        vm.startSelecting("a")
        vm.setStacked(true)
        val stack = vm.content().days.first().items.filterIsInstance<StackItem>().single()
        assertFalse(stack.isSelectedIn(vm.selection().ids))
        // A tap on a partly selected stack completes it.
        vm.toggleSelected(stack.key)
        assertTrue(stack.isSelectedIn(vm.selection().ids))
    }

    @Test
    fun `a selected photo that is deleted elsewhere leaves the selection`() = runTest {
        val repository = seeded()
        val handle = SavedStateHandle()
        val vm = loaded(repository, handle)
        vm.startSelecting("a")
        vm.toggleSelected("c")
        repository.delete("a")
        val selection = vm.selection()
        assertEquals(setOf("c"), selection.ids)
        assertTrue(selection.active)
        assertEquals(listOf("c"), handle.get<ArrayList<String>>("selected")?.toList())
    }
    @Test
    fun `restored ids of photos that no longer exist are dropped`() = runTest {
        val handle = SavedStateHandle(mapOf("selecting" to true, "selected" to arrayListOf("a", "gone")))
        assertEquals(setOf("a"), loaded(seeded(), handle).selection().ids)
    }

    @Test
    fun `selection mode ends when no photo is left`() = runTest {
        val repository = FakePhotoRepository().apply { photo(Pose.FRONT, Today, "a") }
        val vm = loaded(repository)
        vm.startSelecting("a")
        repository.delete("a")
        assertEquals(PhotoSelection(), vm.selection())
    }

    @Test
    fun `deleting removes the selected photos, leaves selection mode and reports the count`() = runTest {
        val repository = seeded()
        val vm = loaded(repository)
        vm.startSelecting("a")
        vm.toggleSelected("c")
        vm.toggleSelected("e")
        vm.events.test {
            vm.deleteSelected()
            assertEquals(PhotosEvent.Deleted(3), awaitItem())
        }
        assertEquals(listOf("a", "c", "e"), repository.deletes.sorted())
        assertEquals(listOf("b", "d"), repository.all.map { it.id }.sorted())
        assertEquals(PhotoSelection(), vm.selection())
    }

    @Test
    fun `a failed delete keeps selection mode and drops only the photos already deleted`() = runTest {
        val repository = seeded()
        val vm = loaded(repository)
        vm.startSelecting("a")
        vm.toggleSelected("c")
        vm.toggleSelected("e")
        // Deletion runs in selection order, so a goes before the failure and c fails.
        repository.deleteFailureAfter = 1
        repository.deleteFailure = IllegalStateException("disk")
        vm.events.test {
            vm.deleteSelected()
            assertEquals(PhotosEvent.DeleteFailed, awaitItem())
        }
        val selection = vm.selection()
        assertTrue(selection.active)
        assertEquals(setOf("c", "e"), selection.ids)
        assertEquals(listOf("b", "c", "d", "e"), repository.all.map { it.id }.sorted())
    }

    @Test
    fun `a failure before anything is deleted keeps the whole selection`() = runTest {
        val repository = seeded().apply { deleteFailure = IllegalStateException("disk") }
        val vm = loaded(repository)
        vm.startSelecting("a")
        vm.toggleSelected("c")
        vm.events.test {
            vm.deleteSelected()
            assertEquals(PhotosEvent.DeleteFailed, awaitItem())
        }
        assertEquals(setOf("a", "c"), vm.selection().ids)
        assertEquals(5, repository.all.size)
    }

    @Test
    fun `a second delete while one runs is ignored`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val repository = seeded().apply { deleteGate = gate }
        val vm = loaded(repository)
        vm.startSelecting("a")
        vm.toggleSelected("c")
        vm.events.test {
            vm.deleteSelected()
            vm.deleteSelected()
            gate.complete(Unit)
            assertEquals(PhotosEvent.Deleted(2), awaitItem())
            expectNoEvents()
        }
        assertEquals(listOf("a", "c"), repository.deletes)
    }
    @Test
    fun `the state says deleting while a delete runs`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val repository = seeded().apply { deleteGate = gate }
        val vm = loaded(repository)
        vm.startSelecting("a")
        vm.deleteSelected()
        assertTrue(vm.selection().deleting)
        gate.complete(Unit)
        assertFalse(vm.selection().deleting)
    }

    @Test
    fun `a stack sheet cannot open while selecting`() = runTest {
        val vm = loaded(seededWithStack(), SavedStateHandle(mapOf("stacked" to true)))
        vm.startSelecting("c")
        vm.openStack(frontToday)
        assertEquals(null, vm.state().openStack)
    }
}
