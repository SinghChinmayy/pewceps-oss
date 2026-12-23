package me.chinmaysingh.pewceps.feature.body.data.bmt

import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.profile.Profile
import me.chinmaysingh.pewceps.core.profile.Sex
import me.chinmaysingh.pewceps.feature.body.data.BodyDatabase
import me.chinmaysingh.pewceps.feature.body.data.RoomMeasurementRepository
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.ui.FakeProfileRepository
import me.chinmaysingh.pewceps.feature.body.ui.TestClock
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class BmtImporterTest {
    private lateinit var database: BodyDatabase
    private lateinit var repository: RoomMeasurementRepository
    private lateinit var profiles: FakeProfileRepository
    private lateinit var importer: BmtImporter
    private val parser = BmtCsvParser()

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BodyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomMeasurementRepository(database.measurementDao(), TestClock)
        profiles = FakeProfileRepository()
        importer = BmtImporter(repository, profiles)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `imports full BMT export into empty database and fills missing profile fields`() = runTest {
        val export = parser.parse(BmtCsvParserTest.SAMPLE_BMT_CSV, "bmt.csv")
        val plan = importer.inspect(export)

        assertEquals(51, plan.totalCount)
        assertEquals(0, plan.conflictCount)
        assertEquals(51, plan.newCount)
        assertEquals(Sex.MALE, plan.fillSex)
        assertEquals(177.8, plan.fillHeightCm!!, 1e-6)

        val result = importer.import(plan, overwriteExisting = false, fillMissingProfile = true)

        assertEquals(51, result.importedCount)
        assertEquals(0, result.skippedExistingCount)
        assertEquals(Sex.MALE, profiles.current.sex)
        assertEquals(177.8, profiles.current.heightCm!!, 1e-6)
        assertEquals(3, repository.observeHistory(Site.WEIGHT).first().size)
        assertEquals(4, repository.observeHistory(Site.WAIST).first().size)
    }

    @Test
    fun `skip existing keeps saved values and existing profile fields`() = runTest {
        val d1 = LocalDate.of(2026, 9, 20)
        repository.save(d1, mapOf(Site.WEIGHT to 82.0))
        profiles.set(Profile(sex = Sex.FEMALE, heightCm = 170.0))

        val export = parser.parse(BmtCsvParserTest.SAMPLE_BMT_CSV, "bmt.csv")
        val plan = importer.inspect(export)

        assertEquals(1, plan.conflictCount)
        assertEquals(50, plan.newCount)
        assertNull(plan.fillSex)
        assertNull(plan.fillHeightCm)

        val result = importer.import(plan, overwriteExisting = false, fillMissingProfile = true)

        assertEquals(50, result.importedCount)
        assertEquals(1, result.skippedExistingCount)
        assertEquals(82.0, repository.observeDay(d1).first()[Site.WEIGHT]?.valueSi)
        assertEquals(Sex.FEMALE, profiles.current.sex)
        assertEquals(170.0, profiles.current.heightCm)
    }

    @Test
    fun `overwrite existing updates conflicting dates`() = runTest {
        val d1 = LocalDate.of(2026, 9, 20)
        repository.save(d1, mapOf(Site.WEIGHT to 82.0))

        val export = parser.parse(BmtCsvParserTest.SAMPLE_BMT_CSV, "bmt.csv")
        val plan = importer.inspect(export)

        val result = importer.import(plan, overwriteExisting = true, fillMissingProfile = false)

        assertEquals(51, result.importedCount)
        assertEquals(0, result.skippedExistingCount)
        assertEquals(80.10, repository.observeDay(d1).first()[Site.WEIGHT]?.valueSi)
        assertNull(profiles.current.sex)
        assertNull(profiles.current.heightCm)
    }

    @Test
    fun `importing the same file twice adds no duplicate entries`() = runTest {
        val export = parser.parse(BmtCsvParserTest.SAMPLE_BMT_CSV, "bmt.csv")
        importer.import(importer.inspect(export), overwriteExisting = false, fillMissingProfile = false)

        val second = importer.import(importer.inspect(export), overwriteExisting = true, fillMissingProfile = false)

        assertEquals(0, second.importedCount)
        assertEquals(51, second.skippedExistingCount)
        assertEquals(3, repository.observeHistory(Site.WEIGHT).first().size)
        assertEquals(4, repository.observeHistory(Site.WAIST).first().size)
    }
}
