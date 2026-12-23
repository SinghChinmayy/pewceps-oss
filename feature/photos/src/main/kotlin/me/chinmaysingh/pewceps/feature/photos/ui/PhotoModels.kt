package me.chinmaysingh.pewceps.feature.photos.ui

import me.chinmaysingh.pewceps.core.photos.Pose
import java.io.File

/** Which photos the home grid shows. [key] is what is saved, never the enum or class name. */
sealed interface PhotoFilter {
    val key: String

    data object All : PhotoFilter {
        override val key = "all"
    }

    data object Unlabelled : PhotoFilter {
        override val key = "none"
    }

    data class Of(val pose: Pose) : PhotoFilter {
        override val key: String get() = pose.key
    }

    companion object {
        /** An unknown or missing key reads as [All]. */
        fun fromKey(key: String?): PhotoFilter = when (key) {
            All.key, null -> All
            Unlabelled.key -> Unlabelled
            else -> Pose.fromKey(key)?.let(::Of) ?: All
        }
    }
}

/** One thumbnail. Strings are ready to show; the composable formats nothing. */
data class PhotoTile(
    val id: String,
    val file: File,
    val pose: Pose?,
    /** "Tue 8 Dec", used in descriptions. */
    val dateText: String,
)

/** A day header and its tiles. [key] is the epoch day, stable for the grid. */
data class PhotoDay(
    val key: Long,
    val label: String,
    val count: String,
    val tiles: List<PhotoTile>,
    /** What the grid draws for this day: [tiles] one by one, or with same-pose photos folded into stacks. */
    val items: List<GridItem> = tiles.map(::SingleItem),
)

internal fun photoCount(count: Int): String = if (count == 1) "1 photo" else "$count photos"
