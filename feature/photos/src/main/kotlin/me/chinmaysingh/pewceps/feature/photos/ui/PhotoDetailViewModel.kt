package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.feature.photos.compare.CompareTarget
import me.chinmaysingh.pewceps.feature.photos.compare.compareTargetFor
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.core.photos.ProgressPhotoRepository
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoDates
import me.chinmaysingh.pewceps.feature.photos.navigation.PhotoDetailRoute
import java.io.File
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

sealed interface PhotoDetailState {
    data object Loading : PhotoDetailState

    data class Content(
        val id: String,
        val file: File,
        val pose: Pose?,
        val date: LocalDate,
        /** "Tue 8 Dec". */
        val dateText: String,
        /** The photo's note, or null when it has none. */
        val note: String?,
        /** What the Compare row opens, or null when this photo cannot be compared (no pose, or no second photo). */
        val compare: CompareTarget? = null,
    ) : PhotoDetailState

    /** The photo is not there (deleted elsewhere): the screen leaves. */
    data object Gone : PhotoDetailState

    /** This screen deleted it: the screen leaves and Photos home says so. */
    data object Deleted : PhotoDetailState

    data object Error : PhotoDetailState
}

sealed interface PhotoDetailEvent {
    data object SaveFailed : PhotoDetailEvent

    data object DeleteFailed : PhotoDetailEvent
}

@HiltViewModel
class PhotoDetailViewModel internal constructor(
    private val id: String,
    private val photos: ProgressPhotoRepository,
    private val clock: Clock,
    private val computeDispatcher: CoroutineDispatcher,
) : ViewModel() {
    @Inject
    constructor(
        savedState: SavedStateHandle,
        photos: ProgressPhotoRepository,
        clock: Clock,
    ) : this(savedState.toRoute<PhotoDetailRoute>().id, photos, clock, Dispatchers.Default)

    private val deleting = MutableStateFlow(false)
    private val confirm = MutableStateFlow(false)
    private val eventChannel = Channel<PhotoDetailEvent>(Channel.BUFFERED)

    /** True while the "Delete this photo?" dialog is open. */
    val confirmingDelete: StateFlow<Boolean> = confirm.asStateFlow()

    val events: Flow<PhotoDetailEvent> = eventChannel.receiveAsFlow()

    val uiState: StateFlow<PhotoDetailState> = combine(
        photos.observeAll()
            .map { list -> list.firstOrNull { it.id == id }?.let { it to compareTargetFor(it, list) } }
            .map<_, Result<Pair<ProgressPhoto, CompareTarget?>?>> { Result.success(it) }
            .catch { emit(Result.failure(it)) },
        deleting,
    ) { result, isDeleting ->
        val found = result.getOrElse { return@combine PhotoDetailState.Error }
        val photo = found?.first
        when {
            photo != null -> PhotoDetailState.Content(
                id = photo.id,
                file = photo.file,
                pose = photo.pose,
                date = photo.date,
                dateText = PhotoDates.fullDate(photo.date, clock),
                note = photo.note,
                compare = found.second,
            )
            isDeleting -> PhotoDetailState.Deleted
            else -> PhotoDetailState.Gone
        }
    }
        .flowOn(computeDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PhotoDetailState.Loading)

    fun setPose(pose: Pose) = save { photos.setPose(id, pose) }

    fun setDate(date: LocalDate) = save { photos.setDate(id, date) }

    /** Saves the note; the repository trims, cuts at 200 characters and turns blank into no note. */
    fun setNote(text: String) = save { photos.updateNote(id, text) }

    fun askDelete() {
        confirm.value = true
    }

    fun cancelDelete() {
        confirm.value = false
    }

    fun confirmDelete() {
        confirm.value = false
        viewModelScope.launch {
            deleting.value = true
            try {
                photos.delete(id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                deleting.value = false
                eventChannel.send(PhotoDetailEvent.DeleteFailed)
            }
        }
    }

    private fun save(write: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                write()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                eventChannel.send(PhotoDetailEvent.SaveFailed)
            }
        }
    }
}
