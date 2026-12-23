package me.chinmaysingh.pewceps.core.photos

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** One photo. Many per pose per day are allowed; [pose] is null while unlabelled. */
@Entity(
    tableName = "progress_photo",
    indices = [Index(value = ["pose", "date"])],
)
data class ProgressPhotoEntity(
    @PrimaryKey val id: String,
    /** A [Pose.key], or null when unlabelled. */
    val pose: String?,
    /** Epoch day the photo was taken. */
    val date: Long,
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** Phone pitch in degrees (one decimal) when the photo was taken, or null when unknown. */
    @ColumnInfo(name = "tilt_deg") val tiltDeg: Double? = null,
    /** Free text, at most [ProgressPhoto.MaxNoteLength] characters, or null. */
    val note: String? = null,
)
