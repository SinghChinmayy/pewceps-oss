package me.chinmaysingh.pewceps.feature.body.api

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import me.chinmaysingh.pewceps.feature.body.data.CheckInSettingsRepository
import me.chinmaysingh.pewceps.feature.body.data.MeasurementRepository
import java.time.LocalDate
import javax.inject.Inject

/** [done] of [required] check-in items are recorded. */
data class CheckInCount(val done: Int, val required: Int)

/** Read-only status of the measurements check-in, for `:feature:checkins`. */
class BodyCheckIn @Inject constructor(
    private val settings: CheckInSettingsRepository,
    private val measurements: MeasurementRepository,
) {
    /**
     * [CheckInCount.required] is the number of configured sites; [CheckInCount.done] is how many of
     * them have a measurement dated [date].
     */
    fun observeMeasurements(date: LocalDate): Flow<CheckInCount> =
        combine(settings.observeRequiredSites(), measurements.observeDay(date)) { required, day ->
            CheckInCount(done = required.count { it in day }, required = required.size)
        }
}
