package me.chinmaysingh.pewceps.feature.photos.camera

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.Role
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoSheet
import me.chinmaysingh.pewceps.core.ui.component.Hairline

private val ItemHeight = 48.dp

/** Spoken names for the three values. */
private val TimerOption.spoken: String
    get() = when (this) {
        TimerOption.OFF -> "Timer off"
        TimerOption.THREE -> "3 seconds"
        TimerOption.TEN -> "10 seconds"
    }

/**
 * Timer sheet (design m3 2.3): a wheel of Off, 00:03, 00:10 that applies when it settles. Each row is also a
 * radio button, so the wheel is never the only way to pick.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TimerSheet(selected: TimerOption, onSelect: (TimerOption) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val options = TimerOption.entries
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selected.ordinal)
    val scope = rememberCoroutineScope()
    val currentOnSelect = rememberUpdatedState(onSelect)

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .filter { !it }
            .map {
                val info = listState.layoutInfo
                val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
                info.visibleItemsInfo.minByOrNull { kotlin.math.abs(it.offset + it.size / 2 - center) }?.index
            }
            .distinctUntilChanged()
            .collect { index -> index?.let { currentOnSelect.value(options[it]) } }
    }

    PhotoSheet(onDismiss) {
        Text(
            "Timer",
            style = MaterialTheme.typography.titleLarge,
            color = colors.onSurface,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
        )
        Hairline(inset = 0.dp)
        val plate = colors.surfaceContainerHigh
        Box(
            Modifier
                .fillMaxWidth()
                .height(ItemHeight * 3)
                .drawBehind {
                    drawRoundRect(
                        color = plate,
                        topLeft = Offset(16.dp.toPx(), ItemHeight.toPx()),
                        size = Size(size.width - 32.dp.toPx(), ItemHeight.toPx()),
                        cornerRadius = CornerRadius(8.dp.toPx()),
                    )
                },
        ) {
            LazyColumn(
                state = listState,
                flingBehavior = rememberSnapFlingBehavior(listState, SnapPosition.Center),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = ItemHeight),
                modifier = Modifier.fillMaxWidth().selectableGroup(),
            ) {
                itemsIndexed(options) { index, option ->
                    val isSelected = option == selected
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(ItemHeight)
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = {
                                    currentOnSelect.value(option)
                                    scope.launch { listState.animateScrollToItem(index) }
                                },
                            )
                            .semantics { contentDescription = option.spoken },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            option.wheelLabel,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (isSelected) colors.onSurface else colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
