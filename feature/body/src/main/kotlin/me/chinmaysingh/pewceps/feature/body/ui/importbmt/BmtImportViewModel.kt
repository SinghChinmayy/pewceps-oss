package me.chinmaysingh.pewceps.feature.body.ui.importbmt

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.chinmaysingh.pewceps.core.common.LengthUnit
import me.chinmaysingh.pewceps.core.common.fromCm
import me.chinmaysingh.pewceps.core.profile.Profile
import me.chinmaysingh.pewceps.core.profile.ProfileRepository
import me.chinmaysingh.pewceps.core.profile.Sex
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.data.bmt.BmtCsvParser
import me.chinmaysingh.pewceps.feature.body.data.bmt.BmtFileOpener
import me.chinmaysingh.pewceps.feature.body.data.bmt.BmtImportPlan
import me.chinmaysingh.pewceps.feature.body.data.bmt.BmtImportResult
import me.chinmaysingh.pewceps.feature.body.data.bmt.BmtImporter
import me.chinmaysingh.pewceps.feature.body.data.bmt.BmtParseException
import me.chinmaysingh.pewceps.feature.body.ui.format.fullName
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

@Immutable
data class SiteCountRow(
    val site: Site,
    val label: String,
    val count: Int,
)

@Immutable
sealed interface BmtImportUiState {
    data object PickFile : BmtImportUiState

    data class Parsing(val fileName: String?) : BmtImportUiState

    data class Error(val message: String, val fileName: String? = null) : BmtImportUiState

    data class Preview(
        val fileName: String,
        val totalCount: Int,
        val newCount: Int,
        val conflictCount: Int,
        val dateCount: Int,
        val dateRangeLabel: String,
        val siteCounts: List<SiteCountRow>,
        val unmappedNames: List<String>,
        val unmappedRowCount: Int,
        val invalidRowCount: Int,
        val overwriteExisting: Boolean,
        val fillMissingProfile: Boolean,
        val profileSummary: String?,
        val importableCount: Int,
        val willUpdateProfile: Boolean,
        val isImporting: Boolean = false,
    ) : BmtImportUiState

    data class Done(
        val importedCount: Int,
        val skippedExistingCount: Int,
        val unmappedRowCount: Int,
        val invalidRowCount: Int,
        val profileUpdatedSummary: String?,
    ) : BmtImportUiState
}

@HiltViewModel
class BmtImportViewModel internal constructor(
    private val fileOpener: BmtFileOpener,
    private val parser: BmtCsvParser,
    private val importer: BmtImporter,
    private val profiles: ProfileRepository,
    private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {
    @Inject
    constructor(
        fileOpener: BmtFileOpener,
        parser: BmtCsvParser,
        importer: BmtImporter,
        profiles: ProfileRepository,
    ) : this(fileOpener, parser, importer, profiles, Dispatchers.IO)

    private val _uiState = MutableStateFlow<BmtImportUiState>(BmtImportUiState.PickFile)
    val uiState: StateFlow<BmtImportUiState> = _uiState.asStateFlow()

    private var currentPlan: BmtImportPlan? = null
    private var overwriteExisting: Boolean = false
    private var fillMissingProfile: Boolean = true
    private var loadedInitialUri: String? = null

    fun loadInitialUri(uriString: String?) {
        if (uriString.isNullOrBlank() || uriString == loadedInitialUri) return
        loadedInitialUri = uriString
        loadUri(uriString)
    }

    fun loadUri(uriString: String) {
        viewModelScope.launch {
            _uiState.value = BmtImportUiState.Parsing(fileName = null)
            try {
                val (plan, profile) = withContext(ioDispatcher) {
                    val opened = fileOpener.open(uriString)
                    val export = opened.inputStream.use { stream ->
                        parser.parse(stream, opened.displayName)
                    }
                    val inspected = importer.inspect(export)
                    val currentProfile = profiles.profile.first()
                    inspected to currentProfile
                }
                currentPlan = plan
                overwriteExisting = false
                fillMissingProfile = plan.hasProfileUpdates
                _uiState.value = buildPreview(plan, profile, isImporting = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: BmtParseException) {
                currentPlan = null
                _uiState.value = BmtImportUiState.Error(e.message ?: "Could not parse this BMT export.")
            } catch (_: Exception) {
                currentPlan = null
                _uiState.value = BmtImportUiState.Error("Couldn't read the selected file. Try choosing it again.")
            }
        }
    }

    fun setOverwriteExisting(overwrite: Boolean) {
        val state = _uiState.value as? BmtImportUiState.Preview ?: return
        if (state.isImporting) return
        overwriteExisting = overwrite
        val plan = currentPlan ?: return
        _uiState.value = state.copy(
            overwriteExisting = overwrite,
            importableCount = if (overwrite) plan.totalCount else plan.newCount,
        )
    }

    fun setFillMissingProfile(fill: Boolean) {
        val state = _uiState.value as? BmtImportUiState.Preview ?: return
        if (state.isImporting) return
        fillMissingProfile = fill
        val plan = currentPlan ?: return
        _uiState.value = state.copy(
            fillMissingProfile = fill,
            willUpdateProfile = fill && plan.hasProfileUpdates,
        )
    }

    fun confirmImport() {
        val plan = currentPlan ?: return
        val preview = _uiState.value as? BmtImportUiState.Preview ?: return
        if (preview.isImporting) return
        if (preview.importableCount == 0 && !preview.willUpdateProfile) return

        viewModelScope.launch {
            _uiState.value = preview.copy(isImporting = true)
            try {
                val lengthUnit = withContext(ioDispatcher) {
                    profiles.profile.first().lengthUnit
                }
                val result = withContext(ioDispatcher) {
                    importer.import(
                        plan = plan,
                        overwriteExisting = overwriteExisting,
                        fillMissingProfile = fillMissingProfile,
                    )
                }
                _uiState.value = BmtImportUiState.Done(
                    importedCount = result.importedCount,
                    skippedExistingCount = result.skippedExistingCount,
                    unmappedRowCount = result.unmappedRowCount,
                    invalidRowCount = result.invalidRowCount,
                    profileUpdatedSummary = formatProfileSummary(result.updatedSex, result.updatedHeightCm, lengthUnit),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.value = BmtImportUiState.Error(
                    message = "Import failed before saving. Try again.",
                    fileName = plan.export.fileName,
                )
            }
        }
    }

    private fun buildPreview(plan: BmtImportPlan, profile: Profile, isImporting: Boolean): BmtImportUiState.Preview {
        val export = plan.export
        val siteCounts = Site.entries.mapNotNull { site ->
            val count = export.countBySite[site] ?: return@mapNotNull null
            SiteCountRow(site = site, label = site.fullName, count = count)
        }
        return BmtImportUiState.Preview(
            fileName = export.fileName,
            totalCount = plan.totalCount,
            newCount = plan.newCount,
            conflictCount = plan.conflictCount,
            dateCount = export.distinctDates,
            dateRangeLabel = formatDateRange(export.startDate, export.endDate),
            siteCounts = siteCounts,
            unmappedNames = export.unmappedNames,
            unmappedRowCount = export.unmappedRowCount,
            invalidRowCount = export.invalidRowCount,
            overwriteExisting = overwriteExisting,
            fillMissingProfile = fillMissingProfile,
            profileSummary = formatProfileSummary(plan.fillSex, plan.fillHeightCm, profile.lengthUnit),
            importableCount = if (overwriteExisting) plan.totalCount else plan.newCount,
            willUpdateProfile = fillMissingProfile && plan.hasProfileUpdates,
            isImporting = isImporting,
        )
    }

    private companion object {
        val DATE_WITH_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
        val DATE_NO_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

        fun formatDateRange(start: LocalDate?, end: LocalDate?): String {
            if (start == null || end == null) return ""
            if (start == end) return DATE_WITH_YEAR.format(start)
            return if (start.year == end.year) {
                "${DATE_NO_YEAR.format(start)} – ${DATE_WITH_YEAR.format(end)}"
            } else {
                "${DATE_WITH_YEAR.format(start)} – ${DATE_WITH_YEAR.format(end)}"
            }
        }

        fun formatProfileSummary(sex: Sex?, heightCm: Double?, lengthUnit: LengthUnit): String? {
            val parts = buildList {
                if (sex != null) {
                    add(if (sex == Sex.MALE) "Sex: Male" else "Sex: Female")
                }
                if (heightCm != null) {
                    val value = String.format(Locale.ROOT, "%.1f", lengthUnit.fromCm(heightCm)).removeSuffix(".0")
                    val unit = if (lengthUnit == LengthUnit.IN) "in" else "cm"
                    add("Height: $value $unit")
                }
            }
            return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
        }
    }
}
