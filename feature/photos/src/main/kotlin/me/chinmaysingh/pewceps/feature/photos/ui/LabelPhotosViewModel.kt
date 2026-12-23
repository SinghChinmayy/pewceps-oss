package me.chinmaysingh.pewceps.feature.photos.ui

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.photos.ImportResult
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.core.photos.ProgressPhotoRepository
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoDates
import me.chinmaysingh.pewceps.feature.photos.navigation.LabelPhotosRoute
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

/** [done] of [total] files copied so far (failed ones count as done). */
data class ImportProgress(val done: Int, val total: Int)

data class LabelUiState(
    /** Oldest day first, oldest photo first inside a day. */
    val days: List<PhotoDay>,
    val progressLabel: String,
    /** 0..1: copied files while importing, labelled photos after. */
    val progress: Float,
    val importing: ImportProgress?,
    val failedCount: Int,
    val failedText: String?,
    val allSelected: Boolean,
)

sealed interface LabelEvent {
    data class Labelled(val count: Int, val pose: Pose) : LabelEvent

    data class DateSet(val count: Int, val dateText: String) : LabelEvent

    data object SaveFailed : LabelEvent

    data class Deleted(val count: Int) : LabelEvent

    data object DeleteFailed : LabelEvent

    /** The last photo on the screen was deleted, so the screen leaves. */
    data object AllDeleted : LabelEvent

    /** Every picked file failed: nothing was added, so the screen leaves. */
    data object AllImportsFailed : LabelEvent
}

private const val STARTED_KEY = "importStarted"
private const val BATCH_KEY = "batch"

/**
 * The Label photos screen. The batch is either the files picked just now (copied here, one at a time, so the
 * grid fills in as they land) or, with no Uris, the photos that were unlabelled when the screen opened.
 */
@HiltViewModel
class LabelPhotosViewModel internal constructor(
    private val savedState: SavedStateHandle,
    private val photos: ProgressPhotoRepository,
    private val dates: PhotoDateReader,
    private val clock: Clock,
    uris: List<String>,
    private val computeDispatcher: CoroutineDispatcher,
) : ViewModel() {
    @Inject
    constructor(
        savedState: SavedStateHandle,
        photos: ProgressPhotoRepository,
        dates: PhotoDateReader,
        clock: Clock,
    ) : this(savedState, photos, dates, clock, savedState.toRoute<LabelPhotosRoute>().uris, Dispatchers.Default)

    /** Ids on this screen; null until the unlabelled photos are read (banner mode only). */
    private val batch = MutableStateFlow<Set<String>?>(
        savedState.get<ArrayList<String>>(BATCH_KEY)?.toSet() ?: if (uris.isNotEmpty()) emptySet() else null,
    )
    private val importing = MutableStateFlow<ImportProgress?>(null)
    private val failed = MutableStateFlow(0)
    private val selectedState = MutableStateFlow<Set<String>>(emptySet())
    private val eventChannel = Channel<LabelEvent>(Channel.BUFFERED)

    private var lastTapped: String? = null
    private var undoAction: (suspend () -> Unit)? = null
    private var deleteJob: Job? = null

    val selected: StateFlow<Set<String>> = selectedState

    val events: Flow<LabelEvent> = eventChannel.receiveAsFlow()

    /** The batch's photos in screen order. Eager, so selection works before anyone collects the UI state. */
    private val items: StateFlow<List<ProgressPhoto>> = combine(
        photos.observeAll().catch { emit(emptyList()) },
        batch,
    ) { all, ids ->
        if (ids == null) {
            emptyList()
        } else {
            all.filter { it.id in ids }
                .sortedWith(compareBy<ProgressPhoto> { it.date }.thenBy { it.createdAt })
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val uiState: StateFlow<LabelUiState> = combine(items, importing, failed, selectedState) { list, import, failedCount, selection ->
        val labelled = list.count { it.pose != null }
        LabelUiState(
            days = groupByDay(list, clock, newestFirst = false),
            progressLabel = when {
                import != null -> "Importing ${import.done} of ${import.total}"
                list.isNotEmpty() && labelled == list.size -> "All ${list.size} labelled"
                else -> "$labelled of ${list.size} labelled"
            },
            progress = when {
                import != null -> import.done.toFloat() / import.total
                list.isEmpty() -> 0f
                else -> labelled.toFloat() / list.size
            },
            importing = import,
            failedCount = failedCount,
            failedText = failedCount.takeIf { it > 0 }?.let { if (it == 1) "1 photo couldn't be imported." else "$it photos couldn't be imported." },
            allSelected = list.isNotEmpty() && selection.containsAll(list.map { it.id }),
        )
    }
        .flowOn(computeDispatcher)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            LabelUiState(emptyList(), "0 of 0 labelled", 0f, null, 0, null, false),
        )

    init {
        if (uris.isNotEmpty()) {
            if (savedState.get<Boolean>(STARTED_KEY) != true) {
                savedState[STARTED_KEY] = true
                startImport(uris)
            }
        } else if (batch.value == null) {
            viewModelScope.launch {
                val unlabelled = runCatching { photos.observeAll().first().filter { it.pose == null }.map { it.id }.toSet() }
                    .getOrDefault(emptySet())
                setBatch(unlabelled)
            }
        }
    }

    private fun setBatch(ids: Set<String>) {
        batch.value = ids
        savedState[BATCH_KEY] = ArrayList(ids)
    }

    private fun startImport(uris: List<String>) {
        viewModelScope.launch {
            importing.value = ImportProgress(0, uris.size)
            var added = 0
            uris.forEachIndexed { index, text ->
                val uri = Uri.parse(text)
                val result = try {
                    val date = dates.dateTaken(uri) ?: LocalDate.now(clock)
                    photos.import(listOf(uri), null, date)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    ImportResult(emptyList(), listOf(uri))
                }
                added += result.added.size
                failed.update { it + result.failed.size }
                if (result.added.isNotEmpty()) setBatch(batch.value.orEmpty() + result.added.map { it.id })
                importing.value = ImportProgress(index + 1, uris.size)
            }
            importing.value = null
            if (added == 0) eventChannel.send(LabelEvent.AllImportsFailed)
        }
    }

    /** Tap: one photo in or out of the selection. */
    fun toggle(id: String) {
        lastTapped = id
        selectedState.update { if (id in it) it - id else it + id }
    }

    /** Long-press: everything between the last tapped photo and [id], inclusive, joins the selection. */
    fun selectRangeTo(id: String) {
        val order = items.value.map { it.id }
        val to = order.indexOf(id)
        val from = lastTapped?.let(order::indexOf)?.takeIf { it >= 0 } ?: to
        if (to < 0) return
        val range = order.subList(minOf(from, to), maxOf(from, to) + 1)
        lastTapped = id
        selectedState.update { it + range }
    }

    /** Selects every photo here, or clears when they are all selected already. */
    fun selectAll() {
        val ids = items.value.map { it.id }
        lastTapped = null
        selectedState.update { if (it.containsAll(ids)) emptySet() else ids.toSet() }
    }

    /** Gives [pose] to every selected photo, clears the selection, and remembers how to undo it. */
    fun label(pose: Pose) {
        val ids = selectedState.value
        if (ids.isEmpty()) return
        val before = items.value.filter { it.id in ids }.associate { it.id to it.pose }
        viewModelScope.launch {
            try {
                before.keys.forEach { photos.setPose(it, pose) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                eventChannel.send(LabelEvent.SaveFailed)
                return@launch
            }
            undoAction = {
                before.forEach { (id, old) -> photos.setPose(id, old) }
                selectedState.value = before.keys
            }
            selectedState.value = emptySet()
            eventChannel.send(LabelEvent.Labelled(before.size, pose))
        }
    }

    /** Sets [date] on every selected photo. The selection stays, so a pose can follow. */
    fun changeDate(date: LocalDate) {
        val ids = selectedState.value
        if (ids.isEmpty()) return
        val before = items.value.filter { it.id in ids }.associate { it.id to it.date }
        viewModelScope.launch {
            try {
                before.keys.forEach { photos.setDate(it, date) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                eventChannel.send(LabelEvent.SaveFailed)
                return@launch
            }
            undoAction = { before.forEach { (id, old) -> photos.setDate(id, old) } }
            eventChannel.send(LabelEvent.DateSet(before.size, PhotoDates.fullDate(date, clock)))
        }
    }

    /**
     * Deletes every selected photo (row and file). On success the selection clears; on a failure whatever
     * was already deleted leaves the selection and the rest stays selected. Not undoable.
     */
    fun deleteSelected() {
        val ids = selectedState.value
        if (ids.isEmpty() || deleteJob?.isActive == true) return
        val targets = items.value.map { it.id }.filter { it in ids }
        if (targets.isEmpty()) return
        deleteJob = viewModelScope.launch {
            val deleted = mutableSetOf<String>()
            try {
                targets.forEach {
                    photos.delete(it)
                    deleted += it
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                afterDelete(deleted)
                eventChannel.send(LabelEvent.DeleteFailed)
                return@launch
            }
            afterDelete(deleted)
            selectedState.value = emptySet()
            val nothingLeft = importing.value == null && items.value.none { it.id !in deleted }
            eventChannel.send(if (nothingLeft) LabelEvent.AllDeleted else LabelEvent.Deleted(deleted.size))
        }
    }

    private fun afterDelete(deleted: Set<String>) {
        if (deleted.isEmpty()) return
        undoAction = null
        lastTapped = null
        selectedState.update { it - deleted }
        batch.value?.let { setBatch(it - deleted) }
    }

    /** Reverts the last label or date change. */
    fun undo() {
        val action = undoAction ?: return
        undoAction = null
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                eventChannel.send(LabelEvent.SaveFailed)
            }
        }
    }

    /** The date the picker opens on: the selection's shared date, else today. */
    fun pickerDate(): LocalDate {
        val chosen = items.value.filter { it.id in selectedState.value }.map { it.date }.distinct()
        return chosen.singleOrNull() ?: LocalDate.now(clock)
    }

    fun selectionLabel(selection: Set<String>): String =
        if (selection.isEmpty()) "None selected" else "${selection.size} selected"
}
