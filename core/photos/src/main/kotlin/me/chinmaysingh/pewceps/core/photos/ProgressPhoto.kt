package me.chinmaysingh.pewceps.core.photos

import android.net.Uri
import java.io.File
import java.time.LocalDate

/**
 * A saved photo. [file] may be missing on disk (deleted outside the app); callers check
 * [File.exists] and show a placeholder. [pose] is null while unlabelled.
 */
data class ProgressPhoto(
    val id: String,
    val pose: Pose?,
    val date: LocalDate,
    val file: File,
    val createdAt: Long,
    /** Phone pitch in degrees (one decimal) when the photo was taken, or null when unknown. */
    val tiltDeg: Double? = null,
    /** Optional note, never blank, at most [MaxNoteLength] characters. */
    val note: String? = null,
) {
    companion object {
        const val MaxNoteLength = 200
    }
}

/** Outcome of a bulk import: every Uri ends up in exactly one list. */
data class ImportResult(val added: List<ProgressPhoto>, val failed: List<Uri>)
