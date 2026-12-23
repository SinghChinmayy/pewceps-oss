package me.chinmaysingh.pewceps.feature.photos.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors
import me.chinmaysingh.pewceps.feature.photos.R
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.photos.ui.nameRes

/**
 * The pose rail (design m3b 1b): the visit's poses (ten body poses, or the three face poses in skin mode) in a row under the top bar, one tap to switch, a check on the poses already
 * shot this visit, and the Next pose toggle pinned at the end. Always the same 48 dp, so the preview never moves.
 */
@Composable
internal fun PoseRail(
    poses: List<Pose>,
    selected: Pose,
    shot: Set<Pose>,
    enabled: Boolean,
    autoAdvance: Boolean,
    onSelect: (Pose) -> Unit,
    onAutoAdvance: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    // Keep the selected chip fully visible, one chip of context before it, no animation. A chip already in view stays put.
    LaunchedEffect(selected, poses) { listState.scrollIntoView(poses.indexOf(selected).coerceAtLeast(0)) }
    Row(
        modifier.fillMaxWidth().height(48.dp).background(colors.background),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(
            modifier = Modifier.weight(1f).selectableGroup().semantics { contentDescription = "Pose" },
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(poses, key = { it.key }) { pose ->
                RailChip(
                    label = stringResource(pose.nameRes),
                    selected = pose == selected,
                    checked = pose in shot,
                    enabled = enabled,
                    onClick = { onSelect(pose) },
                )
            }
        }
        val nextDescription = stringResource(R.string.rail_next_pose_description)
        RailChip(
            label = stringResource(R.string.rail_next_pose),
            selected = autoAdvance,
            checked = autoAdvance,
            enabled = true,
            onClick = { onAutoAdvance(!autoAdvance) },
            semanticsRole = Role.Switch,
            description = nextDescription,
            modifier = Modifier.padding(end = 16.dp),
        )
    }
}

/**
 * Makes item [index] fully visible with the item before it still showing as context, without animation. An item that is
 * already fully visible does not move the list.
 */
internal suspend fun LazyListState.scrollIntoView(index: Int) {
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index }
    val inView = item != null && item.offset >= info.viewportStartOffset && item.offset + item.size <= info.viewportEndOffset
    if (!inView) scrollToItem((index - 1).coerceAtLeast(0))
}

/**
 * A 40 dp chip (48 dp hit), `primaryContainer` when [selected] and `surfaceContainerHigh` otherwise, with a 16 dp check
 * before the label when [checked].
 */
@Composable
private fun RailChip(
    label: String,
    selected: Boolean,
    checked: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    semanticsRole: Role = Role.RadioButton,
    description: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val spoken = description ?: if (checked) stringResource(R.string.rail_chip_shot, label) else label
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = { Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
        leadingIcon = if (checked) {
            {
                Icon(
                    painterResource(PewcepsIcons.Check),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                )
            }
        } else {
            null
        },
        modifier = modifier.height(40.dp).semantics {
            role = semanticsRole
            contentDescription = spoken
        },
        shape = MaterialTheme.shapes.small,
        border = null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = colors.surfaceContainerHigh,
            labelColor = colors.onSurface,
            selectedContainerColor = colors.primaryContainer,
            selectedLabelColor = colors.onPrimaryContainer,
            disabledContainerColor = colors.surfaceContainerHigh,
            disabledLabelColor = LocalPewcepsColors.current.textDisabled,
            disabledSelectedContainerColor = colors.primaryContainer,
        ),
    )
}
