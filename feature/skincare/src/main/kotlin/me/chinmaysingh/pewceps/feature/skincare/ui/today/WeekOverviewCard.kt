package me.chinmaysingh.pewceps.feature.skincare.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.ui.component.AccentTextButton
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors
import java.time.LocalDate

/**
 * The week as one slim strip: a tiny day letter, the date and one small marker (filled = all used, ring = some used).
 * Tapping a day opens its sheet. Small arrows step between weeks, and "Today" returns when another week is shown.
 */
@Composable
internal fun WeekStrip(
    week: WeekOverview,
    onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit,
    onThisWeek: () -> Unit,
    onOpenDay: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            WeekArrow(rotate = 180f, label = "Previous week", enabled = week.canGoBack, onClick = onPreviousWeek)
            week.cells.forEach { cell ->
                DayCell(cell, onOpenDay, Modifier.weight(1f))
            }
            WeekArrow(rotate = 0f, label = "Next week", enabled = week.canGoForward, onClick = onNextWeek)
        }
        if (!week.isCurrent) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(week.title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.weight(1f))
                AccentTextButton("Today", onThisWeek)
            }
        }
    }
}

@Composable
private fun DayCell(cell: WeekDayCell, onOpenDay: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = "Open day", role = Role.Button) { onOpenDay(cell.date) }
            .heightIn(min = 48.dp)
            .padding(vertical = 4.dp)
            .clearAndSetSemantics { contentDescription = cell.description },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = cell.letter,
            style = MaterialTheme.typography.labelSmall,
            color = if (cell.isToday) colors.primary else colors.onSurfaceVariant,
        )
        Text(
            text = cell.dayOfMonth,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (cell.isToday) FontWeight.Medium else FontWeight.Normal),
            color = if (cell.isToday) colors.primary else colors.onSurface,
        )
        DayMarker(cell.dayMark, Modifier.padding(top = 2.dp))
    }
}

/** Filled `success` dot: everything used. Ring: some used. Nothing otherwise (a miss is never a mark, never red). */
@Composable
internal fun DayMarker(mark: DayMark, modifier: Modifier = Modifier) {
    val success = LocalPewcepsColors.current.success
    val slot = modifier.size(6.dp)
    when (mark) {
        DayMark.COMPLETE -> Box(slot.background(success, CircleShape))
        DayMark.PARTIAL -> Box(slot.border(1.dp, success, CircleShape))
        else -> Box(slot)
    }
}

@Composable
private fun WeekArrow(rotate: Float, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(width = 32.dp, height = 48.dp).semantics { contentDescription = label },
    ) {
        Icon(
            painter = painterResource(PewcepsIcons.ChevronRight),
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else LocalPewcepsColors.current.textDisabled,
            modifier = Modifier.size(20.dp).rotate(rotate),
        )
    }
}
