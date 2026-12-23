package me.chinmaysingh.pewceps.feature.skincare.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class SkincareDao {
    @Query("SELECT * FROM product WHERE archived_at IS NULL ORDER BY created_at, id")
    abstract fun observeProducts(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM product WHERE id = :id AND archived_at IS NULL")
    abstract suspend fun getProduct(id: String): ProductEntity?

    @Upsert
    abstract suspend fun upsertProduct(product: ProductEntity)

    @Query("SELECT * FROM product_plan ORDER BY product_id, effective_from")
    abstract fun observePlans(): Flow<List<ProductPlanEntity>>

    @Query("SELECT * FROM product_plan WHERE product_id = :productId ORDER BY effective_from")
    abstract suspend fun getPlans(productId: String): List<ProductPlanEntity>

    @Upsert
    abstract suspend fun upsertPlan(plan: ProductPlanEntity)

    /** Writes the product and its plan entry together, so the plan history never disagrees with the product row. */
    @Transaction
    open suspend fun saveProduct(product: ProductEntity, plan: ProductPlanEntity) {
        upsertProduct(product)
        upsertPlan(plan)
    }

    @Query("UPDATE product SET archived_at = :now, updated_at = :now WHERE id = :id")
    abstract suspend fun archiveProduct(id: String, now: Long)

    @Query("SELECT * FROM usage_log WHERE date BETWEEN :from AND :to")
    abstract fun observeLogs(from: Long, to: Long): Flow<List<UsageLogEntity>>

    @Upsert
    abstract suspend fun upsertLogs(logs: List<UsageLogEntity>)

    @Query("DELETE FROM usage_log WHERE date = :date AND period = :period AND product_id IN (:productIds)")
    abstract suspend fun deleteLogs(date: Long, period: String, productIds: List<String>)

    @Transaction
    open suspend fun replaceLogs(date: Long, period: String, productIds: List<String>, logs: List<UsageLogEntity>) {
        if (logs.isEmpty()) deleteLogs(date, period, productIds) else upsertLogs(logs)
    }

    @Query("SELECT * FROM check_in WHERE date BETWEEN :from AND :to")
    abstract fun observeCheckIns(from: Long, to: Long): Flow<List<CheckInEntity>>

    @Query("SELECT * FROM check_in ORDER BY date DESC")
    abstract fun observeAllCheckIns(): Flow<List<CheckInEntity>>

    @Upsert
    abstract suspend fun upsertCheckIn(checkIn: CheckInEntity)

    @Query("DELETE FROM check_in WHERE date = :date AND period = :period")
    abstract suspend fun deleteCheckIn(date: Long, period: String)

    @Query("SELECT * FROM check_in_settings WHERE id = 1")
    abstract fun observeCheckInSettings(): Flow<CheckInSettingsEntity?>

    @Upsert
    abstract suspend fun upsertCheckInSettings(settings: CheckInSettingsEntity)

    @Query("SELECT * FROM product ORDER BY created_at, id")
    abstract suspend fun allProductsIncludingArchived(): List<ProductEntity>

    @Query("SELECT * FROM product_plan ORDER BY product_id, effective_from")
    abstract suspend fun allProductPlans(): List<ProductPlanEntity>

    @Query("DELETE FROM product_plan WHERE product_id = :productId")
    abstract suspend fun deleteProductPlans(productId: String)

    @Query("DELETE FROM product WHERE id = :id")
    abstract suspend fun deleteProduct(id: String)

    @Transaction
    open suspend fun replaceProductGraph(product: ProductEntity, plans: List<ProductPlanEntity>) {
        upsertProduct(product)
        deleteProductPlans(product.id)
        plans.forEach { upsertPlan(it) }
    }

    @Query("SELECT * FROM usage_log ORDER BY date, period, product_id")
    abstract suspend fun allUsageLogs(): List<UsageLogEntity>

    @Upsert
    abstract suspend fun upsertUsageLog(log: UsageLogEntity)

    @Query("DELETE FROM usage_log WHERE date = :date AND period = :period AND product_id = :productId")
    abstract suspend fun deleteUsageLog(date: Long, period: String, productId: String)

    @Query("SELECT * FROM check_in ORDER BY date, period")
    abstract suspend fun allCheckIns(): List<CheckInEntity>
}
