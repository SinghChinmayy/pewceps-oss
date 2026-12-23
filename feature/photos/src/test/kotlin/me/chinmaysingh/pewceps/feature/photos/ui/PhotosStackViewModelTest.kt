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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhotosStackViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val yesterday = Today.minusDays(1)

    private fun viewModel(repository: FakePhotoRepository, handle: SavedStateHandle = SavedStateHandle()) =
        PhotosViewModel(handle, repository, TestClock, mainRule.dispatcher)

    private suspend fun PhotosViewModel.state(): PhotosUiState {
        var state: PhotosUiState? = null
        uiState.test { state = expectMostRecentItem() }
        return state!!
    }

    private suspend fun PhotosViewModel.days() = assertIs<PhotosBody.Content>(state().body).days

    private fun List<GridItem>.shape() = map {
        when (it) {
            is SingleItem -> it.tile.id
            is StackItem -> it.tiles.joinToString("+", "[", "]") { t -> t.id }
        }
    }

    /** Today: a, b front, c back, d unlabelled, e unlabelled. Yesterday: f front. Newest first: e d c b a / f. */
    private fun seeded() = FakePhotoRepository().apply {
        photo(Pose.FRONT, Today, "a")
        photo(Pose.FRONT, Today, "b")
        photo(Pose.BACK, Today, "c")
        photo(null, Today, "d")
        photo(null, Today, "e")
        photo(Pose.FRONT, yesterday, "f")
    }

    @Test
    fun `stack mode is off by default and every photo is its own tile`() = runTest {
        val vm = viewModel(seeded())
        assertFalse(vm.state().stacked)
        assertEquals(listOf("e", "d", "c", "b", "a"), vm.days()[0].items.shape())
    }

    @Test
    fun `turning stack mode on folds same pose photos of a day and saves the choice`() = runTest {
        val handle = SavedStateHandle()
        val vm = viewModel(seeded(), handle)
        vm.setStacked(true)
        assertTrue(vm.state().stacked)
        assertEquals(true, handle.get<Boolean>("stacked"))
        assertEquals(listOf("e", "d", "c", "[b+a]"), vm.days()[0].items.shape())
        // A pose on another day is not folded into it.
        assertEquals(listOf("f"), vm.days()[1].items.shape())
    }

    @Test
    fun `turning stack mode off unfolds again`() = runTest {
        val vm = viewModel(seeded())
        vm.setStacked(true)
        vm.setStacked(false)
        assertFalse(vm.state().stacked)
        assertEquals(listOf("e", "d", "c", "b", "a"), vm.days()[0].items.shape())
    }

    @Test
    fun `the saved stack choice is restored`() = runTest {
        val vm = viewModel(seeded(), SavedStateHandle(mapOf("stacked" to true)))
        assertTrue(vm.uiState.value.stacked)
        assertEquals(listOf("e", "d", "c", "[b+a]"), vm.days()[0].items.shape())
    }

    @Test
    fun `the day header still counts photos not tiles`() = runTest {
        val vm = viewModel(seeded())
        vm.setStacked(true)
        val today = vm.days()[0]
        assertEquals("5 photos", today.count)
        assertEquals(5, today.tiles.size)
        assertEquals(4, today.items.size)
    }

    @Test
    fun `the pose filter applies first and then the photos stack`() = runTest {
        val vm = viewModel(seeded())
        vm.setStacked(true)
        vm.selectFilter("front")
        val days = vm.days()
        assertEquals(listOf("[b+a]"), days[0].items.shape())
        assertEquals("2 photos", days[0].count)
        assertEquals(listOf("f"), days[1].items.shape())
    }

    @Test
    fun `unlabelled photos never stack`() = runTest {
        val vm = viewModel(seeded())
        vm.setStacked(true)
        vm.selectFilter("none")
        assertEquals(listOf("e", "d"), vm.days().single().items.shape())
    }

    @Test
    fun `opening a stack puts it in the state and closing clears it`() = runTest {
        val vm = viewModel(seeded())
        vm.setStacked(true)
        val key = (vm.days()[0].items.filterIsInstance<StackItem>().single()).key
        assertNull(vm.state().openStack)
        vm.openStack(key)
        val open = assertNotNull(vm.state().openStack)
        assertEquals(listOf("b", "a"), open.tiles.map { it.id })
        assertEquals(Pose.FRONT, open.pose)
        vm.closeStack()
        assertNull(vm.state().openStack)
    }

    @Test
    fun `the open stack survives a new view model with the same saved state`() = runTest {
        val handle = SavedStateHandle()
        val first = viewModel(seeded(), handle)
        first.setStacked(true)
        first.openStack(first.days()[0].items.filterIsInstance<StackItem>().single().key)
        assertNotNull(viewModel(seeded(), handle).state().openStack)
    }

    @Test
    fun `an unknown stack key opens nothing`() = runTest {
        val vm = viewModel(seeded())
        vm.setStacked(true)
        vm.openStack("stack-0-front")
        assertNull(vm.state().openStack)
    }

    @Test
    fun `the sheet closes when the stack is gone`() = runTest {
        val repository = seeded()
        val vm = viewModel(repository)
        vm.setStacked(true)
        vm.openStack(vm.days()[0].items.filterIsInstance<StackItem>().single().key)
        assertNotNull(vm.state().openStack)
        repository.delete("a")
        assertNull(vm.state().openStack)
    }

    @Test
    fun `the sheet reads the newest photos after a change`() = runTest {
        val repository = seeded()
        val vm = viewModel(repository)
        vm.setStacked(true)
        vm.openStack(vm.days()[0].items.filterIsInstance<StackItem>().single().key)
        repository.photo(Pose.FRONT, Today, "g")
        assertEquals(listOf("g", "b", "a"), vm.state().openStack?.tiles?.map { it.id })
    }

    @Test
    fun `turning stack mode off closes the sheet`() = runTest {
        val vm = viewModel(seeded())
        vm.setStacked(true)
        vm.openStack(vm.days()[0].items.filterIsInstance<StackItem>().single().key)
        vm.setStacked(false)
        assertNull(vm.state().openStack)
    }

    private fun <T : Any> assertNotNull(value: T?): T = kotlin.test.assertNotNull(value)
}
