package me.chinmaysingh.pewceps.feature.skincare.api

import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.feature.skincare.data.CheckIn
import me.chinmaysingh.pewceps.feature.skincare.data.CheckInSettings
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Product
import me.chinmaysingh.pewceps.feature.skincare.data.UsageLog
import java.time.LocalDate

/** How much of one part of a day's check-in is done: [done] of [required]. A miss is "not recorded", never a failure. */
data class CheckInCount(val done: Int, val required: Int) {
    /** Everything required is done. True for a part that requires nothing. */
    val isComplete: Boolean get() = done >= required
}

/** Required face poses that have a photo in [photos] (one day's skin photos). */
internal fun skinPhotoCount(settings: CheckInSettings, photos: List<ProgressPhoto>): CheckInCount {
    val taken = photos.mapNotNullTo(mutableSetOf()) { it.pose }
    return CheckInCount(done = settings.poses.count { it in taken }, required = settings.poses.size)
}

/** Feel: required is 1 when the setting says so; done is 1 when either routine's check-in of the day has an answer. */
internal fun skinFeelCount(settings: CheckInSettings, checkIns: List<CheckIn>): CheckInCount =
    CheckInCount(done = if (checkIns.any { it.feel != null }) 1 else 0, required = if (settings.feelRequired) 1 else 0)

/**
 * The routine on [date]: products planned in the morning plus those planned in the evening, against how many of them
 * are used or skipped. A product logged on a day it was not planned for is not counted either way.
 */
internal fun routineCount(date: LocalDate, products: List<Product>, logs: List<UsageLog>): CheckInCount {
    val handled = logs.filter { it.date == date }.map { it.period to it.productId }.toSet()
    var required = 0
    var done = 0
    Period.entries.forEach { period ->
        products.filter { it.isPlanned(date, period) }.forEach { product ->
            required++
            if (period to product.id in handled) done++
        }
    }
    return CheckInCount(done, required)
}
