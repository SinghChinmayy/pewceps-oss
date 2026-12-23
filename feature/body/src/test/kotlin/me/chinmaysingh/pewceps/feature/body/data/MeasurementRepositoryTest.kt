package me.chinmaysingh.pewceps.feature.body.data

import androidx.room.Room
import app.cash.turbine.test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class MeasurementRepositoryTest {
    private val d1 = LocalDate.of(2026, 12, 10)
    private val d2 = LocalDate.of(2026, 12, 11)

    private lateinit var database: BodyDatabase
    private lateinit var repository: RoomMeasurementRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BodyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = Clock.fixed(Instant.parse("2026-12-12T08:00:00Z"), ZoneOffset.UTC)
        repository = RoomMeasurementRepository(database.measurementDao(), clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun summary(site: Site) = repository.observeOverview().first().single { it.site == site }

    @Test
    fun `empty database gives 15 empty summaries in site order`() = runTest {
        val overview = repository.observeOverview().first()
        assertEquals(Site.entries, overview.map { it.site })
        assertEquals(15, overview.size)
        assertEquals(true, overview.all { it.latest == null && it.previous == null && it.deltaSi == null })
    }

    @Test
    fun `second day becomes latest and the first becomes previous with a delta`() = runTest {
        repository.save(d1, mapOf(Site.WEIGHT to 80.0, Site.WAIST to 85.0))
        repository.save(d2, mapOf(Site.WEIGHT to 79.0))

        val weight = summary(Site.WEIGHT)
        assertEquals(79.0, weight.latest?.valueSi)
        assertEquals(d2, weight.latest?.date)
        assertEquals(80.0, weight.previous?.valueSi)
        assertEquals(-1.0, weight.deltaSi)

        val waist = summary(Site.WAIST)
        assertEquals(85.0, waist.latest?.valueSi)
        assertNull(waist.previous)
        assertNull(waist.deltaSi)
    }

    @Test
    fun `overview updates when a value is saved`() = runTest {
        repository.observeOverview().test {
            assertNull(awaitItem().single { it.site == Site.WEIGHT }.latest)
            repository.save(d1, mapOf(Site.WEIGHT to 80.0))
            assertEquals(80.0, awaitItem().single { it.site == Site.WEIGHT }.latest?.valueSi)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `saving the same site and day again adds a new entry and keeps the first`() = runTest {
        repository.save(d1, mapOf(Site.WEIGHT to 85.0))
        val before = repository.observeHistory(Site.WEIGHT).first().single()

        assertEquals(SaveResult.Ok, repository.save(d1, mapOf(Site.WEIGHT to 84.0)))

        val history = repository.observeHistory(Site.WEIGHT).first()
        assertEquals(2, history.size)
        assertEquals(before.id, history.single { it.valueSi == 85.0 }.id)
        assertEquals(84.0, history.single { it.id != before.id }.valueSi)
    }

    @Test
    fun `the newer entry of a day is the day's value in the overview and the day map`() = runTest {
        val first = RoomMeasurementRepository(database.measurementDao(), Clock.fixed(Instant.parse("2026-12-12T08:00:00Z"), ZoneOffset.UTC))
        val later = RoomMeasurementRepository(database.measurementDao(), Clock.fixed(Instant.parse("2026-12-12T09:00:00Z"), ZoneOffset.UTC))
        first.save(d1, mapOf(Site.WEIGHT to 85.0))
        later.save(d1, mapOf(Site.WEIGHT to 84.0))
        first.save(d2, mapOf(Site.WEIGHT to 83.0))

        assertEquals(listOf(84.0, 85.0), repository.observeHistory(Site.WEIGHT).first().filter { it.date == d1 }.map { it.valueSi })
        assertEquals(84.0, repository.observeDay(d1).first().getValue(Site.WEIGHT).valueSi)
        val weight = summary(Site.WEIGHT)
        assertEquals(83.0, weight.latest?.valueSi)
        assertEquals(84.0, weight.previous?.valueSi)
        assertEquals(84.0, repository.lastBefore(d2).getValue(Site.WEIGHT).valueSi)
    }

    @Test
    fun `an out of range value rejects the whole save`() = runTest {
        val result = repository.save(d1, mapOf(Site.WEIGHT to 80.0, Site.BODY_FAT to 90.0))

        assertEquals(SaveResult.Invalid(setOf(Site.BODY_FAT)), result)
        assertEquals(emptyList(), repository.observeHistory(Site.WEIGHT).first())
        assertEquals(emptyMap(), repository.observeDay(d1).first())
    }

    @Test
    fun `lastBefore and observeDay only see their own days`() = runTest {
        repository.save(d1, mapOf(Site.WEIGHT to 80.0, Site.WAIST to 85.0))
        repository.save(d2, mapOf(Site.WEIGHT to 79.0))

        assertEquals(mapOf(Site.WEIGHT to 80.0, Site.WAIST to 85.0), repository.lastBefore(d2).mapValues { it.value.valueSi })
        assertEquals(emptyMap(), repository.lastBefore(d1))
        assertEquals(mapOf(Site.WEIGHT to 80.0, Site.WAIST to 85.0), repository.observeDay(d1).first().mapValues { it.value.valueSi })
        assertEquals(mapOf(Site.WEIGHT to 79.0), repository.observeDay(d2).first().mapValues { it.value.valueSi })
    }

    @Test
    fun `lastBefore picks the latest earlier day per site`() = runTest {
        val d0 = d1.minusDays(5)
        repository.save(d0, mapOf(Site.WEIGHT to 82.0, Site.NECK to 38.0))
        repository.save(d1, mapOf(Site.WEIGHT to 80.0))

        val hints = repository.lastBefore(d2).mapValues { it.value.valueSi }
        assertEquals(mapOf(Site.WEIGHT to 80.0, Site.NECK to 38.0), hints)
    }

    @Test
    fun `deleting the latest entry falls back to the previous one`() = runTest {
        repository.save(d1, mapOf(Site.WEIGHT to 80.0))
        repository.save(d2, mapOf(Site.WEIGHT to 79.0))
        val latest = summary(Site.WEIGHT).latest!!

        repository.delete(latest.id)

        val weight = summary(Site.WEIGHT)
        assertEquals(80.0, weight.latest?.valueSi)
        assertNull(weight.previous)
        assertNull(weight.deltaSi)
    }

    @Test
    fun `history is date descending`() = runTest {
        repository.save(d1, mapOf(Site.WEIGHT to 80.0))
        repository.save(d1.plusDays(5), mapOf(Site.WEIGHT to 78.0))
        repository.save(d2, mapOf(Site.WEIGHT to 79.0))

        assertEquals(listOf(78.0, 79.0, 80.0), repository.observeHistory(Site.WEIGHT).first().map { it.valueSi })
    }

    @Test
    fun `updateValue changes the value and keeps the id`() = runTest {
        repository.save(d1, mapOf(Site.WAIST to 85.0))
        val entry = repository.observeHistory(Site.WAIST).first().single()

        assertEquals(SaveResult.Ok, repository.updateValue(entry.id, 84.5))

        val updated = repository.observeHistory(Site.WAIST).first().single()
        assertEquals(entry.id, updated.id)
        assertEquals(84.5, updated.valueSi)
    }

    @Test
    fun `updateValue out of range is rejected and writes nothing`() = runTest {
        repository.save(d1, mapOf(Site.WAIST to 85.0))
        val entry = repository.observeHistory(Site.WAIST).first().single()

        assertEquals(SaveResult.Invalid(setOf(Site.WAIST)), repository.updateValue(entry.id, 251.0))

        assertEquals(85.0, repository.observeHistory(Site.WAIST).first().single().valueSi)
    }

    @Test
    fun `new rows get distinct ids`() = runTest {
        repository.save(d1, mapOf(Site.WEIGHT to 80.0, Site.WAIST to 85.0))
        val ids = repository.observeDay(d1).first().values.map { it.id }
        assertEquals(2, ids.toSet().size)
        assertNotEquals(ids[0], ids[1])
    }
}
