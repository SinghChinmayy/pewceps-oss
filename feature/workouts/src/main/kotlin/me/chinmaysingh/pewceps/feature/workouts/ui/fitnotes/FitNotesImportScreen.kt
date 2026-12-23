package me.chinmaysingh.pewceps.feature.workouts.ui.fitnotes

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
import androidx.compose.foundation.lazy.LazyListState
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
import me.chinmaysingh.pewceps.feature.workouts.R

private val ContentMaxWidth = 600.dp

private val FITNOTES_MIME_TYPES = arrayOf(
    "application/octet-stream",
    "application/x-sqlite3",
    "application/vnd.sqlite3",
    "*/*",
)

@Composable
fun FitNotesImportScreenRoot(
    initialUri: String? = null,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FitNotesImportViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.loadUri(uri.toString())
    }

    LaunchedEffect(initialUri) {
        viewModel.loadInitialUri(initialUri)
    }

    FitNotesImportScreen(
        state = state,
        onBack = onBack,
        onPickFile = { picker.launch(FITNOTES_MIME_TYPES) },
        onSkipExistingChanged = viewModel::setSkipExistingDates,
        onConfirmImport = viewModel::confirmImport,
        modifier = modifier,
    )
}

@Composable
internal fun FitNotesImportScreen(
    state: FitNotesImportUiState,
    onBack: () -> Unit,
    onPickFile: () -> Unit,
    onSkipExistingChanged: (Boolean) -> Unit,
    onConfirmImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.canScrollBackward } }
    val colors = MaterialTheme.colorScheme

    Column(modifier.fillMaxSize().background(colors.background)) {
        PushedTopBar(
            title = stringResource(R.string.fitnotes_import_title),
            onBack = onBack,
            scrolled = scrolled,
        )
        Box(
            modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            when (state) {
                FitNotesImportUiState.PickFile -> PickFileBody(onPickFile)
                FitNotesImportUiState.Parsing -> LoadingBody(stringResource(R.string.fitnotes_import_parsing))
                is FitNotesImportUiState.Error -> ErrorBody(state, onPickFile)
                is FitNotesImportUiState.Preview -> PreviewBody(
                    state = state,
                    listState = listState,
                    onPickFile = onPickFile,
                    onSkipExistingChanged = onSkipExistingChanged,
                    onConfirmImport = onConfirmImport,
                )
                is FitNotesImportUiState.Done -> DoneBody(state, onDone = onBack)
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
            icon = PewcepsIcons.AppFitNotes,
            whiteBackdrop = false,
            size = 44.dp,
        )
        Spacer(Modifier.height(PewcepsSpacing.m))
        Text(
            text = stringResource(R.string.fitnotes_import_intro_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(PewcepsSpacing.s))
        Text(
            text = stringResource(R.string.fitnotes_import_intro_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(PewcepsSpacing.xl))
        PrimaryButton(
            text = stringResource(R.string.fitnotes_import_choose_file),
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
private fun ErrorBody(state: FitNotesImportUiState.Error, onPickFile: () -> Unit) {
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
            text = stringResource(R.string.fitnotes_import_retry_button),
            onClick = onPickFile,
        )
    }
}

@Composable
private fun PreviewBody(
    state: FitNotesImportUiState.Preview,
    listState: LazyListState,
    onPickFile: () -> Unit,
    onSkipExistingChanged: (Boolean) -> Unit,
    onConfirmImport: () -> Unit,
) {
    val context = LocalContext.current
    val canImport = !state.isImporting && state.importableWorkouts > 0
    val actionLabel = when {
        state.isImporting -> "Importing ${state.importedProgress} / ${state.importableWorkouts}…"
        state.importableWorkouts > 0 -> context.resources.getQuantityString(
            R.plurals.fitnotes_import_action_count,
            state.importableWorkouts,
            state.importableWorkouts,
        )
        else -> stringResource(R.string.fitnotes_import_action_nothing)
    }

    Column(Modifier.widthIn(max = ContentMaxWidth).fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = PewcepsSpacing.l),
        ) {
            item(key = "summary_header") {
                SectionHeader(title = stringResource(R.string.fitnotes_import_section_summary), top = PewcepsSpacing.l)
            }
            item(key = "summary_rows") {
                Column(Modifier.fillMaxWidth().padding(horizontal = PewcepsSpacing.l)) {
                    SummaryRow(label = "File", value = state.fileName)
                    Hairline(inset = 0.dp)
                    SummaryRow(label = "Workouts", value = "${state.totalWorkouts} workouts · ${state.totalSets} sets")
                    if (state.dateRangeLabel.isNotEmpty()) {
                        Hairline(inset = 0.dp)
                        SummaryRow(label = "Date range", value = state.dateRangeLabel)
                    }
                    Hairline(inset = 0.dp)
                    SummaryRow(
                        label = "Exercises",
                        value = "${state.matchedExerciseCount} matched · ${state.customExerciseCount} new custom",
                    )
                    if (state.conflictWorkoutCount > 0) {
                        Hairline(inset = 0.dp)
                        SummaryRow(
                            label = "Already in Pewceps",
                            value = "${state.conflictWorkoutCount} dates",
                        )
                    }
                }
            }

            if (state.conflictWorkoutCount > 0) {
                item(key = "options_header") {
                    SectionHeader(title = stringResource(R.string.fitnotes_import_section_options))
                }
                item(key = "skip_existing_option") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .toggleable(
                                value = state.skipExistingDates,
                                enabled = !state.isImporting,
                                role = Role.Switch,
                                onValueChange = onSkipExistingChanged,
                            )
                            .padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.m),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = PewcepsSpacing.m)) {
                            Text(
                                text = stringResource(R.string.fitnotes_import_skip_existing_title),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${state.conflictWorkoutCount} backup workouts match dates you already logged.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.skipExistingDates,
                            onCheckedChange = null,
                            enabled = !state.isImporting,
                        )
                    }
                }
            }

            item(key = "exercises_header") {
                SectionHeader(title = stringResource(R.string.fitnotes_import_section_exercises))
            }
            itemsIndexed(state.exerciseRows, key = { _, row -> row.id }) { index, row ->
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = PewcepsSpacing.m)) {
                            Text(
                                text = row.sourceName,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = row.targetSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (row.isMatched) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                        }
                        Text(
                            text = "${row.setCount} sets",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (index < state.exerciseRows.lastIndex) Hairline()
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
                    text = stringResource(R.string.fitnotes_import_choose_another),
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
private fun DoneBody(state: FitNotesImportUiState.Done, onDone: () -> Unit) {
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
            text = stringResource(R.string.fitnotes_import_done_title),
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(PewcepsSpacing.s))
        val lines = buildList {
            add("Imported ${state.workoutsImported} workouts (${state.setsImported} sets).")
            if (state.customExercisesCreated > 0) {
                add("Added ${state.customExercisesCreated} custom exercises to your library.")
            }
            if (state.skippedWorkouts > 0) {
                add("Skipped ${state.skippedWorkouts} workouts on dates already in Pewceps.")
            }
        }
        lines.forEach { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(PewcepsSpacing.xs))
        }
        Spacer(Modifier.height(PewcepsSpacing.xl))
        PrimaryButton(
            text = stringResource(R.string.fitnotes_import_done_button),
            onClick = onDone,
        )
    }
}
