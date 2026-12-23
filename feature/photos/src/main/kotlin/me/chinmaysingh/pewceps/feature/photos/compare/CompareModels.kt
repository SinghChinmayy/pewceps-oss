package me.chinmaysingh.pewceps.feature.photos.compare

import me.chinmaysingh.pewceps.core.photos.Milestone
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoDay
import java.io.File
import java.time.LocalDate

enum class CompareMode(val key: String) {
    Slide("slide"),
    SideBySide("side_by_side"),
    ;

    companion object {
        /** An unknown or missing key reads as [Slide]. */
        fun fromKey(key: String?): CompareMode = entries.firstOrNull { it.key == key } ?: Slide
    }
}

enum class CompareSide { Before, After }

/** Where Compare opens: a pose (a `Pose.key`, null for "the pose with most photos") and optional photos to start on. */
data class CompareArgs(val pose: String? = null, val afterId: String? = null, val beforeId: String? = null)

/** One side of the comparison. Dates are ready to show; the composable formats nothing. */
data class ComparePhoto(
    val id: String,
    val file: File,
    val date: LocalDate,
    /** "Today" or "10 Oct", for the pills. */
    val pillDate: String,
    /** "Today" or "Sat 10 Oct", for the tiles and under the panes. */
    val tileDate: String,
)

/** A milestone shortcut. [enabled] is false when no photo is near its date; [selected] only ever with [enabled]. */
data class MilestoneChip(val milestone: Milestone, val enabled: Boolean, val selected: Boolean)

sealed interface CompareBody {
    /** Before the first Room emission: a blank surface. */
    data object Loading : CompareBody

    /** The pose has fewer than two photos. [count] is how many it has. */
    data class NeedMore(val count: Int) : CompareBody

    data class Ready(
        val before: ComparePhoto,
        val after: ComparePhoto,
        /** Whole days between the two dates, never negative. */
        val daysApart: Int,
        val chips: List<MilestoneChip>,
        /** This pose's photos for the picker, newest day first. */
        val days: List<PhotoDay>,
    ) : CompareBody
}

data class CompareUiState(
    val pose: Pose,
    val mode: CompareMode,
    /** Photos per pose, for the Pose sheet's "1 photo" lines. Poses with none are absent. */
    val poseCounts: Map<Pose, Int>,
    val body: CompareBody,
)
