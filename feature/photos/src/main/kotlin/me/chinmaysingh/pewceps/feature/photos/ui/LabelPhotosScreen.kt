package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.feature.photos.R
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.ui.component.Hairline

/** Label photos: pick the photos that share a pose, tap the pose, repeat. Back and Done both leave and keep everything. */
@Composable
fun LabelPhotos(
    onDone: () -> Unit,
    onImportFailed: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LabelPhotosViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val selected = viewModel.selected.collectAsStateWithLifecycle()
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showDate by rememberSaveable { mutableStateOf(false) }
    var showDelete by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val (text, undoable) = when (event) {
                is LabelEvent.Labelled -> "Labelled ${event.count} as ${context.getString(event.pose.nameRes)}" to true
                is LabelEvent.DateSet ->
                    "Date set to ${event.dateText} for ${if (event.count == 1) "1 photo" else "${event.count} photos"}" to true
                LabelEvent.SaveFailed -> "Couldn't save the change. Try again." to false
                is LabelEvent.Deleted ->
                    context.resources.getQuantityString(R.plurals.label_deleted, event.count, event.count) to false
                LabelEvent.DeleteFailed -> context.getString(R.string.label_delete_failed) to false
                LabelEvent.AllDeleted -> {
                    onDone()
                    return@collect
                }
                LabelEvent.AllImportsFailed -> {
                    onImportFailed()
                    return@collect
                }
            }
            scope.launch {
                snackbarHost.currentSnackbarData?.dismiss()
                val timeout = launch {
                    delay(6_000)
                    snackbarHost.currentSnackbarData?.dismiss()
                }
                val result = snackbarHost.showSnackbar(
                    message = text,
                    actionLabel = if (undoable) "Undo" else null,
                    duration = SnackbarDuration.Indefinite,
                )
                timeout.cancel()
                if (result == SnackbarResult.ActionPerformed) viewModel.undo()
            }
        }
    }

    LabelPhotosScreen(
        state = state,
        selected = selected,
        selectionLabel = viewModel.selectionLabel(selected.value),
        snackbarHost = snackbarHost,
        onDone = onDone,
        onToggle = viewModel::toggle,
        onRange = viewModel::selectRangeTo,
        onSelectAll = viewModel::selectAll,
        onChangeDate = { showDate = true },
        onDelete = { showDelete = true },
        onLabel = viewModel::label,
        modifier = modifier,
    )

    if (showDelete && selected.value.isNotEmpty()) {
        DeletePhotosDialog(
            count = selected.value.size,
            onConfirm = {
                showDelete = false
                viewModel.deleteSelected()
            },
            onDismiss = { showDelete = false },
        )
    }

    if (showDate) {
        PhotoDatePickerDialog(
            selected = viewModel.pickerDate(),
            onPick = {
                showDate = false
                viewModel.changeDate(it)
            },
            onCancel = { showDate = false },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LabelPhotosScreen(
    state: LabelUiState,
    selected: androidx.compose.runtime.State<Set<String>>,
    selectionLabel: String,
    snackbarHost: SnackbarHostState,
    onDone: () -> Unit,
    onToggle: (String) -> Unit,
    onRange: (String) -> Unit,
    onSelectAll: () -> Unit,
    onChangeDate: () -> Unit,
    onDelete: () -> Unit,
    onLabel: (Pose) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val count = selected.value.size
    Box(modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize()) {
            PhotoAppBar(title = "Label photos", onBack = onDone) {
                TextButton(onClick = onDone, modifier = Modifier.heightIn(min = 48.dp)) { Text("Done") }
            }
            Column(Modifier.weight(1f).fillMaxWidth().align(Alignment.CenterHorizontally), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.widthIn(max = PhotoContentMaxWidth).fillMaxSize()) {
                    Column(Modifier.padding(horizontal = 16.dp).semantics(mergeDescendants = true) { contentDescription = state.progressLabel }) {
                        Text(state.progressLabel, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                        LinearProgressIndicator(
                            progress = { state.progress },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            color = colors.primary,
                            trackColor = colors.surfaceContainerHigh,
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                    }
                    state.failedText?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            selectionLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        TextButton(onClick = onSelectAll, modifier = Modifier.heightIn(min = 48.dp), contentPadding = HeaderButtonPadding) {
                            Text(if (state.allSelected) "Clear" else "Select all")
                        }
                        TextButton(
                            onClick = onChangeDate,
                            enabled = count > 0,
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = HeaderButtonPadding,
                        ) {
                            Text("Change date")
                        }
                        TextButton(
                            onClick = onDelete,
                            enabled = count > 0,
                            modifier = Modifier.heightIn(min = 48.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                            contentPadding = HeaderButtonPadding,
                        ) {
                            Text(stringResource(R.string.label_delete_action))
                        }
                    }
                    val span: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 104.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        state.days.forEach { day ->
                            item(key = "day-${day.key}", span = span, contentType = "header") { DateHeader(day.label, null) }
                            items(day.tiles, key = { it.id }, contentType = { "thumb" }) { tile ->
                                PhotoThumb(
                                    tile = tile,
                                    selection = selected,
                                    showPoseName = true,
                                    onClick = { onToggle(tile.id) },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onRange(tile.id)
                                    },
                                    onSelectUpToHere = { onRange(tile.id) },
                                    modifier = Modifier.aspectSquare(),
                                )
                            }
                        }
                    }
                }
            }
            LabelPanel(count = count, onLabel = onLabel)
        }
        SnackbarHost(
            snackbarHost,
            Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp).padding(bottom = panelHeightHint),
        )
    }
}

/** Tighter than the default 12 dp so four items fit the selection row on a 360 dp phone. */
private val HeaderButtonPadding = PaddingValues(horizontal = 8.dp)

/** Rough room for the label panel so the snackbar sits above it. */
private val panelHeightHint = 220.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LabelPanel(count: Int, onLabel: (Pose) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.45f).dp
    Column(Modifier.fillMaxWidth().background(colors.surfaceContainer)) {
        Hairline(inset = 0.dp)
        Column(
            Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(16.dp)
                .semantics { contentDescription = "Pose for selected photos" },
        ) {
            Text(
                if (count == 0) "Select photos to label them" else "Label $count selected as",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            FlowRow(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Pose.entries.forEach { pose ->
                    val name = stringResource(pose.nameRes)
                    ValueChip(
                        label = name,
                        selected = false,
                        enabled = count > 0,
                        onClick = { onLabel(pose) },
                        modifier = Modifier.semantics {
                            contentDescription = "Label as $name"
                            if (count == 0) stateDescription = "Select photos first"
                        },
                    )
                }
            }
        }
    }
}
