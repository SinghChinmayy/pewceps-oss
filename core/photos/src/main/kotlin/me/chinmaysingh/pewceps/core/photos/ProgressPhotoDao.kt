package me.chinmaysingh.pewceps.core.photos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ProgressPhotoDao {
    @Insert
    suspend fun insert(entity: ProgressPhotoEntity)

    @Query("SELECT * FROM progress_photo WHERE id = :id")
    suspend fun get(id: String): ProgressPhotoEntity?

    /** Sync only: every row, and write-by-id for rows that arrive from the server. */
    @Query("SELECT * FROM progress_photo")
    suspend fun all(): List<ProgressPhotoEntity>

    @Upsert
    suspend fun upsert(entity: ProgressPhotoEntity)

    @Query("UPDATE progress_photo SET pose = :pose, updated_at = :updatedAt WHERE id = :id")
    suspend fun updatePose(id: String, pose: String?, updatedAt: Long)

    @Query("UPDATE progress_photo SET date = :epochDay, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateDate(id: String, epochDay: Long, updatedAt: Long)

    @Query("UPDATE progress_photo SET note = :note, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateNote(id: String, note: String?, updatedAt: Long)

    @Query("DELETE FROM progress_photo WHERE id = :id")
    suspend fun delete(id: String)

    /** Newest date first, then newest created. */
    @Query("SELECT * FROM progress_photo ORDER BY date DESC, created_at DESC")
    fun observeAll(): Flow<List<ProgressPhotoEntity>>

    /** Photos of any of [poses] dated [fromDay]..[toDay] (epoch days, both included), newest first. */
    @Query(
        "SELECT * FROM progress_photo WHERE pose IN (:poses) AND date BETWEEN :fromDay AND :toDay " +
            "ORDER BY date DESC, created_at DESC",
    )
    fun observeInPoses(poses: List<String>, fromDay: Long, toDay: Long): Flow<List<ProgressPhotoEntity>>

    @Query("SELECT * FROM progress_photo WHERE pose = :pose ORDER BY date DESC, created_at DESC")
    fun observeByPose(pose: String): Flow<List<ProgressPhotoEntity>>

    @Query("SELECT * FROM progress_photo WHERE pose = :pose ORDER BY date DESC, created_at DESC LIMIT 1")
    suspend fun latestForPose(pose: String): ProgressPhotoEntity?

    @Query(
        "SELECT * FROM progress_photo WHERE pose = :pose AND tilt_deg IS NOT NULL " +
            "ORDER BY date DESC, created_at DESC LIMIT 1",
    )
    suspend fun newestWithTiltForPose(pose: String): ProgressPhotoEntity?

    /** Oldest date first, then oldest created. */
    @Query("SELECT * FROM progress_photo WHERE pose = :pose ORDER BY date ASC, created_at ASC")
    suspend fun photosForPose(pose: String): List<ProgressPhotoEntity>

    /** The poses that have at least one photo dated [epochDay]. Unlabelled photos count for none. */
    @Query("SELECT DISTINCT pose FROM progress_photo WHERE date = :epochDay AND pose IS NOT NULL")
    fun observePosesOn(epochDay: Long): Flow<List<String>>
}
