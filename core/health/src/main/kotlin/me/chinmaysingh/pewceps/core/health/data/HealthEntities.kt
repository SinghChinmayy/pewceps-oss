package me.chinmaysingh.pewceps.core.health.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Lossless snapshot of any Health Connect [androidx.health.connect.client.records.Record] across all
 * 41 supported record types. Every parameter, nested sample/stage/lap/segment/route/goal/target, and
 * full [androidx.health.connect.client.records.metadata.Metadata] lives in [payloadJson].
 */
@Entity(
    tableName = "hc_records",
    indices = [
        Index(value = ["record_type", "start_time_millis"]),
        Index(value = ["start_time_millis"]),
        Index(value = ["data_origin_package"]),
        Index(value = ["synced_at"]),
    ],
)
data class HealthRecordEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "record_type")
    val recordType: String,
    @ColumnInfo(name = "category")
    val category: String,
    @ColumnInfo(name = "start_time_millis")
    val startTimeMillis: Long,
    @ColumnInfo(name = "end_time_millis")
    val endTimeMillis: Long,
    @ColumnInfo(name = "start_zone_offset_seconds")
    val startZoneOffsetSeconds: Int?,
    @ColumnInfo(name = "end_zone_offset_seconds")
    val endZoneOffsetSeconds: Int?,
    @ColumnInfo(name = "data_origin_package")
    val dataOriginPackage: String,
    @ColumnInfo(name = "recording_method")
    val recordingMethod: Int,
    @ColumnInfo(name = "device_type")
    val deviceType: Int?,
    @ColumnInfo(name = "device_manufacturer")
    val deviceManufacturer: String?,
    @ColumnInfo(name = "device_model")
    val deviceModel: String?,
    @ColumnInfo(name = "client_record_id")
    val clientRecordId: String?,
    @ColumnInfo(name = "client_record_version")
    val clientRecordVersion: Long,
    @ColumnInfo(name = "last_modified_time_millis")
    val lastModifiedTimeMillis: Long,
    @ColumnInfo(name = "primary_summary")
    val primarySummary: String,
    @ColumnInfo(name = "primary_value")
    val primaryValue: Double?,
    @ColumnInfo(name = "primary_unit")
    val primaryUnit: String?,
    @ColumnInfo(name = "payload_json")
    val payloadJson: String,
    @ColumnInfo(name = "fetched_at_millis")
    val fetchedAtMillis: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "synced_at")
    val syncedAt: Long? = null,
)

/** Daily source-prioritized rollups computed via Health Connect `aggregate()` and sample fallbacks. */
@Entity(tableName = "hc_daily_metrics")
data class DailyHealthEntity(
    @PrimaryKey
    @ColumnInfo(name = "day_iso")
    val dayIso: String,
    @ColumnInfo(name = "steps")
    val steps: Int? = null,
    @ColumnInfo(name = "distance_meters")
    val distanceMeters: Double? = null,
    @ColumnInfo(name = "active_calories_kcal")
    val activeCaloriesKcal: Double? = null,
    @ColumnInfo(name = "total_calories_kcal")
    val totalCaloriesKcal: Double? = null,
    @ColumnInfo(name = "basal_calories_kcal")
    val basalCaloriesKcal: Double? = null,
    @ColumnInfo(name = "elevation_gained_meters")
    val elevationGainedMeters: Double? = null,
    @ColumnInfo(name = "floors_climbed")
    val floorsClimbed: Double? = null,
    @ColumnInfo(name = "wheelchair_pushes")
    val wheelchairPushes: Int? = null,
    @ColumnInfo(name = "exercise_duration_min")
    val exerciseDurationMin: Int? = null,
    @ColumnInfo(name = "sleep_duration_min")
    val sleepDurationMin: Int? = null,
    @ColumnInfo(name = "mindfulness_duration_min")
    val mindfulnessDurationMin: Int? = null,
    @ColumnInfo(name = "hydration_ml")
    val hydrationMl: Double? = null,
    @ColumnInfo(name = "nutrition_calories_kcal")
    val nutritionCaloriesKcal: Double? = null,
    @ColumnInfo(name = "nutrition_protein_g")
    val nutritionProteinGrams: Double? = null,
    @ColumnInfo(name = "nutrition_carbs_g")
    val nutritionCarbsGrams: Double? = null,
    @ColumnInfo(name = "nutrition_fat_g")
    val nutritionFatGrams: Double? = null,
    @ColumnInfo(name = "resting_hr_bpm")
    val restingHrBpm: Double? = null,
    @ColumnInfo(name = "hr_avg_bpm")
    val hrAvgBpm: Double? = null,
    @ColumnInfo(name = "hr_min_bpm")
    val hrMinBpm: Double? = null,
    @ColumnInfo(name = "hr_max_bpm")
    val hrMaxBpm: Double? = null,
    @ColumnInfo(name = "hrv_rmssd_ms")
    val hrvRmssdMs: Double? = null,
    @ColumnInfo(name = "spo2_pct")
    val spo2Pct: Double? = null,
    @ColumnInfo(name = "respiratory_rate_rpm")
    val respiratoryRateRpm: Double? = null,
    @ColumnInfo(name = "skin_temp_delta_c")
    val skinTempDeltaC: Double? = null,
    @ColumnInfo(name = "weight_kg")
    val weightKg: Double? = null,
    @ColumnInfo(name = "body_fat_pct")
    val bodyFatPct: Double? = null,
    @ColumnInfo(name = "source_origin")
    val sourceOrigin: String? = null,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "synced_at")
    val syncedAt: Long? = null,
)

@Entity(
    tableName = "hc_sleep_sessions",
    indices = [Index(value = ["start_time_millis"])],
)
data class SleepSessionEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "start_time_millis")
    val startTimeMillis: Long,
    @ColumnInfo(name = "end_time_millis")
    val endTimeMillis: Long,
    @ColumnInfo(name = "duration_min")
    val durationMin: Int,
    @ColumnInfo(name = "title")
    val title: String?,
    @ColumnInfo(name = "notes")
    val notes: String?,
    @ColumnInfo(name = "stages_json")
    val stagesJson: String,
    @ColumnInfo(name = "source_origin")
    val sourceOrigin: String?,
    @ColumnInfo(name = "deleted")
    val deleted: Boolean = false,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "synced_at")
    val syncedAt: Long? = null,
)

@Entity(
    tableName = "hc_exercise_sessions",
    indices = [Index(value = ["start_time_millis"])],
)
data class ExerciseSessionEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "start_time_millis")
    val startTimeMillis: Long,
    @ColumnInfo(name = "end_time_millis")
    val endTimeMillis: Long,
    @ColumnInfo(name = "exercise_type")
    val exerciseType: String,
    @ColumnInfo(name = "title")
    val title: String?,
    @ColumnInfo(name = "notes")
    val notes: String?,
    @ColumnInfo(name = "distance_meters")
    val distanceMeters: Double?,
    @ColumnInfo(name = "active_calories_kcal")
    val activeCaloriesKcal: Double?,
    @ColumnInfo(name = "avg_hr_bpm")
    val avgHrBpm: Double?,
    @ColumnInfo(name = "max_hr_bpm")
    val maxHrBpm: Double?,
    @ColumnInfo(name = "segment_count")
    val segmentCount: Int = 0,
    @ColumnInfo(name = "lap_count")
    val lapCount: Int = 0,
    @ColumnInfo(name = "route_point_count")
    val routePointCount: Int = 0,
    @ColumnInfo(name = "source_origin")
    val sourceOrigin: String?,
    @ColumnInfo(name = "deleted")
    val deleted: Boolean = false,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "synced_at")
    val syncedAt: Long? = null,
)

@Entity(
    tableName = "hc_samples",
    primaryKeys = ["record_type", "recorded_at_millis", "source_id"],
    indices = [
        Index(value = ["source_id"]),
        Index(value = ["synced_at"]),
    ],
)
data class HealthSampleEntity(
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
    @ColumnInfo(name = "synced_at")
    val syncedAt: Long? = null,
)

/** FHIR Personal Health Records imported from Health Connect 1.1.0+ when granted. */
@Entity(
    tableName = "hc_medical_resources",
    indices = [Index(value = ["medical_resource_type"]), Index(value = ["synced_at"])],
)
data class HealthMedicalResourceEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "medical_resource_type")
    val medicalResourceType: Int,
    @ColumnInfo(name = "medical_resource_type_label")
    val medicalResourceTypeLabel: String,
    @ColumnInfo(name = "data_source_id")
    val dataSourceId: String,
    @ColumnInfo(name = "data_source_name")
    val dataSourceName: String?,
    @ColumnInfo(name = "data_source_package")
    val dataSourcePackage: String?,
    @ColumnInfo(name = "fhir_version")
    val fhirVersion: String,
    @ColumnInfo(name = "fhir_resource_type")
    val fhirResourceType: Int,
    @ColumnInfo(name = "fhir_resource_type_label")
    val fhirResourceTypeLabel: String,
    @ColumnInfo(name = "fhir_resource_id")
    val fhirResourceId: String,
    @ColumnInfo(name = "fhir_json")
    val fhirJson: String,
    @ColumnInfo(name = "fetched_at_millis")
    val fetchedAtMillis: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "synced_at")
    val syncedAt: Long? = null,
)

@Entity(tableName = "hc_pending_sample_deletes")
data class PendingSampleDeleteEntity(
    @PrimaryKey
    @ColumnInfo(name = "source_id")
    val sourceId: String,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long,
)

@Entity(tableName = "hc_change_tokens")
data class HealthChangeTokenEntity(
    @PrimaryKey
    @ColumnInfo(name = "record_type")
    val recordType: String,
    @ColumnInfo(name = "token")
    val token: String?,
    @ColumnInfo(name = "updated_at_millis")
    val updatedAtMillis: Long,
    @ColumnInfo(name = "historic_backfilled_at_millis")
    val historicBackfilledAtMillis: Long? = null,
    @ColumnInfo(name = "last_error")
    val lastError: String? = null,
)
