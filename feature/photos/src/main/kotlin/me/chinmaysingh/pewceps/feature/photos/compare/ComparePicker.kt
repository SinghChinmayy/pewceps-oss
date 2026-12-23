package me.chinmaysingh.pewceps.feature.photos.compare

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.feature.photos.R
import me.chinmaysingh.pewceps.feature.photos.ui.DateHeader
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoDay
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoSheet
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoThumb
import me.chinmaysingh.pewceps.feature.photos.ui.aspectSquare
import me.chinmaysingh.pewceps.core.ui.component.Hairline

/** Dimmed, as a disabled control (the photo the other side already shows). */
private const val UsedByOtherAlpha = 0.38f

/**
 * The picker: this pose's photos in a flat 3-column grid, grouped by day, newest first. [currentId] has the ring
 * and check; [otherId] (the other side's photo) is dimmed and cannot be chosen, so the sides never match.
 */
@Composable
internal fun ComparePickerSheet(
    side: CompareSide,
    days: List<PhotoDay>,
    currentId: String,
    otherId: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val title = stringResource(if (side == CompareSide.Before) R.string.compare_picker_before else R.string.compare_picker_after)
    val otherName = stringResource(if (side == CompareSide.Before) R.string.compare_after else R.string.compare_before)
    val usedByOther = stringResource(R.string.compare_picker_used_by_other, otherName)
    val selection = remember(currentId) { mutableStateOf(setOf(currentId)) }
    val gridHeight = (LocalConfiguration.current.screenHeightDp * 0.62f).dp
    PhotoSheet(onDismiss) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
        )
        Hairline(inset = 0.dp)
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxWidth().height(gridHeight),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            days.forEach { day ->
                item(key = "day-${day.key}", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                    DateHeader(day.label, day.count, Modifier.padding(horizontal = 16.dp))
                }
                items(day.tiles, key = { it.id }, contentType = { "thumb" }) { tile ->
                    if (tile.id == otherId) {
                        PhotoThumb(
                            tile = tile,
                            onClick = {},
                            modifier = Modifier.aspectSquare().alpha(UsedByOtherAlpha).semantics {
                                disabled()
                                stateDescription = usedByOther
                            },
                        )
                    } else {
                        PhotoThumb(tile = tile, onClick = { onPick(tile.id) }, modifier = Modifier.aspectSquare(), selection = selection)
                    }
                }
            }
        }
    }
}
