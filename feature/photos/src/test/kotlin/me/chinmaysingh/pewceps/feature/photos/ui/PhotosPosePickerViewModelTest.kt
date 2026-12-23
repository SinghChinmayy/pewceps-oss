package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.feature.photos.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.photos.TestClock
import me.chinmaysingh.pewceps.feature.photos.Today
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** The pose picker's data: segment and pose together, and the per-pose tiles. */
class PhotosPosePickerViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private fun viewModel(repository: FakePhotoRepository, handle: SavedStateHandle = SavedStateHandle()) =
        PhotosViewModel(handle, repository, TestClock, mainRule.dispatcher)

    private suspend fun PhotosViewModel.state(): PhotosUiState {
        var state: PhotosUiState? = null
        uiState.test { state = expectMostRecentItem() }
        return state!!
    }

    private suspend fun PhotosViewModel.ids(): Set<String> =
        assertIs<PhotosBody.Content>(state().body).days.flatMap { it.tiles }.map { it.id }.toSet()

    private fun seeded() = FakePhotoRepository().apply {
        photo(Pose.FRONT, Today, "f1")
        photo(Pose.FRONT, Today.minusDays(5), "f2")
        photo(Pose.BACK, Today, "b1")
        photo(Pose.CALVES, Today.minusDays(1), "c1")
        photo(Pose.FACE_FRONT, Today, "s1")
        photo(null, Today, "loose")
    }

    @Test
    fun `Body segment and a pose narrow together`() = runTest {
        val vm = viewModel(seeded())
        vm.selectGroup("body")
        vm.selectFilter("front")
        assertEquals(setOf("f1", "f2"), vm.ids())
        assertEquals(PoseGroup.BODY, vm.state().group)
        assertEquals(PhotoFilter.Of(Pose.FRONT), vm.state().filter)
    }

    @Test
    fun `a pose picked under All stays when the segment becomes its own group`() = runTest {
        val vm = viewModel(seeded())
        vm.selectFilter("calves")
        vm.selectGroup("body")
        assertEquals(PhotoFilter.Of(Pose.CALVES), vm.state().filter)
        assertEquals(setOf("c1"), vm.ids())
    }

    @Test
    fun `a pose is dropped back to All when the segment moves to the other group`() = runTest {
        val vm = viewModel(seeded())
        vm.selectGroup("body")
        vm.selectFilter("front")
        vm.selectGroup("skin")
        assertEquals(PhotoFilter.All, vm.state().filter)
        assertEquals(setOf("s1"), vm.ids())
    }

    @Test
    fun `clearing the pose keeps the segment`() = runTest {
        val vm = viewModel(seeded())
        vm.selectGroup("body")
        vm.selectFilter("front")
        vm.selectFilter(PhotoFilter.All.key)
        assertEquals(PoseGroup.BODY, vm.state().group)
        assertEquals(setOf("f1", "f2", "b1", "c1"), vm.ids())
    }

    @Test
    fun `the pose and the segment survive a restart through the saved state`() = runTest {
        val handle = SavedStateHandle()
        viewModel(seeded(), handle).apply {
            selectGroup("body")
            selectFilter("back")
        }
        val vm = viewModel(seeded(), handle)
        assertEquals(PoseGroup.BODY, vm.state().group)
        assertEquals(setOf("b1"), vm.ids())
    }

    @Test
    fun `Unlabelled is reachable under All and the banner stays`() = runTest {
        val vm = viewModel(seeded())
        assertEquals("1 photo has no pose", assertIs<PhotosBody.Content>(vm.state().body).banner)
        vm.selectFilter("none")
        assertEquals(setOf("loose"), vm.ids())
        assertNull(assertIs<PhotosBody.Content>(vm.state().body).banner)
        assertEquals(1, vm.state().unlabelledCount)
    }

    @Test
    fun `one summary per pose with count, newest file and its date`() = runTest {
        val summaries = viewModel(seeded()).state().poseSummaries
        assertEquals(Pose.entries, summaries.map { it.pose })
        val front = summaries.first { it.pose == Pose.FRONT }
        assertEquals(2, front.count)
        assertEquals(File("/fake/f1.jpg"), front.latestFile)
        assertEquals("12 Dec", front.latestDate)
        val calves = summaries.first { it.pose == Pose.CALVES }
        assertEquals(1, calves.count)
        assertEquals("11 Dec", calves.latestDate)
    }

    @Test
    fun `a pose without photos has count 0 and no thumbnail`() = runTest {
        val shoulders = viewModel(seeded()).state().poseSummaries.first { it.pose == Pose.SHOULDERS }
        assertEquals(0, shoulders.count)
        assertNull(shoulders.latestFile)
        assertNull(shoulders.latestDate)
    }

    @Test
    fun `summaries cover every pose whatever the segment or pose filter`() = runTest {
        val vm = viewModel(seeded())
        vm.selectGroup("skin")
        vm.selectFilter("face_front")
        val summaries = vm.state().poseSummaries
        assertEquals(Pose.entries.size, summaries.size)
        assertEquals(2, summaries.first { it.pose == Pose.FRONT }.count)
    }

    @Test
    fun `the newest photo of a pose is the newest date, then the newest created`() = runTest {
        val repository = FakePhotoRepository().apply {
            photo(Pose.ABS, Today, "old")
            photo(Pose.ABS, Today, "new")
            photo(Pose.ABS, Today.minusDays(9), "older")
        }
        val abs = viewModel(repository).state().poseSummaries.first { it.pose == Pose.ABS }
        assertEquals(File("/fake/new.jpg"), abs.latestFile)
        assertEquals(3, abs.count)
    }

    @Test
    fun `summaries follow new photos`() = runTest {
        val repository = FakePhotoRepository()
        viewModel(repository).uiState.test {
            skipItems(1)
            repository.photo(Pose.QUADS, Today, "q1")
            val quads = expectMostRecentItem().poseSummaries.first { it.pose == Pose.QUADS }
            assertEquals(1, quads.count)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
