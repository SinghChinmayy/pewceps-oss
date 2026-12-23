package me.chinmaysingh.pewceps.feature.photos.compare

import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoFilter

/** Oldest first: date, then created time. The same order the repository uses for one pose. */
internal val OldestFirst: Comparator<ProgressPhoto> = compareBy<ProgressPhoto>({ it.date }, { it.createdAt })

internal fun photoCounts(photos: List<ProgressPhoto>): Map<Pose, Int> =
    photos.mapNotNull { it.pose }.groupingBy { it }.eachCount()

/** The pose with the most photos (ties go to the earlier pose in [Pose] order), or null when nothing is labelled. */
internal fun poseWithMostPhotos(photos: List<ProgressPhoto>): Pose? =
    photoCounts(photos).entries
        .maxWithOrNull(compareBy<Map.Entry<Pose, Int>> { it.value }.thenByDescending { it.key.ordinal })
        ?.key

/**
 * The pose Photos home's Compare action opens, or null when the action stays hidden (no pose has two photos).
 * The active pose filter wins when it has two photos; otherwise the pose with the most photos.
 */
internal fun comparePoseFor(photos: List<ProgressPhoto>, filter: PhotoFilter): Pose? {
    val counts = photoCounts(photos)
    if (counts.values.none { it >= 2 }) return null
    val active = (filter as? PhotoFilter.Of)?.pose
    if (active != null && (counts[active] ?: 0) >= 2) return active
    return poseWithMostPhotos(photos)
}

/** What Photo detail's Compare row opens: [photoId] as After, or as Before when it is the oldest of its pose. */
data class CompareTarget(val pose: Pose, val photoId: String, val side: CompareSide)

/** The target for [photo], or null when it has no pose or its pose has fewer than two photos. */
internal fun compareTargetFor(photo: ProgressPhoto, all: List<ProgressPhoto>): CompareTarget? {
    val pose = photo.pose ?: return null
    val ofPose = all.filter { it.pose == pose }
    if (ofPose.size < 2) return null
    val oldest = ofPose.minWith(OldestFirst)
    return CompareTarget(pose, photo.id, if (oldest.id == photo.id) CompareSide.Before else CompareSide.After)
}
