package me.chinmaysingh.pewceps.feature.workouts.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutHistoryItem
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutHistoryRepository
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutSettingsRepository
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutsRepository
import me.chinmaysingh.pewceps.feature.workouts.data.weekStreak
import me.chinmaysingh.pewceps.feature.workouts.ui.home.MonthGrid
import me.chinmaysingh.pewceps.feature.workouts.ui.home.buildMonthGrid
import me.chinmaysingh.pewceps.feature.workouts.ui.home.filterHistoryByDay
import me.chinmaysingh.pewceps.feature.workouts.ui.home.trainedDates
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

/** A routine card on the home page. [lastDone] is null when the routine was never done. */
@Immutable
data class RoutineCardUi(val id: String, val name: String, val exerciseCount: Int, val lastDone: LocalDate?)

@Immutable
data class WorkoutsUiState(
    /** False until the database has answered once; the screen shows only the app bar until then. */
    val loaded: Boolean = false,
    val routines: List<RoutineCardUi> = emptyList(),
    val month: YearMonth = YearMonth.of(1970, 1),
    val grid: MonthGrid? = null,
    /** Weeks in a row with a workout; 0 hides the badge. */
    val streak: Int = 0,
    val selectedDay: LocalDate? = null,
    /** The history cards, newest first, narrowed to [selectedDay] when one is selected. */
    val history: List<WorkoutHistoryItem> = emptyList(),
    /** True when no workout was ever finished, whatever the day filter says. */
    val historyEmpty: Boolean = true,
)

@HiltViewModel
class WorkoutsViewModel @Inject constructor(
    routines: WorkoutsRepository,
    history: WorkoutHistoryRepository,
    settings: WorkoutSettingsRepository,
    private val clock: Clock,
) : ViewModel() {
    private val month = MutableStateFlow(YearMonth.now(clock))
    private val selectedDay = MutableStateFlow<LocalDate?>(null)

    val uiState: StateFlow<WorkoutsUiState> = combine(
        routines.routines,
        history.history,
        history.routineLastDone,
        settings.settings,
        combine(month, selectedDay, ::Pair),
    ) { routineList, items, lastDone, workoutSettings, (shownMonth, day) ->
        val zone = clock.zone
        val today = LocalDate.now(clock)
        val names = routineList.associate { it.id to it.name }
        WorkoutsUiState(
            loaded = true,
            routines = routineList.map {
                RoutineCardUi(it.id, it.name, it.exerciseNames.size, lastDone[it.id]?.atZone(zone)?.toLocalDate())
            },
            month = shownMonth,
            grid = buildMonthGrid(shownMonth, workoutSettings.firstDayOfWeek, today, items, names, zone),
            streak = weekStreak(trainedDates(items, zone), today, workoutSettings.firstDayOfWeek),
            selectedDay = day,
            history = filterHistoryByDay(items, day, zone),
            historyEmpty = items.isEmpty(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkoutsUiState())

    fun previousMonth() = month.update { it.minusMonths(1) }

    fun nextMonth() = month.update { it.plusMonths(1) }

    /** Filters the history to [day]; the same day again clears the filter. */
    fun selectDay(day: LocalDate) = selectedDay.update { if (it == day) null else day }

    fun clearDay() {
        selectedDay.value = null
    }
}
