package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import me.chinmaysingh.pewceps.feature.photos.compare.comparePoseFor
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.core.photos.ProgressPhotoRepository
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoDates
import java.io.File
import java.time.Clock
import javax.inject.Inject

sealed interface PhotosBody {
    /** Before the first Room emission: the frame only. */
    data object Loading : PhotosBody

    data object Error : PhotosBody

    /** No photo at all. */
    data object Empty : PhotosBody

    /** Photos exist but none match the chosen filter. */
    data object EmptyFilter : PhotosBody

    /** [banner] is "7 photos have no pose", or null when it should not show. */
    data class Content(val days: List<PhotoDay>, val banner: String?) : PhotosBody
}

data class PhotosUiState(
    val filter: PhotoFilter,
    val unlabelledCount: Int,
    val body: PhotosBody,
    /** The pose the Compare action opens, or null when the action is hidden. */
    val comparePose: Pose? = null,
    /** Stack mode: same-pose photos of one day fold into one tile. */
    val stacked: Boolean = false,
    /** The stack whose sheet is open, or null. */
    val openStack: StackItem? = null,
    val selection: PhotoSelection = PhotoSelection(),
    /** The library chip: null is All, otherwise only photos whose pose is in that group (unlabelled ones show under All only). */
    val group: PoseGroup? = null,
    /** One entry per pose (every pose, whatever the group), for the pose picker sheet. Empty until photos load. */
    val poseSummaries: List<PoseSummary> = emptyList(),
)

/** A note another screen leaves for the home screen's snackbar. */
enum class PhotosMessage(val key: String) {
    PhotoDeleted("photo_deleted"),
    ImportFailed("import_failed"),
    ;

    companion object {
        fun fromKey(key: String?): PhotosMessage? = entries.firstOrNull { it.key == key }
    }
}

internal const val PHOTOS_MESSAGE_KEY = "message"
private const val FILTER_KEY = "filter"

/** Also the name of the [PhotosRoute] argument, so the route's value is the first one the view model reads. */
private const val GROUP_KEY = "group"
private const val STACKED_KEY = "stacked"
private const val OPEN_STACK_KEY = "open_stack"
private const val SELECTING_KEY = "selecting"
private const val SELECTED_KEY = "selected"

@HiltViewModel
class PhotosViewModel internal constructor(
    private val savedState: SavedStateHandle,
    private val photos: ProgressPhotoRepository,
    private val clock: Clock,
    private val computeDispatcher: CoroutineDispatcher,
) : ViewModel() {
    @Inject
    constructor(
        savedState: SavedStateHandle,
        photos: ProgressPhotoRepository,
        clock: Clock,
    ) : this(savedState, photos, clock, Dispatchers.Default)

    private val filterKey: StateFlow<String> = savedState.getStateFlow(FILTER_KEY, PhotoFilter.All.key)

    /** A `PoseGroup.key`, or null for All. Starts from the route argument. */
    private val groupKey: StateFlow<String?> = savedState.getStateFlow<String?>(GROUP_KEY, null)
    private val filters: Flow<Pair<String, PoseGroup?>> =
        combine(filterKey, groupKey) { filter, group -> filter to PoseGroup.fromKey(group) }
    private val stackedFlow: StateFlow<Boolean> = savedState.getStateFlow(STACKED_KEY, false)
    private val openStackKey: StateFlow<String?> = savedState.getStateFlow<String?>(OPEN_STACK_KEY, null)
    private val selectingFlow: StateFlow<Boolean> = savedState.getStateFlow(SELECTING_KEY, false)
    private val selectedFlow: StateFlow<ArrayList<String>> = savedState.getStateFlow(SELECTED_KEY, ArrayList())
    private val deletingFlow = MutableStateFlow(false)
    private val retryTick = MutableStateFlow(0)
    private val refreshTick = MutableStateFlow(0)

    private sealed interface Raw {
        class Data(val photos: List<ProgressPhoto>) : Raw

        data object Failed : Raw
    }

    /** The state without selection, and the ids of every photo (null while the photos are not readable). */
    private class Built(val state: PhotosUiState, val existingIds: Set<String>?)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val raw: Flow<Raw> = retryTick.flatMapLatest {
        photos.observeAll().map { Raw.Data(it) as Raw }.catch { emit(Raw.Failed) }
    }

    val uiState: StateFlow<PhotosUiState> = combine(raw, filters, refreshTick, stackedFlow, openStackKey) { raw, (key, group), _, stacked, openKey ->
        when (raw) {
            is Raw.Data -> Built(build(raw.photos, PhotoFilter.fromKey(key), group, stacked, openKey), raw.photos.mapTo(HashSet()) { it.id })
            Raw.Failed -> Built(PhotosUiState(PhotoFilter.fromKey(key), 0, PhotosBody.Error, stacked = stacked, group = group), null)
        }
    }
        .combine(selectingFlow) { built, selecting -> built to selecting }
        .combine(selectedFlow) { (built, selecting), selected -> withSelection(built, selecting, selected) }
        .combine(deletingFlow) { state, deleting -> state.copy(selection = state.selection.copy(deleting = deleting)) }
        .flowOn(computeDispatcher)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            PhotosUiState(
                PhotoFilter.fromKey(savedState[FILTER_KEY]),
                0,
                PhotosBody.Loading,
                stacked = savedState[STACKED_KEY] ?: false,
                selection = PhotoSelection(
                    active = savedState[SELECTING_KEY] ?: false,
                    ids = savedState.get<ArrayList<String>>(SELECTED_KEY).orEmpty().toSet(),
                ),
                group = PoseGroup.fromKey(savedState[GROUP_KEY]),
            ),
        )

    /** The snackbar another screen asked for, or null. Call [messageShown] once it is on screen. */
    val message: StateFlow<PhotosMessage?> = savedState.getStateFlow<String?>(PHOTOS_MESSAGE_KEY, null)
        .map(PhotosMessage::fromKey)
        .stateIn(viewModelScope, SharingStarted.Eagerly, PhotosMessage.fromKey(savedState[PHOTOS_MESSAGE_KEY]))

    fun selectFilter(key: String) {
        savedState[FILTER_KEY] = PhotoFilter.fromKey(key).key
    }

    /**
     * The All / Body / Skin chip: [key] is a `PoseGroup.key`, anything else (or null) is All. A pose filter that does
     * not belong to the new group, and Unlabelled outside All, fall back to All.
     */
    fun selectGroup(key: String?) {
        val group = PoseGroup.fromKey(key)
        savedState[GROUP_KEY] = group?.key
        val filter = PhotoFilter.fromKey(filterKey.value)
        if (!filter.isValidIn(group)) savedState[FILTER_KEY] = PhotoFilter.All.key
    }

    fun setStacked(on: Boolean) {
        savedState[STACKED_KEY] = on
        savedState[OPEN_STACK_KEY] = null
    }

    /** Opens the sheet of the stack with this [StackItem.key]; a key that matches no stack opens nothing. */
    fun openStack(key: String) {
        if (selectingFlow.value) return
        savedState[OPEN_STACK_KEY] = key
    }

    fun closeStack() {
        savedState[OPEN_STACK_KEY] = null
    }

    private val eventChannel = Channel<PhotosEvent>(Channel.BUFFERED)
    private var deleteJob: Job? = null

    val events: Flow<PhotosEvent> = eventChannel.receiveAsFlow()

    /** Long-press on the item with this [GridItem.key]: enters selection mode with that item (a whole stack) selected. */
    fun startSelecting(key: String) {
        val ids = shownItem(key)?.photoIds ?: return
        savedState[SELECTING_KEY] = true
        setSelected(selectedFlow.value + ids)
    }

    /** Tap while selecting: the item (a whole stack) in or out of the selection. */
    fun toggleSelected(key: String) {
        val ids = shownItem(key)?.photoIds ?: return
        val current = selectedFlow.value
        // A stack toggles as one: all its photos out when all are in, otherwise all in.
        setSelected(if (current.containsAll(ids)) current - ids.toSet() else current + ids)
    }

    /** Leaves selection mode and forgets the selection. */
    fun exitSelection() {
        savedState[SELECTING_KEY] = false
        setSelected(emptyList())
    }

    /**
     * Deletes every selected photo (row and file), shown or not. On success selection mode ends. On a failure the
     * photos already deleted leave the selection and the rest stays selected. A second call while one runs is ignored.
     */
    fun deleteSelected() {
        val ids = selectedFlow.value
        if (ids.isEmpty() || deleteJob?.isActive == true) return
        deletingFlow.value = true
        deleteJob = viewModelScope.launch {
            val deleted = mutableListOf<String>()
            try {
                ids.forEach {
                    photos.delete(it)
                    deleted += it
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                setSelected(selectedFlow.value - deleted.toSet())
                deletingFlow.value = false
                eventChannel.send(PhotosEvent.DeleteFailed)
                return@launch
            }
            exitSelection()
            deletingFlow.value = false
            eventChannel.send(PhotosEvent.Deleted(deleted.size))
        }
    }

    fun retry() = retryTick.update { it + 1 }

    /** Recomputes "Today" labels when the app comes back to the foreground. */
    fun refresh() = refreshTick.update { it + 1 }

    fun messageShown() {
        savedState[PHOTOS_MESSAGE_KEY] = null
    }

    private fun setSelected(ids: Collection<String>) {
        savedState[SELECTED_KEY] = ArrayList(ids.distinct())
    }

    /** Ids of every photo the grid shows now, whether as a tile or inside a stack. */
    private fun shownPhotoIds(): List<String> = shownItems().flatMap { it.photoIds }

    private fun shownItems(): List<GridItem> =
        (uiState.value.body as? PhotosBody.Content)?.days?.flatMap { it.items }.orEmpty()

    /** The grid item with this [key] among the photos shown now, or null. */
    private fun shownItem(key: String): GridItem? = shownItems().firstOrNull { it.key == key }

    /**
     * Adds the selection. Ids of photos that no longer exist are dropped (and forgotten), and selection mode ends when
     * no photo is left. While the photos are unreadable the saved selection is kept as it is.
     */
    private fun withSelection(built: Built, selecting: Boolean, saved: List<String>): PhotosUiState {
        val existing = built.existingIds
        val ids = if (existing == null) saved else saved.filter { it in existing }
        val active = selecting && (existing == null || existing.isNotEmpty())
        if (ids.size != saved.size) savedState[SELECTED_KEY] = ArrayList(ids)
        if (selecting && !active) savedState[SELECTING_KEY] = false
        val selected = ids.toSet()
        return built.state.copy(
            selection = PhotoSelection(active = active, ids = selected),
        )
    }

    private fun build(all: List<ProgressPhoto>, requested: PhotoFilter, group: PoseGroup?, stacked: Boolean, openKey: String?): PhotosUiState {
        val state = buildFor(all, requested, group, stacked, openKey).copy(poseSummaries = poseSummaries(all, clock))
        // A sheet for a stack that no longer exists (photo deleted, key unknown) is forgotten.
        if (openKey != null && state.openStack == null) savedState[OPEN_STACK_KEY] = null
        return state
    }

    private fun buildFor(all: List<ProgressPhoto>, requested: PhotoFilter, group: PoseGroup?, stacked: Boolean, openKey: String?): PhotosUiState {
        // The group chip narrows first: a photo with no pose belongs to no group, so it shows under All only.
        val inGroup = if (group == null) all else all.filter { it.pose?.group == group }
        val comparePose = comparePoseFor(inGroup, requested)
        // No photo at all keeps the full empty state; an empty Body or Skin chip keeps the chips and says which is empty.
        if (all.isEmpty() && group == null) return PhotosUiState(requested, 0, PhotosBody.Empty, stacked = stacked)
        val unlabelled = all.count { it.pose == null }
        // "Unlabelled" has no chip at 0 or outside All, and a pose of another group has none, so the selection falls back to All.
        val filter = if (requested.isValidIn(group) && !(requested == PhotoFilter.Unlabelled && unlabelled == 0)) requested else PhotoFilter.All
        if (filter != requested) savedState[FILTER_KEY] = filter.key
        val shown = when (filter) {
            PhotoFilter.All -> inGroup
            PhotoFilter.Unlabelled -> all.filter { it.pose == null }
            is PhotoFilter.Of -> all.filter { it.pose == filter.pose }
        }
        if (shown.isEmpty()) return PhotosUiState(filter, unlabelled, PhotosBody.EmptyFilter, comparePose, stacked, group = group)
        val banner = if (group == null && filter != PhotoFilter.Unlabelled && unlabelled > 0) {
            if (unlabelled == 1) "1 photo has no pose" else "$unlabelled photos have no pose"
        } else {
            null
        }
        val days = groupByDay(shown, clock, newestFirst = true, stack = stacked)
        val open = openKey?.let { key -> days.firstNotNullOfOrNull { day -> day.items.firstOrNull { it.key == key } as? StackItem } }
        return PhotosUiState(filter, unlabelled, PhotosBody.Content(days, banner), comparePose, stacked, open, group = group)
    }
}

/** The pose picker's tile for [pose]: how many photos, the newest one's file and its short date. [count] 0 means none yet. */
data class PoseSummary(val pose: Pose, val count: Int, val latestFile: File?, val latestDate: String?)

/** One [PoseSummary] per pose in display order. "Newest" is newest date, then newest created. */
internal fun poseSummaries(all: List<ProgressPhoto>, clock: Clock): List<PoseSummary> {
    val byPose = all.filter { it.pose != null }.groupBy { it.pose }
    return Pose.entries.map { pose ->
        val photos = byPose[pose].orEmpty()
        val latest = photos.maxWithOrNull(compareBy<ProgressPhoto> { it.date }.thenBy { it.createdAt })
        PoseSummary(pose, photos.size, latest?.file, latest?.let { PhotoDates.shortDate(it.date, clock) })
    }
}

/** True when this filter has a chip under [group]: any pose of that group, All, and Unlabelled only under All. */
internal fun PhotoFilter.isValidIn(group: PoseGroup?): Boolean = when (this) {
    PhotoFilter.All -> true
    PhotoFilter.Unlabelled -> group == null
    is PhotoFilter.Of -> group == null || pose.group == group
}

/** Groups already-ordered [photos] into day sections, keeping their order. */
internal fun groupByDay(photos: List<ProgressPhoto>, clock: Clock, newestFirst: Boolean, stack: Boolean = false): List<PhotoDay> {
    val dayOrder = if (newestFirst) compareByDescending<Long> { it } else compareBy { it }
    return photos.groupBy { it.date.toEpochDay() }
        .toSortedMap(dayOrder)
        .map { (epochDay, list) ->
            val date = list.first().date
            val dateText = PhotoDates.fullDate(date, clock)
            val tileOf = { photo: ProgressPhoto -> PhotoTile(photo.id, photo.file, photo.pose, dateText) }
            val tiles = list.map(tileOf)
            PhotoDay(
                key = epochDay,
                label = PhotoDates.dateLabel(date, clock),
                count = photoCount(list.size),
                tiles = tiles,
                items = if (stack) stackByPoseAndDay(list, tileOf) else tiles.map(::SingleItem),
            )
        }
}
