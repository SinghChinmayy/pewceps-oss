package me.chinmaysingh.pewceps.feature.photos.ui

import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto

/** One cell of a day in the home grid: a single photo, or a stack of same-pose photos. */
sealed interface GridItem {
    /** Stable lazy-grid key. */
    val key: String
}

/** A photo that stands alone. */
data class SingleItem(val tile: PhotoTile) : GridItem {
    override val key: String get() = tile.id
}

/** Two or more labelled photos of one [pose] on one day. [tiles] are newest first, so [cover] is the newest. */
data class StackItem(val pose: Pose, val epochDay: Long, val tiles: List<PhotoTile>) : GridItem {
    override val key: String get() = stackKey(epochDay, pose)
    val cover: PhotoTile get() = tiles.first()
    val count: Int get() = tiles.size

    companion object {
        fun stackKey(epochDay: Long, pose: Pose): String = "stack-$epochDay-${pose.key}"
    }
}

/**
 * Collapses labelled photos of the same pose on the same day into one [StackItem]. Photos without a pose never
 * stack. Order is kept; a stack takes the place of its newest member (newest by `createdAt`, first in [photos] on
 * a tie). Pure: no UI, no clock.
 */
fun stackByPoseAndDay(photos: List<ProgressPhoto>, toTile: (ProgressPhoto) -> PhotoTile): List<GridItem> {
    // Members of each (pose, day) group, newest first; the first of a tie is the earlier one in [photos].
    val groups = photos.withIndex()
        .filter { it.value.pose != null }
        .groupBy { it.value.pose to it.value.date.toEpochDay() }
        .mapValues { (_, members) ->
            members.sortedWith(compareByDescending<IndexedValue<ProgressPhoto>> { it.value.createdAt }.thenBy { it.index })
        }
    return buildList {
        photos.forEachIndexed { index, photo ->
            val pose = photo.pose
            val members = pose?.let { groups[it to photo.date.toEpochDay()] }
            when {
                pose == null || members == null || members.size < 2 -> add(SingleItem(toTile(photo)))
                // The stack sits where its newest member sits; the other members add nothing.
                members.first().index == index -> add(StackItem(pose, photo.date.toEpochDay(), members.map { toTile(it.value) }))
            }
        }
    }
}
