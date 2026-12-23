package me.chinmaysingh.pewceps.feature.workouts.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class ExerciseDao {
    @Query(
        "SELECT id, name, aliases, equipment, primary_muscles, log_type, image_start, image_main, is_custom " +
            "FROM exercise WHERE archived = 0 ORDER BY name COLLATE NOCASE, id",
    )
    abstract fun observeList(): Flow<List<ExerciseListRow>>

    @Query("SELECT * FROM exercise WHERE id = :id")
    abstract suspend fun get(id: String): ExerciseEntity?

    @Upsert
    abstract suspend fun upsert(exercise: ExerciseEntity)

    @Upsert
    abstract suspend fun upsertAll(exercises: List<ExerciseEntity>)

    @Query("SELECT value FROM seed_meta WHERE `key` = :key")
    abstract suspend fun meta(key: String): String?

    @Upsert
    abstract suspend fun setMeta(meta: SeedMetaEntity)

    @Query("SELECT id FROM exercise WHERE user_edited = 1")
    abstract suspend fun editedIds(): List<String>

    /** Ids of seeded rows (not created by the user). */
    @Query("SELECT id FROM exercise WHERE is_custom = 0")
    abstract suspend fun seededIds(): List<String>

    @Query("UPDATE exercise SET archived = 1 WHERE id IN (:ids)")
    abstract suspend fun archive(ids: List<String>)

    @Query("UPDATE exercise SET archived = 0 WHERE id IN (:ids)")
    abstract suspend fun unarchive(ids: List<String>)

    /**
     * Applies a new seed in one transaction: writes [rows], archives seeded rows that are gone from the seed, and records the
     * version. Ids are chunked because SQLite limits the number of query variables.
     */
    @Transaction
    open suspend fun applySeed(rows: List<ExerciseEntity>, gone: List<String>, version: String) {
        rows.chunked(200).forEach { upsertAll(it) }
        gone.chunked(500).forEach { archive(it) }
        setMeta(SeedMetaEntity(SEED_VERSION_KEY, version))
    }

    @Query("SELECT * FROM exercise WHERE is_custom = 1 OR user_edited = 1 ORDER BY id")
    abstract suspend fun customOrEdited(): List<ExerciseEntity>

    @Query("DELETE FROM exercise WHERE id = :id")
    abstract suspend fun delete(id: String)

    companion object {
        const val SEED_VERSION_KEY = "exercise_seed_version"
    }
}
