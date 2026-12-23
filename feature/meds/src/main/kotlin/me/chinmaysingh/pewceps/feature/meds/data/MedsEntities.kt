package me.chinmaysingh.pewceps.feature.meds.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** A med or supplement. Its schedule lives in [ItemPlanEntity]; whether it is Active or Past comes from there too. */
@Entity(tableName = "item")
data class ItemEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** An [me.chinmaysingh.pewceps.feature.meds.domain.ItemKind] key. */
    val kind: String,
    /** An [me.chinmaysingh.pewceps.feature.meds.domain.ItemForm] key. */
    val form: String,
    val notes: String,
    /** What one serving is, for contents: "1 scoop". */
    @ColumnInfo(name = "serving_amount") val servingAmount: Double?,
    @ColumnInfo(name = "serving_unit") val servingUnit: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/** One entry of an item's plan history, in force from [effectiveFrom] (epoch day) until the item's next entry. */
@Entity(
    tableName = "item_plan",
    primaryKeys = ["item_id", "effective_from"],
    foreignKeys = [ForeignKey(entity = ItemEntity::class, parentColumns = ["id"], childColumns = ["item_id"], onDelete = ForeignKey.CASCADE)],
)
data class ItemPlanEntity(
    @ColumnInfo(name = "item_id") val itemId: String,
    @ColumnInfo(name = "effective_from") val effectiveFrom: Long,
    val active: Boolean,
    /** A [me.chinmaysingh.pewceps.feature.meds.domain.ScheduleKind] key. */
    val schedule: String,
    /** Weekdays as bits: Monday is bit 0. */
    @ColumnInfo(name = "days_mask") val daysMask: Int,
    @ColumnInfo(name = "every_x") val everyX: Int,
    /** Epoch day that "every X days" counts from. */
    @ColumnInfo(name = "anchor_day") val anchorDay: Long,
    /** Last epoch day of a course, or null for no end. */
    @ColumnInfo(name = "course_end") val courseEnd: Long?,
)

/** A planned dose of one plan entry. */
@Entity(
    tableName = "dose_plan",
    primaryKeys = ["item_id", "effective_from", "dose_index"],
    foreignKeys = [
        ForeignKey(
            entity = ItemPlanEntity::class,
            parentColumns = ["item_id", "effective_from"],
            childColumns = ["item_id", "effective_from"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class DosePlanEntity(
    @ColumnInfo(name = "item_id") val itemId: String,
    @ColumnInfo(name = "effective_from") val effectiveFrom: Long,
    @ColumnInfo(name = "dose_index") val doseIndex: Int,
    /** A [me.chinmaysingh.pewceps.feature.meds.domain.Slot] key. */
    val slot: String,
    @ColumnInfo(name = "custom_label") val customLabel: String?,
    /** Minutes after midnight. */
    @ColumnInfo(name = "time_min") val timeMin: Int,
    val amount: Double?,
    val unit: String?,
    val remind: Boolean,
)

/** What one serving holds, for one plan entry. */
@Entity(
    tableName = "item_content",
    primaryKeys = ["item_id", "effective_from", "ingredient_id"],
    foreignKeys = [
        ForeignKey(
            entity = ItemPlanEntity::class,
            parentColumns = ["item_id", "effective_from"],
            childColumns = ["item_id", "effective_from"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ItemContentEntity(
    @ColumnInfo(name = "item_id") val itemId: String,
    @ColumnInfo(name = "effective_from") val effectiveFrom: Long,
    @ColumnInfo(name = "ingredient_id") val ingredientId: String,
    val amount: Double,
    val unit: String,
)

/**
 * A logged dose. [doseIndex] null is an extra dose; a planned dose has at most one log per day. Unmarked doses have
 * no row. Edits and deletes are hard (no history), as decided for meds.
 */
@Entity(
    tableName = "dose_log",
    indices = [Index(value = ["date", "item_id", "dose_index"], unique = true), Index("item_id")],
)
data class DoseLogEntity(
    @PrimaryKey val id: String,
    /** Epoch day. */
    val date: Long,
    @ColumnInfo(name = "item_id") val itemId: String,
    @ColumnInfo(name = "dose_index") val doseIndex: Int?,
    /** A [me.chinmaysingh.pewceps.feature.meds.domain.LogStatus] key. */
    val status: String,
    val amount: Double?,
    val unit: String?,
    /** Epoch ms, for taken doses. */
    @ColumnInfo(name = "taken_at") val takenAt: Long?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/** What a taken dose delivered, saved with the log so later edits to the item never change past days. */
@Entity(
    tableName = "log_ingredient",
    primaryKeys = ["log_id", "ingredient_id"],
    foreignKeys = [ForeignKey(entity = DoseLogEntity::class, parentColumns = ["id"], childColumns = ["log_id"], onDelete = ForeignKey.CASCADE)],
)
data class LogIngredientEntity(
    @ColumnInfo(name = "log_id") val logId: String,
    @ColumnInfo(name = "ingredient_id") val ingredientId: String,
    val amount: Double,
    val unit: String,
)

/** The ingredient catalogue: bundled rows (seeded from the asset) and the user's custom ones. */
@Entity(tableName = "ingredient")
data class IngredientEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** Other names, separated by "|". */
    val aliases: String,
    @ColumnInfo(name = "default_unit") val defaultUnit: String,
    /** Health Connect `NutritionRecord` field, when it has one. */
    @ColumnInfo(name = "hc_field") val hcField: String?,
    /** Micrograms per IU (vitamins A, D, E). */
    @ColumnInfo(name = "iu_mcg") val iuMcg: Double?,
    val custom: Boolean,
    /** Asset version that wrote this row; 0 for custom rows. */
    @ColumnInfo(name = "catalog_version") val catalogVersion: Int,
)

@Entity(tableName = "custom_unit")
data class CustomUnitEntity(@PrimaryKey val name: String)

/** One row (id 1). No row means the defaults. */
@Entity(tableName = "meds_settings")
data class MedsSettingsEntity(
    @PrimaryKey val id: Int = 1,
    @ColumnInfo(name = "training_days_mask") val trainingDaysMask: Int,
    @ColumnInfo(name = "gym_time_min") val gymTimeMin: Int,
    @ColumnInfo(name = "session_min") val sessionMin: Int,
)
