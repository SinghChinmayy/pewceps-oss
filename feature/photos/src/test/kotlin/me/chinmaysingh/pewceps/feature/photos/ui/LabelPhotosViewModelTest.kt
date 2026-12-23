package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.photos.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.photos.TestClock
import me.chinmaysingh.pewceps.feature.photos.Today
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class LabelPhotosViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val dec8 = LocalDate.of(2026, 12, 8)
    private val dec9 = LocalDate.of(2026, 12, 9)

    private fun viewModel(
        repository: FakePhotoRepository,
        uris: List<String> = emptyList(),
        dates: Map<String, LocalDate> = emptyMap(),
        handle: SavedStateHandle = SavedStateHandle(),
    ) = LabelPhotosViewModel(handle, repository, FakeDateReader(dates), TestClock, uris, mainRule.dispatcher)

    private suspend fun LabelPhotosViewModel.state(): LabelUiState {
        var state: LabelUiState? = null
        uiState.test { state = expectMostRecentItem() }
        return state!!
    }

    private suspend fun LabelPhotosViewModel.ids() = state().days.flatMap { it.tiles }.map { it.id }

    /** Three unlabelled photos in the banner mode: a (dec 8), b (dec 8), c (dec 9) plus a labelled bystander z. */
    private fun repoOfThree() = FakePhotoRepository().apply {
        photo(null, dec8, "a")
        photo(null, dec8, "b")
        photo(null, dec9, "c")
        photo(Pose.FRONT, dec9, "z")
    }

    // ---- import

    @Test
    fun `importing reads each date and falls back to today`() = runTest {
        val repository = FakePhotoRepository()
        val vm = viewModel(
            repository,
            uris = listOf("content://m/1", "content://m/2"),
            dates = mapOf("content://m/1" to dec8),
        )
        assertEquals(listOf(dec8, Today), repository.imports.map { it.second })
        val state = vm.state()
        assertEquals(listOf("Tue 8 Dec", "Today"), state.days.map { it.label })
        assertEquals("0 of 2 labelled", state.progressLabel)
        assertEquals(null, state.importing)
    }

    @Test
    fun `a failing Uri is counted and the rest carry on`() = runTest {
        val repository = FakePhotoRepository().apply { failingUris += "content://m/2" }
        val vm = viewModel(repository, uris = listOf("content://m/1", "content://m/2", "content://m/3"))
        val state = vm.state()
        assertEquals(2, vm.ids().size)
        assertEquals(1, state.failedCount)
        assertEquals("1 photo couldn't be imported.", state.failedText)
    }

    @Test
    fun `when every Uri fails an event asks to leave`() = runTest {
        val repository = FakePhotoRepository().apply { failingUris += setOf("content://m/1", "content://m/2") }
        val vm = viewModel(repository, uris = listOf("content://m/1", "content://m/2"))
        vm.events.test { assertEquals(LabelEvent.AllImportsFailed, awaitItem()) }
    }

    @Test
    fun `a restored screen does not import again`() = runTest {
        val repository = FakePhotoRepository()
        val handle = SavedStateHandle()
        viewModel(repository, uris = listOf("content://m/1"), handle = handle)
        viewModel(repository, uris = listOf("content://m/1"), handle = handle)
        assertEquals(1, repository.imports.size)
        assertEquals(1, repository.all.size)
    }

    // ---- banner mode

    @Test
    fun `without Uris the screen shows the unlabelled photos, oldest day first`() = runTest {
        val vm = viewModel(repoOfThree())
        assertEquals(listOf("a", "b", "c"), vm.ids())
        assertEquals(listOf("Tue 8 Dec", "Wed 9 Dec"), vm.state().days.map { it.label })
    }

    @Test
    fun `photos labelled here stay on the screen`() = runTest {
        val vm = viewModel(repoOfThree())
        vm.selectAll()
        vm.label(Pose.BACK)
        assertEquals(listOf("a", "b", "c"), vm.ids())
        assertEquals("All 3 labelled", vm.state().progressLabel)
    }

    // ---- selection

    @Test
    fun `tapping toggles a photo in and out`() = runTest {
        val vm = viewModel(repoOfThree())
        vm.toggle("a")
        vm.toggle("c")
        assertEquals(setOf("a", "c"), vm.selected.value)
        vm.toggle("a")
        assertEquals(setOf("c"), vm.selected.value)
    }

    @Test
    fun `long press selects the range from the last tap, inclusive, in screen order`() = runTest {
        val vm = viewModel(repoOfThree())
        vm.toggle("a")
        vm.selectRangeTo("c")
        assertEquals(setOf("a", "b", "c"), vm.selected.value)
    }

    @Test
    fun `long press with no earlier tap selects just that photo`() = runTest {
        val vm = viewModel(repoOfThree())
        vm.selectRangeTo("b")
        assertEquals(setOf("b"), vm.selected.value)
    }

    @Test
    fun `long press range works backwards`() = runTest {
        val vm = viewModel(repoOfThree())
        vm.toggle("c")
        vm.selectRangeTo("a")
        assertEquals(setOf("a", "b", "c"), vm.selected.value)
    }

    @Test
    fun `select all picks every photo and a second call clears`() = runTest {
        val vm = viewModel(repoOfThree())
        vm.selectAll()
        assertEquals(setOf("a", "b", "c"), vm.selected.value)
        assertTrue(vm.state().allSelected)
        vm.selectAll()
        assertEquals(emptySet(), vm.selected.value)
    }

    // ---- labelling

    @Test
    fun `labelling gives the pose to every selected photo, clears the selection and reports it`() = runTest {
        val repository = repoOfThree()
        val vm = viewModel(repository)
        vm.toggle("a")
        vm.toggle("b")
        vm.events.test {
            vm.label(Pose.FRONT)
            assertEquals(LabelEvent.Labelled(2, Pose.FRONT), awaitItem())
        }
        assertEquals(Pose.FRONT, repository.get("a")?.pose)
        assertEquals(Pose.FRONT, repository.get("b")?.pose)
        assertEquals(null, repository.get("c")?.pose)
        assertEquals(emptySet(), vm.selected.value)
        assertEquals("2 of 3 labelled", vm.state().progressLabel)
        assertEquals(2f / 3f, vm.state().progress)
    }

    @Test
    fun `labelling with nothing selected does nothing`() = runTest {
        val repository = repoOfThree()
        val vm = viewModel(repository)
        vm.label(Pose.FRONT)
        assertEquals(null, repository.get("a")?.pose)
    }

    @Test
    fun `undo restores each previous pose and selects those photos again`() = runTest {
        val repository = repoOfThree()
        val vm = viewModel(repository)
        vm.selectAll()
        vm.label(Pose.BACK) // all three now Back
        vm.toggle("a")
        vm.toggle("c")
        vm.label(Pose.ABS)
        vm.undo()
        assertEquals(Pose.BACK, repository.get("a")?.pose)
        assertEquals(Pose.BACK, repository.get("c")?.pose)
        assertEquals(setOf("a", "c"), vm.selected.value)
    }

    @Test
    fun `undoing a first label makes the photos unlabelled again`() = runTest {
        val repository = repoOfThree()
        val vm = viewModel(repository)
        vm.toggle("a")
        vm.label(Pose.FRONT)
        vm.undo()
        assertEquals(null, repository.get("a")?.pose)
        assertEquals("0 of 3 labelled", vm.state().progressLabel)
    }

    @Test
    fun `a failed write reports Failed and keeps the selection`() = runTest {
        val repository = repoOfThree().apply { writeFailure = IllegalStateException("disk") }
        val vm = viewModel(repository)
        vm.toggle("a")
        vm.events.test {
            vm.label(Pose.FRONT)
            assertEquals(LabelEvent.SaveFailed, awaitItem())
        }
        assertEquals(setOf("a"), vm.selected.value)
    }

    // ---- bulk date

    @Test
    fun `changing the date moves the selected photos, keeps the selection and regroups`() = runTest {
        val repository = repoOfThree()
        val vm = viewModel(repository)
        vm.toggle("c")
        vm.events.test {
            vm.changeDate(dec8)
            assertEquals(LabelEvent.DateSet(1, "Tue 8 Dec"), awaitItem())
        }
        assertEquals(dec8, repository.get("c")?.date)
        assertEquals(setOf("c"), vm.selected.value)
        assertEquals(listOf("Tue 8 Dec"), vm.state().days.map { it.label })
    }

    @Test
    fun `undo puts the old dates back`() = runTest {
        val repository = repoOfThree()
        val vm = viewModel(repository)
        vm.toggle("a")
        vm.toggle("c")
        vm.changeDate(Today)
        vm.undo()
        assertEquals(dec8, repository.get("a")?.date)
        assertEquals(dec9, repository.get("c")?.date)
    }

    @Test
    fun `the selected date is the common date of the selection or today`() = runTest {
        val vm = viewModel(repoOfThree())
        assertEquals(Today, vm.pickerDate())
        vm.toggle("a")
        assertEquals(dec8, vm.pickerDate())
        vm.toggle("c")
        assertEquals(Today, vm.pickerDate())
    }

    @Test
    fun `selection label and event type`() = runTest {
        val vm = viewModel(repoOfThree())
        assertEquals("None selected", vm.selectionLabel(emptySet()))
        assertEquals("3 selected", vm.selectionLabel(setOf("a", "b", "c")))
        assertIs<LabelEvent.AllImportsFailed>(LabelEvent.AllImportsFailed)
    }

    // ---- delete

    @Test
    fun `deleting removes the selected photos, clears the selection and reports the count`() = runTest {
        val repository = repoOfThree()
        val vm = viewModel(repository)
        vm.toggle("a")
        vm.toggle("c")
        vm.events.test {
            vm.deleteSelected()
            assertEquals(LabelEvent.Deleted(2), awaitItem())
        }
        assertEquals(listOf("a", "c"), repository.deletes)
        assertEquals(listOf("b"), repository.all.map { it.id }.filter { it != "z" })
        assertEquals(emptySet(), vm.selected.value)
        assertEquals(listOf("b"), vm.ids())
    }

    @Test
    fun `deleting shrinks the labelled progress total`() = runTest {
        val vm = viewModel(repoOfThree())
        vm.toggle("a")
        vm.label(Pose.FRONT)
        assertEquals("1 of 3 labelled", vm.state().progressLabel)
        vm.toggle("b")
        vm.deleteSelected()
        assertEquals("1 of 2 labelled", vm.state().progressLabel)
        vm.toggle("c")
        vm.deleteSelected()
        assertEquals("All 1 labelled", vm.state().progressLabel)
    }

    @Test
    fun `a labelled photo can be deleted too`() = runTest {
        val repository = repoOfThree()
        val vm = viewModel(repository)
        vm.selectAll()
        vm.label(Pose.BACK)
        vm.toggle("a")
        vm.events.test {
            assertEquals(LabelEvent.Labelled(3, Pose.BACK), awaitItem())
            vm.deleteSelected()
            assertEquals(LabelEvent.Deleted(1), awaitItem())
        }
        assertEquals(null, repository.get("a"))
        assertEquals(listOf("b", "c"), vm.ids())
    }

    @Test
    fun `deleting every photo asks the screen to close`() = runTest {
        val repository = repoOfThree()
        val vm = viewModel(repository)
        vm.selectAll()
        vm.events.test {
            vm.deleteSelected()
            assertEquals(LabelEvent.AllDeleted, awaitItem())
        }
        assertEquals(listOf("z"), repository.all.map { it.id })
    }

    @Test
    fun `deleting with nothing selected does nothing`() = runTest {
        val repository = repoOfThree()
        val vm = viewModel(repository)
        vm.events.test {
            vm.deleteSelected()
            expectNoEvents()
        }
        assertEquals(emptyList(), repository.deletes)
        assertEquals(3, vm.ids().size)
    }

    @Test
    fun `a failed delete keeps the selection and reports the failure`() = runTest {
        val repository = repoOfThree().apply { deleteFailure = IllegalStateException("disk") }
        val vm = viewModel(repository)
        vm.toggle("a")
        vm.toggle("b")
        vm.events.test {
            vm.deleteSelected()
            assertEquals(LabelEvent.DeleteFailed, awaitItem())
        }
        assertEquals(setOf("a", "b"), vm.selected.value)
        assertEquals(3, vm.ids().size)
    }

    @Test
    fun `an undo after a delete does nothing`() = runTest {
        val repository = repoOfThree()
        val vm = viewModel(repository)
        vm.toggle("a")
        vm.label(Pose.FRONT)
        vm.toggle("a")
        vm.deleteSelected()
        vm.undo()
        assertEquals(null, repository.get("a"))
    }
}
