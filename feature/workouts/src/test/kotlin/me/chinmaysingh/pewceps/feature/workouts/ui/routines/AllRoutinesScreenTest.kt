package me.chinmaysingh.pewceps.feature.workouts.ui.routines

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.workouts.FakeWorkoutsRepository
import me.chinmaysingh.pewceps.feature.workouts.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineFolder
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineSummary
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class AllRoutinesScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val push = RoutineSummary("a", "Push Day", null, listOf("Bench Press", "Fly"))
    private val pull = RoutineSummary("b", "Pull Day", null, emptyList())
    private val legs = RoutineSummary("c", "Legs", "f1", listOf("Squat"))

    private fun stateOf(vararg routines: RoutineSummary, folders: List<RoutineFolder> = emptyList(), editing: Boolean = false, query: String = "") =
        AllRoutinesUiState(
            loaded = true,
            editing = editing,
            query = query,
            totalCount = routines.size,
            folders = folders,
            sections = buildList {
                val unfiled = routines.filter { it.folderId == null }
                if (unfiled.isNotEmpty()) add(RoutineSection(null, unfiled))
                folders.forEach { f -> add(RoutineSection(f, routines.filter { it.folderId == f.id })) }
            },
            searchResults = if (query.isBlank()) null else routines.filter { it.name.contains(query, true) },
        )

    private fun show(state: AllRoutinesUiState, actions: AllRoutinesActions = AllRoutinesActions()) =
        compose.setContent { PewcepsTheme(darkTheme = false) { AllRoutinesScreen(state, actions) } }

    @Test
    fun `loading shows a spinner and no list`() {
        show(AllRoutinesUiState(loaded = false))
        compose.onNodeWithContentDescription("Loading routines").assertIsDisplayed()
    }

    @Test
    fun `empty state offers a new routine`() {
        var news = 0
        show(AllRoutinesUiState(loaded = true), AllRoutinesActions(onNewRoutine = { news++ }))
        compose.onNodeWithText("No routines yet").assertIsDisplayed()
        compose.onAllNodesWithText("New routine")[0].performClick()
        assertEquals(1, news)
    }

    @Test
    fun `rows show name and exercises and open on tap`() {
        var opened: String? = null
        show(stateOf(push, pull), AllRoutinesActions(onOpenRoutine = { opened = it }))
        compose.onNodeWithText("Bench Press, Fly").assertIsDisplayed()
        compose.onNodeWithText("Push Day").performClick()
        assertEquals("a", opened)
    }

    @Test
    fun `no folder ui until a folder exists`() {
        show(stateOf(push, pull))
        compose.onNodeWithText("No folder").assertDoesNotExist()
    }

    @Test
    fun `folders show as section headers with their routines`() {
        show(stateOf(push, legs, folders = listOf(RoutineFolder("f1", "Strength"))))
        compose.onNodeWithText("No folder").assertIsDisplayed()
        compose.onNodeWithText("Strength").assertIsDisplayed()
        compose.onNodeWithText("Legs").assertIsDisplayed()
    }

    @Test
    fun `no search results state`() {
        show(stateOf(push, query = "zzz"))
        compose.onNodeWithText("No routines match").assertIsDisplayed()
    }

    @Test
    fun `typing in search reports the query`() {
        var q = ""
        show(stateOf(push), AllRoutinesActions(onQueryChange = { q = it }))
        compose.onNodeWithContentDescription("Search routines").performTextInput("pu")
        assertEquals("pu", q)
    }

    @Test
    fun `plus menu has new routine and new folder`() {
        var news = 0
        show(stateOf(push), AllRoutinesActions(onNewRoutine = { news++ }))
        compose.onNodeWithContentDescription("Add").performClick()
        compose.onNodeWithText("New folder").assertIsDisplayed()
        compose.onNodeWithText("New routine").performClick()
        assertEquals(1, news)
    }

    @Test
    fun `new folder dialog validates and creates`() {
        var created: String? = null
        show(
            stateOf(push, legs, folders = listOf(RoutineFolder("f1", "Strength"))),
            AllRoutinesActions(onCreateFolder = { created = it }),
        )
        compose.onNodeWithContentDescription("Add").performClick()
        compose.onNodeWithText("New folder").performClick()
        compose.onNodeWithText("Create").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Folder name").performTextInput("strength")
        compose.onNodeWithText("A folder with this name already exists").assertIsDisplayed()
        compose.onNodeWithText("Create").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Folder name").performTextInput("2")
        compose.onNodeWithText("Create").assertIsEnabled().performClick()
        assertEquals("strength2", created)
    }

    @Test
    fun `delete routine asks first`() {
        var deleted: String? = null
        show(stateOf(push), AllRoutinesActions(onDeleteRoutine = { deleted = it }))
        compose.onNodeWithContentDescription("More options for Push Day").performClick()
        compose.onNodeWithText("Delete").performClick()
        assertEquals(null, deleted)
        compose.onNode(hasText("Delete") and androidx.compose.ui.test.hasClickAction()).performClick()
        assertEquals("a", deleted)
    }

    @Test
    fun `move to folder lists folders and no folder`() {
        var moved: Pair<String, String?>? = null
        show(
            stateOf(push, folders = listOf(RoutineFolder("f1", "Strength"))),
            AllRoutinesActions(onMoveRoutineToFolder = { id, f -> moved = id to f }),
        )
        compose.onNodeWithContentDescription("More options for Push Day").performClick()
        compose.onNodeWithText("Move to folder").performClick()
        compose.onNodeWithTag("move-target-none").assertIsDisplayed()
        compose.onNodeWithTag("move-target-f1").performClick()
        assertEquals("a" to "f1", moved)
    }

    @Test
    fun `move to folder is hidden when there are no folders`() {
        show(stateOf(push))
        compose.onNodeWithContentDescription("More options for Push Day").performClick()
        compose.onNodeWithText("Move to folder").assertDoesNotExist()
    }

    @Test
    fun `folder menu offers rename and delete folder that says routines stay`() {
        var deleted: String? = null
        show(
            stateOf(legs, folders = listOf(RoutineFolder("f1", "Strength"))),
            AllRoutinesActions(onDeleteFolder = { deleted = it }),
        )
        compose.onNodeWithContentDescription("Folder options for Strength").performClick()
        compose.onNodeWithText("Rename").assertIsDisplayed()
        compose.onNodeWithText("Delete folder").performClick()
        compose.onNodeWithText("Routines in it stay", substring = true).assertIsDisplayed()
        compose.onNode(hasText("Delete") and androidx.compose.ui.test.hasClickAction()).performClick()
        assertEquals("f1", deleted)
    }

    @Test
    fun `edit mode swaps the overflow for a drag handle and done leaves it`() {
        val edits = mutableListOf<Boolean>()
        show(stateOf(push, editing = true), AllRoutinesActions(onEditingChange = { edits += it }))
        compose.onNodeWithContentDescription("More options for Push Day").assertDoesNotExist()
        compose.onNodeWithContentDescription("Reorder Push Day").assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()
        assertEquals(listOf(false), edits)
    }

    @Test
    fun `edit mode move down action reorders and saves`() {
        val repo = FakeWorkoutsRepository(listOf(push, pull))
        val vm = AllRoutinesViewModel(repo)
        compose.setContent { PewcepsTheme(darkTheme = false) { AllRoutinesScreenRoot(onBack = {}, onOpenRoutine = {}, onNewRoutine = {}, viewModel = vm) } }
        compose.onNodeWithText("Edit").performClick()
        val node = compose.onNode(hasText("Push Day"))
        val action = node.fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == "Move down" }
        compose.runOnUiThread { action.action() }
        compose.waitForIdle()
        assertEquals(listOf("b", "a"), runBlocking { repo.routines.first().map { it.id } })
    }
}
