package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Image
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.photos.R
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.component.sheetScrim
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

internal val PhotoContentMaxWidth = 600.dp
internal val ThumbSizeTarget = 256

/** 56 dp pushed-screen bar: back, left-aligned title, optional trailing actions. */
@Composable
internal fun PhotoAppBar(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().background(colors.background).statusBarsPadding()
            .heightIn(min = 56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp).semantics { contentDescription = "Back" }) {
            Icon(painterResource(PewcepsIcons.ArrowBack), contentDescription = null, tint = colors.onSurface)
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = colors.onSurface,
            modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
        )
        actions()
    }
}

/** Missing or still-loading image: a flat block, with an icon only when the file is missing. */
@Composable
internal fun PhotoPlaceholder(missing: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        if (missing) {
            Icon(
                painterResource(PhotoIcons.ImageNotSupported),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A small opaque pill: icon (optional) and text on `surfaceContainerHigh`. */
@Composable
private fun Pill(text: String, icon: Int?, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.height(20.dp).clip(RoundedCornerShape(10.dp)).background(colors.surfaceContainerHigh).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (icon != null) Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.onSurface)
        Text(text, style = MaterialTheme.typography.labelSmall, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * One square thumbnail. [selection] is null on the home grid while it is not selecting (a tap opens the photo); on the
 * label screen, and on the home grid while selecting, it is the selected ids, read here so selecting one photo redraws one tile. [showPoseName] adds the pose pill on labelled photos.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PhotoThumb(
    tile: PhotoTile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selection: State<Set<String>>? = null,
    showPoseName: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onSelectUpToHere: (() -> Unit)? = null,
    stackCount: Int? = null,
    /** The photos this tile stands for: a stack counts as selected only when all of them are. */
    tileIds: List<String> = listOf(tile.id),
    /** Home grid, not selecting: long-press and a custom action "Select" start selection. */
    onSelect: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.extraSmall
    val isSelected by remember(tileIds, selection) { derivedStateOf { selection?.value?.let { ids -> tileIds.all { it in ids } } == true } }
    val image = rememberPhotoImage(tile.file, ThumbSizeTarget)
    val poseSpoken = tile.pose?.let { stringResource(it.spokenRes) } ?: "Unlabelled"
    val description = when {
        stackCount != null -> stringResource(R.string.stack_tile_description, poseSpoken, stackCount, tile.dateText)
        image is PhotoImage.Missing -> "Photo file missing, ${tile.dateText}"
        else -> "$poseSpoken, ${tile.dateText}"
    }
    val actionLabel = when {
        selection != null -> null
        stackCount != null -> stringResource(R.string.stack_tile_action)
        else -> "Open photo"
    }
    val selectLabel = stringResource(R.string.select_action)
    Box(
        modifier
            .clip(shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onClickLabel = actionLabel,
                onLongClickLabel = if (onSelect != null) selectLabel else null,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = if (selection == null) Role.Button else Role.Checkbox
                if (selection != null) {
                    selected = isSelected
                    stateDescription = if (isSelected) "selected" else "not selected"
                    if (onSelectUpToHere != null) {
                        customActions = listOf(CustomAccessibilityAction("Select up to here") { onSelectUpToHere(); true })
                    }
                } else if (onSelect != null) {
                    customActions = listOf(CustomAccessibilityAction(selectLabel) { onSelect(); true })
                }
            },
    ) {
        when (image) {
            is PhotoImage.Ready -> Image(
                bitmap = image.bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            PhotoImage.Loading -> PhotoPlaceholder(missing = false, modifier = Modifier.fillMaxSize())
            PhotoImage.Missing -> PhotoPlaceholder(missing = true, modifier = Modifier.fillMaxSize())
        }
        val pose = tile.pose
        if (pose == null) {
            Pill("No pose", PhotoIcons.LabelOff, Modifier.align(Alignment.BottomStart).padding(4.dp))
        } else if (showPoseName) {
            Pill(stringResource(pose.nameRes), null, Modifier.align(Alignment.BottomStart).padding(4.dp))
        }
        // The one badge a stack tile carries: how many photos it holds.
        if (stackCount != null) Pill(stackCount.toString(), null, Modifier.align(Alignment.TopEnd).padding(4.dp))
        if (isSelected) {
            Box(Modifier.fillMaxSize().border(3.dp, colors.primary, shape))
            Icon(
                painterResource(PhotoIcons.CheckCircleFill),
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.align(Alignment.TopStart).padding(4.dp).size(20.dp),
            )
        }
    }
}

/** A 40 dp value chip (design system 4.15): `primaryContainer` when selected, `surfaceContainerHigh` otherwise. */
@Composable
internal fun ValueChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        modifier = modifier.height(40.dp),
        shape = MaterialTheme.shapes.small,
        border = null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = colors.surfaceContainerHigh,
            labelColor = colors.onSurface,
            selectedContainerColor = colors.primaryContainer,
            selectedLabelColor = colors.onPrimaryContainer,
            disabledContainerColor = colors.surfaceContainerHigh,
            disabledLabelColor = me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors.current.textDisabled,
        ),
    )
}

/** Day header inside a grid: label and count, 40 dp, a heading. */
@Composable
internal fun DateHeader(label: String, count: String?, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().padding(top = 24.dp, bottom = 8.dp).heightIn(min = 40.dp)
            .semantics(mergeDescendants = true) {
                heading()
                contentDescription = if (count == null) label else "$label, $count"
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, modifier = Modifier.weight(1f))
        if (count != null) Text(count, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

/** One flat 56 dp sheet row. */
@Composable
internal fun SheetRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    subtitle: String? = null,
    trailing: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().combinedClickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (icon != null) Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        trailing()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PhotoSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large.copy(bottomStart = androidx.compose.foundation.shape.CornerSize(0.dp), bottomEnd = androidx.compose.foundation.shape.CornerSize(0.dp)),
        scrimColor = sheetScrim(),
    ) {
        Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 16.dp)) { content() }
    }
}

/** Single-choice list of the ten poses. A tap picks and closes. [subtitle] adds an optional second line per pose. */
@Composable
internal fun PoseSheet(
    selected: Pose?,
    onSelect: (Pose) -> Unit,
    onDismiss: () -> Unit,
    subtitle: ((Pose) -> String?)? = null,
) {
    PhotoSheet(onDismiss) {
        Text(
            "Pose",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
        )
        Column(Modifier.selectableGroup()) {
            Pose.entries.forEachIndexed { index, pose ->
                if (index > 0) Hairline()
                SheetRow(
                    title = stringResource(pose.nameRes),
                    subtitle = subtitle?.invoke(pose),
                    onClick = {
                        onSelect(pose)
                        onDismiss()
                    },
                    modifier = Modifier.semantics { role = Role.RadioButton; this.selected = pose == selected },
                    trailing = { RadioButton(selected = pose == selected, onClick = null) },
                )
            }
        }
    }
}

/** The Material date picker dialog: UTC midnight in, UTC midnight out; future days are off. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PhotoDatePickerDialog(selected: LocalDate, onPick: (LocalDate) -> Unit, onCancel: () -> Unit) {
    val today = remember { LocalDate.now() }
    fun LocalDate.toPickerMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun Long.toPickerDate() = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
    val state = rememberDatePickerState(
        initialSelectedDateMillis = selected.coerceAtMost(today).toPickerMillis(),
        yearRange = 2000..today.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = !utcTimeMillis.toPickerDate().isAfter(today)

            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onCancel,
        confirmButton = {
            TextButton(onClick = { state.selectedDateMillis?.let { onPick(it.toPickerDate()) } ?: onCancel() }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    ) {
        DatePicker(state = state, showModeToggle = false)
    }
}

private fun LocalDate.coerceAtMost(max: LocalDate): LocalDate = if (isAfter(max)) max else this
