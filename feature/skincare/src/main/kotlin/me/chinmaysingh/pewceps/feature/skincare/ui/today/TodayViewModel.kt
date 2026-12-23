package me.chinmaysingh.pewceps.feature.skincare.ui.today

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.core.photos.ProgressPhotoRepository
import me.chinmaysingh.pewceps.feature.skincare.data.CheckIn
import me.chinmaysingh.pewceps.feature.skincare.data.Feel
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.SkincareRepository
import me.chinmaysingh.pewceps.feature.skincare.data.Symptom
import me.chinmaysingh.pewceps.feature.skincare.data.UsageStatus
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject

sealed interface TodayEvent {
    /** A write failed; the screen keeps showing what is saved. */
    data object WriteFailed : TodayEvent
}

/**
 * Skincare home: the week overview, today's two checklists, the one daily skin check-in card, and the day sheet. Every tap
 * saves at once; there is no Save button. A note saves shortly after typing stops, and when the screen stops.
 */
@HiltViewModel
class TodayViewModel internal constructor(
    private val repository: SkincareRepository,
    private val photos: ProgressPhotoRepository,
    private val clock: Clock,
    private val savedState: SavedStateHandle,
    computeDispatcher: CoroutineDispatcher,
) : ViewModel() {
    @Inject
    constructor(repository: SkincareRepository, photos: ProgressPhotoRepository, clock: Clock, savedState: SavedStateHandle) :
        this(repository, photos, clock, savedState, Dispatchers.Default)

    private val todayFlow = MutableStateFlow(LocalDate.now(clock))

    /** The day the screen shows. Moves on at midnight once [refreshDate] runs. */
    val today: LocalDate get() = todayFlow.value

    /** A routine's check-in note field and the save state around it. */
    private class NoteEditor {
        val text = TextFieldState()

        /** The text this view model put there itself, so programmatic changes never count as typing. */
        var rendered: String? = null
        var synced = false
        var job: Job? = null
    }

    private val editors = Period.entries.associateWith { NoteEditor() }

    /** The check-in note field of [period]. */
    fun noteText(period: Period): TextFieldState = editors.getValue(period).text

    private val weekOffset = savedState.getStateFlow(KEY_WEEK, 0)
    private val selectedEpochDay = savedState.getStateFlow<Long?>(KEY_DAY, null)

    /** The routine the skin card edits, as the user chose it; null means "by the time of day". */
    private val chosenPeriod = savedState.getStateFlow<String?>(KEY_SKIN_PERIOD, null)

    /** Today's saved check-ins, so a write for one routine never clears the other's answers. */
    @Volatile
    private var savedCheckIns: Map<Period, CheckIn> = emptyMap()

    /** Bumped by [retry] so a failed read starts over. */
    private val attempt = MutableStateFlow(0)

    private data class View(val today: LocalDate, val offset: Int, val selected: LocalDate?, val period: Period, val attempt: Int)

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<TodayUiState> = combine(todayFlow, weekOffset, selectedEpochDay, chosenPeriod, attempt) { day, offset, selected, chosen, tries ->
        View(day, offset, selected?.let(LocalDate::ofEpochDay), chosen?.let(Period::fromKey) ?: defaultSkinPeriod(LocalDateTime.now(clock).hour), tries)
    }
        .flatMapLatest { view ->
            val shown = weekStart(view.today).plusWeeks(view.offset.toLong())
            val thisWeek = weekStart(view.today)
            // Logs and check-ins for the shown week and for today's week, so the checklists never go blank.
            val from = minOf(shown, thisWeek)
            val to = maxOf(shown, thisWeek).plusDays(6)
            combine(
                repository.products,
                repository.observeLogs(from, to),
                repository.observeCheckIns(from, to),
                photos.observeSkinPhotos(view.today, view.today),
                repository.checkInSettings,
            ) { products, logs, checkIns, skinPhotos, settings ->
                savedCheckIns = checkIns.filter { it.date == view.today }.associateBy { it.period }
                buildTodayState(view.today, products, logs, checkIns, view.offset, view.selected, skinPhotos, settings, view.period)
            }.catch { emit(TodayUiState(loaded = true, failed = true)) }
        }
        .flowOn(computeDispatcher)
        .onEach(::syncNotes)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayUiState())

    private val eventChannel = Channel<TodayEvent>(Channel.BUFFERED)
    val events: Flow<TodayEvent> = eventChannel.receiveAsFlow()

    /** Starts the read over after it failed. */
    fun retry() {
        attempt.update { it + 1 }
    }

    /** Call when the screen comes back to the front. Moves to the new day if midnight passed; saves pending notes first. */
    fun refreshDate() {
        val now = LocalDate.now(clock)
        if (now == todayFlow.value) return
        flushNote()
        editors.values.forEach {
            it.job = null
            it.synced = false
        }
        savedState[KEY_WEEK] = 0
        savedState[KEY_DAY] = null
        savedState[KEY_SKIN_PERIOD] = null
        todayFlow.value = now
    }

    /** The skin photos dated [date], newest first, for the day sheet. */
    fun skinPhotosOn(date: LocalDate): Flow<List<ProgressPhoto>> = photos.observeSkinPhotos(date, date)

    // Week overview and day sheet.

    fun previousWeek() {
        if (uiState.value.week?.canGoBack == true) savedState[KEY_WEEK] = weekOffset.value - 1
    }

    fun nextWeek() {
        if (uiState.value.week?.canGoForward == true) savedState[KEY_WEEK] = weekOffset.value + 1
    }

    fun thisWeek() {
        savedState[KEY_WEEK] = 0
    }

    /** Opens the day sheet for [date], inside the shown week. */
    fun openDay(date: LocalDate) {
        savedState[KEY_DAY] = date.toEpochDay()
    }

    fun closeDay() {
        savedState[KEY_DAY] = null
    }

    // Checklists.

    /** Used, or back to not recorded. A skipped product becomes used. */
    fun toggle(period: Period, id: String) {
        val row = uiState.value.section(period)?.rows?.firstOrNull { it.id == id } ?: return
        val status = if (row.status == RowStatus.USED) null else UsageStatus.USED
        val day = todayFlow.value
        write { repository.setUsage(day, period, listOf(id), status) }
    }

    /** Marks every product of [period] used, skipped ones excepted: a skip is a decision, not a gap. */
    fun markAllUsed(period: Period) {
        val ids = uiState.value.section(period)?.rows.orEmpty().filter { it.status == RowStatus.PENDING }.map { it.id }
        if (ids.isEmpty()) return
        val day = todayFlow.value
        write { repository.setUsage(day, period, ids, UsageStatus.USED) }
    }

    /** Skip for today, or undo the skip. The plan does not change. */
    fun setSkipped(period: Period, id: String, skipped: Boolean) {
        val day = todayFlow.value
        write { repository.setUsage(day, period, listOf(id), if (skipped) UsageStatus.SKIPPED else null) }
    }

    // Skin check-in card.

    /** Picks the routine the card's feel answers belong to. Kept across rotation, forgotten with the screen. */
    fun selectSkinPeriod(period: Period) {
        savedState[KEY_SKIN_PERIOD] = period.key
    }

    /** Tapping the chosen answer again clears it. "Normal" clears the symptoms. */
    fun chooseFeel(period: Period, feel: Feel) {
        val section = uiState.value.section(period) ?: return
        val next = if (section.feel == feel) null else feel
        saveCheckIn(period, next, if (next == Feel.CHANGES) section.symptoms else emptySet())
    }

    fun toggleSymptom(period: Period, symptom: Symptom) {
        val section = uiState.value.section(period) ?: return
        if (section.feel != Feel.CHANGES) return
        val symptoms = if (symptom in section.symptoms) section.symptoms - symptom else section.symptoms + symptom
        saveCheckIn(period, section.feel, symptoms)
    }

    /** Call when the note text of [period] changed. Saves after a short pause. */
    fun onNoteEdited(period: Period) {
        val editor = editors.getValue(period)
        if (!editor.synced || editor.text.text.toString() == editor.rendered) return
        editor.job?.cancel()
        editor.job = viewModelScope.launch {
            delay(NOTE_DEBOUNCE_MS)
            saveNote(period)
        }
    }

    /** Saves any pending note now. Call on stop. */
    fun flushNote() {
        Period.entries.forEach { period ->
            val editor = editors.getValue(period)
            if (editor.job?.isActive != true) return@forEach
            editor.job?.cancel()
            viewModelScope.launch { saveNote(period) }
        }
    }

    private suspend fun saveNote(period: Period) {
        val editor = editors.getValue(period)
        val text = editor.text.text.toString()
        editor.rendered = text
        val saved = savedCheckIns[period]
        val day = todayFlow.value
        writeNow { repository.saveCheckIn(CheckIn(day, period, saved?.feel, saved?.symptoms.orEmpty(), text)) }
    }

    private fun saveCheckIn(period: Period, feel: Feel?, symptoms: Set<Symptom>) {
        val editor = editors.getValue(period)
        val note = if (editor.synced) editor.text.text.toString() else savedCheckIns[period]?.note.orEmpty()
        val day = todayFlow.value
        write { repository.saveCheckIn(CheckIn(day, period, feel, symptoms, note)) }
    }

    /** Puts each saved note into its field once. Typing is never overwritten. */
    private fun syncNotes(state: TodayUiState) {
        if (!state.loaded) return
        state.sections.forEach { section ->
            val editor = editors.getValue(section.period)
            if (editor.synced) return@forEach
            editor.job?.cancel()
            editor.synced = true
            editor.rendered = section.note
            editor.text.setTextAndPlaceCursorAtEnd(section.note)
        }
    }

    private fun write(block: suspend () -> Unit) {
        viewModelScope.launch { writeNow(block) }
    }

    private suspend fun writeNow(block: suspend () -> Unit) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            eventChannel.send(TodayEvent.WriteFailed)
        }
    }

    private companion object {
        const val KEY_WEEK = "week_offset"
        const val KEY_DAY = "open_day"
        const val KEY_SKIN_PERIOD = "skin_period"
        const val NOTE_DEBOUNCE_MS = 600L
    }
}
