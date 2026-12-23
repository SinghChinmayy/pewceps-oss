package me.chinmaysingh.pewceps.feature.body.ui.measurements

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.common.LengthUnit
import me.chinmaysingh.pewceps.core.common.WeightUnit
import me.chinmaysingh.pewceps.core.profile.Profile
import me.chinmaysingh.pewceps.feature.body.data.Measurement
import me.chinmaysingh.pewceps.feature.body.data.MeasurementRepository
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.ui.FakeMeasurementRepository
import me.chinmaysingh.pewceps.feature.body.ui.FakeProfileRepository
import me.chinmaysingh.pewceps.feature.body.ui.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.body.ui.TestClock
import me.chinmaysingh.pewceps.feature.body.ui.Today
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeasurementsViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val dec5 = LocalDate.of(2026, 12, 5)
    private val nov28 = LocalDate.of(2026, 11, 28)
    private val imperial = Profile(weightUnit = WeightUnit.LB, lengthUnit = LengthUnit.IN)

    private fun weights() = FakeMeasurementRepository().apply {
        entry(Site.WEIGHT, nov28, 80.2)
        entry(Site.WEIGHT, dec5, 80.4)
        entry(Site.WEIGHT, Today, 80.0)
    }

    private fun viewModel(
        repository: FakeMeasurementRepository,
        metric: String? = "weight",
        profiles: FakeProfileRepository = FakeProfileRepository(),
    ) = MeasurementsViewModel(
        SavedStateHandle(if (metric == null) emptyMap() else mapOf("metric" to metric)),
        repository,
        profiles,
        TestClock,
        mainRule.dispatcher,
    )

    private suspend fun MeasurementsViewModel.state(): MeasurementsUiState {
        var state: MeasurementsUiState? = null
        uiState.test { state = expectMostRecentItem() }
        return state!!
    }

    private suspend fun MeasurementsViewModel.content(): MeasurementsBody.Content =
        assertIs<MeasurementsBody.Content>(state().body)

    private suspend fun MeasurementsViewModel.single() = assertIs<HistoryModel.Single>(content().history).rows

    private suspend fun MeasurementsViewModel.pair() = assertIs<HistoryModel.Pair>(content().history).rows

    private fun MeasurementsViewModel.type(text: String) = editText.setTextAndPlaceCursorAtEnd(text)

    // ---- the all view and same-day entries

    @Test
    fun `the default view lists every entry of every metric grouped by day, newest day first`() = runTest {
        val repository = weights().apply {
            entry(Site.WAIST, Today, 85.0)
            entry(Site.BICEPS_LEFT, dec5, 34.0)
        }
        val body = assertIs<MeasurementsBody.Log>(viewModel(repository, metric = null).state().body)
        assertEquals(listOf("Today", "Sat 5 Dec", "Sat 28 Nov"), body.days.map { it.label })
        assertEquals(listOf("Waist", "Weight"), body.days[0].entries.map { it.name })
        assertEquals(listOf("85.0 cm", "80.0 kg"), body.days[0].entries.map { it.value })
        assertEquals(listOf("Left biceps", "Weight"), body.days[1].entries.map { it.name })
    }

    @Test
    fun `the all view is Empty without any entry`() = runTest {
        assertEquals(MeasurementsBody.Empty("No measurements yet"), viewModel(FakeMeasurementRepository(), metric = null).state().body)
    }

    @Test
    fun `two entries on one day are both in the history and the chart plots the newer`() = runTest {
        val repository = FakeMeasurementRepository().apply {
            entry(Site.WEIGHT, Today, 85.0)
            entry(Site.WEIGHT, Today, 84.0)
        }
        val vm = viewModel(repository)
        assertEquals(listOf("84.0 kg", "85.0 kg"), vm.single().map { it.value })
        assertEquals(1, vm.single().map { it.dayKey }.distinct().size)
        val chart = vm.content().chart
        assertEquals(listOf(84.0), chart.series.single().points.map { it.value })
        assertEquals(listOf("84.0 kg"), chart.columns.map { it.value })
    }

    // ---- selection, loading, empty, error

    @Test
    fun `before the first emission the state is Loading with the default metric and range`() = runTest {
        val vm = viewModel(weights(), metric = null)
        val initial = vm.uiState.value
        assertEquals(MeasurementsBody.Loading, initial.body)
        assertEquals("all", initial.metricKey)
        assertEquals(MeasurementRange.LAST_3_MONTHS, initial.range)
        assertEquals("History", initial.historyTitle)
    }

    @Test
    fun `the selected metric is restored from the saved state`() = runTest {
        val vm = viewModel(FakeMeasurementRepository(), metric = "biceps")
        assertEquals("biceps", vm.uiState.value.metricKey)
        assertEquals("Biceps History", vm.state().historyTitle)
    }

    @Test
    fun `an unknown saved metric falls back to the all view`() = runTest {
        assertEquals("all", viewModel(FakeMeasurementRepository(), metric = "nope").state().metricKey)
    }

    @Test
    fun `choosing a metric saves it and swaps the data`() = runTest {
        val repository = weights().apply { entry(Site.WAIST, Today, 85.0) }
        val handle = SavedStateHandle(mapOf("metric" to "weight"))
        val vm = MeasurementsViewModel(handle, repository, FakeProfileRepository(), TestClock, mainRule.dispatcher)
        assertEquals(listOf("80.0 kg", "80.4 kg", "80.2 kg"), vm.single().map { it.value })
        vm.selectMetric("waist")
        assertEquals("waist", handle.get<String>("metric"))
        assertEquals(listOf("85.0 cm"), vm.single().map { it.value })
    }

    @Test
    fun `there is an All chip then one chip per body row in display order`() {
        assertEquals(
            listOf("All", "Weight", "Body fat", "Neck", "Shoulder", "Chest", "Waist", "Hip", "Biceps", "Forearm", "Thigh", "Calf"),
            metricChips.map { it.name },
        )
    }

    @Test
    fun `a metric without entries is Empty and names the metric`() = runTest {
        val vm = viewModel(FakeMeasurementRepository(), metric = "body_fat")
        assertEquals(MeasurementsBody.Empty("No body fat entries yet"), vm.state().body)
    }

    @Test
    fun `a failed load is Error and retry restarts it`() = runTest {
        val repository = weights()
        val failing = object : MeasurementRepository by repository {
            var fail = true
            override fun observeHistory(site: Site) = if (fail) {
                flow<List<Measurement>> {
                    throw IllegalStateException("disk")
                }
            } else {
                repository.observeHistory(site)
            }
        }
        val vm = MeasurementsViewModel(SavedStateHandle(mapOf("metric" to "weight")), failing, FakeProfileRepository(), TestClock, mainRule.dispatcher)
        vm.uiState.test {
            assertEquals(MeasurementsBody.Error, expectMostRecentItem().body)
            failing.fail = false
            vm.retry()
            assertIs<MeasurementsBody.Content>(expectMostRecentItem().body)
        }
    }

    // ---- single metric

    @Test
    fun `history lists every entry newest first with its change and a full spoken line`() = runTest {
        val rows = viewModel(weights()).single()
        assertEquals(listOf("Today", "Sat 5 Dec", "Sat 28 Nov"), rows.map { it.date })
        assertEquals(listOf("80.0 kg", "80.4 kg", "80.2 kg"), rows.map { it.value })
        assertEquals("Today, 80.0 kilograms, down 0.4 kilograms versus 5 Dec.", rows[0].description)
        assertEquals("Sat 5 Dec, 80.4 kilograms, up 0.2 kilograms versus 28 Nov.", rows[1].description)
        assertEquals("Sat 28 Nov, 80.2 kilograms, first entry.", rows[2].description)
    }

    @Test
    fun `an unchanged value is spoken as no change`() = runTest {
        val repository = FakeMeasurementRepository().apply {
            entry(Site.WEIGHT, nov28, 80.0)
            entry(Site.WEIGHT, dec5, 80.0)
        }
        assertEquals("Sat 5 Dec, 80.0 kilograms, no change versus 28 Nov.", viewModel(repository).single().first().description)
    }

    @Test
    fun `the readout column defaults to the latest point and carries formatted text`() = runTest {
        val chart = viewModel(weights()).content().chart
        assertEquals(3, chart.columns.size)
        val latest = chart.columns.last()
        assertEquals("80.0 kg", latest.value)
        assertEquals("Dec 12", latest.date)
        assertEquals(listOf(80.2, 80.4, 80.0), chart.series.single().points.map { it.value })
    }

    @Test
    fun `the chart summary says count, start and end`() = runTest {
        val chart = viewModel(weights()).content().chart
        assertEquals("Weight, 3 entries, from 80.2 kg on Nov 28 to 80.0 kg on Dec 12", chart.summary)
    }

    @Test
    fun `last 3 months drops older points but history keeps them`() = runTest {
        val repository = weights().apply {
            entry(Site.WEIGHT, LocalDate.of(2026, 9, 12), 82.0)
            entry(Site.WEIGHT, LocalDate.of(2026, 9, 11), 83.0)
            entry(Site.WEIGHT, LocalDate.of(2026, 1, 1), 90.0)
        }
        val vm = viewModel(repository)
        val chart = vm.content().chart
        assertEquals(4, chart.columns.size)
        assertEquals(LocalDate.of(2026, 9, 12).toEpochDay(), chart.columns.first().day)
        assertEquals(6, vm.single().size)
    }

    @Test
    fun `year and all time widen the range`() = runTest {
        val repository = weights().apply {
            entry(Site.WEIGHT, LocalDate.of(2025, 12, 12), 85.0)
            entry(Site.WEIGHT, LocalDate.of(2025, 12, 11), 86.0)
        }
        val vm = viewModel(repository)
        assertEquals(3, vm.content().chart.columns.size)
        vm.selectRange(MeasurementRange.YEAR)
        assertEquals(4, vm.content().chart.columns.size)
        vm.selectRange(MeasurementRange.ALL_TIME)
        assertEquals(5, vm.content().chart.columns.size)
        assertEquals(MeasurementRange.ALL_TIME, vm.state().range)
    }

    @Test
    fun `entries all outside the range give an empty chart but a full history`() = runTest {
        val repository = FakeMeasurementRepository().apply { entry(Site.WEIGHT, LocalDate.of(2026, 1, 1), 90.0) }
        val vm = viewModel(repository)
        val content = vm.content()
        assertTrue(content.chart.columns.isEmpty())
        assertEquals(1, vm.single().size)
    }

    @Test
    fun `units switch re-renders without a new query`() = runTest {
        val profiles = FakeProfileRepository()
        val vm = viewModel(weights(), profiles = profiles)
        vm.uiState.test {
            assertEquals("80.0 kg", assertIs<HistoryModel.Single>(assertIs<MeasurementsBody.Content>(expectMostRecentItem().body).history).rows.first().value)
            profiles.set(imperial)
            val chart = assertIs<MeasurementsBody.Content>(expectMostRecentItem().body).chart
            assertEquals("176.4 lb", chart.columns.last().value)
        }
    }

    @Test
    fun `axis labels carry the unit`() = runTest {
        val chart = viewModel(weights()).content().chart
        assertEquals(3, chart.yTicks.size)
        assertTrue(chart.yTicks.all { it.label.endsWith(" kg") })
        assertEquals(4, chart.xTicks.size)
        assertEquals("Nov 28", chart.xTicks.first().label)
        assertEquals("Dec 12", chart.xTicks.last().label)
    }

    @Test
    fun `dates in another year carry the year`() = runTest {
        val repository = FakeMeasurementRepository().apply { entry(Site.WEIGHT, LocalDate.of(2025, 12, 20), 85.0) }
        val vm = viewModel(repository)
        vm.selectRange(MeasurementRange.ALL_TIME)
        assertEquals("Dec 20 '25", vm.content().chart.columns.single().date)
    }

    // ---- pairs

    private fun biceps() = FakeMeasurementRepository().apply {
        entry(Site.BICEPS_LEFT, Today, 38.5)
        entry(Site.BICEPS_RIGHT, Today, 38.1)
        entry(Site.BICEPS_RIGHT, dec5, 37.9)
        entry(Site.BICEPS_LEFT, nov28, 38.0)
    }

    @Test
    fun `a pair merges left and right by date with a dash for a missing side`() = runTest {
        val rows = viewModel(biceps(), metric = "biceps").pair()
        assertEquals(listOf("Today", "Sat 5 Dec", "Sat 28 Nov"), rows.map { it.date })
        assertEquals(listOf("38.5 cm", "—", "38.0 cm"), rows.map { it.left.text })
        assertEquals(listOf("38.1 cm", "37.9 cm", "—"), rows.map { it.right.text })
        assertNotNull(rows[0].left.id)
        assertNull(rows[1].left.id)
        assertNull(rows[2].right.id)
        assertEquals("Today, left, 38.5 centimetres, up 0.5 centimetres versus 28 Nov.", rows[0].left.description)
        assertEquals("Sat 5 Dec, right, 37.9 centimetres, first entry.", rows[1].right.description)
        assertEquals("Sat 5 Dec, left, no entry.", rows[1].left.description)
    }

    @Test
    fun `a pair draws two series and a combined readout`() = runTest {
        val chart = viewModel(biceps(), metric = "biceps").content().chart
        assertEquals(listOf("Left", "Right"), chart.series.map { it.side })
        assertEquals(listOf(38.0, 38.5), chart.series[0].points.map { it.value })
        assertEquals(listOf(37.9, 38.1), chart.series[1].points.map { it.value })
        assertEquals(listOf("L 38.0 · R — cm", "L — · R 37.9 cm", "L 38.5 · R 38.1 cm"), chart.columns.map { it.value })
        assertTrue(chart.yTicks.all { it.label.endsWith(" cm") })
    }

    @Test
    fun `an entry on one side only still lists the other side as empty`() = runTest {
        val repository = FakeMeasurementRepository().apply { entry(Site.CALF_RIGHT, Today, 36.0) }
        val rows = viewModel(repository, metric = "calf").pair()
        assertEquals("—", rows.single().left.text)
        assertEquals("36.0 cm", rows.single().right.text)
    }

    // ---- edit and delete

    @Test
    fun `opening an entry fills the edit sheet with its saved value`() = runTest {
        val vm = viewModel(biceps(), metric = "biceps")
        val id = assertNotNull(vm.pair().first().left.id)
        vm.startEdit(id)
        val editor = assertNotNull(vm.editor.value)
        assertEquals("Edit left biceps", editor.title)
        assertEquals("Left biceps (cm)", editor.rowLabel)
        assertEquals("Biceps, left, centimetres", editor.description)
        assertEquals("Today", editor.dateLabel)
        assertEquals("38.5", vm.editText.text.toString())
        assertFalse(vm.editCanSave)
    }

    @Test
    fun `the right cell edits the right entry`() = runTest {
        val repository = biceps()
        val vm = viewModel(repository, metric = "biceps")
        val id = assertNotNull(vm.pair()[1].right.id)
        vm.startEdit(id)
        assertEquals("Edit right biceps", vm.editor.value?.title)
        vm.type("38")
        vm.saveEdit()
        assertEquals(id, repository.updates.single().first)
        assertNull(vm.editor.value)
    }

    @Test
    fun `save is enabled only for a changed, non blank value`() = runTest {
        val vm = viewModel(weights())
        vm.startEdit(vm.single().first().id)
        vm.type("80.0")
        assertFalse(vm.editCanSave)
        vm.type("")
        assertFalse(vm.editCanSave)
        vm.type("79,5")
        assertTrue(vm.editCanSave)
    }

    @Test
    fun `an edit made in pounds is stored in kilograms and closes the sheet`() = runTest {
        val repository = weights()
        val vm = viewModel(repository, profiles = FakeProfileRepository(imperial))
        val newest = vm.single().first()
        vm.startEdit(newest.id)
        assertEquals("176.4", vm.editText.text.toString())
        vm.type("180")
        vm.saveEdit()
        val (id, valueSi) = repository.updates.single()
        assertEquals(newest.id, id)
        assertEquals(81.6466, valueSi, 1e-3)
        assertNull(vm.editor.value)
    }

    @Test
    fun `an out of range edit shows the range and writes nothing`() = runTest {
        val repository = weights()
        val vm = viewModel(repository)
        vm.startEdit(vm.single().first().id)
        vm.type("500")
        vm.saveEdit()
        assertEquals("Enter 20–400 kg", vm.editError)
        assertNotNull(vm.editor.value)
        assertEquals(80.0, repository.all.single { it.date == Today }.valueSi, 0.0)
        vm.type("90")
        assertNull(vm.editError)
    }

    @Test
    fun `text that is not a number shows Enter a number and writes nothing`() = runTest {
        val repository = weights()
        val vm = viewModel(repository)
        vm.startEdit(vm.single().first().id)
        vm.type(".")
        vm.saveEdit()
        assertEquals("Enter a number", vm.editError)
        assertTrue(repository.updates.isEmpty())
    }

    @Test
    fun `cancelling the edit asks nothing and writes nothing`() = runTest {
        val repository = weights()
        val vm = viewModel(repository)
        vm.startEdit(vm.single().first().id)
        vm.type("90")
        vm.cancelEdit()
        assertNull(vm.editor.value)
        assertTrue(repository.updates.isEmpty())
    }

    @Test
    fun `the entry being edited stays put when the list changes underneath it`() = runTest {
        val repository = weights()
        val vm = viewModel(repository)
        val dec5Row = vm.single()[1]
        vm.startEdit(dec5Row.id)
        repository.entry(Site.WEIGHT, Today.minusDays(1), 79.0)
        assertEquals(dec5Row.id, vm.editor.value?.id)
        assertEquals("80.4", vm.editText.text.toString())
    }

    @Test
    fun `delete asks first and names the value that takes over`() = runTest {
        val vm = viewModel(weights())
        vm.startEdit(vm.single().first().id)
        vm.requestDelete()
        val confirm = assertNotNull(vm.deleteConfirm.value)
        assertEquals("Delete this entry?", confirm.title)
        assertEquals("Weight, 80.0 kg on Sat 12 Dec, will be removed.", confirm.body)
        assertEquals("Your latest weight will become 80.4 kg from 5 Dec.", confirm.extra)
    }

    @Test
    fun `deleting an older entry adds no extra line`() = runTest {
        val vm = viewModel(weights())
        vm.startEdit(vm.single()[1].id)
        vm.requestDelete()
        val confirm = assertNotNull(vm.deleteConfirm.value)
        assertEquals("Weight, 80.4 kg on Sat 5 Dec, will be removed.", confirm.body)
        assertNull(confirm.extra)
    }

    @Test
    fun `deleting one side of a pair looks only at that side`() = runTest {
        val vm = viewModel(biceps(), metric = "biceps")
        vm.startEdit(assertNotNull(vm.pair().first().right.id))
        vm.requestDelete()
        val confirm = assertNotNull(vm.deleteConfirm.value)
        assertEquals("Right biceps, 38.1 cm on Sat 12 Dec, will be removed.", confirm.body)
        assertEquals("Your latest right biceps will become 37.9 cm from 5 Dec.", confirm.extra)
    }

    @Test
    fun `deleting the only entry says none are left`() = runTest {
        val repository = FakeMeasurementRepository().apply { entry(Site.BICEPS_LEFT, dec5, 38.5) }
        val vm = viewModel(repository, metric = "biceps")
        vm.startEdit(assertNotNull(vm.pair().single().left.id))
        vm.requestDelete()
        assertEquals("You will have no left biceps entries left.", vm.deleteConfirm.value?.extra)
    }

    @Test
    fun `confirming a delete removes the row and closes the sheet`() = runTest {
        val repository = weights()
        val vm = viewModel(repository)
        val newest = vm.single().first()
        vm.startEdit(newest.id)
        vm.requestDelete()
        vm.confirmDelete()
        assertEquals(listOf(newest.id), repository.deletes)
        assertEquals(listOf("Sat 5 Dec", "Sat 28 Nov"), vm.single().map { it.date })
        assertNull(vm.editor.value)
        assertNull(vm.deleteConfirm.value)
    }

    @Test
    fun `keeping the entry closes the dialog and leaves the sheet open`() = runTest {
        val repository = weights()
        val vm = viewModel(repository)
        vm.startEdit(vm.single().first().id)
        vm.requestDelete()
        vm.dismissDelete()
        assertNull(vm.deleteConfirm.value)
        assertNotNull(vm.editor.value)
        assertTrue(repository.deletes.isEmpty())
    }

    @Test
    fun `a failed delete closes the dialog and reports it`() = runTest {
        val repository = weights().apply { deleteFailure = IllegalStateException("disk") }
        val vm = viewModel(repository)
        vm.startEdit(vm.single().first().id)
        vm.requestDelete()
        vm.events.test {
            vm.confirmDelete()
            assertEquals(MeasurementsEvent.DeleteFailed, awaitItem())
        }
        assertNull(vm.deleteConfirm.value)
        assertEquals(3, vm.single().size)
    }
}
