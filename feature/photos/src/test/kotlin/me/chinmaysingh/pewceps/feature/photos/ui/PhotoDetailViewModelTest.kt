package me.chinmaysingh.pewceps.feature.photos.ui

import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.photos.compare.CompareSide
import me.chinmaysingh.pewceps.feature.photos.compare.CompareTarget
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhotoDetailViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val dec8 = LocalDate.of(2026, 12, 8)

    private fun viewModel(repository: FakePhotoRepository, id: String = "a") =
        PhotoDetailViewModel(id, repository, TestClock, mainRule.dispatcher)

    private suspend fun PhotoDetailViewModel.state(): PhotoDetailState {
        var state: PhotoDetailState? = null
        uiState.test { state = expectMostRecentItem() }
        return state!!
    }

    private fun repo() = FakePhotoRepository().apply {
        photo(Pose.FRONT, dec8, "a")
        photo(null, Today, "b")
    }

    @Test
    fun `starts Loading`() = runTest {
        assertEquals(PhotoDetailState.Loading, viewModel(repo()).uiState.value)
    }

    @Test
    fun `shows the pose and the date`() = runTest {
        val content = assertIs<PhotoDetailState.Content>(viewModel(repo()).state())
        assertEquals(Pose.FRONT, content.pose)
        assertEquals("Tue 8 Dec", content.dateText)
        assertEquals(dec8, content.date)
    }

    @Test
    fun `an unlabelled photo has no pose`() = runTest {
        val content = assertIs<PhotoDetailState.Content>(viewModel(repo(), "b").state())
        assertNull(content.pose)
        assertEquals("Sat 12 Dec", content.dateText)
    }

    @Test
    fun `a photo that does not exist is Gone`() = runTest {
        assertEquals(PhotoDetailState.Gone, viewModel(repo(), "zzz").state())
    }

    @Test
    fun `a failing flow is an Error`() = runTest {
        val repository = repo().apply { observeFailure = IllegalStateException("db") }
        assertEquals(PhotoDetailState.Error, viewModel(repository).state())
    }

    @Test
    fun `relabelling saves and the state follows`() = runTest {
        val repository = repo()
        val vm = viewModel(repository)
        vm.setPose(Pose.ABS)
        assertEquals(Pose.ABS, repository.get("a")?.pose)
        assertEquals(Pose.ABS, assertIs<PhotoDetailState.Content>(vm.state()).pose)
    }

    @Test
    fun `changing the date saves`() = runTest {
        val repository = repo()
        val vm = viewModel(repository)
        vm.setDate(Today)
        assertEquals(Today, repository.get("a")?.date)
    }

    @Test
    fun `a photo's note is shown, and none is null`() = runTest {
        val repository = repo().apply { photo(Pose.BACK, dec8, "n", note = "Fasted") }
        assertEquals("Fasted", assertIs<PhotoDetailState.Content>(viewModel(repository, "n").state()).note)
        assertNull(assertIs<PhotoDetailState.Content>(viewModel(repository, "a").state()).note)
    }

    @Test
    fun `saving a note calls updateNote and the state follows`() = runTest {
        val repository = repo()
        val vm = viewModel(repository)
        vm.setNote("  Morning, fasted ")
        assertEquals("Morning, fasted", repository.get("a")?.note)
        assertEquals("Morning, fasted", assertIs<PhotoDetailState.Content>(vm.state()).note)
    }

    @Test
    fun `a blank note clears it`() = runTest {
        val repository = FakePhotoRepository().apply { photo(Pose.FRONT, dec8, "a", note = "old") }
        val vm = viewModel(repository)
        vm.setNote("   ")
        assertNull(repository.get("a")?.note)
        assertNull(assertIs<PhotoDetailState.Content>(vm.state()).note)
    }

    @Test
    fun `a failed note save reports it and keeps the old note`() = runTest {
        val repository = FakePhotoRepository().apply {
            photo(Pose.FRONT, dec8, "a", note = "old")
            writeFailure = IllegalStateException("disk")
        }
        val vm = viewModel(repository)
        vm.events.test {
            vm.setNote("new")
            assertEquals(PhotoDetailEvent.SaveFailed, awaitItem())
        }
        assertEquals("old", assertIs<PhotoDetailState.Content>(vm.state()).note)
    }

    @Test
    fun `a failed save reports it and keeps the value`() = runTest {
        val repository = repo().apply { writeFailure = IllegalStateException("disk") }
        val vm = viewModel(repository)
        vm.events.test {
            vm.setPose(Pose.ABS)
            assertEquals(PhotoDetailEvent.SaveFailed, awaitItem())
        }
        assertEquals(Pose.FRONT, assertIs<PhotoDetailState.Content>(vm.state()).pose)
    }

    @Test
    fun `delete asks first, then removes and reports Deleted`() = runTest {
        val repository = repo()
        val vm = viewModel(repository)
        assertFalse(vm.confirmingDelete.value)
        vm.askDelete()
        assertTrue(vm.confirmingDelete.value)
        assertTrue(repository.deletes.isEmpty())
        vm.confirmDelete()
        assertEquals(listOf("a"), repository.deletes)
        assertFalse(vm.confirmingDelete.value)
        assertEquals(PhotoDetailState.Deleted, vm.state())
    }

    @Test
    fun `cancelling the confirm deletes nothing`() = runTest {
        val repository = repo()
        val vm = viewModel(repository)
        vm.askDelete()
        vm.cancelDelete()
        assertFalse(vm.confirmingDelete.value)
        assertTrue(repository.deletes.isEmpty())
    }

    @Test
    fun `a failed delete closes the dialog and reports it`() = runTest {
        val repository = repo().apply { deleteFailure = IllegalStateException("disk") }
        val vm = viewModel(repository)
        vm.askDelete()
        vm.events.test {
            vm.confirmDelete()
            assertEquals(PhotoDetailEvent.DeleteFailed, awaitItem())
        }
        assertFalse(vm.confirmingDelete.value)
        assertIs<PhotoDetailState.Content>(vm.state())
    }

    @Test
    fun `compare opens this photo as After`() = runTest {
        val repository = FakePhotoRepository().apply {
            photo(Pose.FRONT, dec8, "old")
            photo(Pose.FRONT, Today, "new")
        }
        val content = assertIs<PhotoDetailState.Content>(viewModel(repository, "new").state())
        assertEquals(CompareTarget(Pose.FRONT, "new", CompareSide.After), content.compare)
    }

    @Test
    fun `compare opens the oldest photo of its pose as Before`() = runTest {
        val repository = FakePhotoRepository().apply {
            photo(Pose.FRONT, dec8, "old")
            photo(Pose.FRONT, Today, "new")
        }
        val content = assertIs<PhotoDetailState.Content>(viewModel(repository, "old").state())
        assertEquals(CompareTarget(Pose.FRONT, "old", CompareSide.Before), content.compare)
    }

    @Test
    fun `compare is not offered without a pose or a second photo`() = runTest {
        assertNull(assertIs<PhotoDetailState.Content>(viewModel(repo(), "a").state()).compare)
        assertNull(assertIs<PhotoDetailState.Content>(viewModel(repo(), "b").state()).compare)
    }
}
