package me.chinmaysingh.pewceps.feature.photos.camera

import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.feature.photos.ui.NoteCounterFrom
import java.io.File
import java.time.LocalDate

/** Self-timer choices (design m3 2.3). */
enum class TimerOption(val seconds: Int, val wheelLabel: String, val buttonLabel: String?) {
    OFF(0, "Off", null),
    THREE(3, "00:03", "3 s"),
    TEN(10, "00:10", "10 s"),
}

/** What the camera hardware is doing. The permission is a separate question, answered by [CameraPermission]. */
enum class CameraStatus { Starting, Ready, Error, NoCamera }

/**
 * A JPEG just taken and not saved yet. [tiltDeg] is the phone pitch (one decimal) when the shutter fired, null without a
 * sensor. Compared by identity, so a new shot is always a new value.
 */
class CapturedPhoto(val bytes: ByteArray, val tiltDeg: Double? = null)

/**
 * The review screen's form for a [shot] that is not saved yet: the pose and date it will be saved with (editable here)
 * and the note being typed. Nothing is written until Save.
 */
data class ReviewDraft(
    val shot: CapturedPhoto,
    val pose: Pose,
    val date: LocalDate,
    val note: String = "",
) {
    /** The phone angle caught at the shutter, null without a sensor. */
    val tiltDeg: Double? get() = shot.tiltDeg

    /** The "n/200" counter shows only from 180 characters. */
    val showNoteCounter: Boolean get() = note.length >= NoteCounterFrom
}

data class CameraUiState(
    val pose: Pose = Pose.FRONT,
    /** The poses this visit offers on the rail and the review: the body set, or the skin set (the three face poses). */
    val poses: List<Pose> = BodyCameraPoses,
    val timer: TimerOption = TimerOption.OFF,
    /** Ghost strength. [GhostLevel.None] hides the ghost. */
    val ghostLevel: GhostLevel = GhostLevel.Medium,
    /** The last level that was not [GhostLevel.None]; the Overlay button restores it. */
    val lastGhostLevel: GhostLevel = GhostLevel.Medium,
    /** The newest earlier photo of [pose], or null when there is none (or it is still loading, see [ghostLoading]). */
    val overlayPhoto: File? = null,
    /** Pitch saved with the newest photo of [pose] that has one; the angle cue aims for it. Null when none. */
    val savedTiltDeg: Double? = null,
    /** Poses whose first-photo hint was tapped away this visit. */
    val dismissedHints: Set<Pose> = emptySet(),
    /** True from a pose change until the earlier photo of that pose has been looked up. */
    val ghostLoading: Boolean = true,
    /** Seconds left while a countdown runs. */
    val countdown: Int? = null,
    /** True from the capture request until the JPEG (or a failure) comes back. */
    val capturing: Boolean = false,
    val review: ReviewDraft? = null,
    val saving: Boolean = false,
    val camera: CameraStatus = CameraStatus.Starting,
    /** Photos saved on this visit to the camera, oldest first (design m3b 1b). Ends with the screen. */
    val session: List<ProgressPhoto> = emptyList(),
    /** After Save, move on to the next pose with no photo this visit. */
    val autoAdvance: Boolean = true,
    /** The review screen is open on a saved photo of the session (see [viewingId]). */
    val sessionOpen: Boolean = false,
    /** The saved photo on the review screen, or null for the unsaved [review]. */
    val viewingId: String? = null,
) {
    /** Poses with at least one photo this visit. */
    val shotPoses: Set<Pose> get() = session.mapNotNullTo(mutableSetOf()) { it.pose }

    /** What the review screen shows, or null while the live camera is up. A saved photo on screen wins over the unsaved shot. */
    val focus: ReviewFocus?
        get() {
            val viewing = if (sessionOpen) session.firstOrNull { it.id == viewingId } else null
            return when {
                viewing != null -> ReviewFocus.Saved(viewing)
                review != null -> ReviewFocus.Draft
                else -> null
            }
        }

    /** The ghost is drawn only when its level is not None and there is a photo to draw. */
    val overlayVisible: Boolean get() = ghostLevel != GhostLevel.None && overlayPhoto != null

    /** Draw alpha of the ghost. */
    val ghostAlpha: Float get() = ghostLevel.alpha

    /** The pose has no earlier photo (the lookup finished and found none). */
    val noEarlierPhoto: Boolean get() = !ghostLoading && overlayPhoto == null

    /** The first-photo hint: a pose with no earlier photo, not dismissed, and not while a shot is under review. */
    val showFirstPhotoHint: Boolean get() = noEarlierPhoto && review == null && pose !in dismissedHints

    val counting: Boolean get() = countdown != null

    val canTakePhoto: Boolean get() = camera == CameraStatus.Ready && review == null && !capturing && !saving
}

/** What the review screen is showing: the unsaved shot, or one saved photo of the session. */
sealed interface ReviewFocus {
    data object Draft : ReviewFocus

    data class Saved(val photo: ProgressPhoto) : ReviewFocus
}

/** The default rail: every body pose. The face poses are offered only when the camera opens in skin mode. */
val BodyCameraPoses: List<Pose> = Pose.of(PoseGroup.BODY)

/** The skin rail: Face front, Face left, Face right. */
val SkinCameraPoses: List<Pose> = Pose.of(PoseGroup.SKIN)

/**
 * The pose Save moves on to: the first pose of [among] after [from] in order, wrapping round, that is not in [shot].
 * [from] itself when every pose is shot.
 */
fun nextUnshotPose(from: Pose, shot: Set<Pose>, among: List<Pose> = BodyCameraPoses): Pose {
    val start = among.indexOf(from)
    for (step in 1 until among.size) {
        val pose = among[Math.floorMod(start + step, among.size)]
        if (pose !in shot) return pose
    }
    return from
}

sealed interface CameraEvent {
    /** The countdown ended or the timer is off: take the picture now. */
    data object CaptureNow : CameraEvent

    /** A countdown number appeared: a light haptic tick. */
    data object Tick : CameraEvent

    data class Saved(val pose: Pose) : CameraEvent

    data class NoEarlierPhoto(val pose: Pose) : CameraEvent

    /** The capture or the save failed. [lowStorage] adds the "free up space" line. */
    data class SaveFailed(val lowStorage: Boolean) : CameraEvent

    /** A saved photo could not be deleted. */
    data object DeleteFailed : CameraEvent

    /** A pose, date or note change on a saved photo could not be written. */
    data object EditFailed : CameraEvent
}

enum class CameraPermission { Granted, Needed, DeniedOnce, Blocked }

/**
 * The permission state the screen shows. [canAskAgain] is the system's "show rationale" answer: after a first
 * denial it is true, and after "don't ask again" (or two denials) it is false again.
 */
fun cameraPermission(granted: Boolean, requestedBefore: Boolean, canAskAgain: Boolean): CameraPermission = when {
    granted -> CameraPermission.Granted
    !requestedBefore -> CameraPermission.Needed
    canAskAgain -> CameraPermission.DeniedOnce
    else -> CameraPermission.Blocked
}
