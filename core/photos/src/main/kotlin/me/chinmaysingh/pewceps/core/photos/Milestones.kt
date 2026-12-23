package me.chinmaysingh.pewceps.core.photos

import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Compare shortcuts, in display order. [days] is how far before the After photo; null means the first photo. */
enum class Milestone(val days: Int?) {
    First(null),
    OneYear(365),
    SixMonths(182),
    Days90(90),
    Days60(60),
    Days30(30),
}

/** A milestone photo must lie within this many days of its target date. */
private const val MaxMilestoneGapDays = 10L

/** Oldest first: date, then created time. */
private val oldestFirst = compareBy<ProgressPhoto>({ it.date }, { it.createdAt })

/**
 * The photo in [photos] (never [after] itself) whose date is closest to `after.date - days`, or null when
 * none is within 10 days of that target. Two equally close photos: the earlier one wins.
 */
fun milestoneBefore(photos: List<ProgressPhoto>, after: ProgressPhoto, days: Int): ProgressPhoto? {
    val target = after.date.minusDays(days.toLong())
    fun gap(photo: ProgressPhoto) = abs(ChronoUnit.DAYS.between(target, photo.date))
    return photos.asSequence()
        .filter { it.id != after.id }
        .sortedWith(oldestFirst)
        .minByOrNull(::gap)
        ?.takeIf { gap(it) <= MaxMilestoneGapDays }
}

/** The oldest photo in [photos] other than [after], or null when there is none. */
fun firstBefore(photos: List<ProgressPhoto>, after: ProgressPhoto): ProgressPhoto? =
    photos.filter { it.id != after.id }.minWithOrNull(oldestFirst)
