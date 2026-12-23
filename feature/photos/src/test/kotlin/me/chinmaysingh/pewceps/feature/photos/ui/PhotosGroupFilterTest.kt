package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.feature.photos.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.photos.TestClock
import me.chinmaysingh.pewceps.feature.photos.Today
import me.chinmaysingh.pewceps.feature.photos.compare.comparePoseFor
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** The All / Body / Skin chips of the library. */
class PhotosGroupFilterTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private fun viewModel(repository: FakePhotoRepository, handle: SavedStateHandle = SavedStateHandle()) =
        PhotosViewModel(handle, repository, TestClock, mainRule.dispatcher)

    private suspend fun PhotosViewModel.state(): PhotosUiState {
        var state: PhotosUiState? = null
        uiState.test { state = expectMostRecentItem() }
        return state!!
    }

    private suspend fun PhotosViewModel.ids(): List<String> =
        assertIs<PhotosBody.Content>(state().body).days.flatMap { it.tiles }.map { it.id }

    private fun mixed() = FakePhotoRepository().apply {
        photo(Pose.FRONT, Today, "body1")
        photo(Pose.BACK, Today.minusDays(1), "body2")
        photo(Pose.FACE_FRONT, Today, "skin1")
        photo(Pose.FACE_LEFT, Today.minusDays(2), "skin2")
        photo(null, Today, "loose")
    }

    @Test
    fun `the library starts on All`() = runTest {
        val vm = viewModel(mixed())
        assertNull(vm.state().group)
        assertEquals(setOf("body1", "body2", "skin1", "skin2", "loose"), vm.ids().toSet())
    }

    @Test
    fun `All keeps the unlabelled banner and chip`() = runTest {
        val state = viewModel(mixed()).state()
        assertEquals("1 photo has no pose", assertIs<PhotosBody.Content>(state.body).banner)
        assertEquals(1, state.unlabelledCount)
    }

    @Test
    fun `Skin shows only the face poses`() = runTest {
        val vm = viewModel(mixed())
        vm.selectGroup("skin")
        assertEquals(PoseGroup.SKIN, vm.state().group)
        assertEquals(setOf("skin1", "skin2"), vm.ids().toSet())
    }

    @Test
    fun `Body shows only the body poses`() = runTest {
        val vm = viewModel(mixed())
        vm.selectGroup("body")
        assertEquals(setOf("body1", "body2"), vm.ids().toSet())
    }

    @Test
    fun `unlabelled photos show under All only and the banner goes with them`() = runTest {
        val vm = viewModel(mixed())
        listOf("skin", "body").forEach { key ->
            vm.selectGroup(key)
            assertNull(assertIs<PhotosBody.Content>(vm.state().body).banner)
            assertEquals(false, "loose" in vm.ids())
        }
        vm.selectGroup(null)
        assertEquals(true, "loose" in vm.ids())
    }

    @Test
    fun `the route argument starts the library on that group`() = runTest {
        val vm = viewModel(mixed(), SavedStateHandle(mapOf("group" to "skin")))
        assertEquals(PoseGroup.SKIN, vm.uiState.value.group)
        assertEquals(setOf("skin1", "skin2"), vm.ids().toSet())
    }

    @Test
    fun `an unknown group argument reads as All`() = runTest {
        val vm = viewModel(mixed(), SavedStateHandle(mapOf("group" to "legs")))
        assertNull(vm.state().group)
    }

    @Test
    fun `the choice is saved in the handle`() = runTest {
        val handle = SavedStateHandle()
        viewModel(mixed(), handle).selectGroup("skin")
        assertEquals("skin", handle.get<String?>("group"))
        viewModel(mixed(), handle).selectGroup(null)
        assertNull(handle.get<String?>("group"))
    }

    @Test
    fun `a skin library with no skin photos is EmptyFilter, not the first-run empty state`() = runTest {
        val repository = FakePhotoRepository().apply { photo(Pose.FRONT, Today, "body1") }
        val vm = viewModel(repository)
        vm.selectGroup("skin")
        val state = vm.state()
        assertEquals(PhotosBody.EmptyFilter, state.body)
        assertEquals(PoseGroup.SKIN, state.group)
    }

    @Test
    fun `opening on Skin with no photos at all still shows the chips`() = runTest {
        val vm = viewModel(FakePhotoRepository(), SavedStateHandle(mapOf("group" to "skin")))
        assertEquals(PhotosBody.EmptyFilter, vm.state().body)
    }

    @Test
    fun `no photos at all on All is still the first-run empty state`() = runTest {
        assertEquals(PhotosBody.Empty, viewModel(FakePhotoRepository()).state().body)
    }

    @Test
    fun `switching group drops a pose filter of the other group`() = runTest {
        val vm = viewModel(mixed())
        vm.selectFilter("front")
        vm.selectGroup("skin")
        assertEquals(PhotoFilter.All, vm.state().filter)
        vm.selectFilter("face_left")
        assertEquals(setOf("skin2"), vm.ids().toSet())
        vm.selectGroup("body")
        assertEquals(PhotoFilter.All, vm.state().filter)
    }

    @Test
    fun `a face pose filter is kept when its own group is chosen`() = runTest {
        val vm = viewModel(mixed())
        vm.selectFilter("face_left")
        vm.selectGroup("skin")
        assertEquals(PhotoFilter.Of(Pose.FACE_LEFT), vm.state().filter)
    }

    @Test
    fun `Unlabelled falls back to All outside the All group`() = runTest {
        val vm = viewModel(mixed())
        vm.selectFilter("none")
        vm.selectGroup("skin")
        assertEquals(PhotoFilter.All, vm.state().filter)
    }

    @Test
    fun `a face pose with no photos is EmptyFilter`() = runTest {
        val vm = viewModel(mixed())
        vm.selectGroup("skin")
        vm.selectFilter("face_right")
        assertEquals(PhotosBody.EmptyFilter, vm.state().body)
    }

    @Test
    fun `compare opens on a pose of the chosen group`() = runTest {
        val repository = FakePhotoRepository().apply {
            photo(Pose.FRONT, Today.minusDays(3), "b1")
            photo(Pose.FRONT, Today.minusDays(2), "b2")
            photo(Pose.FRONT, Today.minusDays(1), "b3")
            photo(Pose.FACE_FRONT, Today.minusDays(2), "s1")
            photo(Pose.FACE_FRONT, Today, "s2")
        }
        val vm = viewModel(repository)
        assertEquals(Pose.FRONT, vm.state().comparePose)
        vm.selectGroup("skin")
        assertEquals(Pose.FACE_FRONT, vm.state().comparePose)
    }

    @Test
    fun `compare is hidden when the chosen group has no pose with two photos`() = runTest {
        val repository = FakePhotoRepository().apply {
            photo(Pose.FRONT, Today.minusDays(2), "b1")
            photo(Pose.FRONT, Today, "b2")
            photo(Pose.FACE_FRONT, Today, "s1")
        }
        val vm = viewModel(repository)
        vm.selectGroup("skin")
        assertNull(vm.state().comparePose)
    }

    @Test
    fun `stacks pair same-pose photos of a day, never a face with another pose`() = runTest {
        val repository = FakePhotoRepository().apply {
            photo(Pose.FACE_FRONT, Today, "s1")
            photo(Pose.FACE_FRONT, Today, "s2")
            photo(Pose.FACE_LEFT, Today, "s3")
            photo(Pose.FRONT, Today, "b1")
        }
        val vm = viewModel(repository)
        vm.setStacked(true)
        val items = assertIs<PhotosBody.Content>(vm.state().body).days.single().items
        val stack = items.filterIsInstance<StackItem>().single()
        assertEquals(Pose.FACE_FRONT, stack.pose)
        assertEquals(setOf("s1", "s2"), stack.tiles.map { it.id }.toSet())
        assertEquals(2, items.filterIsInstance<SingleItem>().size)
    }

    @Test
    fun `the compare entry pairs photos of one face pose only`() {
        val repository = FakePhotoRepository().apply {
            photo(Pose.FACE_LEFT, Today.minusDays(5), "l1")
            photo(Pose.FACE_RIGHT, Today.minusDays(4), "r1")
            photo(Pose.FACE_LEFT, Today, "l2")
        }
        assertEquals(Pose.FACE_LEFT, comparePoseFor(repository.all, PhotoFilter.All))
        // Face right has one photo, so asking for it still opens the pose that can pair.
        assertEquals(Pose.FACE_LEFT, comparePoseFor(repository.all, PhotoFilter.Of(Pose.FACE_RIGHT)))
    }
}
