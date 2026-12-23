package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.photos.R

/** Photos per line in the stack sheet, the same three across as the home grid at 360 dp. */
private const val SheetColumns = 3

/**
 * The view-mode toggle, drawn unlike a pose chip: outlined with a layers icon while off, `primaryContainer` while on.
 * Announced as "Stack same pose and day, on".
 */
@Composable
internal fun StackChip(stacked: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(R.string.stack_toggle_description)
    val state = stringResource(if (stacked) R.string.stack_state_on else R.string.stack_state_off)
    FilterChip(
        selected = stacked,
        onClick = onClick,
        enabled = enabled,
        label = {
            Text(
                stringResource(R.string.stack_chip_label),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.clearAndSetSemantics { contentDescription = description },
            )
        },
        modifier = modifier.height(40.dp).semantics {
            stateDescription = state
            role = Role.Switch
        },
        leadingIcon = {
            Icon(
                painterResource(PewcepsIcons.Layers),
                contentDescription = null,
                modifier = Modifier.size(FilterChipDefaults.IconSize),
            )
        },
        shape = MaterialTheme.shapes.small,
        border = FilterChipDefaults.filterChipBorder(
            enabled = enabled,
            selected = stacked,
            borderColor = colors.outline,
            selectedBorderColor = Color.Transparent,
        ),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            iconColor = colors.onSurfaceVariant,
            selectedLeadingIconColor = colors.onPrimaryContainer,
            labelColor = colors.onSurface,
            selectedContainerColor = colors.primaryContainer,
            selectedLabelColor = colors.onPrimaryContainer,
        ),
    )
}

/**
 * The photos of one stack in a content-height sheet: "Front · Thu 24 Sep", "3 photos", then the same flat grid.
 * A tap on a photo opens it, as on the home grid.
 */
@Composable
internal fun StackSheet(stack: StackItem, onOpenPhoto: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    PhotoSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                stringResource(R.string.stack_sheet_title, stringResource(stack.pose.nameRes), stack.cover.dateText),
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Text(photoCount(stack.count), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            stack.tiles.chunked(SheetColumns).forEach { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    line.forEach { tile ->
                        PhotoThumb(tile = tile, onClick = { onOpenPhoto(tile.id) }, modifier = Modifier.weight(1f).aspectSquare())
                    }
                    // Keep the last line's cells the same size as the full lines'.
                    repeat(SheetColumns - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
