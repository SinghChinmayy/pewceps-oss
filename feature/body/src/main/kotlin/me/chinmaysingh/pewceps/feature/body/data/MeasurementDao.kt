package me.chinmaysingh.pewceps.feature.body.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * A site can hold several rows per day. The row with the larger (created_at, id) is that day's value:
 * the queries that need one value per day keep only those rows (see [DAY_VALUE]).
 */
private const val DAY_VALUE = """NOT EXISTS (
    SELECT 1 FROM measurement AS n WHERE n.site = m.site AND n.date = m.date
    AND (n.created_at > m.created_at OR (n.created_at = m.created_at AND n.id > m.id))
)"""

@Dao
abstract class MeasurementDao {
    /** The two newest days per site, one value per day; the overview needs nothing older. */
    @Query(
        """
        SELECT id, site, date, value, created_at, updated_at FROM (
            SELECT m.*, ROW_NUMBER() OVER (PARTITION BY site ORDER BY date DESC) AS rn
            FROM measurement AS m WHERE $DAY_VALUE
        ) WHERE rn <= 2 ORDER BY site, date DESC
        """,
    )
    abstract fun observeLatestTwoPerSite(): Flow<List<MeasurementEntity>>

    /** Every entry of [site], newest day first, and within a day newest first. */
    @Query("SELECT * FROM measurement WHERE site = :site ORDER BY date DESC, created_at DESC, id DESC")
    abstract fun observeSite(site: String): Flow<List<MeasurementEntity>>

    /** Every entry of every site, newest day first, and within a day newest first. */
    @Query("SELECT * FROM measurement ORDER BY date DESC, created_at DESC, id DESC")
    abstract fun observeAll(): Flow<List<MeasurementEntity>>

    /** Oldest first, so a caller that keeps the last row per site gets the newest. */
    @Query("SELECT * FROM measurement WHERE date = :epochDay ORDER BY created_at, id")
    abstract fun observeDay(epochDay: Long): Flow<List<MeasurementEntity>>

    /** The value of the latest earlier day, per site. */
    @Query(
        """
        SELECT * FROM measurement AS m WHERE $DAY_VALUE AND date = (
            SELECT MAX(date) FROM measurement WHERE site = m.site AND date < :epochDay
        )
        """,
    )
    abstract suspend fun lastBefore(epochDay: Long): List<MeasurementEntity>

    @Query("SELECT * FROM measurement WHERE id = :id")
    abstract suspend fun get(id: String): MeasurementEntity?

    @Query("UPDATE measurement SET value = :value, updated_at = :updatedAt WHERE id = :id")
    abstract suspend fun updateValue(id: String, value: Double, updatedAt: Long)

    @Query("DELETE FROM measurement WHERE id = :id")
    abstract suspend fun delete(id: String)

    @Insert
    abstract suspend fun insert(row: MeasurementEntity)

    /** Sync only: every row, and write-by-id for rows that arrive from the server. */
    @Query("SELECT * FROM measurement")
    abstract suspend fun all(): List<MeasurementEntity>

    @Upsert
    abstract suspend fun upsert(row: MeasurementEntity)

    /** Always adds new rows: saving never overwrites an earlier entry of the same site and day. */
    @Transaction
    open suspend fun insertAll(rows: List<NewValue>, epochDay: Long, now: Long, newId: () -> String) {
        rows.forEach { insert(MeasurementEntity(newId(), it.site, epochDay, it.value, now, now)) }
    }
}

class NewValue(val site: String, val value: Double)
