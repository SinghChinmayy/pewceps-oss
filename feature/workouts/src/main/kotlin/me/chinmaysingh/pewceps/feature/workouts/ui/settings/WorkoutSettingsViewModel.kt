package me.chinmaysingh.pewceps.feature.workouts.ui.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.feature.workouts.data.PreviousValues
import me.chinmaysingh.pewceps.feature.workouts.data.RestAlert
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutSettings
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutSettingsRepository
import java.time.DayOfWeek
import javax.inject.Inject

/** Default rest timer choices in seconds; 0 is Off. */
val RestOptions: List<Int> = listOf(0, 30, 45, 60, 90, 120, 180)

val FirstDayOptions: List<DayOfWeek> = listOf(DayOfWeek.MONDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

/** "1:30" for [seconds]; null for 0 (Off), which the screen words itself. */
fun restLabel(seconds: Int): String? = if (seconds <= 0) null else "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

@Immutable
data class WorkoutSettingsUiState(
    /** False until the database has answered once. */
    val loaded: Boolean = false,
    val settings: WorkoutSettings = WorkoutSettings(),
    val debugToolsAvailable: Boolean = false,
)

@HiltViewModel
class WorkoutSettingsViewModel @Inject constructor(
    private val repository: WorkoutSettingsRepository,
    private val debugTools: WorkoutsDebugTools,
) : ViewModel() {
    val uiState: StateFlow<WorkoutSettingsUiState> = repository.settings
        .map { WorkoutSettingsUiState(loaded = true, settings = it, debugToolsAvailable = debugTools.available) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkoutSettingsUiState(debugToolsAvailable = debugTools.available))

    private val results = MutableSharedFlow<Int>(extraBufferCapacity = 1)

    /** How many sample workouts each "Add sample workouts" tap added; the screen shows a snackbar. */
    val sampleResults: SharedFlow<Int> = results

    fun setRestSeconds(seconds: Int) = save { it.copy(defaultRestSeconds = seconds) }

    fun setRestAlert(alert: RestAlert) = save { it.copy(restAlert = alert) }

    fun setFirstDayOfWeek(day: DayOfWeek) = save { it.copy(firstDayOfWeek = day) }

    fun setPreviousValues(values: PreviousValues) = save { it.copy(previousValues = values) }

    fun setStartRestAfterSet(on: Boolean) = save { it.copy(startRestAfterSet = on) }

    fun setKeepScreenAwake(on: Boolean) = save { it.copy(keepScreenAwake = on) }

    fun setCountWarmUpSets(on: Boolean) = save { it.copy(countWarmUpSets = on) }

    fun addSampleWorkouts() {
        viewModelScope.launch { results.emit(debugTools.addSampleWorkouts()) }
    }

    private fun save(transform: (WorkoutSettings) -> WorkoutSettings) {
        viewModelScope.launch { repository.update(transform) }
    }
}
