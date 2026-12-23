package me.chinmaysingh.pewceps.feature.meds.data

import me.chinmaysingh.pewceps.feature.meds.domain.ContentAmount
import me.chinmaysingh.pewceps.feature.meds.domain.DosePlan
import me.chinmaysingh.pewceps.feature.meds.domain.ItemForm
import me.chinmaysingh.pewceps.feature.meds.domain.ItemKind
import me.chinmaysingh.pewceps.feature.meds.domain.ItemPlan
import me.chinmaysingh.pewceps.feature.meds.domain.ScheduleKind
import me.chinmaysingh.pewceps.feature.meds.domain.planOn
import java.time.DayOfWeek
import java.time.LocalDate

/** A med or supplement with its whole plan history and the contents of each plan entry. */
data class MedItem(
    val id: String,
    val name: String,
    val kind: ItemKind,
    val form: ItemForm,
    val notes: String,
    val servingAmount: Double?,
    val servingUnit: String?,
    val plans: List<ItemPlan>,
    /** Contents per serving, keyed by the plan entry's effective day. */
    val contents: Map<LocalDate, List<ContentAmount>>,
) {
    /** Active (on the list of things to take) on [date]; Past otherwise. */
    fun isActive(date: LocalDate): Boolean = plans.planOn(date)?.active == true

    /** What one serving held on [date]. */
    fun contentsOn(date: LocalDate): List<ContentAmount> =
        plans.planOn(date)?.let { contents[it.effectiveFrom] }.orEmpty()
}

/** What the Add / edit item form saves. */
data class ItemDraft(
    val name: String,
    val kind: ItemKind,
    val form: ItemForm,
    val notes: String,
    val servingAmount: Double?,
    val servingUnit: String?,
    val schedule: ScheduleKind,
    val days: Set<DayOfWeek>,
    val everyX: Int,
    val courseEnd: LocalDate?,
    val doses: List<DosePlan>,
    val contents: List<ContentAmount>,
)

/** An ingredient from the bundled catalogue or added by the user. */
data class Ingredient(
    val id: String,
    val name: String,
    val aliases: List<String>,
    val defaultUnit: String,
    /** Health Connect `NutritionRecord` field, or null when Health Connect has none (creatine, EPA, DHA). */
    val hcField: String?,
    val iuMcg: Double?,
    val custom: Boolean,
)

internal fun Set<DayOfWeek>.toMask(): Int = fold(0) { mask, day -> mask or (1 shl (day.value - 1)) }

internal fun Int.toDays(): Set<DayOfWeek> = DayOfWeek.entries.filter { this and (1 shl (it.value - 1)) != 0 }.toSet()
