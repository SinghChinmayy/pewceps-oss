package me.chinmaysingh.pewceps.feature.body.ui.importbmt

import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.profile.Profile
import me.chinmaysingh.pewceps.core.profile.Sex
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.data.bmt.BmtCsvParser
import me.chinmaysingh.pewceps.feature.body.data.bmt.BmtCsvParserTest
import me.chinmaysingh.pewceps.feature.body.data.bmt.BmtFileOpener
import me.chinmaysingh.pewceps.feature.body.data.bmt.BmtImporter
import me.chinmaysingh.pewceps.feature.body.data.bmt.BmtOpenedFile
import me.chinmaysingh.pewceps.feature.body.ui.FakeMeasurementRepository
import me.chinmaysingh.pewceps.feature.body.ui.FakeProfileRepository
import me.chinmaysingh.pewceps.feature.body.ui.MainDispatcherRule
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayInputStream
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BmtImportViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private class FakeFileOpener(private val files: Map<String, Pair<String, String>>) : BmtFileOpener {
        var openCount = 0
            private set

        override fun open(uriString: String): BmtOpenedFile {
            openCount++
            val (name, body) = files[uriString] ?: error("Missing fake file for $uriString")
            return BmtOpenedFile(name, ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)))
        }
    }

    @Test
    fun `loadInitialUri parses once and confirmImport writes measurements and profile`() = runTest {
        val measurements = FakeMeasurementRepository()
        measurements.entry(Site.WEIGHT, LocalDate.of(2026, 9, 20), 82.0)
        val profiles = FakeProfileRepository(Profile())
        val opener = FakeFileOpener(
            mapOf("content://bmt/export" to ("measurements.csv" to BmtCsvParserTest.SAMPLE_BMT_CSV)),
        )
        val vm = BmtImportViewModel(
            fileOpener = opener,
            parser = BmtCsvParser(),
            importer = BmtImporter(measurements, profiles),
            profiles = profiles,
            ioDispatcher = mainDispatcher.dispatcher,
        )

        assertIs<BmtImportUiState.PickFile>(vm.uiState.value)

        vm.loadInitialUri("content://bmt/export")
        vm.loadInitialUri("content://bmt/export")
        assertEquals(1, opener.openCount)

        val preview = assertIs<BmtImportUiState.Preview>(vm.uiState.value)
        assertEquals(51, preview.totalCount)
        assertEquals(50, preview.newCount)
        assertEquals(1, preview.conflictCount)
        assertEquals(50, preview.importableCount)
        assertFalse(preview.overwriteExisting)
        assertTrue(preview.fillMissingProfile)

        vm.setOverwriteExisting(true)
        val updated = assertIs<BmtImportUiState.Preview>(vm.uiState.value)
        assertEquals(51, updated.importableCount)

        vm.confirmImport()
        val done = assertIs<BmtImportUiState.Done>(vm.uiState.value)
        assertEquals(51, done.importedCount)
        assertEquals(0, done.skippedExistingCount)
        assertEquals(Sex.MALE, profiles.current.sex)
        assertEquals(51, measurements.all.size)
    }

    @Test
    fun `invalid file enters Error state`() = runTest {
        val measurements = FakeMeasurementRepository()
        val profiles = FakeProfileRepository()
        val opener = FakeFileOpener(mapOf("content://bad" to ("bad.csv" to "a,b,c\n1,2,3\n")))
        val vm = BmtImportViewModel(
            fileOpener = opener,
            parser = BmtCsvParser(),
            importer = BmtImporter(measurements, profiles),
            profiles = profiles,
            ioDispatcher = mainDispatcher.dispatcher,
        )

        vm.loadUri("content://bad")
        val error = assertIs<BmtImportUiState.Error>(vm.uiState.value)
        assertTrue(error.message.contains("Body Measurement Tracker"))
    }
}
