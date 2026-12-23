package me.chinmaysingh.pewceps.feature.body.ui.importbmt

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.ui.component.AppIconBadge
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.component.PrimaryButton
import me.chinmaysingh.pewceps.core.ui.component.PushedTopBar
import me.chinmaysingh.pewceps.core.ui.component.SecondaryButton
import me.chinmaysingh.pewceps.core.ui.component.SectionHeader
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsSpacing
import me.chinmaysingh.pewceps.feature.body.R

private val ContentMaxWidth = 600.dp

private val CSV_MIME_TYPES = arrayOf(
    "text/csv",
    "text/comma-separated-values",
    "text/plain",
    "application/csv",
    "application/vnd.ms-excel",
    "*/*",
)

@Composable
fun BmtImportScreenRoot(
    initialUri: String? = null,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BmtImportViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.loadUri(uri.toString())
    }

    LaunchedEffect(initialUri) {
        viewModel.loadInitialUri(initialUri)
    }

    BmtImportScreen(
        state = state,
        onBack = onBack,
        onPickFile = { picker.launch(CSV_MIME_TYPES) },
        onOverwriteChanged = viewModel::setOverwriteExisting,
        onFillProfileChanged = viewModel::setFillMissingProfile,
        onConfirmImport = viewModel::confirmImport,
        modifier = modifier,
    )
}

@Composable
internal fun BmtImportScreen(
    state: BmtImportUiState,
    onBack: () -> Unit,
    onPickFile: () -> Unit,
    onOverwriteChanged: (Boolean) -> Unit,
    onFillProfileChanged: (Boolean) -> Unit,
    onConfirmImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.canScrollBackward } }
    val colors = MaterialTheme.colorScheme

    Column(modifier.fillMaxSize().background(colors.background)) {
        PushedTopBar(
            title = stringResource(R.string.bmt_import_title),
            onBack = onBack,
            scrolled = scrolled,
        )
        Box(
            modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            when (state) {
                BmtImportUiState.PickFile -> PickFileBody(onPickFile)
                is BmtImportUiState.Parsing -> LoadingBody(stringResource(R.string.bmt_import_parsing))
                is BmtImportUiState.Error -> ErrorBody(state, onPickFile)
                is BmtImportUiState.Preview -> PreviewBody(
                    state = state,
                    listState = listState,
                    onPickFile = onPickFile,
                    onOverwriteChanged = onOverwriteChanged,
                    onFillProfileChanged = onFillProfileChanged,
                    onConfirmImport = onConfirmImport,
                )
                is BmtImportUiState.Done -> DoneBody(state, onDone = onBack)
            }
        }
    }
}

@Composable
private fun PickFileBody(onPickFile: () -> Unit) {
    Column(
        modifier = Modifier
            .widthIn(max = ContentMaxWidth)
            .fillMaxSize()
            .padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.xl),
    ) {
        AppIconBadge(
            icon = PewcepsIcons.AppBmt,
            whiteBackdrop = true,
            size = 44.dp,
        )
        Spacer(Modifier.height(PewcepsSpacing.m))
        Text(
            text = stringResource(R.string.bmt_import_intro_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(PewcepsSpacing.s))
        Text(
            text = stringResource(R.string.bmt_import_intro_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(PewcepsSpacing.xl))
        PrimaryButton(
            text = stringResource(R.string.bmt_import_choose_file),
            onClick = onPickFile,
        )
    }
}

@Composable
private fun LoadingBody(label: String) {
    Column(
        modifier = Modifier
            .widthIn(max = ContentMaxWidth)
            .fillMaxSize()
            .padding(PewcepsSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = label })
        Spacer(Modifier.height(PewcepsSpacing.l))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ErrorBody(state: BmtImportUiState.Error, onPickFile: () -> Unit) {
    Column(
        modifier = Modifier
            .widthIn(max = ContentMaxWidth)
            .fillMaxSize()
            .padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.xl),
    ) {
        if (!state.fileName.isNullOrBlank()) {
            Text(
                text = state.fileName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(PewcepsSpacing.xs))
        }
        Text(
            text = state.message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.height(PewcepsSpacing.xl))
        PrimaryButton(
            text = stringResource(R.string.bmt_import_retry_button),
            onClick = onPickFile,
        )
    }
}

@Composable
private fun PreviewBody(
    state: BmtImportUiState.Preview,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onPickFile: () -> Unit,
    onOverwriteChanged: (Boolean) -> Unit,
    onFillProfileChanged: (Boolean) -> Unit,
    onConfirmImport: () -> Unit,
) {
    val context = LocalContext.current
    val canImport = !state.isImporting && (state.importableCount > 0 || state.willUpdateProfile)
    val actionLabel = when {
        state.isImporting -> stringResource(R.string.bmt_import_importing)
        state.importableCount > 0 -> context.resources.getQuantityString(
            R.plurals.bmt_import_action_count,
            state.importableCount,
            state.importableCount,
        )
        state.willUpdateProfile -> stringResource(R.string.bmt_import_action_profile_only)
        else -> stringResource(R.string.bmt_import_action_nothing)
    }

    Column(Modifier.widthIn(max = ContentMaxWidth).fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = PewcepsSpacing.l),
        ) {
            item(key = "summary_header") {
                SectionHeader(title = stringResource(R.string.bmt_import_section_summary), top = PewcepsSpacing.l)
            }
            item(key = "summary_rows") {
                Column(Modifier.fillMaxWidth().padding(horizontal = PewcepsSpacing.l)) {
                    SummaryRow(label = "File", value = state.fileName)
                    Hairline(inset = 0.dp)
                    SummaryRow(label = "Measurements", value = "${state.totalCount} across ${state.dateCount} days")
                    if (state.dateRangeLabel.isNotEmpty()) {
                        Hairline(inset = 0.dp)
                        SummaryRow(label = "Date range", value = state.dateRangeLabel)
                    }
                    if (state.conflictCount > 0) {
                        Hairline(inset = 0.dp)
                        SummaryRow(label = "Already in Pewceps", value = "${state.conflictCount} entries")
                    }
                    if (state.unmappedRowCount > 0 || state.invalidRowCount > 0) {
                        val skippedParts = buildList {
                            if (state.unmappedRowCount > 0) add("${state.unmappedRowCount} unmapped")
                            if (state.invalidRowCount > 0) add("${state.invalidRowCount} invalid")
                        }.joinToString(", ")
                        Hairline(inset = 0.dp)
                        SummaryRow(label = "Skipped in file", value = skippedParts)
                    }
                }
            }

            if (state.conflictCount > 0 || state.profileSummary != null) {
                item(key = "options_header") {
                    SectionHeader(title = stringResource(R.string.bmt_import_section_options))
                }
                if (state.conflictCount > 0) {
                    item(key = "overwrite_option") {
                        ImportSwitchRow(
                            title = stringResource(R.string.bmt_import_overwrite_title),
                            note = "${state.conflictCount} entries match dates you already saved.",
                            checked = state.overwriteExisting,
                            enabled = !state.isImporting,
                            onCheckedChange = onOverwriteChanged,
                        )
                    }
                }
                if (state.profileSummary != null) {
                    item(key = "profile_option") {
                        if (state.conflictCount > 0) Hairline()
                        ImportSwitchRow(
                            title = stringResource(R.string.bmt_import_profile_title),
                            note = state.profileSummary,
                            checked = state.fillMissingProfile,
                            enabled = !state.isImporting,
                            onCheckedChange = onFillProfileChanged,
                        )
                    }
                }
            }

            item(key = "sites_header") {
                SectionHeader(title = stringResource(R.string.bmt_import_section_sites))
            }
            itemsIndexed(state.siteCounts, key = { _, item -> item.site.key }) { index, row ->
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = row.label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${row.count}",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (index < state.siteCounts.lastIndex) Hairline()
                }
            }

            if (state.unmappedNames.isNotEmpty()) {
                item(key = "unmapped_note") {
                    Text(
                        text = "Unsupported sites ignored: ${state.unmappedNames.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.m),
                    )
                }
            }
        }

        Hairline(inset = 0.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.m),
            verticalArrangement = Arrangement.spacedBy(PewcepsSpacing.s),
        ) {
            val colors = MaterialTheme.colorScheme
            Button(
                onClick = onConfirmImport,
                enabled = canImport,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary,
                    disabledContainerColor = colors.surfaceContainerHigh,
                    disabledContentColor = LocalPewcepsColors.current.textDisabled,
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelLarge)
            }
            if (!state.isImporting) {
                SecondaryButton(
                    text = stringResource(R.string.bmt_import_choose_another),
                    onClick = onPickFile,
                )
            }
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = PewcepsSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = PewcepsSpacing.m),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ImportSwitchRow(
    title: String,
    note: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = PewcepsSpacing.m)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun DoneBody(state: BmtImportUiState.Done, onDone: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .widthIn(max = ContentMaxWidth)
            .fillMaxSize()
            .padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.xl),
    ) {
        Icon(
            painter = painterResource(PewcepsIcons.Check),
            contentDescription = null,
            tint = LocalPewcepsColors.current.success,
            modifier = Modifier.size(28.dp),
        )
        Spacer(Modifier.height(PewcepsSpacing.m))
        Text(
            text = stringResource(R.string.bmt_import_done_title),
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(PewcepsSpacing.s))
        val summaryLines = buildList {
            add(
                if (state.importedCount == 1) {
                    "Imported 1 measurement."
                } else {
                    "Imported ${state.importedCount} measurements."
                },
            )
            if (state.skippedExistingCount > 0) {
                add("Kept ${state.skippedExistingCount} existing entries unchanged.")
            }
            if (!state.profileUpdatedSummary.isNullOrBlank()) {
                add("Updated profile: ${state.profileUpdatedSummary}.")
            }
            if (state.unmappedRowCount > 0 || state.invalidRowCount > 0) {
                add("Skipped ${state.unmappedRowCount + state.invalidRowCount} unsupported or invalid rows from the file.")
            }
        }
        summaryLines.forEach { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(PewcepsSpacing.xs))
        }
        Spacer(Modifier.height(PewcepsSpacing.xl))
        PrimaryButton(
            text = stringResource(R.string.bmt_import_done_button),
            onClick = onDone,
        )
    }
}
