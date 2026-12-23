package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import app.cash.turbine.test
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.photos.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.photos.TestClock
import me.chinmaysingh.pewceps.feature.photos.Today
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class PhotosViewModelTest {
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

    private suspend fun PhotosViewModel.content() = assertIs<PhotosBody.Content>(state().body)

    private fun seeded() = FakePhotoRepository().apply {
        photo(Pose.FRONT, Today, "a")
        photo(null, Today, "b")
        photo(Pose.BACK, yesterday, "c")
        photo(Pose.FRONT, dec8, "d")
        photo(null, dec8, "e")
    }

    @Test
    fun `before the first emission the state is Loading`() = runTest {
        assertEquals(PhotosBody.Loading, viewModel(seeded()).uiState.value.body)
    }

    @Test
    fun `no photos at all is Empty`() = runTest {
        assertEquals(PhotosBody.Empty, viewModel(FakePhotoRepository()).state().body)
    }

    @Test
    fun `photos are grouped by day newest first with day labels and counts`() = runTest {
        val days = viewModel(seeded()).content().days
        assertEquals(listOf("Today", "Yesterday", "Tue 8 Dec"), days.map { it.label })
        assertEquals(listOf("2 photos", "1 photo", "2 photos"), days.map { it.count })
        assertEquals(listOf("b", "a"), days[0].tiles.map { it.id })
    }

    @Test
    fun `a tile carries its pose and date text`() = runTest {
        val tile = viewModel(seeded()).content().days.first().tiles.last()
        assertEquals("a", tile.id)
        assertEquals(Pose.FRONT, tile.pose)
        assertEquals("Sat 12 Dec", tile.dateText)
    }

    @Test
    fun `All is the default filter`() = runTest {
        assertEquals(PhotoFilter.All, viewModel(seeded()).state().filter)
    }

    @Test
    fun `choosing a pose shows only that pose and saves the choice`() = runTest {
        val handle = SavedStateHandle()
        val vm = viewModel(seeded(), handle)
        vm.selectFilter(PhotoFilter.Of(Pose.FRONT).key)
        assertEquals("front", handle.get<String>("filter"))
        assertEquals(listOf("a", "d"), vm.content().days.flatMap { it.tiles }.map { it.id })
    }

    @Test
    fun `the Unlabelled filter shows only photos without a pose and hides the banner`() = runTest {
        val vm = viewModel(seeded())
        vm.selectFilter("none")
        val content = vm.content()
        assertEquals(listOf("b", "e"), content.days.flatMap { it.tiles }.map { it.id })
        assertNull(content.banner)
    }

    @Test
    fun `the banner counts unlabelled photos when All or a pose is selected`() = runTest {
        val vm = viewModel(seeded())
        assertEquals("2 photos have no pose", vm.content().banner)
        vm.selectFilter("back")
        assertEquals("2 photos have no pose", vm.content().banner)
    }

    @Test
    fun `one unlabelled photo reads in the singular`() = runTest {
        val repository = FakePhotoRepository().apply { photo(null, Today) }
        assertEquals("1 photo has no pose", viewModel(repository).content().banner)
    }

    @Test
    fun `no banner when everything is labelled`() = runTest {
        val repository = FakePhotoRepository().apply { photo(Pose.FRONT, Today) }
        val vm = viewModel(repository)
        assertNull(vm.content().banner)
        assertEquals(0, vm.state().unlabelledCount)
    }

    @Test
    fun `a pose with no photos gives EmptyFilter`() = runTest {
        val vm = viewModel(seeded())
        vm.selectFilter("calves")
        assertEquals(PhotosBody.EmptyFilter, vm.state().body)
        assertEquals(PhotoFilter.Of(Pose.CALVES), vm.state().filter)
    }

    @Test
    fun `Unlabelled falls back to All when the last unlabelled photo is labelled`() = runTest {
        val repository = FakePhotoRepository().apply { photo(null, Today, "x") }
        val handle = SavedStateHandle()
        val vm = viewModel(repository, handle)
        vm.selectFilter("none")
        assertEquals(PhotoFilter.Unlabelled, vm.state().filter)
        repository.setPose("x", Pose.BACK)
        assertEquals(PhotoFilter.All, vm.state().filter)
        assertEquals("all", handle.get<String>("filter"))
    }

    @Test
    fun `the saved filter is restored and an unknown one falls back to All`() = runTest {
        assertEquals(PhotoFilter.Of(Pose.BACK), viewModel(seeded(), SavedStateHandle(mapOf("filter" to "back"))).state().filter)
        assertEquals(PhotoFilter.All, viewModel(seeded(), SavedStateHandle(mapOf("filter" to "nope"))).state().filter)
    }

    @Test
    fun `a failing flow gives Error and retry collects again`() = runTest {
        val repository = seeded().apply { observeFailure = IllegalStateException("db") }
        val vm = viewModel(repository)
        assertEquals(PhotosBody.Error, vm.state().body)
        vm.retry()
        assertIs<PhotosBody.Content>(vm.state().body)
    }

    @Test
    fun `a message left by another screen is exposed once and cleared`() = runTest {
        val handle = SavedStateHandle(mapOf("message" to "photo_deleted"))
        val vm = viewModel(seeded(), handle)
        assertEquals(PhotosMessage.PhotoDeleted, vm.message.first())
        vm.messageShown()
        assertNull(vm.message.value)
        assertNull(handle.get<String>("message"))
    }

    @Test
    fun `the compare action opens on the active pose when it has two photos`() = runTest {
        val repository = seeded().apply { photo(Pose.BACK, dec8, "f") }
        val vm = viewModel(repository, SavedStateHandle(mapOf("filter" to "back")))
        assertEquals(Pose.BACK, vm.state().comparePose)
    }

    @Test
    fun `the compare action falls back to the pose with the most photos`() = runTest {
        // Front has two photos, Back one.
        assertEquals(Pose.FRONT, viewModel(seeded()).state().comparePose)
        assertEquals(Pose.FRONT, viewModel(seeded(), SavedStateHandle(mapOf("filter" to "back"))).state().comparePose)
    }

    @Test
    fun `the compare action is hidden until a pose has two photos`() = runTest {
        val repository = FakePhotoRepository().apply {
            photo(Pose.FRONT, Today, "a")
            photo(Pose.BACK, Today, "b")
            photo(null, Today, "c")
            photo(null, dec8, "d")
        }
        assertNull(viewModel(repository).state().comparePose)
        assertNull(viewModel(FakePhotoRepository()).state().comparePose)
    }

    @Test
    fun `the compare action is hidden when the photos failed to load`() = runTest {
        val vm = viewModel(seeded().apply { observeFailure = IllegalStateException("db") })
        assertNull(vm.state().comparePose)
    }
}
