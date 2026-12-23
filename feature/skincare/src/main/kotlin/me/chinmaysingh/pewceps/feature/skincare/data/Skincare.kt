package me.chinmaysingh.pewceps.feature.skincare.data

import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import java.time.DayOfWeek
import java.time.LocalDate

/** Morning or evening routine. [key] is what the database stores. */
enum class Period(val key: String, val label: String) {
    MORNING("morning", "Morning"),
    EVENING("evening", "Evening"),
    ;

    companion object {
        fun fromKey(key: String): Period? = entries.firstOrNull { it.key == key }
    }
}

/**
 * The four guiding steps, in application order: cleanse, treat, moisturize, protect. A product without a step
 * (eye care, a mask) sorts after them. Steps are guidance, not a checklist to fill.
 */
enum class Step(val label: String, val hint: String) {
    CLEANSE("Cleanse", "Face wash, gel or balm"),
    TREAT("Treat", "Serums and treatments. Optional"),
    MOISTURIZE("Moisturize", "Cream, lotion or gel"),
    PROTECT("Protect", "Sunscreen, the last morning step"),
    ;

    /**
     * The type a tap on the step picks. A `when`, not a constructor argument: [Category] refers to [Step], and two
     * enums that pass each other's constants to their constructors see null for whichever loads second.
     */
    val defaultCategory: Category
        get() = when (this) {
            CLEANSE -> Category.CLEANSER
            TREAT -> Category.TREATMENT
            MOISTURIZE -> Category.MOISTURIZER
            PROTECT -> Category.SUNSCREEN
        }
}

/** A product type. [step] places it in the routine order; null sorts last. [key] is stored. */
enum class Category(val key: String, val label: String, val step: Step?) {
    CLEANSER("cleanser", "Cleanser", Step.CLEANSE),
    CLEANSING_BALM("cleansing_balm", "Cleansing oil or balm", Step.CLEANSE),
    TONER("toner", "Toner or essence", Step.TREAT),
    SERUM("serum", "Serum", Step.TREAT),
    TREATMENT("treatment", "Treatment", Step.TREAT),
    EXFOLIANT("exfoliant", "Exfoliant", Step.TREAT),
    MOISTURIZER("moisturizer", "Moisturizer", Step.MOISTURIZE),
    SUNSCREEN("sunscreen", "Sunscreen", Step.PROTECT),
    EYE_CARE("eye_care", "Eye care", null),
    LIP_CARE("lip_care", "Lip care", null),
    MASK("mask", "Mask", null),
    OTHER("other", "Other", null),
    ;

    companion object {
        fun fromKey(key: String): Category = entries.firstOrNull { it.key == key } ?: OTHER
    }
}

/** The routines and weekdays a product is planned for, from [effectiveFrom] until the next entry replaces it. */
data class ProductPlan(
    val effectiveFrom: LocalDate,
    val periods: Set<Period>,
    val days: Set<DayOfWeek>,
)

data class Product(
    val id: String,
    val name: String,
    val category: Category,
    /** The plan in force today: the latest entry of [plans]. */
    val periods: Set<Period>,
    val days: Set<DayOfWeek>,
    /** The day it was added. Days before it never count as planned. */
    val addedOn: LocalDate,
    /** Plan history, oldest first. Every edit adds or replaces the entry of its day; a past day reads the entry then in force. */
    val plans: List<ProductPlan> = listOf(ProductPlan(addedOn, periods, days)),
) {
    /** Sort rank: step order, then products without a step. */
    val rank: Int get() = category.step?.ordinal ?: Step.entries.size

    /** The short label rows show: the step name, or the type for products without a step. */
    val stepLabel: String get() = category.step?.label ?: category.label

    /** The plan that applied on [date], or null before the first entry. */
    fun planOn(date: LocalDate): ProductPlan? = plans.lastOrNull { !it.effectiveFrom.isAfter(date) }

    fun isPlanned(date: LocalDate, period: Period): Boolean {
        val plan = planOn(date) ?: return false
        return !date.isBefore(addedOn) && period in plan.periods && date.dayOfWeek in plan.days
    }
}

/** What the user enters for a product. */
data class ProductDraft(
    val name: String,
    val category: Category,
    val periods: Set<Period>,
    val days: Set<DayOfWeek>,
)

enum class UsageStatus(val key: String) {
    USED("used"),
    SKIPPED("skipped"),
    ;

    companion object {
        fun fromKey(key: String): UsageStatus? = entries.firstOrNull { it.key == key }
    }
}

/** One product's use in one routine on one day. No log means not recorded yet. */
data class UsageLog(val date: LocalDate, val period: Period, val productId: String, val status: UsageStatus)

/** How the skin felt. Unanswered means not recorded, never "fine". */
enum class Feel(val key: String, val label: String) {
    NORMAL("normal", "Normal"),
    CHANGES("changes", "Changes"),
    ;

    companion object {
        fun fromKey(key: String?): Feel? = entries.firstOrNull { it.key == key }
    }
}

/** What changed. Only recorded with [Feel.CHANGES]; an unselected one means not recorded, not absent. */
enum class Symptom(val key: String, val label: String) {
    DRYNESS("dryness", "Dryness"),
    REDNESS("redness", "Redness"),
    IRRITATION("irritation", "Irritation"),
    BREAKOUTS("breakouts", "Breakouts"),
    FEELS_BETTER("feels_better", "Feels better"),
    ;

    companion object {
        fun fromKey(key: String): Symptom? = entries.firstOrNull { it.key == key }
    }
}

/** The quick skin check-in for one routine on one day. */
data class CheckIn(
    val date: LocalDate,
    val period: Period,
    val feel: Feel? = null,
    val symptoms: Set<Symptom> = emptySet(),
    val note: String = "",
) {
    val isEmpty: Boolean get() = feel == null && symptoms.isEmpty() && note.isBlank()
}

/** The face poses, in display order: Front, Left, Right. */
val SkinPoses: List<Pose> = Pose.of(PoseGroup.SKIN)

/**
 * "Skin check-in needs" (plan decision 5): which face [poses] a day's check-in counts, and whether a feel answer is
 * [feelRequired]. Defaults to all three poses and a feel answer. [poses] may be empty: then no photo is required.
 */
data class CheckInSettings(
    val poses: Set<Pose> = SkinPoses.toSet(),
    val feelRequired: Boolean = true,
) {
    companion object {
        val Default = CheckInSettings()
    }
}

internal fun Set<DayOfWeek>.toMask(): Int = fold(0) { mask, day -> mask or (1 shl (day.value - 1)) }

internal fun Int.toDays(): Set<DayOfWeek> = DayOfWeek.entries.filterTo(mutableSetOf()) { this and (1 shl (it.value - 1)) != 0 }
