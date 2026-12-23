package me.chinmaysingh.pewceps.feature.workouts.ui.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsSpacing
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.workouts.R
import me.chinmaysingh.pewceps.feature.workouts.data.Muscle

private const val FigureWidth = 100f
private const val FigureHeight = 200f

private fun p(x: Int, y: Int) = Pt(x.toFloat(), y.toFloat())

/** Left-half outlines of the body shape (head aside), mirrored when drawn. */
private val TorsoHalf = listOf(p(50, 21), p(44, 21), p(43, 31), p(32, 36), p(33, 52), p(37, 68), p(37, 98), p(34, 112), p(50, 122))
private val ArmHalf = listOf(p(36, 36), p(28, 37), p(23, 46), p(24, 78), p(20, 104), p(18, 118), p(26, 120), p(31, 106), p(33, 80), p(34, 58))
private val LegHalf = listOf(p(50, 106), p(35, 108), p(34, 132), p(36, 155), p(37, 195), p(47, 197), p(47, 158), p(49, 140), p(50, 130))

/** Closed smooth outline: quadratic curves between edge midpoints, so corners come out rounded. */
private fun smoothPath(points: List<Pt>, mirror: Boolean): Path {
    val pts = points.map { if (mirror) Pt(FigureWidth - it.x, it.y) else it }
    val path = Path()
    val n = pts.size
    fun mid(a: Pt, b: Pt) = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
    val start = mid(pts[n - 1], pts[0])
    path.moveTo(start.x, start.y)
    for (i in 0 until n) {
        val c = pts[i]
        val m = mid(c, pts[(i + 1) % n])
        path.quadraticTo(c.x, c.y, m.x, m.y)
    }
    path.close()
    return path
}

/**
 * Front and back body drawn by us: stylised, flat, one patch per muscle region.
 * Main muscles use the primary colour, helping muscles a lighter tone of it, the rest the surface-variant tone.
 */
@Composable
fun MuscleMap(
    primary: List<Muscle>,
    secondary: List<Muscle>,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val emphasis = regionEmphasis(primary, secondary)
    val description = stringResource(
        R.string.exercise_detail_map_description,
        primary.joinToString { it.label }.ifEmpty { stringResource(R.string.exercise_detail_map_none) },
        secondary.joinToString { it.label }.ifEmpty { stringResource(R.string.exercise_detail_map_none) },
    )
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = description }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PewcepsSpacing.xl, Alignment.CenterHorizontally)) {
            Figure(BodySide.FRONT, stringResource(R.string.exercise_detail_map_front), emphasis, Modifier.weight(1f, fill = false))
            Figure(BodySide.BACK, stringResource(R.string.exercise_detail_map_back), emphasis, Modifier.weight(1f, fill = false))
        }
        Row(
            Modifier.padding(top = PewcepsSpacing.m),
            horizontalArrangement = Arrangement.spacedBy(PewcepsSpacing.l),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Legend(colors.primary, stringResource(R.string.exercise_detail_legend_primary))
            Legend(secondaryTone(), stringResource(R.string.exercise_detail_legend_secondary))
        }
    }
}

@Composable
private fun secondaryTone(): Color = lerp(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.primary, 0.45f)

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PewcepsSpacing.s)) {
        Canvas(Modifier.size(12.dp)) { drawCircle(color) }
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Figure(side: BodySide, label: String, emphasis: Map<BodyRegion, Emphasis>, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val body = colors.surfaceVariant
    val gap = colors.background
    val main = colors.primary
    val helping = secondaryTone()
    val regions = BodyRegion.entries.filter { it.side == side }
    Column(modifier.widthIn(max = 140.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(FigureWidth / FigureHeight).clearAndSetSemantics {}) {
            scale(size.width / FigureWidth, Offset.Zero) {
                drawBody(body)
                regions.forEach { region ->
                    val fill = when (emphasis[region]) {
                        Emphasis.PRIMARY -> main
                        Emphasis.SECONDARY -> helping
                        null -> body
                    }
                    for (mirror in if (region.mirrored) listOf(false, true) else listOf(false)) {
                        region.shapes.forEach { shape ->
                            val path = smoothPath(shape, mirror)
                            drawPath(path, fill)
                            drawPath(path, gap, style = Stroke(width = 0.9f))
                        }
                    }
                }
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(top = PewcepsSpacing.xs),
        )
    }
}

private fun DrawScope.drawBody(color: Color) {
    drawCircle(color, radius = 9.5f, center = Offset(50f, 12f))
    for (half in listOf(TorsoHalf, ArmHalf, LegHalf)) {
        drawPath(smoothPath(half, mirror = false), color)
        drawPath(smoothPath(half, mirror = true), color)
    }
}

@Preview(showBackground = true)
@Composable
private fun MuscleMapChestPreview() {
    PewcepsTheme(darkTheme = false) {
        MuscleMap(listOf(Muscle.CHEST), listOf(Muscle.TRICEPS, Muscle.SHOULDERS), Modifier.padding(PewcepsSpacing.l))
    }
}

@Preview(showBackground = true)
@Composable
private fun MuscleMapLegsDarkPreview() {
    PewcepsTheme(darkTheme = true) {
        MuscleMap(listOf(Muscle.QUADS, Muscle.GLUTES), listOf(Muscle.HAMSTRINGS, Muscle.CALVES, Muscle.LOWER_BACK), Modifier.padding(PewcepsSpacing.l))
    }
}

@Preview(showBackground = true)
@Composable
private fun MuscleMapEmptyPreview() {
    PewcepsTheme(darkTheme = false) { MuscleMap(emptyList(), emptyList(), Modifier.padding(PewcepsSpacing.l)) }
}
