package me.chinmaysingh.pewceps.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors

/** One segment. [marked] adds a small dot after the label (a day part with an answer) and says "answered" to TalkBack. */
class SegmentOption(val label: String, val selected: Boolean, val onSelect: () -> Unit, val marked: Boolean = false)

/** Segmented control (4.7), 48 tall, no check mark so widths never jump. */
@Composable
fun Segmented(groupLabel: String, options: List<SegmentOption>, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth().semantics { contentDescription = groupLabel }) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option.selected,
                onClick = option.onSelect,
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                modifier = Modifier.heightIn(min = 48.dp).semantics { if (option.marked) stateDescription = "answered" },
                icon = {},
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = colors.primaryContainer,
                    activeContentColor = colors.onPrimaryContainer,
                    activeBorderColor = colors.primaryContainer,
                    inactiveContainerColor = colors.surfaceContainerHigh,
                    inactiveContentColor = colors.onSurfaceVariant,
                    inactiveBorderColor = colors.outlineVariant,
                ),
                label = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(option.label, style = MaterialTheme.typography.labelLarge)
                        if (option.marked) {
                            Box(Modifier.padding(start = 8.dp).size(6.dp).background(LocalPewcepsColors.current.success, CircleShape))
                        }
                    }
                },
            )
        }
    }
}
