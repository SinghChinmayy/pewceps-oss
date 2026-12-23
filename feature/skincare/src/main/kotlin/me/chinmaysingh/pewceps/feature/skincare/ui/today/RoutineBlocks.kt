package me.chinmaysingh.pewceps.feature.skincare.ui.today

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.ui.component.AccentTextButton
import me.chinmaysingh.pewceps.core.ui.component.ChecklistRow
import me.chinmaysingh.pewceps.core.ui.component.ChecklistState
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.component.SegmentOption
import me.chinmaysingh.pewceps.core.ui.component.Segmented
import me.chinmaysingh.pewceps.feature.skincare.data.Period

/**
 * Today's checklist for one routine, picked by a compact AM | PM switch above it. The switch also decides which
 * routine the skin check-in card below edits, so the page reads as one thing.
 */
@Composable
internal fun RoutineChecklist(state: TodayUiState, actions: TodayActions, modifier: Modifier = Modifier) {
    val selected = state.skin.period
    Column(modifier.fillMaxWidth()) {
        Segmented(
            groupLabel = "Routine",
            options = Period.entries.map { period ->
                SegmentOption(label = period.shortLabel, selected = period == selected, onSelect = { actions.onSelectPeriod(period) })
            },
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        val section = state.section(selected)
        if (section != null) RoutineRows(section, actions)
    }
}

/** "AM" for the morning routine, "PM" for the evening one. The only label the page uses for them. */
internal val Period.shortLabel: String get() = if (this == Period.MORNING) "AM" else "PM"

@Composable
private fun RoutineRows(section: RoutineSection, actions: TodayActions) {
    val haptics = LocalHapticFeedback.current
    val period = section.period
    if (section.rows.isEmpty()) {
        Text(
            text = section.emptyTitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp).heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = section.countLabel,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        AccentTextButton(
            text = "Mark all used",
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                actions.onMarkAll(period)
            },
            enabled = section.canMarkAll,
            modifier = Modifier.semantics { contentDescription = "Mark all ${period.label.lowercase()} products used" },
        )
    }
    section.rows.forEachIndexed { index, row ->
        ChecklistRow(
            name = row.name,
            detail = row.stepLabel,
            state = row.status.toChecklistState(),
            description = row.description,
            onToggle = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                actions.onToggle(period, row.id)
            },
            onSkip = { skipped -> actions.onSkip(period, row.id, skipped) },
        )
        if (index < section.rows.lastIndex) Hairline()
    }
}

private fun RowStatus.toChecklistState(): ChecklistState = when (this) {
    RowStatus.USED -> ChecklistState.Done
    RowStatus.SKIPPED -> ChecklistState.Skipped
    RowStatus.PENDING -> ChecklistState.Open
}
