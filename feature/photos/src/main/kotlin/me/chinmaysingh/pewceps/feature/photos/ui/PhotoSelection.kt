package me.chinmaysingh.pewceps.feature.photos.ui

/**
 * Multi-select on Photos home. [active] is selection mode: it stays open at 0 selected until the user leaves it.
 * [ids] are photo ids, so the selection survives a filter change and Stack on or off. [deleting] is true while a
 * delete runs.
 */
data class PhotoSelection(
    val active: Boolean = false,
    val ids: Set<String> = emptySet(),
    val deleting: Boolean = false,
) {
    val count: Int get() = ids.size
}

/** One-shot results of the delete, for the snackbar. */
sealed interface PhotosEvent {
    data class Deleted(val count: Int) : PhotosEvent

    data object DeleteFailed : PhotosEvent
}

/** The photo ids a grid item stands for: its own, or every photo of a stack. */
internal val GridItem.photoIds: List<String>
    get() = when (this) {
        is SingleItem -> listOf(tile.id)
        is StackItem -> tiles.map { it.id }
    }

/** A stack counts as selected only when all its photos are. */
internal fun GridItem.isSelectedIn(ids: Set<String>): Boolean = photoIds.all { it in ids }
