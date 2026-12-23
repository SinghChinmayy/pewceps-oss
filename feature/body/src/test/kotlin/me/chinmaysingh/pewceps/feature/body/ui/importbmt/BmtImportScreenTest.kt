package me.chinmaysingh.pewceps.feature.body.ui.importbmt

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.ui.MainDispatcherRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class BmtImportScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val mainRule = MainDispatcherRule()

    @Test
    fun `pick file state opens file picker on button tap`() {
        var picked = false
        compose.setContent {
            PewcepsTheme(darkTheme = false) {
                BmtImportScreen(
                    state = BmtImportUiState.PickFile,
                    onBack = {},
                    onPickFile = { picked = true },
                    onOverwriteChanged = {},
                    onFillProfileChanged = {},
                    onConfirmImport = {},
                )
            }
        }

        compose.onNodeWithText("Import from BMT").assertIsDisplayed()
        compose.onNodeWithText("Choose CSV file").performClick()
        assertTrue(picked)
    }

    @Test
    fun `preview state shows summary, toggles overwrite, and triggers import`() {
        var overwriteValue: Boolean? = null
        var imported = false
        val state = BmtImportUiState.Preview(
            fileName = "measurements_Guest.csv",
            totalCount = 48,
            newCount = 45,
            conflictCount = 3,
            dateCount = 4,
            dateRangeLabel = "20 Sep – 11 Dec 2026",
            siteCounts = listOf(
                SiteCountRow(Site.WEIGHT, "Weight", 3),
                SiteCountRow(Site.WAIST, "Waist", 4),
            ),
            unmappedNames = emptyList(),
            unmappedRowCount = 0,
            invalidRowCount = 0,
            overwriteExisting = false,
            fillMissingProfile = true,
            profileSummary = "Sex: Male · Height: 177.8 cm",
            importableCount = 45,
            willUpdateProfile = true,
        )

        compose.setContent {
            PewcepsTheme(darkTheme = false) {
                BmtImportScreen(
                    state = state,
                    onBack = {},
                    onPickFile = {},
                    onOverwriteChanged = { overwriteValue = it },
                    onFillProfileChanged = {},
                    onConfirmImport = { imported = true },
                )
            }
        }

        compose.onNodeWithText("measurements_Guest.csv").assertIsDisplayed()
        compose.onNodeWithText("48 across 4 days").assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Overwrite existing entries"))
        compose.onNodeWithText("Overwrite existing entries").performClick()
        assertEquals(true, overwriteValue)

        compose.onNodeWithText("Import 45 measurements").performClick()
        assertTrue(imported)
    }

    @Test
    fun `done state shows summary and closes on Done`() {
        var closed = false
        compose.setContent {
            PewcepsTheme(darkTheme = false) {
                BmtImportScreen(
                    state = BmtImportUiState.Done(
                        importedCount = 48,
                        skippedExistingCount = 2,
                        unmappedRowCount = 0,
                        invalidRowCount = 0,
                        profileUpdatedSummary = "Sex: Male",
                    ),
                    onBack = { closed = true },
                    onPickFile = {},
                    onOverwriteChanged = {},
                    onFillProfileChanged = {},
                    onConfirmImport = {},
                )
            }
        }

        compose.onNodeWithText("Import complete").assertIsDisplayed()
        compose.onNodeWithText("Imported 48 measurements.").assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()
        assertTrue(closed)
    }
}
