package me.chinmaysingh.pewceps.feature.skincare.ui.history

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import me.chinmaysingh.pewceps.feature.skincare.data.CheckIn
import me.chinmaysingh.pewceps.feature.skincare.data.Product
import me.chinmaysingh.pewceps.feature.skincare.data.SkincareRepository
import me.chinmaysingh.pewceps.feature.skincare.data.UsageLog
import me.chinmaysingh.pewceps.feature.skincare.ui.common.relativeDayLabel
import me.chinmaysingh.pewceps.feature.skincare.ui.day.DayDetail
import me.chinmaysingh.pewceps.feature.skincare.ui.day.buildDayDetail
import me.chinmaysingh.pewceps.feature.skincare.ui.day.checkInSummary
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

/** One routine's check-in on a day of the history. */
@Immutable
data class HistoryEntry(val routine: String, val summary: String, val note: String)

/** All check-ins of one day. */
@Immutable
data class HistoryDay(
    val date: LocalDate,
    /** "Today", "Yesterday", "Tue 8 Dec". */
    val label: String,
    val entries: List<HistoryEntry>,
    /** TalkBack: "Tue 8 Dec. Morning: Normal. Evening: Changes: Dryness. Cheeks dry". */
    val description: String,
)

@Immutable
data class CheckInHistoryUiState(
    val loaded: Boolean = false,
    /** Newest day first. */
    val days: List<HistoryDay> = emptyList(),
    val dayDetail: DayDetail? = null,
)

internal fun buildHistoryState(
    today: LocalDate,
    checkIns: List<CheckIn>,
    products: List<Product>,
    dayLogs: List<UsageLog>,
    selected: LocalDate?,
): CheckInHistoryUiState {
    val days = checkIns.filterNot { it.isEmpty }.groupBy { it.date }.toSortedMap(compareByDescending { it }).map { (date, ofDay) ->
        val entries = ofDay.sortedBy { it.period }.map { HistoryEntry(it.period.label, checkInSummary(it), it.note) }
        val label = relativeDayLabel(date, today)
        HistoryDay(
            date = date,
            label = label,
            entries = entries,
            description = label + ". " + entries.joinToString(". ") { entry ->
                "${entry.routine}: ${entry.summary}" + if (entry.note.isNotBlank()) ". ${entry.note}" else ""
            },
        )
    }
    return CheckInHistoryUiState(
        loaded = true,
        days = days,
        dayDetail = selected?.let { buildDayDetail(it, today, products, dayLogs, checkIns) },
    )
}

/** Past skin check-ins, newest first, grouped by day. Tapping a day opens its sheet. */
@HiltViewModel
class CheckInHistoryViewModel internal constructor(
    repository: SkincareRepository,
    private val clock: Clock,
    private val savedState: SavedStateHandle,
    computeDispatcher: CoroutineDispatcher,
) : ViewModel() {
    @Inject
    constructor(repository: SkincareRepository, clock: Clock, savedState: SavedStateHandle) :
        this(repository, clock, savedState, Dispatchers.Default)

    private val selected = savedState.getStateFlow<Long?>(KEY_DAY, null).map { it?.let(LocalDate::ofEpochDay) }

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<CheckInHistoryUiState> = combine(
        repository.observeAllCheckIns(),
        repository.products,
        selected.flatMapLatest { day -> if (day == null) flowOf(emptyList()) else repository.observeLogs(day, day) },
        selected,
    ) { checkIns, products, logs, day ->
        buildHistoryState(LocalDate.now(clock), checkIns, products, logs, day)
    }
        .flowOn(computeDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CheckInHistoryUiState())

    fun openDay(date: LocalDate) {
        savedState[KEY_DAY] = date.toEpochDay()
    }

    fun closeDay() {
        savedState[KEY_DAY] = null
    }

    private companion object {
        const val KEY_DAY = "open_day"
    }
}
