package me.chinmaysingh.pewceps.feature.photos.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors
import me.chinmaysingh.pewceps.feature.photos.R
import kotlin.math.abs

/*
 * Camera guidance drawn over the preview (design m3b section 1). The white 90% strokes and their 25% black edge sit on
 * an arbitrary camera scene, so they are fixed colours: the documented exception to "tokens, not literals".
 */
private val GuideWhite = Color.White.copy(alpha = 0.9f)
private val GuideEdge = Color.Black.copy(alpha = 0.25f)

/** Screen-space gap of the level's bar per degree: 4 degrees move it 14 dp. */
private val LevelDpPerDegree = 3.5.dp
private val LevelWidth = 14.dp
private val LevelHeight = 120.dp

/**
 * The dashed distance frame: inset 36 dp left and right and 30 dp top and bottom, radius 16, 2 dp dashes. Pure draw
 * phase; the strokes and the dash effect are built once per size.
 */
internal fun Modifier.distanceFrame(): Modifier = drawWithCache {
    val dash = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))
    val edge = Stroke(width = 4.dp.toPx(), pathEffect = dash)
    val line = Stroke(width = 2.dp.toPx(), pathEffect = dash)
    // The 2 dp line sits inside the 36 x 30 inset, so its centre is 1 dp further in.
    val topLeft = Offset(37.dp.toPx(), 31.dp.toPx())
    val frame = Size(size.width - 74.dp.toPx(), size.height - 62.dp.toPx())
    val corner = CornerRadius(15.dp.toPx())
    onDrawBehind {
        drawRoundRect(GuideEdge, topLeft, frame, corner, edge)
        drawRoundRect(GuideWhite, topLeft, frame, corner, line)
    }
}

/**
 * The face guide for the skin poses (design m3-photo-screens "Skin photos"): a dashed oval, drawn in place of the body's
 * distance frame. Same strokes and the same fixed colours as [distanceFrame], since it sits on the same arbitrary scene.
 * The oval is centred a little above the middle (the chin needs room for the neck), 62% of the width wide and 4:3 tall,
 * and never taller than the distance frame's box. Pure draw phase; the path is built once per size.
 */
internal fun Modifier.faceOvalGuide(): Modifier = drawWithCache {
    val dash = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))
    val edge = Stroke(width = 4.dp.toPx(), pathEffect = dash)
    val line = Stroke(width = 2.dp.toPx(), pathEffect = dash)
    val maxHeight = size.height - 62.dp.toPx()
    val height = minOf(size.width * FaceOvalWidthFraction * FaceOvalAspect, maxHeight)
    val width = height / FaceOvalAspect
    val topLeft = Offset((size.width - width) / 2f, (size.height - height) * FaceOvalCentreFraction)
    val oval = Size(width, height)
    onDrawBehind {
        drawOval(GuideEdge, topLeft, oval, style = edge)
        drawOval(GuideWhite, topLeft, oval, style = line)
    }
}

private const val FaceOvalWidthFraction = 0.62f
private const val FaceOvalAspect = 4f / 3f
private const val FaceOvalCentreFraction = 0.42f

/**
 * The angle plate and the level on the right edge. [cueFlow] and [pitchFlow] are collected only while the screen is
 * RESUMED, which is what starts and stops the sensor. This composable reads the cue (it changes only when its text
 * does); the live pitch is read in the level's draw phase only, so the screen never recomposes at sensor rate.
 */
@Composable
internal fun BoxScope.AngleGuides(
    cueFlow: StateFlow<AngleCue>,
    pitchFlow: StateFlow<Float?>,
    savedTiltDeg: Double?,
) {
    val cue by cueFlow.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    val pitch = pitchFlow.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    if (cue !is AngleCue.NoSensor && cue !is AngleCue.Hidden) {
        AnglePlate(cue, Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
    }
    if (savedTiltDeg != null && cue.hasTarget) {
        TiltLevel(savedTiltDeg, pitch, Modifier.align(Alignment.CenterEnd).padding(end = 10.dp))
    }
}

private val AngleCue.hasTarget: Boolean
    get() = this is AngleCue.Matches || this is AngleCue.TiltAway || this is AngleCue.TiltTowards

@Composable
private fun AnglePlate(cue: AngleCue, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val matches = cue is AngleCue.Matches
    val text = when (cue) {
        is AngleCue.TiltAway -> stringResource(R.string.camera_cue_tilt_away, cue.deg)
        is AngleCue.TiltTowards -> stringResource(R.string.camera_cue_tilt_towards, cue.deg)
        AngleCue.Matches -> stringResource(R.string.camera_cue_matches)
        else -> stringResource(R.string.camera_cue_hold_upright)
    }
    // A live region speaks when its text changes. The direction alone changes only with the state, not each degree.
    val spoken = when (cue) {
        is AngleCue.TiltAway -> stringResource(R.string.camera_cue_tilt_away_spoken)
        is AngleCue.TiltTowards -> stringResource(R.string.camera_cue_tilt_towards_spoken)
        else -> text
    }
    Row(
        modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(colors.surfaceContainer)
            .border(1.dp, colors.outlineVariant, CircleShape)
            .padding(horizontal = 14.dp)
            .clearAndSetSemantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = spoken
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(if (matches) PewcepsIcons.Check else PewcepsIcons.Tilt),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = if (matches) colors.primary else colors.onSurfaceVariant,
        )
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurface,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/**
 * 14 x 120 dp level: a fixed line at the saved angle and a bar for the phone now, `primaryContainer` while off and
 * `primary` within 2 degrees. Decorative for accessibility. [pitch] is read inside the draw lambda only.
 */
@Composable
private fun TiltLevel(savedTiltDeg: Double, pitch: State<Float?>, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val off = colors.primaryContainer
    val on = colors.primary
    Box(
        modifier
            .size(LevelWidth, LevelHeight)
            .clearAndSetSemantics { }
            .drawWithCache {
                val lineHeight = 2.dp.toPx()
                val edgeHeight = 4.dp.toPx()
                val barHeight = 4.dp.toPx()
                val barCorner = CornerRadius(2.dp.toPx())
                val perDegree = LevelDpPerDegree.toPx()
                val reach = size.height / 2 - barHeight / 2
                onDrawBehind {
                    val now = pitch.value ?: return@onDrawBehind
                    val gap = savedTiltDeg - now
                    val centre = size.height / 2
                    drawRect(GuideEdge, Offset(0f, centre - edgeHeight / 2), Size(size.width, edgeHeight))
                    drawRect(GuideWhite, Offset(0f, centre - lineHeight / 2), Size(size.width, lineHeight))
                    val barCentre = centre + (gap * perDegree).toFloat().coerceIn(-reach, reach)
                    drawRoundRect(
                        color = if (abs(gap) <= MatchTolerance) on else off,
                        topLeft = Offset(0f, barCentre - barHeight / 2),
                        size = Size(size.width, barHeight),
                        cornerRadius = barCorner,
                    )
                }
            },
    )
}

/** The plate over the preview for a pose with no earlier photo. Tap to dismiss. */
@Composable
internal fun FirstPhotoHint(poseName: String, face: Boolean, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Text(
        stringResource(if (face) R.string.camera_first_face_photo_hint else R.string.camera_first_photo_hint, poseName),
        style = MaterialTheme.typography.bodySmall,
        color = colors.onSurface,
        textAlign = TextAlign.Center,
        modifier = modifier
            .widthIn(max = 300.dp)
            .clip(shape)
            .background(colors.surfaceContainer)
            .border(1.dp, colors.outlineVariant, shape)
            .clickable(onClickLabel = stringResource(R.string.camera_first_photo_hint_dismiss), onClick = onDismiss)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/**
 * The ghost row: label and four step chips as a radio group, always in a 56 dp slot so the preview never resizes.
 * With no earlier photo it holds one line of explanation instead; while loading or in review it is empty.
 */
@Composable
internal fun GhostRow(
    level: GhostLevel,
    noEarlierPhoto: Boolean,
    poseName: String,
    enabled: Boolean,
    onSelect: (GhostLevel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            noEarlierPhoto -> Text(
                stringResource(R.string.camera_ghost_no_earlier, poseName),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalPewcepsColors.current.textSuggested,
                maxLines = 2,
            )
            enabled -> {
                Text(
                    stringResource(R.string.camera_ghost_label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.widthIn(min = 44.dp).clearAndSetSemantics { },
                )
                Row(
                    Modifier.weight(1f).padding(start = 8.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    GhostLevel.entries.forEach { step ->
                        GhostChip(step, selected = step == level, onClick = { onSelect(step) }, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun GhostChip(step: GhostLevel, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(step.labelRes)
    val description = stringResource(R.string.camera_ghost_chip_description, label.lowercase())
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .height(40.dp)
            .clip(CircleShape)
            .background(if (selected) colors.primaryContainer else colors.surfaceContainerHigh)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) colors.onPrimaryContainer else colors.onSurface,
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}

private val GhostLevel.labelRes: Int
    get() = when (this) {
        GhostLevel.None -> R.string.camera_ghost_none
        GhostLevel.Low -> R.string.camera_ghost_low
        GhostLevel.Medium -> R.string.camera_ghost_medium
        GhostLevel.Strong -> R.string.camera_ghost_strong
    }
