package me.chinmaysingh.pewceps.feature.workouts.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class WorkoutsDao {
    @Query("SELECT * FROM routine ORDER BY sort_order, created_at, id")
    abstract fun observeRoutines(): Flow<List<RoutineEntity>>

    @Upsert
    abstract suspend fun upsertRoutine(routine: RoutineEntity)

    @Query("SELECT * FROM routine WHERE id = :id")
    abstract suspend fun getRoutine(id: String): RoutineEntity?

    // Folders.

    @Query("SELECT * FROM routine_folder ORDER BY sort_order, created_at, id")
    abstract fun observeFolders(): Flow<List<RoutineFolderEntity>>

    @Upsert
    abstract suspend fun upsertFolder(folder: RoutineFolderEntity)

    @Query("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM routine_folder")
    abstract suspend fun nextFolderOrder(): Int

    @Query("UPDATE routine_folder SET name = :name WHERE id = :id")
    abstract suspend fun renameFolder(id: String, name: String)

    @Query("UPDATE routine_folder SET sort_order = :order WHERE id = :id")
    abstract suspend fun setFolderOrder(id: String, order: Int)

    @Query("DELETE FROM routine_folder WHERE id = :id")
    abstract suspend fun deleteFolderRow(id: String)

    @Transaction
    open suspend fun reorderFolders(ids: List<String>) {
        ids.forEachIndexed { index, id -> setFolderOrder(id, index) }
    }

    // Routine lists. Unfiled routines come first, then folders in their order; inside each group by the routine's own order.

    @Query(
        "SELECT r.id AS routine_id, r.name AS routine_name, r.folder_id AS folder_id, x.name AS exercise_name " +
            "FROM routine r " +
            "LEFT JOIN routine_folder f ON f.id = r.folder_id " +
            "LEFT JOIN routine_exercise re ON re.routine_id = r.id " +
            "LEFT JOIN exercise x ON x.id = re.exercise_id " +
            "ORDER BY COALESCE(f.sort_order, -1), f.created_at, r.folder_id, r.sort_order, r.created_at, r.id, re.position",
    )
    abstract fun observeSummaryRows(): Flow<List<RoutineSummaryRow>>

    @Query("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM routine WHERE folder_id IS :folderId")
    abstract suspend fun nextRoutineOrder(folderId: String?): Int

    @Query("SELECT id FROM routine WHERE folder_id = :folderId ORDER BY sort_order, created_at, id")
    abstract suspend fun routineIdsIn(folderId: String): List<String>

    @Query("UPDATE routine SET folder_id = :folderId, sort_order = :order WHERE id = :id")
    abstract suspend fun placeRoutine(id: String, folderId: String?, order: Int)

    @Query("UPDATE routine SET sort_order = :order WHERE id = :id")
    abstract suspend fun setRoutineOrder(id: String, order: Int)

    @Query("DELETE FROM routine WHERE id = :id")
    abstract suspend fun deleteRoutine(id: String)

    @Transaction
    open suspend fun reorderRoutines(ids: List<String>) {
        ids.forEachIndexed { index, id -> setRoutineOrder(id, index) }
    }

    @Transaction
    open suspend fun moveRoutine(id: String, folderId: String?) {
        placeRoutine(id, folderId, nextRoutineOrder(folderId))
    }

    /** Deletes the folder; its routines become unfiled and go after the routines that already were. */
    @Transaction
    open suspend fun deleteFolderKeepingRoutines(id: String) {
        val inside = routineIdsIn(id)
        val base = nextRoutineOrder(null)
        inside.forEachIndexed { index, routineId -> placeRoutine(routineId, null, base + index) }
        deleteFolderRow(id)
    }

    // One routine.

    @Transaction
    @Query("SELECT * FROM routine WHERE id = :id")
    abstract fun observeRoutineGraph(id: String): Flow<RoutineGraph?>

    @Query("SELECT id, name, log_type, image_start, image_main FROM exercise WHERE id IN (:ids)")
    abstract suspend fun exerciseInfo(ids: List<String>): List<ExerciseInfoRow>

    @Query("DELETE FROM routine_exercise WHERE routine_id = :routineId")
    abstract suspend fun deleteExercisesOf(routineId: String)

    @Insert
    abstract suspend fun insertExercises(exercises: List<RoutineExerciseEntity>)

    @Insert
    abstract suspend fun insertSets(sets: List<RoutineSetEntity>)

    /** Writes the routine row and replaces every exercise and set under it, in one transaction. Sets go with their exercise (cascade). */
    @Transaction
    open suspend fun replaceRoutineGraph(
        routine: RoutineEntity,
        exercises: List<RoutineExerciseEntity>,
        sets: List<RoutineSetEntity>,
    ) {
        upsertRoutine(routine)
        deleteExercisesOf(routine.id)
        insertExercises(exercises)
        insertSets(sets)
    }

    @Query("SELECT * FROM routine ORDER BY sort_order, created_at, id")
    abstract suspend fun allRoutines(): List<RoutineEntity>

    @Query("SELECT * FROM routine_exercise ORDER BY routine_id, position, id")
    abstract suspend fun allRoutineExercises(): List<RoutineExerciseEntity>

    @Query("SELECT * FROM routine_set ORDER BY routine_exercise_id, position, id")
    abstract suspend fun allRoutineSets(): List<RoutineSetEntity>

    @Query("SELECT * FROM routine_folder ORDER BY sort_order, created_at, id")
    abstract suspend fun allFolders(): List<RoutineFolderEntity>
}
