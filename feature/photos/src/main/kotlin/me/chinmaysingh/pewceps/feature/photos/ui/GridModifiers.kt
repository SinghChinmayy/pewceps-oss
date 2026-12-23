package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/** A square cell. */
internal fun Modifier.aspectSquare(): Modifier = aspectRatio(1f)

/**
 * Lets a child laid out inside a grid's 16 dp content padding use the full width, so a row with its own
 * gutters (the chip row) lines up with the screen edge.
 */
internal fun Modifier.layoutOutsideGutters(): Modifier = layout { measurable, constraints ->
    val extra = 32.dp.roundToPx()
    val width = if (constraints.hasBoundedWidth) constraints.maxWidth + extra else constraints.maxWidth
    val placeable = measurable.measure(Constraints.fixedWidth(width).copy(minHeight = constraints.minHeight, maxHeight = constraints.maxHeight))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-16.dp.roundToPx(), 0) }
}
