package me.chinmaysingh.pewceps.feature.meds.data

import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.meds.domain.ContentAmount
import me.chinmaysingh.pewceps.feature.meds.domain.DosePlan
import me.chinmaysingh.pewceps.feature.meds.domain.ItemForm
import me.chinmaysingh.pewceps.feature.meds.domain.ItemKind
import me.chinmaysingh.pewceps.feature.meds.domain.LogStatus
import me.chinmaysingh.pewceps.feature.meds.domain.MedsSettings
import me.chinmaysingh.pewceps.feature.meds.domain.ScheduleKind
import me.chinmaysingh.pewceps.feature.meds.domain.Slot
import me.chinmaysingh.pewceps.feature.meds.domain.planOn
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val Today: LocalDate = LocalDate.of(2026, 12, 14)
private val NoonClock: Clock = Clock.fixed(Instant.parse("2026-12-14T12:00:00Z"), ZoneOffset.UTC)

private val preWorkout = ItemDraft(
    name = " Pre-workout ",
    kind = ItemKind.SUPPLEMENT,
    form = ItemForm.POWDER,
    notes = "",
    servingAmount = 1.0,
    servingUnit = "scoop",
    schedule = ScheduleKind.TRAINING,
    days = emptySet(),
    everyX = 1,
    courseEnd = null,
    doses = listOf(DosePlan(0, Slot.PRE_WORKOUT, null, 18 * 60, 1.0, "scoop", remind = true)),
    contents = listOf(ContentAmount("caffeine", 200.0, "mg"), ContentAmount("l-carnitine", 1.0, "g")),
)

@RunWith(RobolectricTestRunner::class)
class MedsRepositoryTest {
    private lateinit var database: MedsDatabase
    private lateinit var repository: RoomMedsRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MedsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomMedsRepository(database.medsDao(), NoonClock)
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `a saved item reads back trimmed with its plan, doses and contents`() = runTest {
        val id = repository.saveItem(null, preWorkout, Today)
        val item = repository.items.first().single()
        assertEquals(id, item.id)
        assertEquals("Pre-workout", item.name)
        assertEquals(ItemForm.POWDER, item.form)
        val plan = item.plans.planOn(Today)!!
        assertEquals(ScheduleKind.TRAINING, plan.schedule)
        assertEquals(Slot.PRE_WORKOUT, plan.doses.single().slot)
        assertEquals(preWorkout.contents, item.contentsOn(Today))
        assertTrue(item.isActive(Today))
    }

    @Test
    fun `a change from a later day keeps the earlier plan for earlier days`() = runTest {
        val id = repository.saveItem(null, preWorkout, Today.minusDays(7))
        val twoScoops = preWorkout.copy(doses = listOf(preWorkout.doses.single().copy(amount = 2.0)))
        repository.saveItem(id, twoScoops, Today)
        val item = repository.items.first().single()
        assertEquals(1.0, item.plans.planOn(Today.minusDays(1))!!.doses.single().amount)
        assertEquals(2.0, item.plans.planOn(Today)!!.doses.single().amount)
    }

    @Test
    fun `saving twice on one day replaces that day's entry and its doses`() = runTest {
        val id = repository.saveItem(null, preWorkout, Today)
        val twoDoses = preWorkout.copy(doses = preWorkout.doses + DosePlan(1, Slot.NIGHT, null, 21 * 60, 1.0, "scoop", false))
        repository.saveItem(id, twoDoses, Today)
        repository.saveItem(id, preWorkout, Today)
        val item = repository.items.first().single()
        assertEquals(1, item.plans.size)
        assertEquals(1, item.plans.single().doses.size)
    }

    @Test
    fun `stopping moves an item to past and restarting brings the same item back`() = runTest {
        val id = repository.saveItem(null, preWorkout, Today.minusDays(10))
        repository.setActive(id, active = false, from = Today.minusDays(5))
        assertFalse(repository.items.first().single().isActive(Today.minusDays(1)))
        repository.setActive(id, active = true, from = Today)
        val item = repository.items.first().single()
        assertTrue(item.isActive(Today))
        assertEquals(3, item.plans.size)
        assertEquals(1, repository.items.first().size)
    }

    @Test
    fun `taking a dose logs the amount and what it delivered, and half a scoop delivers half`() = runTest {
        val id = repository.saveItem(null, preWorkout, Today)
        val logId = repository.logDose(Today, id, 0, LogStatus.TAKEN, amount = 0.5, unit = "scoop")
        val log = repository.observeLogs(Today, Today).first().single()
        assertEquals(logId, log.id)
        assertEquals(LogStatus.TAKEN, log.status)
        assertEquals(Instant.parse("2026-12-14T12:00:00Z").toEpochMilli(), log.takenAt)
        assertEquals(
            listOf(ContentAmount("caffeine", 100.0, "mg"), ContentAmount("l-carnitine", 0.5, "g")),
            repository.ingredientsOf(logId).sortedBy { it.ingredientId },
        )
    }

    @Test
    fun `answering a planned dose again replaces its log, and clearing it removes it`() = runTest {
        val id = repository.saveItem(null, preWorkout, Today)
        repository.logDose(Today, id, 0, LogStatus.TAKEN, 1.0, "scoop")
        repository.logDose(Today, id, 0, LogStatus.SKIPPED, null, null)
        val log = repository.observeLogs(Today, Today).first().single()
        assertEquals(LogStatus.SKIPPED, log.status)
        assertNull(log.takenAt)
        assertTrue(repository.ingredientsOf(log.id).isEmpty())
        repository.clearDose(Today, id, 0)
        assertTrue(repository.observeLogs(Today, Today).first().isEmpty())
    }

    @Test
    fun `extra doses are separate entries and can be deleted`() = runTest {
        val id = repository.saveItem(null, preWorkout, Today)
        repository.logDose(Today, id, 0, LogStatus.TAKEN, 1.0, "scoop")
        val extra = repository.logDose(Today, id, null, LogStatus.TAKEN, 1.0, "scoop")
        assertEquals(2, repository.observeLogs(Today, Today).first().size)
        repository.deleteLog(extra)
        assertEquals(0, repository.observeLogs(Today, Today).first().single().doseIndex)
        assertTrue(repository.ingredientsOf(extra).isEmpty())
    }

    @Test
    fun `settings default until saved, and custom units are kept once each`() = runTest {
        assertEquals(MedsSettings(), repository.settings.first())
        val mine = MedsSettings(setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY), 7 * 60, 45)
        repository.saveSettings(mine)
        assertEquals(mine, repository.settings.first())
        repository.addCustomUnit(" sachet ")
        repository.addCustomUnit("sachet")
        assertEquals(listOf("sachet"), repository.customUnits.first())
    }

    @Test
    fun `the bundled catalogue seeds once and searches by name and alias`() = runTest {
        val catalog = IngredientCatalog.parse(
            """{"version":1,"ingredients":[
               {"id":"caffeine","name":"Caffeine","unit":"mg","hc":"caffeine"},
               {"id":"vitamin-d3","name":"Vitamin D3","unit":"IU","hc":"vitaminD","iuMcg":0.025,"aliases":["cholecalciferol"]}]}""",
        )
        IngredientCatalog.seed(database.openHelper.writableDatabase, catalog)
        IngredientCatalog.seed(database.openHelper.writableDatabase, catalog)
        assertEquals(listOf("Vitamin D3"), repository.searchIngredients("chole").map { it.name })
        val d3 = repository.searchIngredients("vitamin d").single()
        assertEquals("vitaminD", d3.hcField)
        assertEquals(0.025, d3.iuMcg)
        assertEquals(2, repository.searchIngredients("").size)
    }

    @Test
    fun `the shipped asset parses and every Health Connect field is a real one`() {
        val text = RuntimeEnvironment.getApplication().assets.open("ingredients.json").bufferedReader().readText()
        val catalog = IngredientCatalog.parse(text)
        assertTrue(catalog.ingredients.size >= 120)
        assertEquals(catalog.ingredients.size, catalog.ingredients.map { it.id }.toSet().size)
        val hcFields = setOf(
            "energy", "protein", "totalCarbohydrate", "sugar", "dietaryFiber", "totalFat", "saturatedFat",
            "unsaturatedFat", "monounsaturatedFat", "polyunsaturatedFat", "transFat", "caffeine", "vitaminA",
            "vitaminB6", "vitaminB12", "vitaminC", "vitaminD", "vitaminE", "vitaminK", "thiamin", "riboflavin", "niacin",
            "folate", "folicAcid", "biotin", "pantothenicAcid", "calcium", "magnesium", "zinc", "iron", "potassium",
            "sodium", "chloride", "phosphorus", "iodine", "selenium", "copper", "manganese", "chromium", "molybdenum",
            "cholesterol",
        )
        assertTrue(catalog.ingredients.mapNotNull { it.hc }.all { it in hcFields })
    }
}
