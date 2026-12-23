package me.chinmaysingh.pewceps.feature.workouts.ui.routines

import app.cash.turbine.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.workouts.FakeWorkoutsRepository
import me.chinmaysingh.pewceps.feature.workouts.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineFolder
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineSummary
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AllRoutinesViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private fun summary(id: String, name: String = id, folder: String? = null, vararg ex: String) =
        RoutineSummary(id, name, folder, ex.toList())

    private fun repoWith(vararg routines: RoutineSummary) = FakeWorkoutsRepository(routines.toList())

    private suspend fun AllRoutinesViewModel.state() = uiState.first { it.loaded }

    @Test
    fun `loaded and empty when there are no routines`() = runTest {
        val vm = AllRoutinesViewModel(FakeWorkoutsRepository())
        vm.uiState.test {
            val s = expectMostRecentItem().let { if (it.loaded) it else awaitItem() }
            assertTrue(s.loaded)
            assertEquals(0, s.totalCount)
            assertTrue(s.sections.isEmpty())
        }
    }

    @Test
    fun `unfiled routines come first then each folder in order`() = runTest {
        val vm = AllRoutinesViewModel(repoWith(summary("a"), summary("b", folder = "f1"), summary("c", folder = "f2"), summary("d")))
        vm.uiState.test {
            val s = expectMostRecentItem()
            assertEquals(listOf(null, "f1", "f2"), s.sections.map { it.folder?.id })
            assertEquals(listOf("a", "d"), s.sections[0].routines.map { it.id })
            assertEquals(listOf("b"), s.sections[1].routines.map { it.id })
            assertTrue(s.hasFolders)
            assertEquals(4, s.totalCount)
        }
    }

    @Test
    fun `without folders there is one unfiled section and no folder ui`() = runTest {
        val vm = AllRoutinesViewModel(repoWith(summary("a"), summary("b")))
        vm.uiState.test {
            val s = expectMostRecentItem()
            assertFalse(s.hasFolders)
            assertEquals(1, s.sections.size)
            assertNull(s.sections.single().folder)
        }
    }

    @Test
    fun `a folder with no routines still gets a section`() = runTest {
        val repo = repoWith(summary("a"))
        repo.createFolder("Empty")
        val vm = AllRoutinesViewModel(repo)
        vm.uiState.test {
            val s = expectMostRecentItem()
            assertEquals(listOf(null, "f1"), s.sections.map { it.folder?.id })
            assertTrue(s.sections[1].routines.isEmpty())
        }
    }

    @Test
    fun `search filters by name ignoring case and returns a flat list`() = runTest {
        val vm = AllRoutinesViewModel(repoWith(summary("a", "Push Day"), summary("b", "Pull Day", "f1"), summary("c", "Legs")))
        vm.uiState.test {
            vm.onQueryChange("pu")
            val s = expectMostRecentItem()
            assertEquals(listOf("Push Day", "Pull Day"), s.searchResults?.map { it.name })
        }
    }

    @Test
    fun `blank query means no search and no match gives an empty result`() = runTest {
        val vm = AllRoutinesViewModel(repoWith(summary("a", "Push")))
        vm.uiState.test {
            vm.onQueryChange("   ")
            assertNull(expectMostRecentItem().searchResults)
            vm.onQueryChange("zzz")
            assertEquals(emptyList(), expectMostRecentItem().searchResults)
        }
    }

    @Test
    fun `entering edit mode clears the search`() = runTest {
        val vm = AllRoutinesViewModel(repoWith(summary("a", "Push")))
        vm.uiState.test {
            vm.onQueryChange("pu")
            vm.onEditingChange(true)
            val s = expectMostRecentItem()
            assertTrue(s.editing)
            assertEquals("", s.query)
            assertNull(s.searchResults)
        }
    }

    @Test
    fun `folder name error rules`() {
        val folders = listOf(RoutineFolder("f1", "Strength"))
        assertEquals(FolderNameError.Blank, folderNameError("  ", folders))
        assertEquals(FolderNameError.Duplicate, folderNameError(" strength ", folders))
        assertNull(folderNameError("Strength", folders, ignoreId = "f1"))
        assertNull(folderNameError("Rehab", folders))
    }

    @Test
    fun `create folder rejects blank and duplicates and trims`() = runTest {
        val repo = FakeWorkoutsRepository()
        val vm = AllRoutinesViewModel(repo)
        vm.createFolder("  ")
        assertTrue(repo.folders.first().isEmpty())
        vm.createFolder(" Strength ")
        vm.createFolder("strength")
        assertEquals(listOf("Strength"), repo.folders.first().map { it.name })
    }

    @Test
    fun `rename folder validates against other folders`() = runTest {
        val repo = FakeWorkoutsRepository()
        val vm = AllRoutinesViewModel(repo)
        vm.createFolder("A")
        vm.createFolder("B")
        vm.renameFolder("f1", "b")
        assertEquals(listOf("A", "B"), repo.folders.first().map { it.name })
        vm.renameFolder("f1", "C")
        assertEquals(listOf("C", "B"), repo.folders.first().map { it.name })
    }

    @Test
    fun `move puts a routine in a folder and no folder takes it out`() = runTest {
        val repo = repoWith(summary("a"), summary("b", folder = "f1"))
        val vm = AllRoutinesViewModel(repo)
        vm.moveRoutineToFolder("a", "f1")
        assertEquals(listOf("f1", "f1"), repo.routines.first().map { it.folderId })
        vm.moveRoutineToFolder("a", null)
        assertNull(repo.routines.first().first { it.id == "a" }.folderId)
    }

    @Test
    fun `delete folder keeps its routines`() = runTest {
        val repo = repoWith(summary("a"), summary("b", folder = "f1"))
        val vm = AllRoutinesViewModel(repo)
        vm.deleteFolder("f1")
        assertTrue(repo.folders.first().isEmpty())
        assertEquals(setOf("a", "b"), repo.routines.first().map { it.id }.toSet())
        assertTrue(repo.routines.first().all { it.folderId == null })
    }

    @Test
    fun `delete routine removes it`() = runTest {
        val repo = repoWith(summary("a"), summary("b"))
        AllRoutinesViewModel(repo).deleteRoutine("a")
        assertEquals(listOf("b"), repo.routines.first().map { it.id })
    }

    @Test
    fun `move down and up persist the order inside the section`() = runTest {
        val repo = repoWith(summary("a"), summary("b"), summary("c"))
        val vm = AllRoutinesViewModel(repo)
        vm.moveRoutineBy("a", +1)
        assertEquals(listOf("b", "a", "c"), repo.routines.first().map { it.id })
        vm.moveRoutineBy("c", -1)
        assertEquals(listOf("b", "c", "a"), repo.routines.first().map { it.id })
    }

    @Test
    fun `move past the ends does nothing`() = runTest {
        val repo = repoWith(summary("a"), summary("b"))
        val vm = AllRoutinesViewModel(repo)
        vm.moveRoutineBy("a", -1)
        vm.moveRoutineBy("b", +1)
        assertEquals(listOf("a", "b"), repo.routines.first().map { it.id })
    }

    @Test
    fun `move a routine inside a folder only reorders that folder`() = runTest {
        val repo = repoWith(summary("u"), summary("a", folder = "f1"), summary("b", folder = "f1"))
        AllRoutinesViewModel(repo).moveRoutineBy("a", +1)
        assertEquals(listOf("u", "b", "a"), repo.routines.first().map { it.id })
    }

    @Test
    fun `move folders up and down persists the folder order`() = runTest {
        val repo = repoWith(summary("a", folder = "f1"), summary("b", folder = "f2"))
        val vm = AllRoutinesViewModel(repo)
        vm.moveFolderBy("f1", +1)
        assertEquals(listOf("f2", "f1"), repo.folders.first().map { it.id })
        vm.moveFolderBy("f1", -1)
        assertEquals(listOf("f1", "f2"), repo.folders.first().map { it.id })
    }

    @Test
    fun `dragging reorders the view at once but writes only when the drag ends`() = runTest {
        val repo = repoWith(summary("a"), summary("b"), summary("c"))
        val vm = AllRoutinesViewModel(repo)
        vm.uiState.test {
            vm.onRoutineDragOver("a", "c")
            val during = expectMostRecentItem()
            assertEquals(listOf("b", "c", "a"), during.sections.single().routines.map { it.id })
            assertEquals(listOf("a", "b", "c"), repo.routines.first().map { it.id })
            vm.onDragEnd()
            assertEquals(listOf("b", "c", "a"), repo.routines.first().map { it.id })
            assertEquals(listOf("b", "c", "a"), vm.uiState.value.sections.single().routines.map { it.id })
        }
    }

    @Test
    fun `dragging a routine over another section does nothing`() = runTest {
        val repo = repoWith(summary("a"), summary("b", folder = "f1"))
        val vm = AllRoutinesViewModel(repo)
        vm.uiState.test {
            vm.onRoutineDragOver("a", "b")
            vm.onDragEnd()
            assertEquals(listOf("a", "b"), repo.routines.first().map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `dragging a folder collapses folders then persists the folder order`() = runTest {
        val repo = repoWith(summary("a", folder = "f1"), summary("b", folder = "f2"))
        val vm = AllRoutinesViewModel(repo)
        vm.uiState.test {
            vm.onFolderDragStart("f1")
            assertEquals("f1", expectMostRecentItem().draggingFolderId)
            vm.onFolderDragOver("f1", "f2")
            assertEquals(listOf("f2", "f1"), expectMostRecentItem().folders.map { it.id })
            vm.onDragEnd()
            assertEquals(listOf("f2", "f1"), repo.folders.first().map { it.id })
            assertNull(expectMostRecentItem().draggingFolderId)
        }
    }

    @Test
    fun `cancelling a drag drops the draft`() = runTest {
        val repo = repoWith(summary("a"), summary("b"))
        val vm = AllRoutinesViewModel(repo)
        vm.uiState.test {
            vm.onRoutineDragOver("a", "b")
            vm.onDragCancel()
            assertEquals(listOf("a", "b"), expectMostRecentItem().sections.single().routines.map { it.id })
            assertEquals(listOf("a", "b"), repo.routines.first().map { it.id })
        }
    }
}
