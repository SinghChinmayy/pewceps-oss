package me.chinmaysingh.pewceps.feature.body.ui.measurements

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val ChartHeight = 220.dp

private val LineWidth = 2.dp
private val DotRadius = 4.dp
private val SelectedDotRadius = 6.dp
private val HaloRadius = 10.dp
private val EdgeInset = 10.dp
private val LabelGap = 8.dp
private val DashOn = 8.dp
private val DashOff = 6.dp
private const val HALO_ALPHA = 0.2f

/** The plot rectangle in px, inside the canvas. */
private class Plot(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun x(day: Long, minDay: Long, maxDay: Long) = left + xFraction(day, minDay, maxDay) * (right - left)

    fun y(fraction: Float) = bottom - fraction * (bottom - top)
}

/**
 * Line chart of one or two series on one time axis. Draws only; the scrub position is owned by the caller
 * ([selectedDay] and [onScrub]). The history list under the chart carries the same data for TalkBack.
 */
@Composable
internal fun MeasurementsChart(
    chart: ChartModel,
    selectedDay: Long?,
    onScrub: (day: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.bodySmall.copy(color = colors.onSurfaceVariant)
    val yLabels = remember(chart.yTicks, labelStyle) { chart.yTicks.map { measurer.measure(it.label, labelStyle) } }
    val xLabels = remember(chart.xTicks, labelStyle) { chart.xTicks.map { measurer.measure(it.label, labelStyle) } }
    val seriesColors = listOf(colors.primary, colors.tertiary)
    val currentOnScrub by rememberUpdatedState(onScrub)

    val gutter = yLabels.maxOf { it.size.width }
    val yHalf = yLabels.maxOf { it.size.height } / 2f
    val xHeight = xLabels.maxOf { it.size.height }
    val edge = with(density) { EdgeInset.toPx() }
    val gap = with(density) { LabelGap.toPx() }

    fun plot(size: Size) = Plot(
        left = edge,
        top = yHalf,
        right = size.width - gutter - gap - edge,
        bottom = size.height - xHeight - yHalf - gap,
    )

    val days = remember(chart.columns) { chart.columns.map { it.day } }
    fun pick(x: Float, size: Size) {
        val plot = plot(size)
        val fraction = ((x - plot.left) / (plot.right - plot.left)).coerceIn(0f, 1f)
        val day = chart.minDay + fraction * (chart.maxDay - chart.minDay).toDouble()
        currentOnScrub(days[nearestIndex(days, day)])
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(ChartHeight)
            .semantics { contentDescription = chart.summary }
            .pointerInput(chart, gutter) { detectTapGestures { pick(it.x, Size(size.width.toFloat(), size.height.toFloat())) } }
            .pointerInput(chart, gutter) {
                detectHorizontalDragGestures(
                    onDragStart = { pick(it.x, Size(size.width.toFloat(), size.height.toFloat())) },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        pick(change.position.x, Size(size.width.toFloat(), size.height.toFloat()))
                    },
                )
            },
    ) {
        val plot = plot(size)
        val hairline = 1.dp.toPx()

        // Three faint gridlines; the lowest is the baseline and a little stronger.
        chart.yTicks.forEachIndexed { index, tick ->
            val y = plot.y(chart.axis.fraction(tick.position))
            drawLine(
                color = if (index == 0) colors.outline else colors.outlineVariant,
                start = Offset(0f, y),
                end = Offset(plot.right + edge, y),
                strokeWidth = hairline,
            )
            drawText(yLabels[index], topLeft = Offset(plot.right + gap, y - yLabels[index].size.height / 2f))
        }
        val labelTop = plot.bottom + yHalf + gap
        chart.xTicks.forEachIndexed { index, tick ->
            val layout = xLabels[index]
            val center = plot.x(tick.position.toLong(), chart.minDay, chart.maxDay)
            drawText(layout, topLeft = Offset((center - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width), labelTop))
        }

        selectedDay?.let { day ->
            val x = plot.x(day, chart.minDay, chart.maxDay)
            drawLine(colors.outline, Offset(x, plot.top), Offset(x, plot.bottom), strokeWidth = hairline)
        }

        chart.series.forEachIndexed { index, series ->
            val color = seriesColors[index]
            val offsets = series.points.map { Offset(plot.x(it.day, chart.minDay, chart.maxDay), plot.y(chart.axis.fraction(it.value))) }
            drawSeriesLine(offsets, color, dashed = index == 1)
            offsets.forEach { drawCircle(color, radius = DotRadius.toPx(), center = it) }
            selectedDay?.let { day ->
                val at = series.points.indexOfFirst { it.day == day }
                if (at >= 0) {
                    drawCircle(color.copy(alpha = HALO_ALPHA), radius = HaloRadius.toPx(), center = offsets[at])
                    drawCircle(color, radius = SelectedDotRadius.toPx(), center = offsets[at])
                }
            }
        }
    }
}

private fun DrawScope.drawSeriesLine(points: List<Offset>, color: Color, dashed: Boolean) {
    if (points.size < 2) return
    val path = Path().apply {
        moveTo(points.first().x, points.first().y)
        points.drop(1).forEach { lineTo(it.x, it.y) }
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(
            width = LineWidth.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(DashOn.toPx(), DashOff.toPx())) else null,
        ),
    )
}

/** "Left" solid, "Right" dashed: the line style says which is which, not only the colour. */
@Composable
internal fun ChartLegend(series: List<ChartSeries>, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        series.forEachIndexed { index, item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                LegendSwatch(color = if (index == 0) colors.primary else colors.tertiary, dashed = index == 1)
                Text(
                    text = item.side.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun LegendSwatch(color: Color, dashed: Boolean, width: Dp = 24.dp) {
    Canvas(Modifier.size(width, 12.dp).clearAndSetSemantics { }) {
        drawLine(
            color = color,
            start = Offset(0f, size.height / 2),
            end = Offset(size.width, size.height / 2),
            strokeWidth = LineWidth.toPx(),
            cap = StrokeCap.Round,
            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(DashOn.toPx() / 2, DashOff.toPx() / 2)) else null,
        )
    }
}
