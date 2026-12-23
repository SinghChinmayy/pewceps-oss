package me.chinmaysingh.pewceps.feature.body.ui

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.common.LengthUnit
import me.chinmaysingh.pewceps.core.common.WeightUnit
import me.chinmaysingh.pewceps.core.profile.Profile
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.ui.log.LogEvent
import me.chinmaysingh.pewceps.feature.body.ui.log.LogSheetViewModel
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LogSheetViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val yesterday = Today.minusDays(1)
    private val imperial = Profile(weightUnit = WeightUnit.LB, lengthUnit = LengthUnit.IN)

    private fun viewModel(
        repository: FakeMeasurementRepository = FakeMeasurementRepository(),
        profile: Profile = Profile(),
    ): LogSheetViewModel = LogSheetViewModel(repository, FakeProfileRepository(profile), TestClock).also { it.open() }

    private fun LogSheetViewModel.type(site: Site, text: String) = fields.getValue(site).setTextAndPlaceCursorAtEnd(text)

    private fun LogSheetViewModel.text(site: Site) = fields.getValue(site).text.toString()

    @Test
    fun `blank fields are not sent`() = runTest {
        val repository = FakeMeasurementRepository()
        val vm = viewModel(repository)
        vm.type(Site.WAIST, "85")
        vm.save()
        assertEquals(listOf(Today to mapOf(Site.WAIST to 85.0)), repository.saves)
    }

    @Test
    fun `a day that already has a value opens blank and a save adds a new entry`() = runTest {
        val repository = FakeMeasurementRepository().apply { entry(Site.WEIGHT, Today, 80.0) }
        val vm = viewModel(repository)
        assertEquals("", vm.text(Site.WEIGHT))
        vm.type(Site.WEIGHT, "80")
        vm.save()
        assertEquals(listOf(Today to mapOf(Site.WEIGHT to 80.0)), repository.saves)
        assertEquals(listOf(80.0, 80.0), repository.all.map { it.valueSi })
    }

    @Test
    fun `a day with saved values says how many and starts with blank inputs`() = runTest {
        val repository = FakeMeasurementRepository().apply {
            entry(Site.WEIGHT, yesterday, 80.0)
            entry(Site.WAIST, yesterday, 85.0)
            entry(Site.WEIGHT, Today, 79.0)
        }
        val vm = viewModel(repository)
        assertEquals("", vm.text(Site.WEIGHT))
        assertEquals("1 value saved for this day. Saving adds a new entry.", vm.uiState.value.status)
        vm.setDate(yesterday)
        assertEquals("", vm.text(Site.WEIGHT))
        assertEquals("2 values saved for this day. Saving adds new entries.", vm.uiState.value.status)
        assertEquals("Yesterday", vm.uiState.value.dateLabel)
    }

    @Test
    fun `an empty day says nothing is saved and shows the last earlier value as a hint`() = runTest {
        val repository = FakeMeasurementRepository().apply { entry(Site.WEIGHT, yesterday, 80.2) }
        val vm = viewModel(repository)
        val state = vm.uiState.value
        assertFalse(state.loading)
        assertEquals("Nothing saved for this day", state.status)
        assertEquals("Today", state.dateLabel)
        val weight = state.groups.flatMap { it.rows }.flatMap { it.sides }.single { it.site == Site.WEIGHT }
        assertEquals("80.2", weight.hint)
        assertEquals("Last value 80.2 kilograms, 11 Dec", weight.stateDescription)
        val waist = state.groups.flatMap { it.rows }.flatMap { it.sides }.single { it.site == Site.WAIST }
        assertNull(waist.hint)
    }

    @Test
    fun `rows are grouped in site order with the unit once in the label`() = runTest {
        val vm = viewModel(profile = imperial)
        val groups = vm.uiState.value.groups
        assertEquals(listOf("Weight and body fat", "Torso", "Arms", "Legs"), groups.map { it.title })
        assertEquals(listOf("Weight (lb)", "Body fat (%)"), groups[0].rows.map { it.label })
        assertEquals(listOf("Biceps (in)", "Forearm (in)"), groups[2].rows.map { it.label })
        assertEquals(listOf(Site.BICEPS_LEFT, Site.BICEPS_RIGHT), groups[2].rows[0].sides.map { it.site })
        assertEquals("Biceps, left, inches", groups[2].rows[0].sides[0].description)
        assertEquals("How to measure: torso", groups[1].helpDescription)
    }

    @Test
    fun `Invalid maps to field errors and nothing else changes`() = runTest {
        val repository = FakeMeasurementRepository()
        val vm = viewModel(repository)
        vm.type(Site.WEIGHT, "80")
        vm.type(Site.BODY_FAT, "90")
        vm.events.test {
            vm.save()
            assertEquals(LogEvent.FocusSite(Site.BODY_FAT), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals("Enter 2–70%", vm.errorFor(Site.BODY_FAT))
        assertNull(vm.errorFor(Site.WEIGHT))
        assertTrue(repository.all.isEmpty())
        vm.type(Site.BODY_FAT, "19")
        assertNull(vm.errorFor(Site.BODY_FAT))
    }

    @Test
    fun `an out of range error names the range in the display unit`() = runTest {
        val vm = viewModel(profile = imperial)
        vm.type(Site.WEIGHT, "10")
        vm.save()
        assertEquals("Enter 44.1–881.8 lb", vm.errorFor(Site.WEIGHT))
    }

    @Test
    fun `text that is not a number shows Enter a number and sends nothing`() = runTest {
        val repository = FakeMeasurementRepository()
        val vm = viewModel(repository)
        vm.type(Site.WAIST, ".")
        vm.save()
        assertEquals("Enter a number", vm.errorFor(Site.WAIST))
        assertTrue(repository.saves.isEmpty())
    }

    @Test
    fun `imperial input reaches the repository in SI`() = runTest {
        val repository = FakeMeasurementRepository()
        val vm = viewModel(repository, imperial)
        vm.type(Site.WEIGHT, "176.4")
        vm.type(Site.WAIST, "33")
        vm.type(Site.BODY_FAT, "18,2")
        vm.save()
        val sent = repository.saves.single().second
        assertEquals(80.0136, sent.getValue(Site.WEIGHT), 1e-3)
        assertEquals(83.82, sent.getValue(Site.WAIST), 1e-9)
        assertEquals(18.2, sent.getValue(Site.BODY_FAT), 0.0)
    }

    @Test
    fun `a decimal comma saves as a point`() = runTest {
        val repository = FakeMeasurementRepository()
        val vm = viewModel(repository)
        vm.type(Site.WEIGHT, "72,5")
        vm.save()
        assertEquals(72.5, repository.saves.single().second.getValue(Site.WEIGHT))
    }

    @Test
    fun `save is enabled only when a field would be written`() = runTest {
        val repository = FakeMeasurementRepository().apply { entry(Site.WEIGHT, Today, 80.0) }
        val vm = viewModel(repository)
        assertFalse(vm.canSave)
        vm.type(Site.WEIGHT, "")
        assertFalse(vm.canSave)
        // The same number as today's saved value still saves: it is a new entry.
        vm.type(Site.WEIGHT, "80.0")
        assertTrue(vm.canSave)
    }

    @Test
    fun `a successful save reports how many values were written`() = runTest {
        val vm = viewModel()
        vm.type(Site.WEIGHT, "80")
        vm.type(Site.WAIST, "85")
        vm.events.test {
            vm.save()
            assertEquals(LogEvent.Saved(2), awaitItem())
        }
    }

    @Test
    fun `an unexpected failure keeps the draft and says so until the next edit`() = runTest {
        val repository = FakeMeasurementRepository().apply { saveFailure = IllegalStateException("disk") }
        val vm = viewModel(repository)
        vm.type(Site.WEIGHT, "80")
        vm.events.test {
            vm.save()
            assertEquals(LogEvent.ScrollToDate, awaitItem())
        }
        assertTrue(vm.saveFailed)
        assertEquals("80", vm.text(Site.WEIGHT))
        vm.type(Site.WEIGHT, "81")
        assertFalse(vm.saveFailed)
        assertTrue(vm.canSave)
    }

    @Test
    fun `changing the date keeps typed fields`() = runTest {
        val repository = FakeMeasurementRepository().apply { entry(Site.WEIGHT, yesterday, 80.0) }
        val vm = viewModel(repository)
        vm.type(Site.WAIST, "85")
        vm.setDate(yesterday)
        assertEquals("", vm.text(Site.WEIGHT))
        assertEquals("85", vm.text(Site.WAIST))
        vm.save()
        assertEquals(listOf(yesterday to mapOf(Site.WAIST to 85.0)), repository.saves)
    }

    @Test
    fun `future dates are ignored and reset goes back to today`() = runTest {
        val vm = viewModel()
        vm.setDate(Today.plusDays(1))
        assertEquals(Today, vm.uiState.value.date)
        vm.setDate(LocalDate.of(2026, 12, 8))
        assertEquals("Tue 8 Dec", vm.uiState.value.dateLabel)
        assertFalse(vm.uiState.value.isToday)
        vm.resetDateToToday()
        assertEquals(Today, vm.uiState.value.date)
        assertTrue(vm.uiState.value.isToday)
    }

    @Test
    fun `unsaved input is anything typed`() = runTest {
        val repository = FakeMeasurementRepository().apply { entry(Site.WEIGHT, Today, 80.0) }
        val vm = viewModel(repository)
        assertFalse(vm.hasUnsavedInput())
        vm.type(Site.WAIST, "85")
        assertTrue(vm.hasUnsavedInput())
        vm.discard()
        assertFalse(vm.hasUnsavedInput())
    }

    @Test
    fun `opening again drops the old draft`() = runTest {
        val vm = viewModel()
        vm.type(Site.WAIST, "85")
        vm.setDate(Today.minusDays(3))
        vm.open()
        assertEquals("", vm.text(Site.WAIST))
        assertEquals(Today, vm.uiState.value.date)
    }
}
