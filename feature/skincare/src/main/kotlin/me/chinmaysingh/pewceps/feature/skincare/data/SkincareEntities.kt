package me.chinmaysingh.pewceps.feature.skincare.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import java.time.LocalDate

@Entity(tableName = "product")
data class ProductEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** A [Category.key]. */
    val category: String,
    val morning: Boolean,
    val evening: Boolean,
    /** Weekdays as bits: Monday is bit 0. */
    val days: Int,
    /** Epoch day it was added. */
    @ColumnInfo(name = "added_on") val addedOn: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** Set when deleted. The row stays so logged days keep their product. */
    @ColumnInfo(name = "archived_at") val archivedAt: Long? = null,
)

/**
 * One entry of a product's plan history: the plan from [effectiveFrom] (epoch day) until the product's next entry.
 * An edit on the same day replaces the entry. The product row itself holds the plan in force today.
 */
@Entity(tableName = "product_plan", primaryKeys = ["product_id", "effective_from"])
data class ProductPlanEntity(
    @ColumnInfo(name = "product_id") val productId: String,
    @ColumnInfo(name = "effective_from") val effectiveFrom: Long,
    val morning: Boolean,
    val evening: Boolean,
    /** Weekdays as bits: Monday is bit 0. */
    val days: Int,
)

@Entity(
    tableName = "usage_log",
    primaryKeys = ["date", "period", "product_id"],
    indices = [Index("product_id")],
)
data class UsageLogEntity(
    /** Epoch day. */
    val date: Long,
    /** A [Period.key]. */
    val period: String,
    @ColumnInfo(name = "product_id") val productId: String,
    /** A [UsageStatus.key]. */
    val status: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(tableName = "check_in", primaryKeys = ["date", "period"])
data class CheckInEntity(
    val date: Long,
    val period: String,
    /** A [Feel.key], or null when not answered. */
    val feel: String?,
    /** [Symptom.key]s joined by commas; empty when none. */
    val symptoms: String,
    val note: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/** What the skin check-in needs. One row, [id] always 1; no row means the defaults. */
@Entity(tableName = "check_in_settings")
data class CheckInSettingsEntity(
    @PrimaryKey val id: Int = SINGLE_ROW,
    /** [Pose.key]s joined by commas; may be empty. */
    val poses: String,
    @ColumnInfo(name = "feel_required") val feelRequired: Boolean,
) {
    companion object {
        const val SINGLE_ROW = 1
    }
}

internal fun CheckInSettingsEntity.toSettings() = CheckInSettings(
    poses = poses.split(',').mapNotNull { Pose.fromKey(it) }.filterTo(mutableSetOf()) { it.group == PoseGroup.SKIN },
    feelRequired = feelRequired,
)

internal fun CheckInSettings.toEntity() = CheckInSettingsEntity(
    poses = SkinPoses.filter { it in poses }.joinToString(",") { it.key },
    feelRequired = feelRequired,
)

internal fun ProductPlanEntity.toPlan() = ProductPlan(
    effectiveFrom = LocalDate.ofEpochDay(effectiveFrom),
    periods = periodsOf(morning, evening),
    days = days.toDays(),
)

private fun periodsOf(morning: Boolean, evening: Boolean): Set<Period> = buildSet {
    if (morning) add(Period.MORNING)
    if (evening) add(Period.EVENING)
}

/** [plans] are this product's history rows, in any order. With none (should not happen after the migration) the product row is the plan. */
internal fun ProductEntity.toProduct(plans: List<ProductPlanEntity> = emptyList()): Product {
    val history = plans.sortedBy { it.effectiveFrom }.map { it.toPlan() }
        .ifEmpty { listOf(ProductPlan(LocalDate.ofEpochDay(addedOn), periodsOf(morning, evening), days.toDays())) }
    val current = history.last()
    return Product(
        id = id,
        name = name,
        category = Category.fromKey(category),
        periods = current.periods,
        days = current.days,
        addedOn = LocalDate.ofEpochDay(addedOn),
        plans = history,
    )
}

internal fun UsageLogEntity.toLog(): UsageLog? {
    val period = Period.fromKey(period) ?: return null
    val status = UsageStatus.fromKey(status) ?: return null
    return UsageLog(LocalDate.ofEpochDay(date), period, productId, status)
}

internal fun CheckInEntity.toCheckIn(): CheckIn? {
    val period = Period.fromKey(period) ?: return null
    return CheckIn(
        date = LocalDate.ofEpochDay(date),
        period = period,
        feel = Feel.fromKey(feel),
        symptoms = symptoms.split(',').mapNotNullTo(mutableSetOf()) { Symptom.fromKey(it) },
        note = note,
    )
}
