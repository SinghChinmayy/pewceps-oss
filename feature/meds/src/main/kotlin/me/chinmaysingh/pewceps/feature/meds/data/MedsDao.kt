package me.chinmaysingh.pewceps.feature.meds.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class MedsDao {
    @Query("SELECT * FROM item ORDER BY created_at, id")
    abstract fun observeItems(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM item WHERE id = :id")
    abstract suspend fun getItem(id: String): ItemEntity?

    @Query("SELECT * FROM item_plan ORDER BY item_id, effective_from")
    abstract fun observePlans(): Flow<List<ItemPlanEntity>>

    @Query("SELECT * FROM item_plan WHERE item_id = :itemId ORDER BY effective_from")
    abstract suspend fun getPlans(itemId: String): List<ItemPlanEntity>

    @Query("SELECT * FROM dose_plan ORDER BY item_id, effective_from, dose_index")
    abstract fun observeDosePlans(): Flow<List<DosePlanEntity>>

    @Query("SELECT * FROM dose_plan WHERE item_id = :itemId AND effective_from = :effectiveFrom ORDER BY dose_index")
    abstract suspend fun getDosePlans(itemId: String, effectiveFrom: Long): List<DosePlanEntity>

    @Query("SELECT * FROM item_content ORDER BY item_id, effective_from, ingredient_id")
    abstract fun observeContents(): Flow<List<ItemContentEntity>>

    @Query("SELECT * FROM item_content WHERE item_id = :itemId AND effective_from = :effectiveFrom")
    abstract suspend fun getContents(itemId: String, effectiveFrom: Long): List<ItemContentEntity>

    @Upsert
    abstract suspend fun upsertItem(item: ItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun replacePlan(plan: ItemPlanEntity)

    @Insert
    abstract suspend fun insertDosePlans(doses: List<DosePlanEntity>)

    @Insert
    abstract suspend fun insertContents(contents: List<ItemContentEntity>)

    @Query("DELETE FROM dose_plan WHERE item_id = :itemId AND effective_from = :effectiveFrom")
    abstract suspend fun deleteDosePlans(itemId: String, effectiveFrom: Long)

    @Query("DELETE FROM item_content WHERE item_id = :itemId AND effective_from = :effectiveFrom")
    abstract suspend fun deleteContents(itemId: String, effectiveFrom: Long)

    /**
     * Writes the item and its plan entry for one day. A second save on the same day replaces that entry's doses and
     * contents; other days' entries stay.
     */
    @Transaction
    open suspend fun savePlanEntry(item: ItemEntity, plan: ItemPlanEntity, doses: List<DosePlanEntity>, contents: List<ItemContentEntity>) {
        upsertItem(item)
        deleteDosePlans(plan.itemId, plan.effectiveFrom)
        deleteContents(plan.itemId, plan.effectiveFrom)
        replacePlan(plan)
        if (doses.isNotEmpty()) insertDosePlans(doses)
        if (contents.isNotEmpty()) insertContents(contents)
    }

    @Query("SELECT * FROM dose_log WHERE date BETWEEN :from AND :to ORDER BY date, taken_at, id")
    abstract fun observeLogs(from: Long, to: Long): Flow<List<DoseLogEntity>>

    @Query("SELECT * FROM dose_log WHERE date = :date AND item_id = :itemId AND dose_index = :doseIndex")
    abstract suspend fun getPlannedLog(date: Long, itemId: String, doseIndex: Int): DoseLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun replaceLog(log: DoseLogEntity)

    @Insert
    abstract suspend fun insertLogIngredients(rows: List<LogIngredientEntity>)

    @Query("DELETE FROM log_ingredient WHERE log_id = :logId")
    abstract suspend fun deleteLogIngredients(logId: String)

    /** Writes a log and what it delivered, replacing both. */
    @Transaction
    open suspend fun saveLog(log: DoseLogEntity, ingredients: List<LogIngredientEntity>) {
        deleteLogIngredients(log.id)
        replaceLog(log)
        if (ingredients.isNotEmpty()) insertLogIngredients(ingredients)
    }

    @Query("DELETE FROM dose_log WHERE id = :id")
    abstract suspend fun deleteLog(id: String)

    @Query("DELETE FROM dose_log WHERE date = :date AND item_id = :itemId AND dose_index = :doseIndex")
    abstract suspend fun deletePlannedLog(date: Long, itemId: String, doseIndex: Int)

    @Query("SELECT * FROM log_ingredient WHERE log_id = :logId")
    abstract suspend fun getLogIngredients(logId: String): List<LogIngredientEntity>

    @Query(
        """SELECT * FROM ingredient
           WHERE :query = '' OR name LIKE '%' || :query || '%' OR aliases LIKE '%' || :query || '%'
           ORDER BY CASE WHEN name LIKE :query || '%' THEN 0 ELSE 1 END, name""",
    )
    abstract suspend fun searchIngredients(query: String): List<IngredientEntity>

    @Query("SELECT * FROM ingredient WHERE id IN (:ids)")
    abstract suspend fun getIngredients(ids: List<String>): List<IngredientEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertCustomUnit(unit: CustomUnitEntity)

    @Query("SELECT name FROM custom_unit ORDER BY name")
    abstract fun observeCustomUnits(): Flow<List<String>>

    @Query("SELECT * FROM meds_settings WHERE id = 1")
    abstract fun observeSettings(): Flow<MedsSettingsEntity?>

    @Upsert
    abstract suspend fun upsertSettings(settings: MedsSettingsEntity)

    @Query("SELECT * FROM item ORDER BY created_at, id")
    abstract suspend fun allItems(): List<ItemEntity>

    @Query("SELECT * FROM item_plan ORDER BY item_id, effective_from")
    abstract suspend fun allPlans(): List<ItemPlanEntity>

    @Query("SELECT * FROM dose_plan ORDER BY item_id, effective_from, dose_index")
    abstract suspend fun allDosePlans(): List<DosePlanEntity>

    @Query("SELECT * FROM item_content ORDER BY item_id, effective_from, ingredient_id")
    abstract suspend fun allItemContents(): List<ItemContentEntity>

    @Query("DELETE FROM item WHERE id = :id")
    abstract suspend fun deleteItem(id: String)

    @Query("DELETE FROM item_plan WHERE item_id = :itemId")
    abstract suspend fun deletePlansForItem(itemId: String)

    @Transaction
    open suspend fun replaceItemGraph(
        item: ItemEntity,
        plans: List<ItemPlanEntity>,
        doses: List<DosePlanEntity>,
        contents: List<ItemContentEntity>,
    ) {
        upsertItem(item)
        deletePlansForItem(item.id)
        plans.forEach { replacePlan(it) }
        if (doses.isNotEmpty()) insertDosePlans(doses)
        if (contents.isNotEmpty()) insertContents(contents)
    }

    @Query("SELECT * FROM dose_log ORDER BY date, taken_at, id")
    abstract suspend fun allLogs(): List<DoseLogEntity>

    @Query("SELECT * FROM log_ingredient ORDER BY log_id, ingredient_id")
    abstract suspend fun allLogIngredients(): List<LogIngredientEntity>

    @Query("SELECT * FROM ingredient WHERE custom = 1 ORDER BY id")
    abstract suspend fun customIngredients(): List<IngredientEntity>

    @Upsert
    abstract suspend fun upsertIngredient(ingredient: IngredientEntity)

    @Query("DELETE FROM ingredient WHERE id = :id")
    abstract suspend fun deleteIngredient(id: String)
}
