package me.chinmaysingh.pewceps.feature.skincare.ui.today

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.ui.component.AccentTextButton
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.component.PrimaryButton
import me.chinmaysingh.pewceps.core.ui.component.SecondaryButton
import me.chinmaysingh.pewceps.core.ui.component.TagChip
import me.chinmaysingh.pewceps.core.ui.component.ValueChip
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors
import me.chinmaysingh.pewceps.feature.photos.api.PhotoThumbnail
import me.chinmaysingh.pewceps.feature.skincare.data.Feel
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Symptom

private val PhotoSlotWidth = 52.dp

/**
 * The one skin check-in of the day (4.17), right under the routine checklist and on its own surface so it never reads
 * as another product row. A one-line header, then the three face photo slots beside "Take photos", then how the skin
 * feels. Feel is stored per routine; the AM | PM switch above the checklist picks which one this card edits.
 */
@Composable
internal fun SkinCheckInCard(
    state: TodayUiState,
    noteTexts: Map<Period, TextFieldState>,
    actions: TodayActions,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val skin = state.skin
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = MaterialTheme.shapes.medium,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column {
            CardHeader(status = skin.status)
            Hairline(inset = 0.dp)
            PhotosPart(skin, actions)
            Hairline(inset = 0.dp)
            val section = state.section(skin.period)
            if (section != null) FeelPart(section, noteTexts.getValue(skin.period), actions)
        }
    }
}

@Composable
private fun CardHeader(status: SkinStatus) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.surfaceContainer)
            .heightIn(min = 40.dp)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(PewcepsIcons.Skincare), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Text(
            text = "Skin check-in",
            style = MaterialTheme.typography.titleSmall,
            color = colors.onSurface,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        Text(
            text = status.label,
            style = MaterialTheme.typography.bodySmall,
            color = if (status == SkinStatus.RECORDED) LocalPewcepsColors.current.success else colors.onSurfaceVariant,
        )
    }
}

/** The three face slots in a row, "Take photos" beside them. */
@Composable
private fun PhotosPart(skin: SkinCardState, actions: TodayActions) {
    val taken = skin.slots.count { it.photo != null }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        skin.slots.forEach { slot ->
            PhotoSlotView(slot, onOpen = actions.onOpenPhoto, modifier = Modifier.width(PhotoSlotWidth))
        }
        val label = "Take photos"
        val button = Modifier.weight(1f).padding(start = 4.dp)
        if (taken == 0) PrimaryButton(label, actions.onTakePhotos, button) else SecondaryButton(label, actions.onTakePhotos, button)
    }
}

/** One face slot: today's latest photo of the pose, or an empty frame, with its name under it. */
@Composable
private fun PhotoSlotView(slot: PhotoSlot, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = slot.description }, horizontalAlignment = Alignment.CenterHorizontally) {
        val frame = Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(shape)
        val photo = slot.photo
        if (photo != null) {
            PhotoThumbnail(
                photo = photo,
                modifier = frame.clickable(onClickLabel = "Open ${slot.label.lowercase()} photo", role = Role.Button) { onOpen(photo.id) },
                contentDescription = null,
            )
        } else {
            Box(frame.background(colors.surfaceContainerHigh))
        }
        Text(
            text = slot.label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** Feel for the routine the switch above picked: Normal / Changes, tags after Changes, and a note on request. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeelPart(section: RoutineSection, noteText: TextFieldState, actions: TodayActions) {
    val haptics = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val period = section.period
    val name = period.label
    var noteOpen by rememberSaveable(period) { mutableStateOf(false) }
    val showNote = noteOpen || section.note.isNotBlank()
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Feel.entries.forEach { feel ->
                ValueChip(
                    label = feel.label,
                    selected = section.feel == feel,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        actions.onFeel(period, feel)
                    },
                    modifier = Modifier.weight(1f),
                    spoken = "$name skin feels: ${feel.label}",
                    chipRole = Role.RadioButton,
                )
            }
            if (!showNote) {
                AccentTextButton(
                    text = "Note",
                    onClick = { noteOpen = true },
                    modifier = Modifier.semantics { contentDescription = "Add ${name.lowercase()} note" },
                )
            }
        }
        if (section.feel == Feel.CHANGES) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Symptom.entries.forEach { symptom ->
                    TagChip(
                        label = symptom.label,
                        selected = symptom in section.symptoms,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            actions.onSymptom(period, symptom)
                        },
                        spoken = "$name: ${symptom.label}",
                    )
                }
            }
        }
        if (showNote) {
            OutlinedTextField(
                state = noteText,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                placeholder = { Text("Anything else you noticed?") },
                textStyle = MaterialTheme.typography.bodyLarge,
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 5),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                onKeyboardAction = {
                    focusManager.clearFocus()
                    actions.onFlushNote()
                },
                shape = MaterialTheme.shapes.small,
                label = { Text("$name note") },
            )
        }
    }
}
