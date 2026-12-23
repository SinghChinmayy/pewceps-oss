package me.chinmaysingh.pewceps.feature.workouts.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * An exercise, seeded from assets/exercises/seed.json or created by the user. List columns hold comma-separated enum names;
 * text lists (aliases, instructions, tips) hold a JSON array.
 */
@Entity(tableName = "exercise", indices = [Index("name")])
data class ExerciseEntity(
    /** `rdb:...`, `exm:...` (seeded) or `usr:...` (created by the user). */
    @PrimaryKey val id: String,
    val name: String,
    /** JSON array of other names. */
    val aliases: String,
    val source: String,
    val equipment: String,
    @ColumnInfo(name = "equipment_detail") val equipmentDetail: String?,
    @ColumnInfo(name = "primary_muscles") val primaryMuscles: String,
    @ColumnInfo(name = "secondary_muscles") val secondaryMuscles: String,
    @ColumnInfo(name = "log_type") val logType: String,
    val category: String,
    val description: String,
    /** JSON array. */
    val instructions: String,
    /** JSON array. */
    val tips: String,
    @ColumnInfo(name = "video_url") val videoUrl: String?,
    @ColumnInfo(name = "image_start") val imageStart: String?,
    @ColumnInfo(name = "image_peak") val imagePeak: String?,
    @ColumnInfo(name = "image_main") val imageMain: String?,
    @ColumnInfo(name = "license_author") val licenseAuthor: String?,
    @ColumnInfo(name = "license_name") val licenseName: String?,
    @ColumnInfo(name = "license_url") val licenseUrl: String?,
    /** Lower-case name and aliases, for search. */
    @ColumnInfo(name = "search_text") val searchText: String,
    @ColumnInfo(name = "is_custom") val isCustom: Boolean,
    /** Set when a seed update removed it. The row stays so logged sets keep their exercise. */
    val archived: Boolean,
    /** The user changed a seeded exercise; a seed update must not overwrite it. */
    @ColumnInfo(name = "user_edited") val userEdited: Boolean,
)

/** Small key/value store inside workouts.db, used for the seed version. */
@Entity(tableName = "seed_meta")
data class SeedMetaEntity(
    @PrimaryKey val key: String,
    val value: String,
)

/** What the list query returns: no instructions or other long text. */
data class ExerciseListRow(
    val id: String,
    val name: String,
    val aliases: String,
    val equipment: String,
    @ColumnInfo(name = "primary_muscles") val primaryMuscles: String,
    @ColumnInfo(name = "log_type") val logType: String,
    @ColumnInfo(name = "image_start") val imageStart: String?,
    @ColumnInfo(name = "image_main") val imageMain: String?,
    @ColumnInfo(name = "is_custom") val isCustom: Boolean,
)
