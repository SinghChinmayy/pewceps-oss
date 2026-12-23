package me.chinmaysingh.pewceps.feature.skincare.data

import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.skincare.MorningClock
import me.chinmaysingh.pewceps.feature.skincare.MutableClock
import me.chinmaysingh.pewceps.feature.skincare.Today
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class SkincareRepositoryTest {
    private lateinit var database: SkincareDatabase
    private lateinit var repository: RoomSkincareRepository

    private val draft = ProductDraft(" Retinol cream ", Category.TREATMENT, setOf(Period.EVENING), setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY))

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), SkincareDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomSkincareRepository(database.skincareDao(), MorningClock)
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `a saved product reads back trimmed, with its schedule and today's date`() = runTest {
        val id = repository.saveProduct(null, draft)
        val product = repository.products.first().single()
        assertEquals(id, product.id)
        assertEquals("Retinol cream", product.name)
        assertEquals(Category.TREATMENT, product.category)
        assertEquals(setOf(Period.EVENING), product.periods)
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), product.days)
        assertEquals(Today, product.addedOn)
    }

    @Test
    fun `editing keeps the id and the added date`() = runTest {
        val id = repository.saveProduct(null, draft)
        repository.saveProduct(id, draft.copy(name = "Tretinoin", periods = setOf(Period.MORNING, Period.EVENING)))
        val product = repository.products.first().single()
        assertEquals(id, product.id)
        assertEquals("Tretinoin", product.name)
        assertEquals(setOf(Period.MORNING, Period.EVENING), product.periods)
        assertEquals(Today, product.addedOn)
    }

    @Test
    fun `a new product starts its plan history today`() = runTest {
        repository.saveProduct(null, draft)
        val product = repository.products.first().single()
        assertEquals(listOf(ProductPlan(Today, setOf(Period.EVENING), setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY))), product.plans)
    }

    @Test
    fun `an edit on another day adds an entry and leaves the earlier plan alone`() = runTest {
        val clock = MutableClock(Instant.parse("2026-12-10T08:00:00Z"))
        val repo = RoomSkincareRepository(database.skincareDao(), clock)
        val id = repo.saveProduct(null, draft)
        clock.now = Instant.parse("2026-12-16T08:00:00Z")
        repo.saveProduct(id, draft.copy(periods = setOf(Period.MORNING), days = setOf(DayOfWeek.WEDNESDAY)))

        val product = repo.product(id)!!
        assertEquals(listOf(LocalDate.of(2026, 12, 10), Today), product.plans.map { it.effectiveFrom })
        // Current plan on the product, history behind it.
        assertEquals(setOf(Period.MORNING), product.periods)
        assertEquals(setOf(DayOfWeek.WEDNESDAY), product.days)
        assertEquals(product, repo.products.first().single())
        // Mon 14 Dec: still the old evening plan. Wed 16 Dec: the new morning plan.
        assertTrue(product.isPlanned(LocalDate.of(2026, 12, 14), Period.EVENING))
        assertFalse(product.isPlanned(LocalDate.of(2026, 12, 14), Period.MORNING))
        assertTrue(product.isPlanned(Today, Period.MORNING))
        assertFalse(product.isPlanned(Today, Period.EVENING))
    }

    @Test
    fun `editing twice on the same day replaces that day's entry`() = runTest {
        val id = repository.saveProduct(null, draft)
        repository.saveProduct(id, draft.copy(days = setOf(DayOfWeek.TUESDAY)))
        repository.saveProduct(id, draft.copy(days = setOf(DayOfWeek.THURSDAY)))
        val product = repository.product(id)!!
        assertEquals(1, product.plans.size)
        assertEquals(setOf(DayOfWeek.THURSDAY), product.plans.single().days)
    }

    @Test
    fun `deleting hides the product but keeps its logs`() = runTest {
        val id = repository.saveProduct(null, draft)
        repository.setUsage(Today, Period.EVENING, listOf(id), UsageStatus.USED)
        repository.deleteProduct(id)
        assertTrue(repository.products.first().isEmpty())
        assertNull(repository.product(id))
        assertEquals(1, repository.observeLogs(Today, Today).first().size)
    }

    @Test
    fun `usage can be set for several products, changed and cleared`() = runTest {
        repository.setUsage(Today, Period.MORNING, listOf("a", "b"), UsageStatus.USED)
        repository.setUsage(Today, Period.MORNING, listOf("b"), UsageStatus.SKIPPED)
        repository.setUsage(Today, Period.EVENING, listOf("a"), UsageStatus.USED)
        repository.setUsage(Today, Period.MORNING, listOf("a"), null)
        val logs = repository.observeLogs(Today, Today).first()
        assertEquals(
            setOf(UsageLog(Today, Period.MORNING, "b", UsageStatus.SKIPPED), UsageLog(Today, Period.EVENING, "a", UsageStatus.USED)),
            logs.toSet(),
        )
        assertTrue(repository.observeLogs(Today.plusDays(1), Today.plusDays(7)).first().isEmpty())
    }

    @Test
    fun `all check-ins list newest day first`() = runTest {
        repository.saveCheckIn(CheckIn(Today.minusDays(3), Period.MORNING, Feel.NORMAL))
        repository.saveCheckIn(CheckIn(Today, Period.EVENING, Feel.NORMAL))
        repository.saveCheckIn(CheckIn(Today, Period.MORNING, Feel.CHANGES))
        assertEquals(
            listOf(Today to Period.MORNING, Today to Period.EVENING, Today.minusDays(3) to Period.MORNING),
            repository.observeAllCheckIns().first().map { it.date to it.period },
        )
    }

    @Test
    fun `a check-in saves per routine, drops symptoms without Changes, and an empty one is removed`() = runTest {
        repository.saveCheckIn(CheckIn(Today, Period.EVENING, Feel.CHANGES, setOf(Symptom.DRYNESS, Symptom.REDNESS), " Dry cheeks "))
        repository.saveCheckIn(CheckIn(Today, Period.MORNING, Feel.NORMAL, setOf(Symptom.DRYNESS)))
        val saved = repository.observeCheckIns(Today, Today).first().associateBy { it.period }
        assertEquals(setOf(Symptom.DRYNESS, Symptom.REDNESS), saved.getValue(Period.EVENING).symptoms)
        assertEquals("Dry cheeks", saved.getValue(Period.EVENING).note)
        assertTrue(saved.getValue(Period.MORNING).symptoms.isEmpty())

        repository.saveCheckIn(CheckIn(Today, Period.MORNING))
        assertEquals(listOf(Period.EVENING), repository.observeCheckIns(Today, Today).first().map { it.period })
    }

    @Test
    fun `check-in settings start as all three face poses with feel required, and a saved change reads back`() = runTest {
        assertEquals(CheckInSettings.Default, repository.checkInSettings.first())
        assertEquals(setOf(Pose.FACE_FRONT, Pose.FACE_LEFT, Pose.FACE_RIGHT), CheckInSettings.Default.poses)
        assertTrue(CheckInSettings.Default.feelRequired)

        repository.saveCheckInSettings(CheckInSettings(setOf(Pose.FACE_FRONT, Pose.FACE_RIGHT), feelRequired = false))
        assertEquals(CheckInSettings(setOf(Pose.FACE_FRONT, Pose.FACE_RIGHT), feelRequired = false), repository.checkInSettings.first())

        repository.saveCheckInSettings(CheckInSettings(emptySet(), feelRequired = true))
        assertEquals(CheckInSettings(emptySet(), feelRequired = true), repository.checkInSettings.first())
    }

    @Test
    fun `only face poses are kept in the settings`() = runTest {
        repository.saveCheckInSettings(CheckInSettings(setOf(Pose.FRONT, Pose.FACE_LEFT), feelRequired = true))
        assertEquals(setOf(Pose.FACE_LEFT), repository.checkInSettings.first().poses)
    }
}
