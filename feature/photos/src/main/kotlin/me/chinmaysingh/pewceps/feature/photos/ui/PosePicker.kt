package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.photos.R

/** The body area a pose sits in, for the picker sheet's headings. UI only: storage knows Body and Skin. */
internal enum class PoseRegion(@StringRes val titleRes: Int, val poses: List<Pose>) {
    FullBody(R.string.pose_region_full_body, listOf(Pose.FRONT, Pose.BACK, Pose.SIDE_LEFT, Pose.SIDE_RIGHT)),
    Upper(R.string.pose_region_upper, listOf(Pose.SHOULDERS, Pose.BICEPS_LEFT, Pose.BICEPS_RIGHT, Pose.ABS)),
    Lower(R.string.pose_region_lower, listOf(Pose.QUADS, Pose.CALVES)),
    Face(R.string.pose_region_face, listOf(Pose.FACE_FRONT, Pose.FACE_LEFT, Pose.FACE_RIGHT)),
    ;

    companion object {
        /** The regions that hold a pose of [group], all of them for null (All). */
        fun of(group: PoseGroup?): List<PoseRegion> =
            entries.filter { region -> group == null || region.poses.any { it.group == group } }
    }
}

/** All / Body / Skin as one segmented control (design system 4.7). One is always selected. */
@Composable
internal fun GroupSegments(selected: PoseGroup?, onSelect: (PoseGroup?) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val options = listOf<Pair<PoseGroup?, Int>>(
        null to R.string.group_all,
        PoseGroup.BODY to R.string.group_body,
        PoseGroup.SKIN to R.string.group_skin,
    )
    val description = stringResource(R.string.group_filter_description)
    SingleChoiceSegmentedButtonRow(
        modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 4.dp).semantics { contentDescription = description },
    ) {
        options.forEachIndexed { index, (group, label) ->
            SegmentedButton(
                selected = selected == group,
                onClick = { onSelect(group) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                modifier = Modifier.heightIn(min = 48.dp),
                icon = {},
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = colors.primaryContainer,
                    activeContentColor = colors.onPrimaryContainer,
                    activeBorderColor = colors.primaryContainer,
                    inactiveContainerColor = colors.background,
                    inactiveContentColor = colors.onSurface,
                    inactiveBorderColor = colors.outlineVariant,
                ),
                label = { Text(stringResource(label), style = MaterialTheme.typography.labelLarge) },
            )
        }
    }
}

/**
 * Everything that narrows the library: the All / Body / Skin control, then the Pose button next to the Stack toggle.
 * [onOpenPoses] opens the pose sheet.
 */
@Composable
internal fun PhotoFilters(
    state: PhotosUiState,
    onSelectGroup: (PoseGroup?) -> Unit,
    onSelectFilter: (PhotoFilter) -> Unit,
    onOpenPoses: () -> Unit,
    onToggleStack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        GroupSegments(state.group, onSelectGroup)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PoseButton(state.filter, onOpen = onOpenPoses, onClear = { onSelectFilter(PhotoFilter.All) }, modifier = Modifier.weight(1f))
            StackChip(state.stacked, onToggleStack, enabled = !state.selection.active)
        }
    }
}

/**
 * The Pose button. With no pose chosen it reads "Pose"; with one it reads "Pose: Front" in the selected colour, with a
 * clear button after it. Tapping the label opens the sheet.
 */
@Composable
internal fun PoseButton(filter: PhotoFilter, onOpen: () -> Unit, onClear: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val chosen = when (filter) {
        PhotoFilter.All -> null
        PhotoFilter.Unlabelled -> stringResource(R.string.pose_sheet_unlabelled)
        is PhotoFilter.Of -> stringResource(filter.pose.nameRes)
    }
    val label = if (chosen == null) stringResource(R.string.pose_button) else stringResource(R.string.pose_button_selected, chosen)
    val spoken = stringResource(R.string.pose_button_description, chosen ?: stringResource(R.string.pose_button_none))
    Surface(
        modifier = modifier.heightIn(min = 48.dp),
        shape = MaterialTheme.shapes.small,
        color = if (chosen == null) colors.surfaceContainerHigh else colors.primaryContainer,
        contentColor = if (chosen == null) colors.onSurface else colors.onPrimaryContainer,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onOpen, role = Role.Button)
                    .padding(start = 16.dp, end = if (chosen == null) 16.dp else 0.dp)
                    .wrapContentHeight()
                    .semantics { contentDescription = spoken },
            )
            if (chosen != null) {
                val clear = stringResource(R.string.pose_clear_description)
                IconButton(onClick = onClear, modifier = Modifier.size(48.dp).semantics { contentDescription = clear }) {
                    Icon(painterResource(PewcepsIcons.Close), contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/**
 * The grouped pose sheet. Tiles of the poses that fit the [PhotosUiState.group] (Full body, Upper, Lower, Face), each
 * with the newest photo, name, count and latest date. "All poses" and (under All, when there are any) "Unlabelled"
 * sit in the first row. A tap picks and closes. About 660 dp tall under All (less under Body or Skin), so it fits a
 * normal phone; it scrolls when the font is large.
 */
@Composable
internal fun PosePickerSheet(state: PhotosUiState, onSelect: (PhotoFilter) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val summaries = state.poseSummaries.associateBy { it.pose }
    PhotoSheet(onDismiss) {
        Text(
            stringResource(R.string.pose_sheet_title),
            style = MaterialTheme.typography.titleLarge,
            color = colors.onSurface,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics { heading() },
        )
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val allLabel = when (state.group) {
                null -> R.string.pose_sheet_all
                PoseGroup.BODY -> R.string.pose_sheet_all_body
                PoseGroup.SKIN -> R.string.pose_sheet_all_skin
            }
            val total = state.poseSummaries.filter { state.group == null || it.pose.group == state.group }.sumOf { it.count }
            TileRow {
                PoseTile(
                    title = stringResource(allLabel),
                    meta = photoCount(total),
                    selected = state.filter == PhotoFilter.All,
                    onClick = { onSelect(PhotoFilter.All) },
                    modifier = Modifier.weight(1f),
                )
                if (state.group == null && state.unlabelledCount > 0) {
                    PoseTile(
                        title = stringResource(R.string.pose_sheet_unlabelled),
                        meta = photoCount(state.unlabelledCount),
                        selected = state.filter == PhotoFilter.Unlabelled,
                        onClick = { onSelect(PhotoFilter.Unlabelled) },
                        modifier = Modifier.weight(1f),
                        leading = {
                            Icon(painterResource(PhotoIcons.LabelOff), contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                        },
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
            }
            PoseRegion.of(state.group).forEach { region ->
                Text(
                    stringResource(region.titleRes),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp).semantics { heading() },
                )
                region.poses.chunked(2).forEach { pair ->
                    TileRow {
                        pair.forEach { pose ->
                            val summary = summaries[pose]
                            val name = stringResource(pose.nameRes)
                            val count = summary?.count ?: 0
                            PoseTile(
                                title = name,
                                meta = if (summary == null || count == 0) {
                                    stringResource(R.string.pose_tile_none)
                                } else {
                                    stringResource(R.string.pose_tile_meta, count, summary.latestDate.orEmpty())
                                },
                                spoken = when {
                                    count == 0 -> stringResource(R.string.pose_tile_description_none, stringResource(pose.spokenRes))
                                    summary?.latestDate == null -> stringResource(R.string.pose_tile_description_count, stringResource(pose.spokenRes), count)
                                    else -> stringResource(R.string.pose_tile_description, stringResource(pose.spokenRes), count, summary.latestDate)
                                },
                                selected = state.filter == PhotoFilter.Of(pose),
                                onClick = { onSelect(PhotoFilter.Of(pose)) },
                                modifier = Modifier.weight(1f),
                                leading = { PoseThumb(summary) },
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun TileRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

/** One 48 dp tile: leading image or icon (40 dp), title, meta line. Selected is `primaryContainer`. */
@Composable
private fun PoseTile(
    title: String,
    meta: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    spoken: String = "$title, $meta",
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).semantics(mergeDescendants = true) {
            role = Role.RadioButton
            this.selected = selected
            contentDescription = spoken
        },
        shape = MaterialTheme.shapes.small,
        color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { leading() }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The newest photo of a pose, or a flat placeholder while none exists. */
@Composable
private fun PoseThumb(summary: PoseSummary?) {
    val shape = MaterialTheme.shapes.extraSmall
    val file = summary?.latestFile
    if (file == null) {
        PhotoPlaceholder(missing = false, modifier = Modifier.size(40.dp).clip(shape))
        return
    }
    when (val image = rememberPhotoImage(file, ThumbSizeTarget)) {
        is PhotoImage.Ready -> Image(
            bitmap = image.bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(40.dp).clip(shape),
        )
        PhotoImage.Loading -> PhotoPlaceholder(missing = false, modifier = Modifier.size(40.dp).clip(shape))
        PhotoImage.Missing -> PhotoPlaceholder(missing = true, modifier = Modifier.size(40.dp).clip(shape))
    }
}
