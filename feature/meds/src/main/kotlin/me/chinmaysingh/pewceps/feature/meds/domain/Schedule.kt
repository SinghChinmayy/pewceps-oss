package me.chinmaysingh.pewceps.feature.meds.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Med or supplement. Only a label; both behave the same. */
enum class ItemKind(val key: String, val label: String) {
    MED("med", "Med"),
    SUPPLEMENT("supplement", "Supplement");

    companion object {
        fun of(key: String): ItemKind = entries.firstOrNull { it.key == key } ?: SUPPLEMENT
    }
}

/** What the item looks like; sets the default unit. */
enum class ItemForm(val key: String, val label: String, val defaultUnit: String) {
    TABLET("tablet", "Tablet", "tablet"),
    CAPSULE("capsule", "Capsule", "capsule"),
    POWDER("powder", "Powder", "scoop"),
    LIQUID("liquid", "Liquid", "mL"),
    OTHER("other", "Other", "tablet");

    companion object {
        fun of(key: String): ItemForm = entries.firstOrNull { it.key == key } ?: OTHER
    }
}

/**
 * When in the day a dose is taken. Clock slots have a fixed default time; the workout slots take theirs from the gym
 * time in [MedsSettings]. Every time stays editable per dose.
 */
enum class Slot(val key: String, val label: String, private val fixedMinutes: Int?) {
    MORNING("morning", "Morning", 8 * 60),
    AFTERNOON("afternoon", "Afternoon", 12 * 60),
    EVENING("evening", "Evening", 18 * 60),
    NIGHT("night", "Night", 21 * 60),
    PRE_WORKOUT("pre_workout", "Pre-workout", null),
    POST_WORKOUT("post_workout", "Post-workout", null),
    CUSTOM("custom", "Custom", null);

    /** Default time in minutes after midnight. Pre-workout is 30 min before the gym; post-workout is when the session ends. */
    fun defaultTime(settings: MedsSettings): Int = when (this) {
        PRE_WORKOUT -> (settings.gymTimeMin - 30).coerceAtLeast(0)
        POST_WORKOUT -> (settings.gymTimeMin + settings.sessionMin).coerceAtMost(24 * 60 - 1)
        CUSTOM -> 9 * 60
        else -> fixedMinutes!!
    }

    companion object {
        fun of(key: String): Slot = entries.firstOrNull { it.key == key } ?: CUSTOM
    }
}

enum class ScheduleKind(val key: String, val label: String) {
    DAILY("daily", "Every day"),
    WEEKDAYS("weekdays", "Specific days"),
    TRAINING("training", "Training days"),
    REST("rest", "Rest days"),
    EVERY_X("every_x", "Every X days"),
    AS_NEEDED("as_needed", "As needed");

    companion object {
        fun of(key: String): ScheduleKind = entries.firstOrNull { it.key == key } ?: DAILY
    }
}

/** Training weekdays and gym time, for training-day schedules and the workout slots. */
data class MedsSettings(
    val trainingDays: Set<DayOfWeek> = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
    val gymTimeMin: Int = 18 * 60 + 30,
    val sessionMin: Int = 60,
) {
    fun isTrainingDay(date: LocalDate): Boolean = date.dayOfWeek in trainingDays
}

/** One planned dose of an item: slot, time (minutes after midnight), planned amount and unit, reminder. */
data class DosePlan(
    val index: Int,
    val slot: Slot,
    val customLabel: String?,
    val timeMin: Int,
    val amount: Double?,
    val unit: String?,
    val remind: Boolean,
) {
    val label: String get() = if (slot == Slot.CUSTOM && !customLabel.isNullOrBlank()) customLabel else slot.label
}

/**
 * One entry of an item's plan history, in force from [effectiveFrom] until the item's next entry. Stopping an item
 * writes an entry with [active] false; restarting writes an active one. Past days read the entry in force that day.
 */
data class ItemPlan(
    val itemId: String,
    val effectiveFrom: LocalDate,
    val active: Boolean,
    val schedule: ScheduleKind,
    val days: Set<DayOfWeek>,
    val everyX: Int,
    val anchor: LocalDate,
    val courseEnd: LocalDate?,
    val doses: List<DosePlan>,
) {
    /** Whether this plan expects doses on [date]. As-needed items are never due. */
    fun isDue(date: LocalDate, settings: MedsSettings): Boolean {
        if (!active || date.isBefore(effectiveFrom)) return false
        if (courseEnd != null && date.isAfter(courseEnd)) return false
        return when (schedule) {
            ScheduleKind.DAILY -> true
            ScheduleKind.WEEKDAYS -> date.dayOfWeek in days
            ScheduleKind.TRAINING -> settings.isTrainingDay(date)
            ScheduleKind.REST -> !settings.isTrainingDay(date)
            ScheduleKind.EVERY_X -> {
                val gap = ChronoUnit.DAYS.between(anchor, date)
                gap >= 0 && gap % everyX.coerceAtLeast(1) == 0L
            }
            ScheduleKind.AS_NEEDED -> false
        }
    }
}

/** The plan in force on [date]: the latest entry that starts on or before it, or null before the first one. */
fun List<ItemPlan>.planOn(date: LocalDate): ItemPlan? =
    filter { !it.effectiveFrom.isAfter(date) }.maxByOrNull { it.effectiveFrom }

/** A dose expected on a day. */
data class DueDose(val itemId: String, val dose: DosePlan)

/** Every dose due on [date], in time order, then by item and dose index. */
fun dosesDue(date: LocalDate, plansByItem: Map<String, List<ItemPlan>>, settings: MedsSettings): List<DueDose> =
    plansByItem.flatMap { (itemId, plans) ->
        val plan = plans.planOn(date)
        if (plan == null || !plan.isDue(date, settings)) emptyList() else plan.doses.map { DueDose(itemId, it) }
    }.sortedWith(compareBy({ it.dose.timeMin }, { it.itemId }, { it.dose.index }))

enum class LogStatus(val key: String) {
    TAKEN("taken"),
    SKIPPED("skipped");

    companion object {
        fun of(key: String): LogStatus = entries.firstOrNull { it.key == key } ?: TAKEN
    }
}

/**
 * A logged dose. [doseIndex] null is an extra, unscheduled dose. Unmarked doses have no log. [takenAt] is epoch ms,
 * set for taken doses.
 */
data class DoseLog(
    val id: String,
    val date: LocalDate,
    val itemId: String,
    val doseIndex: Int?,
    val status: LogStatus,
    val amount: Double?,
    val unit: String?,
    val takenAt: Long?,
)

/** How a due dose reads: answered, still open today, not taken on a past day, or upcoming. Never "missed" in red. */
enum class DoseState { TAKEN, SKIPPED, OPEN, NOT_TAKEN, UPCOMING }

fun doseState(log: DoseLog?, date: LocalDate, today: LocalDate): DoseState = when {
    log?.status == LogStatus.TAKEN -> DoseState.TAKEN
    log?.status == LogStatus.SKIPPED -> DoseState.SKIPPED
    date.isAfter(today) -> DoseState.UPCOMING
    date.isBefore(today) -> DoseState.NOT_TAKEN
    else -> DoseState.OPEN
}
