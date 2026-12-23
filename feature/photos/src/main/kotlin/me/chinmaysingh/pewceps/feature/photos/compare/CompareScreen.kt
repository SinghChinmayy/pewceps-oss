package me.chinmaysingh.pewceps.feature.photos.compare

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.photos.R
import me.chinmaysingh.pewceps.core.photos.Milestone
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoAppBar
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoContentMaxWidth
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoImage
import me.chinmaysingh.pewceps.feature.photos.ui.PoseSheet
import me.chinmaysingh.pewceps.feature.photos.ui.ValueChip
import me.chinmaysingh.pewceps.feature.photos.ui.layoutOutsideGutters
import me.chinmaysingh.pewceps.feature.photos.ui.nameRes
import me.chinmaysingh.pewceps.feature.photos.ui.photoCount
import me.chinmaysingh.pewceps.feature.photos.ui.rememberPhotoImage
import me.chinmaysingh.pewceps.feature.photos.ui.spokenRes

/** Font scale from which the Before and After tiles stack into one column. */
private const val StackTilesFromFontScale = 1.75f

/**
 * Compare. [onTakePhoto] opens the camera on the shown pose; [onImport] hands the picked Uris (as strings) to
 * Label photos, as Photos home does.
 */
@Composable
fun Compare(
    onBack: () -> Unit,
    onTakePhoto: (Pose) -> Unit,
    onImport: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CompareViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHost = remember { SnackbarHostState() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) onImport(uris.map { it.toString() })
    }
    CompareScreen(
        state = state,
        snackbarHost = snackbarHost,
        onBack = onBack,
        onSetPose = viewModel::setPose,
        onSetMode = viewModel::setMode,
        onMilestone = viewModel::selectMilestone,
        onPick = viewModel::pick,
        onTakePhoto = { onTakePhoto(state.pose) },
        onImport = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        modifier = modifier,
    )
}

@Composable
internal fun CompareScreen(
    state: CompareUiState,
    snackbarHost: SnackbarHostState,
    onBack: () -> Unit,
    onSetPose: (Pose) -> Unit,
    onSetMode: (CompareMode) -> Unit,
    onMilestone: (Milestone) -> Unit,
    onPick: (CompareSide, String) -> Unit,
    onTakePhoto: () -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var showPose by rememberSaveable { mutableStateOf(false) }
    // The side whose picker is open ("before" or "after"), or null.
    var picking by rememberSaveable { mutableStateOf<String?>(null) }

    Box(modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize()) {
            PhotoAppBar(title = stringResource(R.string.compare_title), onBack = onBack) {
                PoseChip(state.pose, onClick = { showPose = true }, modifier = Modifier.padding(end = 12.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.widthIn(max = PhotoContentMaxWidth).fillMaxSize()) {
                    when (val body = state.body) {
                        CompareBody.Loading -> Box(
                            Modifier.padding(horizontal = 16.dp).fillMaxWidth().aspectRatio(CompareImageAspect)
                                .clip(MaterialTheme.shapes.medium).background(colors.surfaceContainerHigh),
                        )
                        is CompareBody.NeedMore -> NeedMore(state.pose, body.count, onTakePhoto, onImport)
                        is CompareBody.Ready -> ReadyContent(
                            mode = state.mode,
                            body = body,
                            snackbarHost = snackbarHost,
                            onSetMode = onSetMode,
                            onMilestone = onMilestone,
                            onOpenPicker = { picking = if (it == CompareSide.Before) "before" else "after" },
                        )
                    }
                }
            }
        }
        SnackbarHost(snackbarHost, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp))
    }

    if (showPose) {
        PoseSheet(
            selected = state.pose,
            onSelect = onSetPose,
            onDismiss = { showPose = false },
            subtitle = { pose -> (state.poseCounts[pose] ?: 0).takeIf { it < 2 }?.let(::photoCount) },
        )
    }
    val body = state.body
    val side = when (picking) {
        "before" -> CompareSide.Before
        "after" -> CompareSide.After
        else -> null
    }
    if (side != null && body is CompareBody.Ready) {
        val current = if (side == CompareSide.Before) body.before else body.after
        val other = if (side == CompareSide.Before) body.after else body.before
        ComparePickerSheet(
            side = side,
            days = body.days,
            currentId = current.id,
            otherId = other.id,
            onPick = {
                onPick(side, it)
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
}

/** The pose chip in the app bar (the camera's chip): name and a down caret, opens the Pose sheet. */
@Composable
private fun PoseChip(pose: Pose, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(R.string.compare_pose_chip_description, stringResource(pose.spokenRes))
    Box(modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .height(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.surfaceContainerHigh)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(start = 16.dp, end = 12.dp)
                .semantics { contentDescription = description },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(pose.nameRes), style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
            Icon(
                painterResource(PewcepsIcons.ChevronRight),
                contentDescription = null,
                modifier = Modifier.padding(start = 4.dp).size(16.dp).rotate(90f),
                tint = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NeedMore(pose: Pose, count: Int, onTakePhoto: () -> Unit, onImport: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val name = stringResource(pose.nameRes)
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Icon(painterResource(PewcepsIcons.Compare), contentDescription = null, modifier = Modifier.size(24.dp), tint = colors.onSurfaceVariant)
        Text(stringResource(R.string.compare_empty_title), style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
        Text(
            stringResource(if (count == 1) R.string.compare_empty_one else R.string.compare_empty_none, name),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onTakePhoto, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.compare_take_photo)) }
            OutlinedButton(onClick = onImport, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.compare_import)) }
        }
    }
}

@Composable
private fun ReadyContent(
    mode: CompareMode,
    body: CompareBody.Ready,
    snackbarHost: SnackbarHostState,
    onSetMode: (CompareMode) -> Unit,
    onMilestone: (Milestone) -> Unit,
    onOpenPicker: (CompareSide) -> Unit,
) {
    // Decode once per photo at the screen's long side; the same bitmaps serve both modes and every drag.
    val screen = LocalContext.current.resources.displayMetrics
    val side = maxOf(screen.widthPixels, screen.heightPixels)
    val before = rememberPhotoImage(body.before.file, side)
    val after = rememberPhotoImage(body.after.file, side)
    val missing = before is PhotoImage.Missing || after is PhotoImage.Missing
    val missingText = stringResource(R.string.compare_missing_photo)
    LaunchedEffect(missing, body.before.id, body.after.id) {
        if (missing) {
            snackbarHost.currentSnackbarData?.dismiss()
            snackbarHost.showSnackbar(missingText)
        }
    }
    val fraction = rememberSaveable(saver = androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.MutableFloatState, Float>(
        save = { it.floatValue },
        restore = { mutableFloatStateOf(it) },
    )) { mutableFloatStateOf(0.5f) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (mode) {
            CompareMode.Slide -> SlideCompare(
                before = before,
                after = after,
                beforePill = body.before.pillDate,
                afterPill = body.after.pillDate,
                beforeSpoken = stringResource(R.string.compare_pill_before_spoken, body.before.tileDate),
                afterSpoken = stringResource(R.string.compare_pill_after_spoken, body.after.tileDate),
                daysApart = body.daysApart,
                fraction = fraction,
            )
            CompareMode.SideBySide -> {
                SideBySideCompare(before, after)
                SideBySideDates(body.before.tileDate, body.after.tileDate, body.daysApart)
            }
        }
        ModeSwitch(mode, onSetMode)
        MilestoneRow(body.chips, onMilestone)
        Tiles(body, onOpenPicker)
    }
}

/** Slide | Side by side: a 40 dp track with 48 dp hit targets, the selected side on `primaryContainer`. */
@Composable
private fun ModeSwitch(mode: CompareMode, onSetMode: (CompareMode) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val groupName = stringResource(R.string.compare_mode_group)
    Box(
        Modifier.fillMaxWidth().height(48.dp).semantics { contentDescription = groupName },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxWidth().height(40.dp).clip(CircleShape).background(colors.surfaceContainerHigh))
        Row(Modifier.fillMaxSize().padding(horizontal = 3.dp).selectableGroup()) {
            listOf(CompareMode.Slide to R.string.compare_mode_slide, CompareMode.SideBySide to R.string.compare_mode_side_by_side)
                .forEach { (option, label) ->
                    val selected = option == mode
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .selectable(selected = selected, role = Role.RadioButton, onClick = { onSetMode(option) })
                            .padding(vertical = 5.dp)
                            .clip(CircleShape)
                            .background(if (selected) colors.primaryContainer else androidx.compose.ui.graphics.Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            stringResource(label),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                        )
                    }
                }
        }
    }
}

@Composable
private fun MilestoneRow(chips: List<MilestoneChip>, onMilestone: (Milestone) -> Unit) {
    val groupName = stringResource(R.string.compare_milestone_group)
    LazyRow(
        modifier = Modifier.layoutOutsideGutters().fillMaxWidth().height(48.dp).selectableGroup().semantics { contentDescription = groupName },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(chips, key = { it.milestone }) { chip ->
            val label = stringResource(chip.milestone.labelRes)
            val unavailable = stringResource(R.string.compare_milestone_unavailable, label)
            ValueChip(
                label = label,
                selected = chip.selected,
                enabled = chip.enabled,
                onClick = { onMilestone(chip.milestone) },
                modifier = if (chip.enabled) Modifier else Modifier.semantics { contentDescription = unavailable },
            )
        }
    }
}

private val Milestone.labelRes: Int
    get() = when (this) {
        Milestone.First -> R.string.compare_milestone_first
        Milestone.OneYear -> R.string.compare_milestone_one_year
        Milestone.SixMonths -> R.string.compare_milestone_six_months
        Milestone.Days90 -> R.string.compare_milestone_days_90
        Milestone.Days60 -> R.string.compare_milestone_days_60
        Milestone.Days30 -> R.string.compare_milestone_days_30
    }

@Composable
private fun Tiles(body: CompareBody.Ready, onOpen: (CompareSide) -> Unit) {
    val stacked = LocalDensity.current.fontScale >= StackTilesFromFontScale
    if (stacked) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SideTile(CompareSide.Before, body.before.tileDate, { onOpen(CompareSide.Before) }, Modifier.fillMaxWidth())
            SideTile(CompareSide.After, body.after.tileDate, { onOpen(CompareSide.After) }, Modifier.fillMaxWidth())
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SideTile(CompareSide.Before, body.before.tileDate, { onOpen(CompareSide.Before) }, Modifier.weight(1f))
            SideTile(CompareSide.After, body.after.tileDate, { onOpen(CompareSide.After) }, Modifier.weight(1f))
        }
    }
}

/** A 56 dp tile: "Before" over the date. Opens the picker for that side. */
@Composable
private fun SideTile(side: CompareSide, date: String, onClick: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val name = stringResource(if (side == CompareSide.Before) R.string.compare_before else R.string.compare_after)
    val description = stringResource(R.string.compare_tile_description, name, date)
    Column(
        modifier
            .heightIn(min = 56.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(colors.surface)
            .border(1.dp, colors.outlineVariant, MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
        verticalArrangement = Arrangement.Center,
    ) {
        Text(name, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Text(date, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
    }
}
