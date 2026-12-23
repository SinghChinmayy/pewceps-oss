package me.chinmaysingh.pewceps.feature.photos.camera

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.core.photos.ProgressPhotoRepository
import me.chinmaysingh.pewceps.feature.photos.navigation.CameraRoute
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

/**
 * State of one camera visit: pose, timer, ghost level, countdown and the shot waiting for Save or Retake.
 * Timer and overlay choices live only here, so each visit starts with them off. CameraX itself is driven by the
 * screen; this class only tells it when to take the picture ([CameraEvent.CaptureNow]).
 */
@HiltViewModel
class CameraViewModel internal constructor(
    initialPose: Pose?,
    private val photos: ProgressPhotoRepository,
    private val clock: Clock,
    private val tilt: TiltSource,
    group: PoseGroup? = null,
) : ViewModel() {
    @Inject
    constructor(
        savedState: SavedStateHandle,
        photos: ProgressPhotoRepository,
        clock: Clock,
        tilt: TiltSource,
    ) : this(
        savedState.toRoute<CameraRoute>().pose?.let(Pose::fromKey),
        photos,
        clock,
        tilt,
        PoseGroup.fromKey(savedState.toRoute<CameraRoute>().group),
    )

    /**
     * The rail set. An explicit [group] wins; without one a start pose in the skin group opens the skin rail (so
     * Compare's "take photo" on a face pose lands on the face poses); otherwise the body set, with no face poses.
     */
    private val poses: List<Pose> = if ((group ?: initialPose?.group) == PoseGroup.SKIN) SkinCameraPoses else BodyCameraPoses

    private val state = MutableStateFlow(
        CameraUiState(pose = initialPose?.takeIf { it in poses } ?: poses.first(), poses = poses),
    )
    private val eventChannel = Channel<CameraEvent>(Channel.BUFFERED)
    private var countdownJob: Job? = null
    private var ghostJob: Job? = null
    private var tiltJob: Job? = null
    private var noteJob: Job? = null

    /** The pitch at the moment the shutter fired, carried into the [CapturedPhoto] when the JPEG arrives. */
    private var shutterTiltDeg: Double? = null

    val uiState: StateFlow<CameraUiState> = state.asStateFlow()
    val events: Flow<CameraEvent> = eventChannel.receiveAsFlow()

    /**
     * The live pitch (see [TiltSource]). The sensor runs only while something collects this, so the screen collects it
     * while resumed and nothing else does. Null before the first reading or without a sensor.
     */
    val pitch: StateFlow<Float?> = tilt.pitch.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    /** The angle plate state. Changes only when the cue itself changes, never at sensor rate. */
    val cue: StateFlow<AngleCue> = combine(pitch, state.map { it.savedTiltDeg }.distinctUntilChanged(), ::angleCue)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), AngleCue.NoSensor)

    init {
        loadGhost(state.value.pose)
    }

    fun selectPose(pose: Pose) {
        if (pose !in poses || state.value.review != null || state.value.sessionOpen) return
        cancelCountdown()
        state.update { it.copy(pose = pose, overlayPhoto = null, savedTiltDeg = null, ghostLoading = true) }
        loadGhost(pose)
    }

    fun setTimer(option: TimerOption) = state.update { it.copy(timer = option) }

    /** Picks a ghost strength. Any level but None is remembered for the Overlay button. */
    fun setGhostLevel(level: GhostLevel) =
        state.update { it.copy(ghostLevel = level, lastGhostLevel = if (level == GhostLevel.None) it.lastGhostLevel else level) }

    /**
     * The Overlay button: sets None, and a second tap restores the last non-None level. A pose with no earlier photo has
     * no ghost to switch, so the button only says why.
     */
    fun toggleOverlay() {
        val current = state.value
        if (current.ghostLoading) return
        if (current.overlayPhoto == null) {
            eventChannel.trySend(CameraEvent.NoEarlierPhoto(current.pose))
            return
        }
        setGhostLevel(if (current.ghostLevel == GhostLevel.None) current.lastGhostLevel else GhostLevel.None)
    }

    /** The user tapped the first-photo hint away; it stays away for this pose until the next visit. */
    fun dismissHint() = state.update { it.copy(dismissedHints = it.dismissedHints + it.pose) }

    /** The shutter: cancels a running countdown, else starts one (timer on) or captures at once. */
    fun onShutter() {
        val current = state.value
        if (current.counting) {
            cancelCountdown()
            return
        }
        if (!current.canTakePhoto) return
        if (current.timer == TimerOption.OFF) {
            captureNow()
        } else {
            startCountdown(current.timer.seconds)
        }
    }

    /** Leaving the screen, opening a sheet, going to the background or a camera error. Safe to call any time. */
    fun cancelCountdown() {
        countdownJob?.cancel()
        countdownJob = null
        state.update { if (it.countdown == null) it else it.copy(countdown = null) }
    }

    fun onCameraStarting() = setCamera(CameraStatus.Starting)

    fun onCameraReady() = setCamera(CameraStatus.Ready)

    fun onCameraError() = setCamera(CameraStatus.Error)

    fun onNoCamera() = setCamera(CameraStatus.NoCamera)

    /** The JPEG from CameraX: open the review for it. */
    fun onCaptured(bytes: ByteArray) {
        state.update { it.copy(capturing = false, review = ReviewDraft(CapturedPhoto(bytes, shutterTiltDeg), it.pose, LocalDate.now(clock))) }
    }

    fun onCaptureFailed() {
        state.update { it.copy(capturing = false) }
        eventChannel.trySend(CameraEvent.SaveFailed(lowStorage = false))
    }

    /** The review screen's Pose row. Only the draft changes; the live camera pose is set when the photo is saved. */
    fun setReviewPose(pose: Pose) = state.update { s -> s.copy(review = s.review?.copy(pose = pose)) }

    /** The review screen's Date row. Today at most; a later day is ignored (the picker does not offer one either). */
    fun setReviewDate(date: LocalDate) {
        if (date.isAfter(LocalDate.now(clock))) return
        state.update { s -> s.copy(review = s.review?.copy(date = date)) }
    }

    /** The review screen's Note field, cut at [ProgressPhoto.MaxNoteLength] characters as it is typed. */
    fun setReviewNote(text: String) =
        state.update { s -> s.copy(review = s.review?.copy(note = text.take(ProgressPhoto.MaxNoteLength))) }

    /** Retake and back on the review: throw the unsaved shot away, nothing was written. Ignored while a save runs. */
    fun retake() = state.update { if (it.saving) it else it.copy(review = null) }

    /** Save on the review screen: writes the photo with the draft's pose, date, note and angle, then back to the camera. */
    fun save() {
        val current = state.value
        val draft = current.review ?: return
        if (current.saving) return
        state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val saved = photos.add(draft.shot.bytes, draft.pose, draft.date, draft.note.trim().ifBlank { null }, draft.tiltDeg)
                state.update {
                    // The camera comes back on the next pose with no photo this visit (auto-advance), else on the pose
                    // the photo was saved under, with that pose's ghost.
                    val session = it.session + saved
                    val next = if (it.autoAdvance) nextUnshotPose(draft.pose, session.mapNotNullTo(mutableSetOf()) { p -> p.pose }, poses) else draft.pose
                    val done = it.copy(saving = false, review = null, session = session, sessionOpen = false, viewingId = null)
                    if (it.pose == next) done else done.copy(pose = next, overlayPhoto = null, savedTiltDeg = null, ghostLoading = true)
                }
                eventChannel.send(CameraEvent.Saved(draft.pose))
                loadGhost(state.value.pose)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Back to the live camera; nothing was half-saved (the repository removes the file).
                state.update { it.copy(saving = false, review = null) }
                eventChannel.send(CameraEvent.SaveFailed(lowStorage = e.isOutOfSpace()))
            }
        }
    }

    fun setAutoAdvance(on: Boolean) = state.update { it.copy(autoAdvance = on) }

    /** Opens the review on a saved photo of this visit ([id], else the newest). Ignored with an empty session or unknown [id]. */
    fun openSession(id: String? = null) {
        val session = state.value.session
        val target = (if (id == null) session.lastOrNull() else session.firstOrNull { it.id == id }) ?: return
        cancelCountdown()
        state.update { it.copy(sessionOpen = true, viewingId = target.id) }
    }

    /** Switches the review to the saved photo [id], or to the unsaved shot when null and there is one. */
    fun viewSessionShot(id: String?) {
        val current = state.value
        if (id == null) {
            if (current.review != null) state.update { it.copy(sessionOpen = false, viewingId = null) }
        } else if (current.session.any { it.id == id }) {
            state.update { it.copy(sessionOpen = true, viewingId = id) }
        }
    }

    /** Done and back on a saved photo: to the unsaved shot if there is one, else the live camera. */
    fun leaveSessionView() = state.update { it.copy(sessionOpen = false, viewingId = null) }

    /** Relabels a saved photo of this visit. The strip, the check marks and the ghost follow once it is written. */
    fun relabel(id: String, pose: Pose) {
        editSaved(id) {
            photos.setPose(id, pose)
            state.update { s -> s.copy(session = s.session.map { if (it.id == id) it.copy(pose = pose) else it }) }
            loadGhost(state.value.pose)
        }
    }

    /** Changes the date of a saved photo of this visit. Today at most; a later day is ignored. */
    fun setSavedDate(id: String, date: LocalDate) {
        if (date.isAfter(LocalDate.now(clock))) return
        editSaved(id) {
            photos.setDate(id, date)
            state.update { s -> s.copy(session = s.session.map { if (it.id == id) it.copy(date = date) else it }) }
        }
    }

    /** Changes the note of a saved photo of this visit, written as it is typed (one write at a time, in order). */
    fun setSavedNote(id: String, text: String) {
        val clean = text.trim().take(ProgressPhoto.MaxNoteLength).ifBlank { null }
        val shot = state.value.session.firstOrNull { it.id == id } ?: return
        // The review field reports its starting text once; that is not an edit.
        if (shot.note == clean && noteJob?.isActive != true) return
        val previous = noteJob
        noteJob = editSaved(id) {
            previous?.join()
            photos.updateNote(id, clean)
            state.update { s -> s.copy(session = s.session.map { if (it.id == id) it.copy(note = clean) else it }) }
        }
    }

    /**
     * Deletes a saved photo of this visit (row, then file). The review moves to the photo before it, else the one after,
     * else back to the unsaved shot or the live camera.
     */
    fun deleteSessionShot(id: String) {
        val index = state.value.session.indexOfFirst { it.id == id }
        if (index < 0) return
        viewModelScope.launch {
            try {
                photos.delete(id)
                state.update { s ->
                    val session = s.session.filterNot { it.id == id }
                    if (s.viewingId != id) return@update s.copy(session = session)
                    val neighbour = session.getOrNull(index - 1) ?: session.getOrNull(index)
                    s.copy(session = session, sessionOpen = neighbour != null, viewingId = neighbour?.id)
                }
                loadGhost(state.value.pose)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                eventChannel.send(CameraEvent.DeleteFailed)
            }
        }
    }

    /** Runs a repository write for a saved photo of this visit; a failure keeps the old values and shows a snackbar. */
    private fun editSaved(id: String, write: suspend () -> Unit): Job? {
        if (state.value.session.none { it.id == id }) return null
        return viewModelScope.launch {
            try {
                write()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                eventChannel.send(CameraEvent.EditFailed)
            }
        }
    }

    private fun setCamera(status: CameraStatus) {
        if (status != CameraStatus.Ready) cancelCountdown()
        state.update { it.copy(camera = status, capturing = if (status == CameraStatus.Ready) it.capturing else false) }
    }

    private fun captureNow() {
        shutterTiltDeg = pitch.value?.let { Math.round(it * 10.0) / 10.0 }
        state.update { it.copy(capturing = true) }
        eventChannel.trySend(CameraEvent.CaptureNow)
    }

    private fun startCountdown(seconds: Int) {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            for (left in seconds downTo 1) {
                state.update { it.copy(countdown = left) }
                eventChannel.send(CameraEvent.Tick)
                delay(1_000)
            }
            state.update { it.copy(countdown = null) }
            captureNow()
        }
    }

    private fun loadGhost(pose: Pose) {
        ghostJob?.cancel()
        ghostJob = viewModelScope.launch {
            val file = try {
                photos.latestForPose(pose)?.file
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            state.update { if (it.pose == pose) it.copy(overlayPhoto = file, ghostLoading = false) else it }
        }
        tiltJob?.cancel()
        tiltJob = viewModelScope.launch {
            val saved = try {
                photos.newestWithTiltForPose(pose)?.tiltDeg
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            state.update { if (it.pose == pose) it.copy(savedTiltDeg = saved) else it }
        }
    }

    private fun Exception.isOutOfSpace() = this is IOException && message?.contains("No space left", ignoreCase = true) == true
}
