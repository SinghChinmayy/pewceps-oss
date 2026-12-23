package me.chinmaysingh.pewceps.core.health.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class RecordTypeSummaryRow(
    @ColumnInfo(name = "record_type")
    val recordType: String,
    @ColumnInfo(name = "record_count")
    val recordCount: Int,
    @ColumnInfo(name = "latest_start_millis")
    val latestStartMillis: Long?,
    @ColumnInfo(name = "latest_summary")
    val latestSummary: String?,
)

data class SampleAggregateRow(
    @ColumnInfo(name = "avg_value")
    val avgValue: Double?,
    @ColumnInfo(name = "min_value")
    val minValue: Double?,
    @ColumnInfo(name = "max_value")
    val maxValue: Double?,
    @ColumnInfo(name = "sample_count")
    val sampleCount: Int,
)

data class HealthSampleSyncRow(
    @ColumnInfo(name = "row_id")
    val rowId: Long,
    @ColumnInfo(name = "record_type")
    val recordType: String,
    @ColumnInfo(name = "recorded_at_millis")
    val recordedAtMillis: Long,
    @ColumnInfo(name = "end_time_millis")
    val endTimeMillis: Long?,
    @ColumnInfo(name = "value")
    val value: Double,
    @ColumnInfo(name = "unit")
    val unit: String,
    @ColumnInfo(name = "source_id")
    val sourceId: String,
    @ColumnInfo(name = "source_origin")
    val sourceOrigin: String?,
    @ColumnInfo(name = "metadata_json")
    val metadataJson: String?,
)

@Dao
interface HealthDao {

    // ---- Generic lossless records (all 41 types) ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecords(records: List<HealthRecordEntity>)

    @Query("SELECT * FROM hc_records WHERE record_type = :recordType ORDER BY start_time_millis DESC LIMIT :limit")
    fun observeRecordsByType(recordType: String, limit: Int = 200): Flow<List<HealthRecordEntity>>

    @Query("SELECT * FROM hc_records WHERE id = :id")
    suspend fun getRecord(id: String): HealthRecordEntity?

    @Query("SELECT * FROM hc_records WHERE id IN (:ids)")
    suspend fun getRecordsByIds(ids: List<String>): List<HealthRecordEntity>

    @Query("DELETE FROM hc_records WHERE id IN (:ids)")
    suspend fun deleteRecordsByIds(ids: List<String>)

    @Query("SELECT COUNT(*) FROM hc_records")
    fun observeTotalRecordCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM hc_records WHERE synced_at IS NULL")
    fun observePendingRecordCount(): Flow<Int>

    @Query("SELECT * FROM hc_records WHERE synced_at IS NULL ORDER BY start_time_millis ASC LIMIT :limit")
    suspend fun unsyncedRecords(limit: Int): List<HealthRecordEntity>

    @Query("UPDATE hc_records SET synced_at = :syncedAt WHERE id IN (:ids)")
    suspend fun markRecordsSynced(ids: List<String>, syncedAt: Long)

    @Query(
        """
        SELECT r.record_type,
               COUNT(*) AS record_count,
               MAX(r.start_time_millis) AS latest_start_millis,
               (SELECT r2.primary_summary FROM hc_records r2
                WHERE r2.record_type = r.record_type
                ORDER BY r2.start_time_millis DESC LIMIT 1) AS latest_summary
        FROM hc_records r
        GROUP BY r.record_type
        """,
    )
    fun observeRecordTypeSummaries(): Flow<List<RecordTypeSummaryRow>>

    // ---- Daily aggregates ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDaily(rows: List<DailyHealthEntity>)

    @Query("SELECT * FROM hc_daily_metrics ORDER BY day_iso DESC LIMIT :limit")
    fun observeRecentDaily(limit: Int = 30): Flow<List<DailyHealthEntity>>

    @Query("SELECT * FROM hc_daily_metrics WHERE synced_at IS NULL ORDER BY day_iso ASC LIMIT :limit")
    suspend fun unsyncedDaily(limit: Int): List<DailyHealthEntity>

    @Query("UPDATE hc_daily_metrics SET synced_at = :syncedAt WHERE day_iso IN (:days)")
    suspend fun markDailySynced(days: List<String>, syncedAt: Long)

    @Query("SELECT COUNT(*) FROM hc_daily_metrics WHERE synced_at IS NULL")
    fun observePendingDailyCount(): Flow<Int>

    // ---- Sleep sessions ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSleep(rows: List<SleepSessionEntity>)

    @Query("SELECT * FROM hc_sleep_sessions WHERE id = :id")
    suspend fun getSleep(id: String): SleepSessionEntity?

    @Query("SELECT * FROM hc_sleep_sessions WHERE deleted = 0 ORDER BY start_time_millis DESC LIMIT :limit")
    fun observeRecentSleep(limit: Int = 14): Flow<List<SleepSessionEntity>>

    @Query("SELECT * FROM hc_sleep_sessions WHERE synced_at IS NULL ORDER BY start_time_millis ASC LIMIT :limit")
    suspend fun unsyncedSleep(limit: Int): List<SleepSessionEntity>

    @Query("UPDATE hc_sleep_sessions SET synced_at = :syncedAt WHERE id IN (:ids)")
    suspend fun markSleepSynced(ids: List<String>, syncedAt: Long)

    // ---- Exercise sessions ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExercises(rows: List<ExerciseSessionEntity>)

    @Query("SELECT * FROM hc_exercise_sessions WHERE id = :id")
    suspend fun getExercise(id: String): ExerciseSessionEntity?

    @Query("SELECT * FROM hc_exercise_sessions WHERE deleted = 0 ORDER BY start_time_millis DESC LIMIT :limit")
    fun observeRecentExercises(limit: Int = 14): Flow<List<ExerciseSessionEntity>>

    @Query("SELECT * FROM hc_exercise_sessions WHERE synced_at IS NULL ORDER BY start_time_millis ASC LIMIT :limit")
    suspend fun unsyncedExercises(limit: Int): List<ExerciseSessionEntity>

    @Query("UPDATE hc_exercise_sessions SET synced_at = :syncedAt WHERE id IN (:ids)")
    suspend fun markExercisesSynced(ids: List<String>, syncedAt: Long)

    // ---- Raw / exploded samples ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSamples(rows: List<HealthSampleEntity>)

    @Query("SELECT * FROM hc_samples WHERE record_type = :recordType AND recorded_at_millis BETWEEN :startMillis AND :endMillis ORDER BY recorded_at_millis ASC")
    suspend fun samplesInRange(recordType: String, startMillis: Long, endMillis: Long): List<HealthSampleEntity>

    @Query(
        """
        SELECT AVG(value) AS avg_value,
               MIN(value) AS min_value,
               MAX(value) AS max_value,
               COUNT(*) AS sample_count
        FROM hc_samples
        WHERE record_type = :recordType
          AND recorded_at_millis BETWEEN :startMillis AND :endMillis
        """,
    )
    suspend fun sampleStatsInRange(recordType: String, startMillis: Long, endMillis: Long): SampleAggregateRow?

    @Query(
        """
        SELECT AVG(value) AS avg_value,
               MIN(value) AS min_value,
               MAX(value) AS max_value,
               COUNT(*) AS sample_count
        FROM hc_samples
        WHERE record_type = :recordType
          AND (source_origin IS NULL OR source_origin = :origin)
          AND recorded_at_millis BETWEEN :startMillis AND :endMillis
        """,
    )
    suspend fun sampleStatsInRangeForOrigin(
        recordType: String,
        origin: String,
        startMillis: Long,
        endMillis: Long,
    ): SampleAggregateRow?

    @Query(
        """
        SELECT value
        FROM hc_samples
        WHERE record_type = :recordType
          AND recorded_at_millis BETWEEN :startMillis AND :endMillis
        ORDER BY recorded_at_millis DESC
        LIMIT 1
        """,
    )
    suspend fun latestSampleValueInRange(recordType: String, startMillis: Long, endMillis: Long): Double?

    @Query("SELECT * FROM hc_samples WHERE source_id IN (:sourceIds)")
    suspend fun samplesBySourceIds(sourceIds: List<String>): List<HealthSampleEntity>

    @Query("DELETE FROM hc_samples WHERE source_id IN (:sourceIds)")
    suspend fun deleteSamplesBySourceIds(sourceIds: List<String>)

    @Query("SELECT * FROM hc_samples WHERE synced_at IS NULL ORDER BY recorded_at_millis ASC LIMIT :limit")
    suspend fun unsyncedSamples(limit: Int): List<HealthSampleEntity>

    @Query(
        """
        SELECT rowid AS row_id,
               record_type,
               recorded_at_millis,
               end_time_millis,
               value,
               unit,
               source_id,
               source_origin,
               metadata_json
        FROM hc_samples
        WHERE synced_at IS NULL
        ORDER BY recorded_at_millis ASC
        LIMIT :limit
        """,
    )
    suspend fun unsyncedSamplesWithRowId(limit: Int): List<HealthSampleSyncRow>

    @Query("UPDATE hc_samples SET synced_at = :syncedAt WHERE source_id IN (:sourceIds)")
    suspend fun markSamplesSyncedBySourceIds(sourceIds: List<String>, syncedAt: Long)

    @Query("UPDATE hc_samples SET synced_at = :syncedAt WHERE rowid IN (:rowIds)")
    suspend fun markSamplesSyncedByRowIds(rowIds: List<Long>, syncedAt: Long)

    @Query("SELECT COUNT(*) FROM hc_samples")
    fun observeSampleCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM hc_samples WHERE synced_at IS NULL")
    fun observePendingSampleCount(): Flow<Int>

    // ---- Medical FHIR resources ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMedicalResources(rows: List<HealthMedicalResourceEntity>)

    @Query("SELECT * FROM hc_medical_resources ORDER BY medical_resource_type ASC, fetched_at_millis DESC LIMIT :limit")
    fun observeMedicalResources(limit: Int = 200): Flow<List<HealthMedicalResourceEntity>>

    @Query("SELECT COUNT(*) FROM hc_medical_resources")
    fun observeMedicalResourceCount(): Flow<Int>

    @Query("SELECT * FROM hc_medical_resources WHERE synced_at IS NULL ORDER BY fetched_at_millis ASC LIMIT :limit")
    suspend fun unsyncedMedicalResources(limit: Int): List<HealthMedicalResourceEntity>

    @Query("UPDATE hc_medical_resources SET synced_at = :syncedAt WHERE id IN (:ids)")
    suspend fun markMedicalResourcesSynced(ids: List<String>, syncedAt: Long)

    // ---- Pending deletions ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun queueDeletedSampleIds(rows: List<PendingSampleDeleteEntity>)

    @Query("SELECT source_id FROM hc_pending_sample_deletes ORDER BY deleted_at ASC LIMIT :limit")
    suspend fun pendingDeletedSampleIds(limit: Int): List<String>

    @Query("DELETE FROM hc_pending_sample_deletes WHERE source_id IN (:sourceIds)")
    suspend fun clearDeletedSampleIds(sourceIds: List<String>)

    // ---- Resend ----
    @Query("UPDATE hc_records SET synced_at = NULL")
    suspend fun unmarkAllRecords()

    @Query("UPDATE hc_samples SET synced_at = NULL")
    suspend fun unmarkAllSamples()

    @Query("UPDATE hc_daily_metrics SET synced_at = NULL")
    suspend fun unmarkAllDaily()

    @Query("UPDATE hc_sleep_sessions SET synced_at = NULL")
    suspend fun unmarkAllSleep()

    @Query("UPDATE hc_exercise_sessions SET synced_at = NULL")
    suspend fun unmarkAllExercises()

    @Query("UPDATE hc_medical_resources SET synced_at = NULL")
    suspend fun unmarkAllMedicalResources()

    /** Marks every row unsent, so the next push sends all of it. */
    @Transaction
    suspend fun unmarkAllSynced() {
        unmarkAllRecords()
        unmarkAllSamples()
        unmarkAllDaily()
        unmarkAllSleep()
        unmarkAllExercises()
        unmarkAllMedicalResources()
    }

    // ---- Change tokens ----
    @Query("SELECT * FROM hc_change_tokens WHERE record_type = :recordType")
    suspend fun getChangeToken(recordType: String): HealthChangeTokenEntity?

    @Query("SELECT * FROM hc_change_tokens")
    fun observeChangeTokens(): Flow<List<HealthChangeTokenEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveChangeToken(entity: HealthChangeTokenEntity)

    @Query("DELETE FROM hc_change_tokens")
    suspend fun clearAllChangeTokens()

    @Transaction
    suspend fun flushIngestedPage(
        records: List<HealthRecordEntity>,
        samples: List<HealthSampleEntity>,
        sleep: List<SleepSessionEntity>,
        exercises: List<ExerciseSessionEntity>,
        changeToken: HealthChangeTokenEntity? = null,
    ) {
        if (records.isNotEmpty()) records.chunked(250).forEach { upsertRecords(it) }
        if (samples.isNotEmpty()) samples.chunked(500).forEach { upsertSamples(it) }
        if (sleep.isNotEmpty()) sleep.chunked(100).forEach { upsertSleep(it) }
        if (exercises.isNotEmpty()) exercises.chunked(100).forEach { upsertExercises(it) }
        if (changeToken != null) saveChangeToken(changeToken)
    }
}
