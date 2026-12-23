package me.chinmaysingh.pewceps.feature.body.data

import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class CheckInSettingsRepositoryTest {
    private lateinit var database: BodyDatabase
    private lateinit var repository: RoomCheckInSettingsRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BodyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomCheckInSettingsRepository(database.checkInSettingsDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `defaults to weight only`() = runTest {
        assertEquals(setOf(Site.WEIGHT), repository.observeRequiredSites().first())
    }

    @Test
    fun `saved sites replace the previous set`() = runTest {
        assertEquals(SaveResult.Ok, repository.setRequiredSites(setOf(Site.WEIGHT, Site.WAIST)))
        assertEquals(setOf(Site.WEIGHT, Site.WAIST), repository.observeRequiredSites().first())

        assertEquals(SaveResult.Ok, repository.setRequiredSites(setOf(Site.CHEST)))
        assertEquals(setOf(Site.CHEST), repository.observeRequiredSites().first())
    }

    @Test
    fun `an empty set is rejected and keeps the stored one`() = runTest {
        repository.setRequiredSites(setOf(Site.WAIST))

        assertEquals(SaveResult.Invalid(emptySet()), repository.setRequiredSites(emptySet()))
        assertEquals(setOf(Site.WAIST), repository.observeRequiredSites().first())
    }

    @Test
    fun `unknown stored site keys are ignored`() = runTest {
        database.checkInSettingsDao().replaceAll(listOf(CheckInSiteEntity("elbow"), CheckInSiteEntity("hip")))

        assertEquals(setOf(Site.HIP), repository.observeRequiredSites().first())
    }
}
