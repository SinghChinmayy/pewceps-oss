package me.chinmaysingh.pewceps.feature.photos.compare

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.photos.R
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoImage
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoPlaceholder
import kotlin.math.roundToInt

/** The image area is 328 x 372 on a 360 dp phone: one fixed ratio so both modes show the same crop. */
internal const val CompareImageAspect = 328f / 372f

private const val MaxZoom = 4f
private const val DoubleTapZoom = 2.5f

/**
 * Fixed colours for the controls that sit on top of the user's photos. They have to read on any picture, so they
 * do not follow the theme (the one documented exception to "tokens, not literals", design m3b 4.6 and 5.1).
 */
internal object CompareOverlay {
    /** rgba(24,24,27,0.72): the pills. */
    val PillFill = Color(0xB818181B)
    val PillText = Color.White
    val HandleFill = Color.White

    /** The thin dark edge around the white line and circle. */
    val Edge = Color(0x6618181B)

    /** The swap icon on the white circle. */
    val HandleIcon = Color(0xFF18181B)
}

/** One decoded photo, centre-cropped to fill its box. */
@Composable
private fun CompareImage(image: PhotoImage, modifier: Modifier = Modifier) {
    when (image) {
        is PhotoImage.Ready -> Image(
            bitmap = image.bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
        PhotoImage.Loading -> PhotoPlaceholder(missing = false, modifier = modifier)
        PhotoImage.Missing -> PhotoPlaceholder(missing = true, modifier = modifier)
    }
}

/** A 28 dp pill on a photo. With [onClick] the hit target grows to 48 dp around it. */
@Composable
private fun ImagePill(
    text: String,
    modifier: Modifier = Modifier,
    spoken: String = text,
    onClick: (() -> Unit)? = null,
    clickLabel: String? = null,
) {
    val pill = @Composable {
        Box(
            Modifier.height(28.dp).clip(CircleShape).background(CompareOverlay.PillFill).padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = MaterialTheme.typography.labelSmall, color = CompareOverlay.PillText, maxLines = 1)
        }
    }
    if (onClick == null) {
        Box(modifier.semantics(mergeDescendants = true) { contentDescription = spoken }) { pill() }
    } else {
        Box(
            modifier
                .minimumInteractiveComponentSize()
                .clickable(role = Role.Button, onClickLabel = clickLabel, onClick = onClick)
                .semantics(mergeDescendants = true) { contentDescription = spoken },
            contentAlignment = Alignment.Center,
        ) { pill() }
    }
}

/** Places its child centred on [fraction] of the width, in the layout phase, so a drag never recomposes. */
private fun Modifier.centredAt(fraction: () -> Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = constraints.maxHeight))
    layout(constraints.maxWidth, constraints.maxHeight) {
        placeable.place((fraction() * constraints.maxWidth - placeable.width / 2f).roundToInt(), 0)
    }
}

/**
 * Slide mode. Before is revealed on the left of the divider, After on the right. Dragging only changes [fraction],
 * which is read in the draw phase (the clip) and the layout phase (the handle) and nowhere in composition, so the
 * images are never recomposed or decoded again while the finger moves.
 */
@Composable
internal fun SlideCompare(
    before: PhotoImage,
    after: PhotoImage,
    beforePill: String,
    afterPill: String,
    beforeSpoken: String,
    afterSpoken: String,
    daysApart: Int,
    fraction: MutableFloatState,
    modifier: Modifier = Modifier,
) {
    val resources = LocalContext.current.resources
    val dividerName = stringResource(R.string.compare_divider)
    val showBefore = stringResource(R.string.compare_show_before)
    val showAfter = stringResource(R.string.compare_show_after)
    val daysText = pluralStringResource(R.plurals.compare_days_apart, daysApart, daysApart)
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(CompareImageAspect)
            .clip(MaterialTheme.shapes.medium)
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, drag ->
                    change.consume()
                    fraction.floatValue = (fraction.floatValue + drag / size.width).coerceIn(0f, 1f)
                }
            },
    ) {
        CompareImage(after, Modifier.fillMaxSize())
        CompareImage(
            before,
            Modifier.fillMaxSize().drawWithContent {
                clipRect(right = size.width * fraction.floatValue) { this@drawWithContent.drawContent() }
            },
        )
        ImagePill(
            text = stringResource(R.string.compare_pill_before, beforePill),
            spoken = beforeSpoken,
            onClick = { fraction.floatValue = 1f },
            clickLabel = showBefore,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 4.dp),
        )
        ImagePill(
            text = stringResource(R.string.compare_pill_after, afterPill),
            spoken = afterSpoken,
            onClick = { fraction.floatValue = 0f },
            clickLabel = showAfter,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 4.dp),
        )
        ImagePill(text = daysText, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp))
        Box(
            Modifier
                .fillMaxSize()
                .centredAt { fraction.floatValue },
        ) {
            Handle(
                modifier = Modifier
                    .width(48.dp)
                    .fillMaxHeight()
                    .semantics {
                        contentDescription = dividerName
                        stateDescription = resources.getString(R.string.compare_divider_percent, (fraction.floatValue * 100).roundToInt())
                        progressBarRangeInfo = ProgressBarRangeInfo(fraction.floatValue, 0f..1f, steps = 9)
                        setProgress { target ->
                            fraction.floatValue = ((target * 10).roundToInt() / 10f).coerceIn(0f, 1f)
                            true
                        }
                        customActions = listOf(
                            CustomAccessibilityAction(showBefore) { fraction.floatValue = 1f; true },
                            CustomAccessibilityAction(showAfter) { fraction.floatValue = 0f; true },
                        )
                    },
            )
        }
    }
}

/** A 2 dp white line with a 44 dp white circle and swap icon, each with a thin dark edge. */
@Composable
private fun Handle(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxHeight().width(4.dp).background(CompareOverlay.Edge), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxHeight().width(2.dp).background(CompareOverlay.HandleFill))
        }
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(CompareOverlay.HandleFill)
                .border(1.dp, CompareOverlay.Edge, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(PewcepsIcons.SwapHoriz),
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = CompareOverlay.HandleIcon,
            )
        }
    }
}

/**
 * Side by side mode. One zoom and pan state drives both panes; it lives here, so leaving the mode drops it and the
 * next visit starts at 1x. Pinch to zoom, drag to pan once zoomed, double-tap to toggle 2.5x.
 */
@Composable
internal fun SideBySideCompare(
    before: PhotoImage,
    after: PhotoImage,
    modifier: Modifier = Modifier,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var paneSize by remember { mutableStateOf(IntSize.Zero) }

    fun clampOffset(candidate: Offset, forScale: Float): Offset {
        val maxX = paneSize.width * (forScale - 1f) / 2f
        val maxY = paneSize.height * (forScale - 1f) / 2f
        return Offset(candidate.x.coerceIn(-maxX, maxX), candidate.y.coerceIn(-maxY, maxY))
    }

    val transform = rememberTransformableState { zoomChange, panChange, _ ->
        val newScale = (scale * zoomChange).coerceIn(1f, MaxZoom)
        offset = clampOffset(offset + panChange, newScale)
        scale = newScale
    }
    val shape = MaterialTheme.shapes.medium
    Row(
        modifier
            .fillMaxWidth()
            .aspectRatio(CompareImageAspect)
            .transformable(transform, canPan = { scale > 1f }, lockRotationOnZoomPan = true)
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = DoubleTapZoom
                        }
                    },
                )
            },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf(before to R.string.compare_before, after to R.string.compare_after).forEach { (image, label) ->
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(shape)
                    .onSizeChanged { paneSize = it },
            ) {
                CompareImage(
                    image,
                    Modifier.fillMaxSize().graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
                )
                ImagePill(stringResource(label), Modifier.align(Alignment.TopStart).padding(8.dp))
            }
        }
    }
}

/** "10 Oct   63 days apart   Today" under the side-by-side panes. */
@Composable
internal fun SideBySideDates(before: String, after: String, daysApart: Int, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val daysText = pluralStringResource(R.plurals.compare_days_apart, daysApart, daysApart)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(before, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(daysText, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
        Text(
            after,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}
