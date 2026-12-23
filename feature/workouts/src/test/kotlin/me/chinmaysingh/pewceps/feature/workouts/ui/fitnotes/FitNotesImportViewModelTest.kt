package me.chinmaysingh.pewceps.feature.workouts.ui.fitnotes

import android.net.Uri
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.workouts.FakeWorkoutHistoryRepository
import me.chinmaysingh.pewceps.feature.workouts.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.workouts.data.Equipment
import me.chinmaysingh.pewceps.feature.workouts.data.Exercise
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseDraft
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseRepository
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseSummary
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.Muscle
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutHistoryItem
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.FitNotesBackup
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.FitNotesBackupSource
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.FitNotesExercise
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.FitNotesExerciseMatcher
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.FitNotesImporter
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.FitNotesParseException
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.FitNotesSet
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.FitNotesWorkout
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.FitNotesWorkoutExercise
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class FitNotesImportViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private class FakeExerciseRepository : ExerciseRepository {
        private val items = MutableStateFlow(
            listOf(
                ExerciseSummary("seed-bench", "Barbell Bench Press", emptyList(), listOf(Equipment.BARBELL), listOf(Muscle.CHEST), LogType.WEIGHT_REPS, null, false),
            ),
        )
        override val exercises: Flow<List<ExerciseSummary>> = items
        override suspend fun exercise(id: String): Exercise? = null
        override suspend fun createCustom(draft: ExerciseDraft): String {
            val id = "usr:${items.value.size}"
            items.value = items.value + ExerciseSummary(id, draft.name, emptyList(), draft.equipment, listOfNotNull(draft.primaryMuscle), draft.logType, null, true)
            return id
        }
    }

    private class FakeBackupSource(private val result: () -> FitNotesBackup) : FitNotesBackupSource {
        var reads = 0
        override suspend fun read(uri: Uri): FitNotesBackup {
            reads++
            return result()
        }
    }

    @Test
    fun `loadInitialUri previews backup and confirmImport writes workouts`() = runTest {
        val zone = ZoneId.systemDefault()
        val existingDate = LocalDate.of(2026, 10, 1)
        val existingInstant = existingDate.atTime(9, 0).atZone(zone).toInstant()
        val history = FakeWorkoutHistoryRepository(
            history = listOf(
                WorkoutHistoryItem("w0", null, "Existing", existingInstant, existingInstant, 0, 0.0, 1, emptyList()),
            ),
        )
        val exercises = FakeExerciseRepository()
        val backup = FitNotesBackup(
            fileName = "fitnotes.fitnotes",
            exercises = listOf(
                FitNotesExercise(1, "Barbell Bench Press", "Chest", 0, LogType.WEIGHT_REPS, 1),
                FitNotesExercise(2, "Kroc Row", "Back", 0, LogType.WEIGHT_REPS, 2),
            ),
            workouts = listOf(
                FitNotesWorkout(
                    date = existingDate,
                    name = "Chest",
                    startedAt = existingInstant,
                    endedAt = existingInstant,
                    note = "",
                    exercises = listOf(FitNotesWorkoutExercise(1, null, "", listOf(FitNotesSet(60.0, 8, null, null)))),
                ),
                FitNotesWorkout(
                    date = LocalDate.of(2026, 10, 2),
                    name = "Back",
                    startedAt = LocalDate.of(2026, 10, 2).atTime(9, 0).atZone(zone).toInstant(),
                    endedAt = LocalDate.of(2026, 10, 2).atTime(10, 0).atZone(zone).toInstant(),
                    note = "",
                    exercises = listOf(FitNotesWorkoutExercise(2, null, "", listOf(FitNotesSet(30.0, 10, null, null)))),
                ),
            ),
            totalSets = 2,
        )
        val source = FakeBackupSource { backup }
        val vm = FitNotesImportViewModel(
            backupSource = source,
            importer = FitNotesImporter(exercises, history, FitNotesExerciseMatcher()),
            ioDispatcher = UnconfinedTestDispatcher(),
        )

        vm.loadInitialUri("content://fitnotes/1")
        vm.loadInitialUri("content://fitnotes/1")
        assertEquals(1, source.reads)

        val preview = assertIs<FitNotesImportUiState.Preview>(vm.uiState.value)
        assertEquals(2, preview.totalWorkouts)
        assertEquals(1, preview.conflictWorkoutCount)
        assertEquals(1, preview.importableWorkouts)
        assertTrue(preview.skipExistingDates)

        vm.setSkipExistingDates(false)
        assertEquals(2, assertIs<FitNotesImportUiState.Preview>(vm.uiState.value).importableWorkouts)

        vm.confirmImport()
        val done = assertIs<FitNotesImportUiState.Done>(vm.uiState.value)
        assertEquals(2, done.workoutsImported)
        assertEquals(2, done.setsImported)
        assertEquals(1, done.customExercisesCreated)
        assertEquals(0, done.skippedWorkouts)
        assertEquals(listOf("Chest", "Back"), history.inserted)
    }

    @Test
    fun `invalid backup enters Error state`() = runTest {
        val source = FakeBackupSource { throw FitNotesParseException.NotFitNotesFile() }
        val vm = FitNotesImportViewModel(
            backupSource = source,
            importer = FitNotesImporter(FakeExerciseRepository(), FakeWorkoutHistoryRepository(), FitNotesExerciseMatcher()),
            ioDispatcher = UnconfinedTestDispatcher(),
        )

        vm.loadUri("content://bad")
        val error = assertIs<FitNotesImportUiState.Error>(vm.uiState.value)
        assertTrue(error.message.contains("FitNotes"))
    }
}
