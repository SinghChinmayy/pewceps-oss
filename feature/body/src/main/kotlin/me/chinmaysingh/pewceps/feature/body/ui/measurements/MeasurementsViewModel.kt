package me.chinmaysingh.pewceps.feature.body.ui.measurements

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.profile.Profile
import me.chinmaysingh.pewceps.core.profile.ProfileRepository
import me.chinmaysingh.pewceps.feature.body.data.Measurement
import me.chinmaysingh.pewceps.feature.body.data.MeasurementRepository
import me.chinmaysingh.pewceps.feature.body.data.SaveResult
import me.chinmaysingh.pewceps.feature.body.ui.format.BodyRow
import me.chinmaysingh.pewceps.feature.body.ui.format.MeasurementFormat
import me.chinmaysingh.pewceps.feature.body.ui.format.bodyRows
import me.chinmaysingh.pewceps.feature.body.ui.format.fullName
import me.chinmaysingh.pewceps.feature.body.ui.format.rowName
import me.chinmaysingh.pewceps.feature.body.ui.format.sentenceName
import me.chinmaysingh.pewceps.feature.body.ui.format.sideName
import java.time.Clock
import javax.inject.Inject

private const val METRIC_KEY = "metric"

@HiltViewModel
class MeasurementsViewModel internal constructor(
    private val savedState: SavedStateHandle,
    private val measurements: MeasurementRepository,
    private val profiles: ProfileRepository,
    private val clock: Clock,
    private val computeDispatcher: CoroutineDispatcher,
) : ViewModel() {
    @Inject
    constructor(
        savedState: SavedStateHandle,
        measurements: MeasurementRepository,
        profiles: ProfileRepository,
        clock: Clock,
    ) : this(savedState, measurements, profiles, clock, Dispatchers.Default)

    /**
     * The selected body row, saved by key so it survives rotation and process death. Null is the all view
     * ([ALL_KEY]), which is also where unknown keys fall back to.
     */
    private val metric: StateFlow<BodyRow?> = savedState.getStateFlow(METRIC_KEY, ALL_KEY)
        .map(::rowFor)
        .stateIn(viewModelScope, SharingStarted.Eagerly, rowFor(savedState[METRIC_KEY]))

    /** The chip to highlight. Follows the saved key at once, not the data, so a tap never waits for a query. */
    val selectedKey: StateFlow<String> = metric
        .map { it?.key ?: ALL_KEY }
        .stateIn(viewModelScope, SharingStarted.Eagerly, metric.value?.key ?: ALL_KEY)

    private val range = MutableStateFlow(MeasurementRange.LAST_3_MONTHS)
    private val retryTick = MutableStateFlow(0)
    private val refreshTick = MutableStateFlow(0)

    // Written on the compute dispatcher, read on the main thread when an entry opens.
    @Volatile private var entries: List<Measurement> = emptyList()

    @Volatile private var profile: Profile = Profile()

    private sealed interface Raw {
        class Data(val row: BodyRow, val lists: List<List<Measurement>>, val profile: Profile) : Raw

        /** The all view: every entry of every site, newest first. */
        class All(val entries: List<Measurement>, val profile: Profile) : Raw

        class Failed(val row: BodyRow?) : Raw
    }

    /**
     * One subscription per site of the selected metric, swapped with flatMapLatest when the chip changes. A range
     * change or a unit change only re-runs the formatting.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val raw: Flow<Raw> = retryTick.flatMapLatest {
        metric.flatMapLatest { row ->
            val data: Flow<Raw> = if (row == null) {
                measurements.observeAll().combine(profiles.profile) { all, profile ->
                    entries = all
                    this.profile = profile
                    Raw.All(all, profile)
                }
            } else {
                combine(row.sites.map(measurements::observeHistory)) { it.toList() }
                    .combine(profiles.profile) { lists, profile ->
                        entries = lists.flatten()
                        this.profile = profile
                        Raw.Data(row, lists, profile)
                    }
            }
            data.catch { emit(Raw.Failed(row)) }
        }
    }

    val uiState: StateFlow<MeasurementsUiState> = combine(raw, range, refreshTick) { raw, range, _ ->
        when (raw) {
            is Raw.Data -> buildMeasurementsState(raw.row, range, raw.lists, raw.profile, clock)
            is Raw.All -> buildLogState(raw.entries, range, raw.profile, clock)
            is Raw.Failed -> MeasurementsUiState(raw.row?.key ?: ALL_KEY, raw.row?.name ?: "All", range, MeasurementsBody.Error)
        }
    }
        .flowOn(computeDispatcher)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            metric.value.let { MeasurementsUiState(it?.key ?: ALL_KEY, it?.name ?: "All", range.value, MeasurementsBody.Loading) },
        )

    fun selectMetric(key: String) {
        if (metricChips.any { it.key == key }) savedState[METRIC_KEY] = key
    }

    fun selectRange(selected: MeasurementRange) {
        range.value = selected
    }

    /** Restarts collection after [MeasurementsBody.Error]. */
    fun retry() {
        retryTick.update { it + 1 }
    }

    /** Recomputes date labels ("Today") when the app comes back to the foreground. */
    fun refresh() {
        refreshTick.update { it + 1 }
    }

    private val editorState = MutableStateFlow<EditorModel?>(null)

    /** The entry being edited, or null when the sheet is closed. Kept by id, so list changes don't move it. */
    val editor: StateFlow<EditorModel?> = editorState.asStateFlow()

    private val deleteState = MutableStateFlow<DeleteConfirmModel?>(null)
    val deleteConfirm: StateFlow<DeleteConfirmModel?> = deleteState.asStateFlow()

    /** The edit sheet's input. */
    val editText: TextFieldState = TextFieldState()

    private var editing: Measurement? = null
    private var savedText: String = ""
    private var error by mutableStateOf<EditError?>(null)
    private var writing by mutableStateOf(false)

    /** True when the text is a different number than the saved one and no write is running. Snapshot-state read. */
    val editCanSave: Boolean
        get() {
            val text = editText.text.toString().trim()
            if (editing == null || writing || text.isEmpty() || text == savedText) return false
            val typed = MeasurementFormat.parse(text)
            return typed == null || typed != MeasurementFormat.parse(savedText)
        }

    /** The error under the input; it disappears when the text changes. */
    val editError: String? get() = error?.takeIf { it.text == editText.text.toString().trim() }?.message

    private val eventChannel = Channel<MeasurementsEvent>(Channel.BUFFERED)
    val events: Flow<MeasurementsEvent> = eventChannel.receiveAsFlow()

    fun startEdit(id: String) {
        val entry = entries.firstOrNull { it.id == id } ?: return
        val site = entry.site
        val profile = profile
        val spokenUnit = MeasurementFormat.spokenUnit(site, profile)
        editing = entry
        savedText = MeasurementFormat.inputText(site, entry.valueSi, profile)
        error = null
        editText.setTextAndPlaceCursorAtEnd(savedText)
        editorState.value = EditorModel(
            id = entry.id,
            title = "Edit ${site.sentenceName}",
            dateLabel = MeasurementFormat.dateLabel(entry.date, clock),
            rowLabel = "${site.fullName} (${MeasurementFormat.unitLabel(site, profile)})",
            description = site.sideName?.let { "${site.rowName}, ${it.lowercase()}, $spokenUnit" }
                ?: "${site.rowName}, $spokenUnit",
        )
    }

    /** Closes the edit sheet. Nothing is asked: one value is cheap to retype. */
    fun cancelEdit() {
        editing = null
        error = null
        editorState.value = null
        deleteState.value = null
    }

    fun saveEdit() {
        val entry = editing ?: return
        if (writing) return
        val text = editText.text.toString().trim()
        val typed = MeasurementFormat.parse(text)
        if (typed == null) {
            error = EditError("Enter a number", text)
            return
        }
        writing = true
        viewModelScope.launch {
            try {
                val profile = profiles.profile.first()
                val valueSi = MeasurementFormat.toSi(entry.site, typed, profile)
                when (measurements.updateValue(entry.id, valueSi)) {
                    SaveResult.Ok -> cancelEdit()
                    is SaveResult.Invalid ->
                        error = EditError("Enter ${MeasurementFormat.rangeText(entry.site, profile)}", text)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = EditError("Couldn't save. Try again.", text)
            } finally {
                writing = false
            }
        }
    }

    /** Opens the confirm dialog for the entry being edited. */
    fun requestDelete() {
        val entry = editing ?: return
        val site = entry.site
        // Only this side: newest first.
        val list = entries.filter { it.site == site }.sortedByDescending { it.date }
        val index = list.indexOfFirst { it.id == entry.id }
        val profile = profile
        val next = list.getOrNull(index + 1)
        val extra = when {
            index < 0 -> null
            list.size == 1 -> "You will have no ${site.sentenceName} entries left."
            index == 0 && next != null ->
                "Your latest ${site.sentenceName} will become ${MeasurementFormat.display(site, next.valueSi, profile)} " +
                    "from ${MeasurementFormat.shortDate(next.date, clock)}."
            else -> null
        }
        deleteState.value = DeleteConfirmModel(
            title = "Delete this entry?",
            body = "${site.fullName}, ${MeasurementFormat.display(site, entry.valueSi, profile)} " +
                "on ${MeasurementFormat.fullDate(entry.date, clock)}, will be removed.",
            extra = extra,
        )
    }

    fun dismissDelete() {
        deleteState.value = null
    }

    fun confirmDelete() {
        val entry = editing ?: return
        deleteState.value = null
        viewModelScope.launch {
            try {
                measurements.delete(entry.id)
                cancelEdit()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                eventChannel.send(MeasurementsEvent.DeleteFailed)
            }
        }
    }

    private data class EditError(val message: String, val text: String)

    private fun rowFor(key: String?): BodyRow? = bodyRows.firstOrNull { it.key == key }
}
