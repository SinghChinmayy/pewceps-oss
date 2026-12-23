package me.chinmaysingh.pewceps.feature.skincare.api

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import me.chinmaysingh.pewceps.core.photos.ProgressPhotoRepository
import me.chinmaysingh.pewceps.feature.skincare.data.SkincareRepository
import java.time.LocalDate
import javax.inject.Inject

/**
 * Read-only skincare status of one day, for the check-ins module. The parts are the ones plan decision 3 lists: skin
 * photos, skin feel and the routine. Each flow updates as the data changes.
 */
interface SkincareCheckIn {
    /** Required face poses (from the check-in setting) that have a photo dated [date]. */
    fun observeSkinPhotos(date: LocalDate): Flow<CheckInCount>

    /** Required is 1 when the setting needs a feel answer, else 0. Done is 1 when the morning or evening check-in has an answer. */
    fun observeSkinFeel(date: LocalDate): Flow<CheckInCount>

    /** Products planned on [date] across both routines, against how many are used or skipped. */
    fun observeRoutine(date: LocalDate): Flow<CheckInCount>
}

class DefaultSkincareCheckIn @Inject constructor(
    private val skincare: SkincareRepository,
    private val photos: ProgressPhotoRepository,
) : SkincareCheckIn {
    override fun observeSkinPhotos(date: LocalDate): Flow<CheckInCount> =
        combine(skincare.checkInSettings, photos.observeSkinPhotos(date, date), ::skinPhotoCount)

    override fun observeSkinFeel(date: LocalDate): Flow<CheckInCount> =
        combine(skincare.checkInSettings, skincare.observeCheckIns(date, date), ::skinFeelCount)

    override fun observeRoutine(date: LocalDate): Flow<CheckInCount> =
        combine(skincare.products, skincare.observeLogs(date, date)) { products, logs -> routineCount(date, products, logs) }
}
