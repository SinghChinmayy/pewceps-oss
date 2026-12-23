package me.chinmaysingh.pewceps.core.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors

private val LabelColumnWidth = 32.dp
private const val NBSP = " "

/** One day column of a week overview. [description] is the whole column's TalkBack sentence. */
data class WeekDay(
    val date: LocalDate,
    val letter: String,
    val dayOfMonth: String,
    val isToday: Boolean,
    val description: String,
)

/** One row of a week overview: its short label in the label column ("AM", "Taken") and its line height. */
data class WeekRow(val label: String, val minHeight: Dp = 28.dp)

/**
 * The week at a glance (design system 4.17): header with ‹ › and "Today", then a label column and seven day columns.
 * Every column shares the same line heights, so the rows line up at any font size. The caller draws each cell with
 * [cell] (use [WeekTotalText] and [StatusMarkGlyph]), adds its own [legend] and anything below it in [footer].
 * Tapping a day calls [onOpenDay].
 */
@Composable
fun WeekOverviewCard(
    title: String,
    isCurrent: Boolean,
    canGoBack: Boolean,
    canGoForward: Boolean,
    onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit,
    onThisWeek: () -> Unit,
    rows: List<WeekRow>,
    days: List<WeekDay>,
    onOpenDay: (LocalDate) -> Unit,
    cell: @Composable BoxScope.(dayIndex: Int, rowIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
    legend: @Composable () -> Unit = {},
    footer: @Composable ColumnScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = MaterialTheme.shapes.medium,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(bottom = 4.dp)) {
            WeekHeader(title, isCurrent, canGoBack, canGoForward, onPreviousWeek, onNextWeek, onThisWeek)
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                WeekColumn(
                    modifier = Modifier.width(LabelColumnWidth).clearAndSetSemantics { },
                    rows = rows,
                    letter = {},
                    dayOfMonth = {},
                    cell = { rowIndex -> WeekLabelText(rows[rowIndex].label) },
                )
                days.forEachIndexed { dayIndex, day ->
                    WeekColumn(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClickLabel = "Open day", role = Role.Button) { onOpenDay(day.date) }
                            .clearAndSetSemantics { contentDescription = day.description },
                        rows = rows,
                        letter = { DayLetter(day) },
                        dayOfMonth = {
                            Text(
                                text = day.dayOfMonth,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (day.isToday) colors.primary else colors.onSurface,
                            )
                        },
                        cell = { rowIndex -> cell(dayIndex, rowIndex) },
                    )
                }
            }
            legend()
            footer()
        }
    }
}

@Composable
private fun WeekHeader(
    title: String,
    isCurrent: Boolean,
    canGoBack: Boolean,
    canGoForward: Boolean,
    onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit,
    onThisWeek: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (!isCurrent) AccentTextButton("Today", onThisWeek)
        WeekArrow(rotate = 180f, label = "Previous week", enabled = canGoBack, onClick = onPreviousWeek)
        WeekArrow(rotate = 0f, label = "Next week", enabled = canGoForward, onClick = onNextWeek)
    }
}

@Composable
private fun WeekArrow(rotate: Float, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp).semantics { contentDescription = label },
    ) {
        Icon(
            painter = painterResource(PewcepsIcons.ChevronRight),
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.onSurface else LocalPewcepsColors.current.textDisabled,
            modifier = Modifier.rotate(rotate),
        )
    }
}

/** One column: weekday letter, date, then one line per [rows] entry, all with shared heights. */
@Composable
private fun WeekColumn(
    modifier: Modifier,
    rows: List<WeekRow>,
    letter: @Composable BoxScope.() -> Unit,
    dayOfMonth: @Composable BoxScope.() -> Unit,
    cell: @Composable BoxScope.(rowIndex: Int) -> Unit,
) {
    val type = MaterialTheme.typography
    Column(modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        GridLine(type.labelSmall, 20.dp, letter)
        GridLine(type.bodyMedium, 24.dp, dayOfMonth)
        rows.forEachIndexed { index, row -> GridLine(type.labelSmall, row.minHeight) { cell(index) } }
    }
}

/** A line of the grid. The invisible text gives it the height of one text line at the current font scale. */
@Composable
private fun GridLine(style: TextStyle, minHeight: Dp, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = minHeight), contentAlignment = Alignment.Center) {
        Text(NBSP, style = style, modifier = Modifier.alpha(0f))
        content()
    }
}

@Composable
private fun WeekLabelText(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
}

@Composable
private fun BoxScope.DayLetter(day: WeekDay) {
    val colors = MaterialTheme.colorScheme
    Text(
        text = day.letter,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (day.isToday) FontWeight.Medium else FontWeight.Normal),
        color = if (day.isToday) colors.primary else colors.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
    if (day.isToday) {
        // The "now" marker (2.4): a 2 dp accent bar under today's weekday letter.
        Box(Modifier.align(Alignment.BottomCenter).width(14.dp).height(2.dp).background(colors.primary, RoundedCornerShape(1.dp)))
    }
}

/** How a "done/due" total reads: complete in `success`, partial in `onSurface`, empty ("–") in `outline`, else muted. */
enum class WeekTotalTone { Complete, Partial, Empty, Muted }

/** A day's total in a week cell ("2/3", "3", "–"). Never red. */
@Composable
fun WeekTotalText(text: String, tone: WeekTotalTone) {
    val colors = MaterialTheme.colorScheme
    val color = when (tone) {
        WeekTotalTone.Complete -> LocalPewcepsColors.current.success
        WeekTotalTone.Partial -> colors.onSurface
        WeekTotalTone.Empty -> colors.outline
        WeekTotalTone.Muted -> colors.onSurfaceVariant
    }
    Text(text = text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, softWrap = false)
}

/** Status marks shared by schedules and calendars: done (check), due (ring), skipped (dash), missed (small dot). */
enum class StatusMark { None, Done, Due, Skipped, Missed }

/** Draws a [StatusMark]: a check for done, a ring for due, a dash for skipped, a small dot for missed. Never red. */
@Composable
fun StatusMarkGlyph(mark: StatusMark, modifier: Modifier = Modifier) {
    val success = LocalPewcepsColors.current.success
    val outline = MaterialTheme.colorScheme.outline
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    when (mark) {
        StatusMark.None -> Unit
        StatusMark.Done -> Icon(
            painter = painterResource(PewcepsIcons.Check),
            contentDescription = null,
            tint = success,
            modifier = modifier.size(16.dp),
        )
        else -> Canvas(modifier.size(10.dp)) {
            val r = size.minDimension / 2
            when (mark) {
                StatusMark.Due -> drawCircle(outline, r - 0.75.dp.toPx(), style = Stroke(1.5.dp.toPx()))
                StatusMark.Skipped -> drawLine(
                    secondary,
                    Offset(1.dp.toPx(), center.y),
                    Offset(size.width - 1.dp.toPx(), center.y),
                    strokeWidth = 1.5.dp.toPx(),
                )
                StatusMark.Missed -> drawCircle(outline, r / 2)
                else -> Unit
            }
        }
    }
}
