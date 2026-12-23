package me.chinmaysingh.pewceps.feature.photos.api

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import me.chinmaysingh.pewceps.core.photos.CheckInSettings
import me.chinmaysingh.pewceps.core.photos.ProgressPhotoRepository
import java.time.LocalDate
import javax.inject.Inject

/** How far a check-in is: [done] of [required] items. [required] is at least 1. */
data class CheckInCount(val done: Int, val required: Int)

/**
 * Read-only photo check-in status, for `:feature:checkins`. The poses a body check-in needs are the user's
 * "Body check-in poses" setting (default Front, Back, Side left, Side right).
 */
interface PhotosCheckIn {
    /**
     * [CheckInCount.required] is the number of configured body poses; [CheckInCount.done] is how many of them have at
     * least one photo dated [date]. Photos of other poses, and unlabelled photos, count for nothing. Emits again when
     * photos or the setting change.
     */
    fun observeBody(date: LocalDate): Flow<CheckInCount>
}

internal class DefaultPhotosCheckIn @Inject constructor(
    private val settings: CheckInSettings,
    private val photos: ProgressPhotoRepository,
) : PhotosCheckIn {
    override fun observeBody(date: LocalDate): Flow<CheckInCount> =
        combine(settings.observeBodyPoses(), photos.observePosesOn(date)) { required, taken ->
            CheckInCount(done = required.count { it in taken }, required = required.size)
        }.distinctUntilChanged()
}
