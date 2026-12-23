package me.chinmaysingh.pewceps.feature.workouts.ui.fitnotes

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.ExerciseMappingTarget
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.FitNotesBackupSource
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.FitNotesImportPlan
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.FitNotesImporter
import me.chinmaysingh.pewceps.feature.workouts.data.fitnotes.FitNotesParseException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

@Immutable
data class ExerciseMappingRow(
    val id: Long,
    val sourceName: String,
    val targetSummary: String,
    val setCount: Int,
    val isMatched: Boolean,
)

@Immutable
sealed interface FitNotesImportUiState {
    data object PickFile : FitNotesImportUiState

    data object Parsing : FitNotesImportUiState

    data class Error(val message: String, val fileName: String? = null) : FitNotesImportUiState

    data class Preview(
        val fileName: String,
        val totalWorkouts: Int,
        val totalSets: Int,
        val dateRangeLabel: String,
        val matchedExerciseCount: Int,
        val customExerciseCount: Int,
        val conflictWorkoutCount: Int,
        val skipExistingDates: Boolean,
        val importableWorkouts: Int,
        val exerciseRows: List<ExerciseMappingRow>,
        val isImporting: Boolean = false,
        val importedProgress: Int = 0,
    ) : FitNotesImportUiState

    data class Done(
        val workoutsImported: Int,
        val setsImported: Int,
        val customExercisesCreated: Int,
        val skippedWorkouts: Int,
    ) : FitNotesImportUiState
}

@HiltViewModel
class FitNotesImportViewModel internal constructor(
    private val backupSource: FitNotesBackupSource,
    private val importer: FitNotesImporter,
    private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {
    @Inject
    constructor(
        backupSource: FitNotesBackupSource,
        importer: FitNotesImporter,
    ) : this(backupSource, importer, Dispatchers.IO)

    private val _uiState = MutableStateFlow<FitNotesImportUiState>(FitNotesImportUiState.PickFile)
    val uiState: StateFlow<FitNotesImportUiState> = _uiState.asStateFlow()

    private var currentPlan: FitNotesImportPlan? = null
    private var skipExistingDates: Boolean = true
    private var loadedInitialUri: String? = null

    fun loadInitialUri(uriString: String?) {
        if (uriString.isNullOrBlank() || uriString == loadedInitialUri) return
        loadedInitialUri = uriString
        loadUri(uriString)
    }

    fun loadUri(uriString: String) {
        viewModelScope.launch {
            _uiState.value = FitNotesImportUiState.Parsing
            try {
                val plan = withContext(ioDispatcher) {
                    val backup = backupSource.read(Uri.parse(uriString))
                    importer.inspect(backup)
                }
                currentPlan = plan
                skipExistingDates = true
                _uiState.value = buildPreview(plan)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: FitNotesParseException) {
                currentPlan = null
                _uiState.value = FitNotesImportUiState.Error(e.message ?: "Selected file is not a valid FitNotes backup.")
            } catch (_: Exception) {
                currentPlan = null
                _uiState.value = FitNotesImportUiState.Error("Couldn't read the selected file. Try choosing it again.")
            }
        }
    }

    fun setSkipExistingDates(skip: Boolean) {
        val state = _uiState.value as? FitNotesImportUiState.Preview ?: return
        if (state.isImporting) return
        val plan = currentPlan ?: return
        skipExistingDates = skip
        _uiState.value = state.copy(
            skipExistingDates = skip,
            importableWorkouts = if (skip) plan.newWorkoutCount else plan.backup.workouts.size,
        )
    }

    fun confirmImport() {
        val plan = currentPlan ?: return
        val preview = _uiState.value as? FitNotesImportUiState.Preview ?: return
        if (preview.isImporting || preview.importableWorkouts == 0) return

        viewModelScope.launch {
            _uiState.value = preview.copy(isImporting = true, importedProgress = 0)
            try {
                val result = withContext(ioDispatcher) {
                    importer.import(
                        plan = plan,
                        skipExistingDates = skipExistingDates,
                        onProgress = { imported, _ ->
                            val current = _uiState.value
                            if (current is FitNotesImportUiState.Preview) {
                                _uiState.value = current.copy(importedProgress = imported)
                            }
                        },
                    )
                }
                _uiState.value = FitNotesImportUiState.Done(
                    workoutsImported = result.workoutsImported,
                    setsImported = result.setsImported,
                    customExercisesCreated = result.customExercisesCreated,
                    skippedWorkouts = result.skippedWorkouts,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.value = FitNotesImportUiState.Error(
                    message = "Import failed before finishing. Try again.",
                    fileName = plan.backup.fileName,
                )
            }
        }
    }

    private fun buildPreview(plan: FitNotesImportPlan): FitNotesImportUiState.Preview {
        val backup = plan.backup
        val rows = plan.mappings.map { mapping ->
            val (summary, matched) = when (val target = mapping.target) {
                is ExerciseMappingTarget.Existing -> "Matched: ${target.exerciseName}" to true
                is ExerciseMappingTarget.CreateCustom -> {
                    val cat = mapping.source.categoryName.ifBlank { "Custom" }
                    "New custom · $cat" to false
                }
            }
            ExerciseMappingRow(
                id = mapping.source.id,
                sourceName = mapping.source.name,
                targetSummary = summary,
                setCount = mapping.source.setCount,
                isMatched = matched,
            )
        }
        return FitNotesImportUiState.Preview(
            fileName = backup.fileName,
            totalWorkouts = backup.workouts.size,
            totalSets = backup.totalSets,
            dateRangeLabel = formatDateRange(backup.startDate, backup.endDate),
            matchedExerciseCount = plan.matchedCount,
            customExerciseCount = plan.customCount,
            conflictWorkoutCount = plan.conflictWorkoutCount,
            skipExistingDates = skipExistingDates,
            importableWorkouts = if (skipExistingDates) plan.newWorkoutCount else backup.workouts.size,
            exerciseRows = rows,
        )
    }

    private companion object {
        val DATE_WITH_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
        val DATE_NO_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

        fun formatDateRange(start: LocalDate?, end: LocalDate?): String {
            if (start == null || end == null) return ""
            if (start == end) return DATE_WITH_YEAR.format(start)
            return if (start.year == end.year) {
                "${DATE_NO_YEAR.format(start)} – ${DATE_WITH_YEAR.format(end)}"
            } else {
                "${DATE_WITH_YEAR.format(start)} – ${DATE_WITH_YEAR.format(end)}"
            }
        }
    }
}
