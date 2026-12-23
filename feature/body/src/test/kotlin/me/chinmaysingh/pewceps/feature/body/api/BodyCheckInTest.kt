package me.chinmaysingh.pewceps.feature.body.api

import app.cash.turbine.test
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.body.data.CheckInSettingsRepository
import me.chinmaysingh.pewceps.feature.body.data.SaveResult
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.ui.FakeMeasurementRepository
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals

class BodyCheckInTest {
    private val today = LocalDate.of(2026, 12, 12)
    private val yesterday = today.minusDays(1)

    private class FakeSettings(initial: Set<Site>) : CheckInSettingsRepository {
        val sites = MutableStateFlow(initial)
        override fun observeRequiredSites(): Flow<Set<Site>> = sites

        override suspend fun setRequiredSites(sites: Set<Site>): SaveResult {
            this.sites.value = sites
            return SaveResult.Ok
        }
    }

    @Test
    fun `nothing measured today is zero of required`() = runTest {
        val measurements = FakeMeasurementRepository()
        measurements.entry(Site.WEIGHT, yesterday, 80.0)
        val checkIn = BodyCheckIn(FakeSettings(setOf(Site.WEIGHT)), measurements)

        checkIn.observeMeasurements(today).test {
            assertEquals(CheckInCount(done = 0, required = 1), awaitItem())
        }
    }

    @Test
    fun `counts only configured sites measured on the date`() = runTest {
        val measurements = FakeMeasurementRepository()
        measurements.entry(Site.WEIGHT, today, 80.0)
        measurements.entry(Site.CHEST, today, 100.0)
        measurements.entry(Site.WAIST, yesterday, 85.0)
        val checkIn = BodyCheckIn(FakeSettings(setOf(Site.WEIGHT, Site.WAIST, Site.HIP)), measurements)

        checkIn.observeMeasurements(today).test {
            assertEquals(CheckInCount(done = 1, required = 3), awaitItem())
        }
    }

    @Test
    fun `updates when a measurement is saved or the setting changes`() = runTest {
        val measurements = FakeMeasurementRepository()
        val settings = FakeSettings(setOf(Site.WEIGHT))
        val checkIn = BodyCheckIn(settings, measurements)

        checkIn.observeMeasurements(today).test {
            assertEquals(CheckInCount(0, 1), awaitItem())
            measurements.save(today, mapOf(Site.WEIGHT to 80.0))
            assertEquals(CheckInCount(1, 1), awaitItem())
            settings.setRequiredSites(setOf(Site.WEIGHT, Site.WAIST))
            assertEquals(CheckInCount(1, 2), awaitItem())
        }
    }
}
