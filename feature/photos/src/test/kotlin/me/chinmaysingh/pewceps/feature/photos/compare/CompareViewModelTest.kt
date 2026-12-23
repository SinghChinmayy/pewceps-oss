package me.chinmaysingh.pewceps.feature.photos.compare

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.photos.Milestone
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.photos.ui.FakePhotoRepository
import me.chinmaysingh.pewceps.feature.photos.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.photos.TestClock
import me.chinmaysingh.pewceps.feature.photos.Today
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CompareViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private fun viewModel(
        repository: FakePhotoRepository,
        args: CompareArgs = CompareArgs(),
        handle: SavedStateHandle = SavedStateHandle(),
    ) = CompareViewModel(args, handle, repository, TestClock, mainRule.dispatcher)

    private suspend fun CompareViewModel.state(): CompareUiState {
        var state: CompareUiState? = null
        uiState.test { state = expectMostRecentItem() }
        return state!!
    }

    private suspend fun CompareViewModel.ready() = assertIs<CompareBody.Ready>(state().body)

    /** Front photos 200, 100, 63, 30 and 0 days ago (f1 oldest, f5 newest) and one Back photo. */
    private fun seeded() = FakePhotoRepository().apply {
        photo(Pose.FRONT, Today.minusDays(200), "f1")
        photo(Pose.FRONT, Today.minusDays(100), "f2")
        photo(Pose.FRONT, Today.minusDays(63), "f3")
        photo(Pose.FRONT, Today.minusDays(30), "f4")
        photo(Pose.FRONT, Today, "f5")
        photo(Pose.BACK, Today, "b1")
    }

    @Test
    fun `before the first emission the body is Loading`() = runTest {
        assertEquals(CompareBody.Loading, viewModel(seeded()).uiState.value.body)
    }

    @Test
    fun `opens on the pose with the most photos, After newest and Before the first`() = runTest {
        val vm = viewModel(seeded())
        assertEquals(Pose.FRONT, vm.state().pose)
        val ready = vm.ready()
        assertEquals("f5", ready.after.id)
        assertEquals("f1", ready.before.id)
    }

    @Test
    fun `a tie on photo count goes to the earlier pose`() = runTest {
        val repo = FakePhotoRepository().apply {
            photo(Pose.BACK, Today.minusDays(5), "b1")
            photo(Pose.BACK, Today, "b2")
            photo(Pose.FRONT, Today.minusDays(5), "f1")
            photo(Pose.FRONT, Today, "f2")
        }
        assertEquals(Pose.FRONT, viewModel(repo).state().pose)
    }

    @Test
    fun `the pose argument wins over the most photos`() = runTest {
        val repo = seeded().apply { photo(Pose.BACK, Today.minusDays(9), "b0") }
        val vm = viewModel(repo, CompareArgs(pose = Pose.BACK.key))
        assertEquals(Pose.BACK, vm.state().pose)
        assertEquals("b0", vm.ready().before.id)
        assertEquals("b1", vm.ready().after.id)
    }

    @Test
    fun `an After argument is kept and Before is the first photo`() = runTest {
        val ready = viewModel(seeded(), CompareArgs(pose = Pose.FRONT.key, afterId = "f3")).ready()
        assertEquals("f3", ready.after.id)
        assertEquals("f1", ready.before.id)
    }

    @Test
    fun `a Before argument is kept and After is the newest photo`() = runTest {
        val ready = viewModel(seeded(), CompareArgs(pose = Pose.FRONT.key, beforeId = "f1")).ready()
        assertEquals("f1", ready.before.id)
        assertEquals("f5", ready.after.id)
    }

    @Test
    fun `when the oldest photo is After, Before is the next oldest`() = runTest {
        val ready = viewModel(seeded(), CompareArgs(pose = Pose.FRONT.key, afterId = "f1")).ready()
        assertEquals("f1", ready.after.id)
        assertEquals("f2", ready.before.id)
    }

    @Test
    fun `fewer than two photos of the pose is NeedMore with the count`() = runTest {
        val vm = viewModel(seeded(), CompareArgs(pose = Pose.BACK.key))
        assertEquals(CompareBody.NeedMore(1), vm.state().body)
        assertEquals(CompareBody.NeedMore(0), viewModel(seeded(), CompareArgs(pose = Pose.ABS.key)).state().body)
    }

    @Test
    fun `no photos at all is NeedMore on Front`() = runTest {
        val state = viewModel(FakePhotoRepository()).state()
        assertEquals(Pose.FRONT, state.pose)
        assertEquals(CompareBody.NeedMore(0), state.body)
    }

    @Test
    fun `pose counts are exposed for the pose sheet`() = runTest {
        assertEquals(mapOf(Pose.FRONT to 5, Pose.BACK to 1), viewModel(seeded()).state().poseCounts)
    }

    @Test
    fun `each chip picks the photo closest to its date, or is disabled`() = runTest {
        val vm = viewModel(seeded())
        val chips = vm.ready().chips
        assertEquals(Milestone.entries, chips.map { it.milestone })
        val enabled = chips.associate { it.milestone to it.enabled }
        assertEquals(
            mapOf(
                Milestone.First to true,
                Milestone.OneYear to false,
                Milestone.SixMonths to false,
                Milestone.Days90 to true,
                Milestone.Days60 to true,
                Milestone.Days30 to true,
            ),
            enabled,
        )
        assertTrue(chips.none { it.selected })

        vm.selectMilestone(Milestone.Days90)
        assertEquals("f2", vm.ready().before.id)
        vm.selectMilestone(Milestone.Days60)
        assertEquals("f3", vm.ready().before.id)
        vm.selectMilestone(Milestone.Days30)
        assertEquals("f4", vm.ready().before.id)
        vm.selectMilestone(Milestone.First)
        assertEquals("f1", vm.ready().before.id)
    }

    @Test
    fun `the chosen chip is the only one selected`() = runTest {
        val vm = viewModel(seeded())
        vm.selectMilestone(Milestone.Days60)
        assertEquals(listOf(Milestone.Days60), vm.ready().chips.filter { it.selected }.map { it.milestone })
    }

    @Test
    fun `a disabled chip does nothing`() = runTest {
        val vm = viewModel(seeded())
        vm.selectMilestone(Milestone.SixMonths)
        assertEquals("f1", vm.ready().before.id)
        assertTrue(vm.ready().chips.none { it.selected })
    }

    @Test
    fun `chips are worked out against the After photo`() = runTest {
        val vm = viewModel(seeded())
        vm.pick(CompareSide.After, "f3")
        // 63 days ago minus 30 days is 93 days ago: f2 (100) is the closest, f1 (200) is too far.
        vm.selectMilestone(Milestone.Days30)
        assertEquals("f2", vm.ready().before.id)
        assertEquals("f3", vm.ready().after.id)
    }

    @Test
    fun `picking a photo by hand clears the chip`() = runTest {
        val vm = viewModel(seeded())
        vm.selectMilestone(Milestone.Days90)
        vm.pick(CompareSide.Before, "f4")
        val ready = vm.ready()
        assertEquals("f4", ready.before.id)
        assertTrue(ready.chips.none { it.selected })
    }

    @Test
    fun `picking After by hand keeps Before as it was and clears the chip`() = runTest {
        val vm = viewModel(seeded())
        vm.selectMilestone(Milestone.Days90)
        vm.pick(CompareSide.After, "f4")
        val ready = vm.ready()
        assertEquals("f4", ready.after.id)
        assertEquals("f2", ready.before.id)
        assertTrue(ready.chips.none { it.selected })
    }

    @Test
    fun `Before and After can never be the same photo`() = runTest {
        val vm = viewModel(seeded())
        vm.pick(CompareSide.Before, "f5")
        assertEquals("f1", vm.ready().before.id)
        vm.pick(CompareSide.After, "f1")
        assertEquals("f5", vm.ready().after.id)
    }

    @Test
    fun `a photo of another pose cannot be picked`() = runTest {
        val vm = viewModel(seeded())
        vm.pick(CompareSide.Before, "b1")
        assertEquals("f1", vm.ready().before.id)
    }

    @Test
    fun `changing pose resets to the defaults and keeps the mode`() = runTest {
        val repo = seeded().apply { photo(Pose.BACK, Today.minusDays(40), "b0") }
        val vm = viewModel(repo)
        vm.setMode(CompareMode.SideBySide)
        vm.selectMilestone(Milestone.Days60)
        vm.pick(CompareSide.Before, "f2")
        vm.setPose(Pose.BACK)
        val state = vm.state()
        assertEquals(Pose.BACK, state.pose)
        assertEquals(CompareMode.SideBySide, state.mode)
        val ready = assertIs<CompareBody.Ready>(state.body)
        assertEquals("b0", ready.before.id)
        assertEquals("b1", ready.after.id)
        assertTrue(ready.chips.none { it.selected })
        vm.setPose(Pose.FRONT)
        assertEquals("f1", vm.ready().before.id)
        assertEquals("f5", vm.ready().after.id)
    }

    @Test
    fun `a deleted selected photo falls back to the defaults`() = runTest {
        val repo = seeded()
        val vm = viewModel(repo)
        vm.pick(CompareSide.Before, "f2")
        vm.pick(CompareSide.After, "f4")
        repo.delete("f4")
        var ready = vm.ready()
        assertEquals("f5", ready.after.id)
        assertEquals("f2", ready.before.id)
        repo.delete("f2")
        ready = vm.ready()
        assertEquals("f1", ready.before.id)
    }

    @Test
    fun `deleting down to one photo shows NeedMore`() = runTest {
        val repo = FakePhotoRepository().apply {
            photo(Pose.FRONT, Today.minusDays(3), "a")
            photo(Pose.FRONT, Today, "b")
        }
        val vm = viewModel(repo)
        repo.delete("a")
        assertEquals(CompareBody.NeedMore(1), vm.state().body)
    }

    @Test
    fun `days apart counts the days between the two dates`() = runTest {
        val vm = viewModel(seeded())
        assertEquals(200, vm.ready().daysApart)
        vm.selectMilestone(Milestone.Days90)
        assertEquals(100, vm.ready().daysApart)
        vm.pick(CompareSide.Before, "f4")
        assertEquals(30, vm.ready().daysApart)
        val repo = FakePhotoRepository().apply {
            photo(Pose.FRONT, Today.minusDays(1), "a")
            photo(Pose.FRONT, Today, "b")
        }
        assertEquals(1, viewModel(repo).ready().daysApart)
    }

    @Test
    fun `pill and tile dates read Today or the date`() = runTest {
        val ready = viewModel(seeded()).ready()
        assertEquals("Today", ready.after.pillDate)
        assertEquals("Today", ready.after.tileDate)
        // 200 days before 12 Dec 2026 is 26 May 2026.
        assertEquals("26 May", ready.before.pillDate)
        assertEquals("Tue 26 May", ready.before.tileDate)
    }

    @Test
    fun `the picker lists this pose's photos newest day first`() = runTest {
        val repo = seeded().apply { photo(Pose.FRONT, Today, "f6") }
        val days = viewModel(repo).ready().days
        assertEquals(5, days.size)
        assertEquals("Today", days.first().label)
        assertEquals(listOf("f6", "f5"), days.first().tiles.map { it.id })
        assertEquals(6, days.sumOf { it.tiles.size })
    }

    @Test
    fun `mode and selection survive a new view model on the same saved state`() = runTest {
        val repo = seeded()
        val handle = SavedStateHandle()
        val first = viewModel(repo, handle = handle)
        first.setMode(CompareMode.SideBySide)
        first.pick(CompareSide.Before, "f3")
        first.pick(CompareSide.After, "f4")
        val second = viewModel(repo, handle = handle)
        assertEquals(CompareMode.SideBySide, second.state().mode)
        val ready = second.ready()
        assertEquals("f3", ready.before.id)
        assertEquals("f4", ready.after.id)
    }

    @Test
    fun `the selected chip survives a new view model on the same saved state`() = runTest {
        val repo = seeded()
        val handle = SavedStateHandle()
        viewModel(repo, handle = handle).selectMilestone(Milestone.Days30)
        val ready = viewModel(repo, handle = handle).ready()
        assertEquals("f4", ready.before.id)
        assertEquals(Milestone.Days30, ready.chips.single { it.selected }.milestone)
    }
}
