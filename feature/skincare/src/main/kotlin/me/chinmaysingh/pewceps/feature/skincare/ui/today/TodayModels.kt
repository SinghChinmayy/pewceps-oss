package me.chinmaysingh.pewceps.feature.skincare.ui.today

import androidx.compose.runtime.Immutable
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.feature.skincare.api.CheckInCount
import me.chinmaysingh.pewceps.feature.skincare.api.skinFeelCount
import me.chinmaysingh.pewceps.feature.skincare.api.skinPhotoCount
import me.chinmaysingh.pewceps.feature.skincare.data.CheckIn
import me.chinmaysingh.pewceps.feature.skincare.data.CheckInSettings
import me.chinmaysingh.pewceps.feature.skincare.data.SkinPoses
import me.chinmaysingh.pewceps.feature.skincare.data.Feel
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Product
import me.chinmaysingh.pewceps.feature.skincare.data.Symptom
import me.chinmaysingh.pewceps.feature.skincare.data.UsageLog
import me.chinmaysingh.pewceps.feature.skincare.data.UsageStatus
import me.chinmaysingh.pewceps.feature.skincare.ui.common.dayLabel
import me.chinmaysingh.pewceps.feature.skincare.ui.common.full
import me.chinmaysingh.pewceps.feature.skincare.ui.day.DayDetail
import me.chinmaysingh.pewceps.feature.skincare.ui.day.buildDayDetail
import me.chinmaysingh.pewceps.feature.skincare.ui.day.forPeriod
import me.chinmaysingh.pewceps.feature.skincare.ui.day.routineProducts
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

enum class RowStatus { PENDING, USED, SKIPPED }

/** One product in today's routine. */
@Immutable
data class RoutineRow(
    val id: String,
    val name: String,
    /** "Cleanse", or the type for products without a step. */
    val stepLabel: String,
    val status: RowStatus,
    /** TalkBack: "Gentle face wash, Cleanse". The checkbox state is read separately. */
    val description: String,
)

/** Today's morning or evening: its checklist and its skin check-in. */
@Immutable
data class RoutineSection(
    val period: Period,
    /** "1/4 used". Empty when nothing is planned. */
    val countLabel: String,
    val rows: List<RoutineRow>,
    /** False when nothing is left pending: all used or skipped, or none planned. A skip is never overwritten. */
    val canMarkAll: Boolean,
    val emptyTitle: String,
    val feel: Feel? = null,
    val symptoms: Set<Symptom> = emptySet(),
    /** The saved note; the field shows it when not blank. */
    val note: String = "",
)

/** One of the three face photo slots of the skin card: today's latest photo of [pose], or empty. */
@Immutable
data class PhotoSlot(
    val pose: Pose,
    /** "Front", "Left" or "Right". */
    val label: String,
    val photo: ProgressPhoto?,
    /** Whether the check-in setting counts this pose. An optional slot still shows and still takes a photo. */
    val required: Boolean,
) {
    /** TalkBack: "Front, taken" or "Front, not taken". */
    val description: String get() = "$label, ${if (photo != null) "taken" else "not taken"}"
}

/** The skin card's status line. A miss is "not recorded", never a failure. */
enum class SkinStatus(val label: String) {
    RECORDED("Recorded"),
    PARTLY("Partly recorded"),
    NOT_RECORDED("Not recorded"),
}

/** Today's one skin check-in card: photo slots, then feel for the chosen [period]. */
@Immutable
data class SkinCardState(
    val slots: List<PhotoSlot> = emptyList(),
    /** Required poses with a photo today, of the poses the setting requires. */
    val photos: CheckInCount = CheckInCount(0, 0),
    /** The routine whose feel the card shows and saves. */
    val period: Period = Period.MORNING,
    /** The routines with a feel answer today; each gets a dot on the switch. */
    val answered: Set<Period> = emptySet(),
    val status: SkinStatus = SkinStatus.NOT_RECORDED,
)

/** Morning before 15:00, evening after: the routine a skin check-in most likely belongs to. */
internal fun defaultSkinPeriod(hourOfDay: Int): Period = if (hourOfDay < EVENING_STARTS_AT_HOUR) Period.MORNING else Period.EVENING

private const val EVENING_STARTS_AT_HOUR = 15

internal fun buildSkinCard(
    photos: List<ProgressPhoto>,
    todayCheckIns: List<CheckIn>,
    settings: CheckInSettings,
    period: Period,
): SkinCardState {
    // The list is newest first, so the first photo of a pose is its latest.
    val slots = SkinPoses.map { pose ->
        PhotoSlot(pose, pose.slotLabel(), photos.firstOrNull { it.pose == pose }, required = pose in settings.poses)
    }
    val photoCount = skinPhotoCount(settings, photos)
    val feel = skinFeelCount(settings, todayCheckIns)
    val required = photoCount.required + feel.required
    val done = minOf(photoCount.done, photoCount.required) + minOf(feel.done, feel.required)
    val status = when {
        required == 0 -> if (slots.any { it.photo != null } || feel.done > 0) SkinStatus.RECORDED else SkinStatus.NOT_RECORDED
        done >= required -> SkinStatus.RECORDED
        done > 0 -> SkinStatus.PARTLY
        else -> SkinStatus.NOT_RECORDED
    }
    return SkinCardState(
        slots = slots,
        photos = photoCount,
        period = period,
        answered = todayCheckIns.filter { it.feel != null }.mapTo(mutableSetOf()) { it.period },
        status = status,
    )
}

internal fun Pose.slotLabel(): String = when (this) {
    Pose.FACE_FRONT -> "Front"
    Pose.FACE_LEFT -> "Left"
    Pose.FACE_RIGHT -> "Right"
    else -> name
}

/** How one routine went on one day, for the week overview. */
enum class DayMark {
    /** Nothing planned. */
    NONE,

    /** A future day: the count is what is planned. */
    PLANNED,

    /** Everything planned was used. */
    COMPLETE,

    /** Some logged, some not (or today, still in progress). */
    PARTIAL,

    /** A past day with something planned and nothing logged. Not a failure, only "not recorded". */
    NOT_LOGGED,
}

@Immutable
data class DayTotals(val mark: DayMark, val text: String, val spoken: String)

@Immutable
data class WeekDayCell(
    val date: LocalDate,
    val letter: String,
    val dayOfMonth: String,
    val isToday: Boolean,
    val morning: DayTotals,
    val evening: DayTotals,
    /** Both routines in one: the single marker the week strip shows. */
    val dayMark: DayMark,
    val hasCheckIn: Boolean,
    /** TalkBack: "Mon 14 Dec. Morning 2 of 3 used. Evening not logged. Skin check-in saved". */
    val description: String,
)

@Immutable
data class WeekOverview(
    /** "This week" or "14–20 Dec". */
    val title: String,
    /** 0 is this week, -1 last week, 1 next week. */
    val offset: Int,
    val cells: List<WeekDayCell>,
    val canGoBack: Boolean,
    val canGoForward: Boolean,
) {
    val isCurrent: Boolean get() = offset == 0
}

/** A product as "My products" lists it: just enough to show a chip and open the product. */
@Immutable
data class ProductChipState(val id: String, val name: String)

/** One cell of the week grid and the schedule table. */
enum class WeekMark { NONE, PLANNED, USED, SKIPPED, MISSED }

/** A product in one routine across the shown week. */
@Immutable
data class ScheduleRow(
    val id: String,
    val name: String,
    val period: Period,
    /** Monday to Sunday. */
    val marks: List<WeekMark>,
    /** TalkBack: "Retinol cream, evening. Monday used, Wednesday planned, Friday planned". */
    val description: String,
)

@Immutable
data class TodayUiState(
    /** False until the first read; the screen shows a loading indicator. */
    val loaded: Boolean = false,
    /** True when reading failed; the screen shows a short message and Retry. */
    val failed: Boolean = false,
    /** False shows the first-run empty state instead of the screen. */
    val hasProducts: Boolean = false,
    /** "Wed 16 Dec". */
    val dateLabel: String = "",
    val week: WeekOverview? = null,
    /** Morning then evening, today. */
    val sections: List<RoutineSection> = emptyList(),
    val scheduleDays: List<String> = emptyList(),
    val schedule: List<ScheduleRow> = emptyList(),
    /** The open day sheet, or null. */
    val dayDetail: DayDetail? = null,
    /** Today's skin check-in card, after the checklist. */
    val skin: SkinCardState = SkinCardState(),
    /** The user's products in routine order, for the "My products" row. */
    val products: List<ProductChipState> = emptyList(),
) {
    fun section(period: Period): RoutineSection? = sections.firstOrNull { it.period == period }
}

/** How far ahead the week overview goes: next week's plan, no further. */
internal const val MAX_WEEKS_AHEAD = 1

internal fun weekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/** The week offset (0 = this week) that holds [date], seen from [today]. */
internal fun weekOffsetOf(date: LocalDate, today: LocalDate): Int = ChronoUnit.WEEKS.between(weekStart(today), weekStart(date)).toInt()

private val rangeDay = DateTimeFormatter.ofPattern("d", Locale.ENGLISH)
private val rangeDayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** "This week", or "14–20 Dec" and "28 Dec–3 Jan" (an en dash, no spaces). */
internal fun weekTitle(monday: LocalDate, offset: Int): String {
    if (offset == 0) return "This week"
    val sunday = monday.plusDays(6)
    val start = if (monday.month == sunday.month) rangeDay else rangeDayMonth
    return "${start.format(monday)}–${rangeDayMonth.format(sunday)}"
}

/** One marker for a whole day: both routines folded together. Nothing planned, or nothing to say yet, is [DayMark.NONE]/[DayMark.PLANNED]. */
internal fun dayMarkOf(morning: DayMark, evening: DayMark): DayMark {
    val planned = listOf(morning, evening).filter { it != DayMark.NONE }
    return when {
        planned.isEmpty() -> DayMark.NONE
        planned.all { it == DayMark.COMPLETE } -> DayMark.COMPLETE
        planned.any { it == DayMark.COMPLETE || it == DayMark.PARTIAL } -> DayMark.PARTIAL
        planned.all { it == DayMark.PLANNED } -> DayMark.PLANNED
        else -> DayMark.NOT_LOGGED
    }
}

private fun totals(date: LocalDate, today: LocalDate, rows: List<RoutineRow>, label: String): DayTotals {
    val planned = rows.size
    val used = rows.count { it.status == RowStatus.USED }
    val logged = rows.count { it.status != RowStatus.PENDING }
    return when {
        planned == 0 -> DayTotals(DayMark.NONE, "–", "$label nothing planned")
        date.isAfter(today) -> DayTotals(DayMark.PLANNED, "$planned", "$label $planned planned")
        used == planned -> DayTotals(DayMark.COMPLETE, "$used/$planned", "$label all $planned used")
        logged == 0 && date.isBefore(today) -> DayTotals(DayMark.NOT_LOGGED, "0/$planned", "$label not logged")
        else -> DayTotals(DayMark.PARTIAL, "$used/$planned", "$label $used of $planned used")
    }
}

private fun rowsOn(date: LocalDate, period: Period, products: List<Product>, logs: List<UsageLog>, today: LocalDate): List<RoutineRow> {
    val logged = logs.forPeriod(period)
    return routineProducts(date, period, products, logged).map { product ->
        // Days ahead are plan only, whatever the table holds.
        val status = if (date.isAfter(today)) RowStatus.PENDING else when (logged[date to product.id]) {
            UsageStatus.USED -> RowStatus.USED
            UsageStatus.SKIPPED -> RowStatus.SKIPPED
            null -> RowStatus.PENDING
        }
        RoutineRow(
            id = product.id,
            name = product.name,
            stepLabel = product.stepLabel,
            status = status,
            description = "${product.name}, ${product.stepLabel}" + if (status == RowStatus.SKIPPED) ", skipped today" else "",
        )
    }
}

private fun spoken(date: LocalDate): String = "${date.dayOfWeek.full().take(3)} ${date.dayOfMonth} ${date.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH)}"

/**
 * Builds the screen from data. Pure, so it runs off the main thread and in plain unit tests.
 *
 * The checklists are always today's. [weekOffset] picks the week the overview and the schedule show, and
 * [selectedDay] (inside that week) opens the day sheet. [logs] and [checkIns] must cover that week and today.
 */
internal fun buildTodayState(
    today: LocalDate,
    products: List<Product>,
    logs: List<UsageLog>,
    checkIns: List<CheckIn>,
    weekOffset: Int = 0,
    selectedDay: LocalDate? = null,
    /** Today's skin photos, newest first. */
    skinPhotos: List<ProgressPhoto> = emptyList(),
    settings: CheckInSettings = CheckInSettings.Default,
    skinPeriod: Period = Period.MORNING,
): TodayUiState {
    val todayCheckIns = checkIns.filter { it.date == today }.associateBy { it.period }
    val sections = Period.entries.map { period ->
        val rows = rowsOn(today, period, products, logs, today)
        val checkIn = todayCheckIns[period]
        RoutineSection(
            period = period,
            countLabel = if (rows.isEmpty()) "" else "${rows.count { it.status == RowStatus.USED }}/${rows.size} used",
            rows = rows,
            canMarkAll = rows.any { it.status == RowStatus.PENDING },
            emptyTitle = "Nothing planned this ${period.label.lowercase()}",
            feel = checkIn?.feel,
            symptoms = checkIn?.symptoms.orEmpty(),
            note = checkIn?.note.orEmpty(),
        )
    }

    val monday = weekStart(today).plusWeeks(weekOffset.toLong())
    val week = (0L..6L).map { monday.plusDays(it) }
    val checkInDays = checkIns.map { it.date }.toSet()
    val cells = week.map { date ->
        val morning = totals(date, today, rowsOn(date, Period.MORNING, products, logs, today), "Morning")
        val evening = totals(date, today, rowsOn(date, Period.EVENING, products, logs, today), "Evening")
        val hasCheckIn = date in checkInDays
        WeekDayCell(
            date = date,
            letter = date.dayOfWeek.full().take(1),
            dayOfMonth = date.dayOfMonth.toString(),
            isToday = date == today,
            morning = morning,
            evening = evening,
            dayMark = dayMarkOf(morning.mark, evening.mark),
            hasCheckIn = hasCheckIn,
            description = "${spoken(date)}${if (date == today) ", today" else ""}. ${morning.spoken}. ${evening.spoken}." +
                if (hasCheckIn) " Skin check-in saved" else "",
        )
    }
    val earliest = products.minOfOrNull { it.addedOn }
    val overview = WeekOverview(
        title = weekTitle(monday, weekOffset),
        offset = weekOffset,
        cells = cells,
        canGoBack = earliest != null && weekStart(earliest).isBefore(monday),
        canGoForward = weekOffset < MAX_WEEKS_AHEAD,
    )

    val schedule = Period.entries.flatMap { period ->
        val byDay = logs.forPeriod(period)
        products.sortedBy { it.rank }.mapNotNull { product ->
            val marks = week.map { date ->
                val logged = if (date.isAfter(today)) null else byDay[date to product.id]
                when (logged) {
                    UsageStatus.USED -> WeekMark.USED
                    UsageStatus.SKIPPED -> WeekMark.SKIPPED
                    null -> when {
                        !product.isPlanned(date, period) -> WeekMark.NONE
                        date.isBefore(today) -> WeekMark.MISSED
                        else -> WeekMark.PLANNED
                    }
                }
            }
            if (marks.all { it == WeekMark.NONE }) return@mapNotNull null
            val said = week.zip(marks).filter { it.second != WeekMark.NONE }.joinToString(", ") { (date, mark) ->
                val word = when (mark) {
                    WeekMark.USED -> "used"
                    WeekMark.SKIPPED -> "skipped"
                    WeekMark.MISSED -> "not logged"
                    else -> "planned"
                }
                "${date.dayOfWeek.full()} $word"
            }
            ScheduleRow(product.id, product.name, period, marks, "${product.name}, ${period.label.lowercase()}. $said")
        }
    }

    return TodayUiState(
        loaded = true,
        hasProducts = products.isNotEmpty(),
        dateLabel = dayLabel(today),
        week = overview,
        sections = sections,
        scheduleDays = week.map { it.dayOfWeek.full().take(1) },
        schedule = schedule,
        dayDetail = selectedDay?.let { buildDayDetail(it, today, products, logs, checkIns) },
        skin = buildSkinCard(skinPhotos, todayCheckIns.values.toList(), settings, skinPeriod),
        products = products.sortedBy { it.rank }.map { ProductChipState(it.id, it.name) },
    )
}
