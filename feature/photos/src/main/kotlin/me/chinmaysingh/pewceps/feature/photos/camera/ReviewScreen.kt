package me.chinmaysingh.pewceps.feature.photos.camera

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors
import me.chinmaysingh.pewceps.feature.photos.R
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.feature.photos.ui.NoteCounterFrom
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoAppBar
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoContentMaxWidth
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoDatePickerDialog
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoIcons
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoImage
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoPlaceholder
import me.chinmaysingh.pewceps.feature.photos.ui.ValueChip
import me.chinmaysingh.pewceps.feature.photos.ui.nameRes
import me.chinmaysingh.pewceps.feature.photos.ui.rememberPhotoImage
import me.chinmaysingh.pewceps.feature.photos.ui.spokenRes
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoDates
import java.time.Clock
import java.time.LocalDate

private val ReviewPhotoWidth = 225.dp

/** Decode size of the 48 dp strip thumbnails. */
private const val StripThumbPx = 160

/** Everything the review screen can ask for, so the screen takes one parameter instead of eleven. */
internal class ReviewActions(
    val onDraftPose: (Pose) -> Unit,
    val onDraftDate: (LocalDate) -> Unit,
    val onDraftNote: (String) -> Unit,
    val onRetake: () -> Unit,
    val onSave: () -> Unit,
    /** Strip tap: a saved photo's id, or null for the unsaved shot. */
    val onView: (String?) -> Unit,
    val onRelabel: (id: String, pose: Pose) -> Unit,
    val onSavedDate: (id: String, date: LocalDate) -> Unit,
    val onSavedNote: (id: String, text: String) -> Unit,
    val onDelete: (id: String) -> Unit,
    val onDone: () -> Unit,
)

/**
 * The review (design m3b sections 2 and 1b). It covers the live camera, which needs no second route. Two views of one screen:
 * the shot just taken ([ReviewFocus.Draft], nothing is written until Save; Retake and back throw it away) and a photo already
 * saved on this visit ([ReviewFocus.Saved], every edit is written at once; Delete and Done). A strip of the visit's shots
 * switches between them, and the pose is a row of chips so a relabel is one tap.
 */
@Composable
internal fun ReviewScreen(
    focus: ReviewFocus,
    draft: ReviewDraft?,
    session: List<ProgressPhoto>,
    poses: List<Pose>,
    saving: Boolean,
    actions: ReviewActions,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val saved = (focus as? ReviewFocus.Saved)?.photo
    val pose = saved?.pose ?: draft?.pose
    val date = saved?.date ?: draft?.date ?: LocalDate.now()
    var showDate by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable(saved?.id) { mutableStateOf(false) }
    // Swallow touches so nothing reaches the camera underneath.
    Column(modifier.fillMaxSize().background(colors.background).pointerInput(Unit) {}) {
        PhotoAppBar(
            title = stringResource(if (saved == null) R.string.review_title else R.string.session_title),
            onBack = if (saved == null) actions.onRetake else actions.onDone,
        )
        if (session.isNotEmpty()) {
            ReviewStrip(session = session, draft = draft, selectedId = saved?.id, onView = actions.onView)
        }
        // A new key per photo, so the pose row and the note field start fresh for each.
        key(saved?.id ?: "draft") {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.widthIn(max = PhotoContentMaxWidth).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (saved != null) SavedPhoto(saved) else if (draft != null) DraftPhoto(draft)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.surface,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, colors.outlineVariant),
                    ) {
                        Column {
                            PoseChipsRow(
                                poses = poses,
                                selected = pose,
                                onSelect = { if (saved != null) actions.onRelabel(saved.id, it) else actions.onDraftPose(it) },
                            )
                            Hairline()
                            DateRow(date, onClick = { showDate = true })
                            Hairline()
                            val note = saved?.note ?: draft?.note.orEmpty()
                            NoteRow(
                                initial = note,
                                showCounter = note.length >= NoteCounterFrom,
                                length = note.length,
                                onNote = { if (saved != null) actions.onSavedNote(saved.id, it) else actions.onDraftNote(it) },
                            )
                        }
                    }
                    if (draft?.tiltDeg != null && saved == null && pose != null) {
                        Text(
                            stringResource(R.string.review_angle_caption, stringResource(pose.nameRes)),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        Hairline(inset = 0.dp)
        Row(
            Modifier.fillMaxWidth().background(colors.background).navigationBarsPadding().imePadding()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (saved == null) {
                OutlinedButton(
                    onClick = actions.onRetake,
                    enabled = !saving,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.review_retake)) }
                Button(
                    onClick = actions.onSave,
                    enabled = !saving,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.review_save)) }
            } else {
                OutlinedButton(
                    onClick = { confirmDelete = true },
                    shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.session_delete)) }
                Button(
                    onClick = actions.onDone,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.session_done)) }
            }
        }
    }
    if (showDate) {
        PhotoDatePickerDialog(
            selected = date,
            onPick = {
                showDate = false
                if (saved != null) actions.onSavedDate(saved.id, it) else actions.onDraftDate(it)
            },
            onCancel = { showDate = false },
        )
    }
    if (confirmDelete && saved != null) {
        val clock = remember { Clock.systemDefaultZone() }
        val name = saved.pose?.let { stringResource(it.nameRes) } ?: "Photo"
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.session_delete_title)) },
            text = { Text(stringResource(R.string.session_delete_body, name, PhotoDates.shortDate(saved.date, clock))) },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.session_cancel)) } },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        actions.onDelete(saved.id)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                ) { Text(stringResource(R.string.session_delete)) }
            },
        )
    }
}

/** Every shot of this visit, oldest first, the unsaved one last and marked "New". The one on screen has a primary border. */
@Composable
private fun ReviewStrip(session: List<ProgressPhoto>, draft: ReviewDraft?, selectedId: String?, onView: (String?) -> Unit) {
    val selectedIndex = if (selectedId != null) session.indexOfFirst { it.id == selectedId } else session.size
    val listState = rememberLazyListState()
    LaunchedEffect(selectedIndex) { listState.scrollIntoView(selectedIndex) }
    val count = session.size + if (draft != null) 1 else 0
    LazyRow(
        modifier = Modifier.fillMaxWidth().height(56.dp),
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(session, key = { it.id }) { photo ->
            val index = session.indexOf(photo)
            val pose = photo.pose?.let { stringResource(it.nameRes) } ?: ""
            val image = rememberPhotoImage(photo.file, StripThumbPx)
            StripTile(
                bitmap = (image as? PhotoImage.Ready)?.bitmap,
                selected = photo.id == selectedId,
                description = stringResource(R.string.session_thumb_description, pose, index + 1, count),
                onClick = { onView(photo.id) },
            )
        }
        if (draft != null) {
            item(key = "draft") {
                val bitmap = rememberCapturedImage(draft.shot, StripThumbPx)
                StripTile(
                    bitmap = bitmap,
                    selected = selectedId == null,
                    description = stringResource(R.string.session_new_description),
                    onClick = { onView(null) },
                    pill = stringResource(R.string.session_new),
                )
            }
        }
    }
}

@Composable
private fun StripTile(bitmap: ImageBitmap?, selected: Boolean, description: String, onClick: () -> Unit, pill: String? = null) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.extraSmall
    Box(
        Modifier
            .size(48.dp)
            .clip(shape)
            .background(colors.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = description
                this.selected = selected
            },
    ) {
        if (bitmap != null) Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (pill != null) {
            Text(
                pill,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurface,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(2.dp)
                    .background(colors.surfaceContainer, MaterialTheme.shapes.extraSmall)
                    .padding(horizontal = 4.dp),
            )
        }
        Box(Modifier.fillMaxSize().border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, shape))
    }
}

@Composable
private fun DraftPhoto(draft: ReviewDraft) {
    val target = with(LocalDensity.current) { (ReviewPhotoWidth * 4 / 3).roundToPx() }
    val image = rememberCapturedImage(draft.shot, target)
    val spoken = stringResource(draft.pose.spokenRes)
    ReviewPhotoFrame(image, stringResource(R.string.review_photo_description, spoken), missing = false)
}

@Composable
private fun SavedPhoto(photo: ProgressPhoto) {
    val target = with(LocalDensity.current) { (ReviewPhotoWidth * 4 / 3).roundToPx() }
    val image = rememberPhotoImage(photo.file, target)
    val spoken = photo.pose?.let { stringResource(it.spokenRes) } ?: ""
    ReviewPhotoFrame((image as? PhotoImage.Ready)?.bitmap, stringResource(R.string.session_photo_description, spoken), missing = image is PhotoImage.Missing)
}

@Composable
private fun ReviewPhotoFrame(image: ImageBitmap?, description: String, missing: Boolean) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .width(ReviewPhotoWidth)
            .aspectRatio(3f / 4f)
            .clip(MaterialTheme.shapes.medium)
            .background(colors.surfaceContainerLowest),
    ) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = description,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (missing) {
            PhotoPlaceholder(missing = true, modifier = Modifier.fillMaxSize())
        }
    }
}

/** The pose as one chip per pose of the visit, one tap to relabel (replaces the Pose row and the Pose sheet on this screen). */
@Composable
private fun PoseChipsRow(poses: List<Pose>, selected: Pose?, onSelect: (Pose) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = ((selected?.let(poses::indexOf) ?: 0) - 1).coerceAtLeast(0))
    val group = stringResource(R.string.review_row_pose)
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(group, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface, modifier = Modifier.padding(horizontal = 16.dp))
        LazyRow(
            modifier = Modifier.fillMaxWidth().height(48.dp).selectableGroup().semantics { contentDescription = group },
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(poses, key = { it.key }) { pose ->
                ValueChip(
                    label = stringResource(pose.nameRes),
                    selected = pose == selected,
                    onClick = { onSelect(pose) },
                    modifier = Modifier.semantics { role = Role.RadioButton },
                )
            }
        }
    }
}

@Composable
private fun DateRow(date: LocalDate, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val clock = remember { Clock.systemDefaultZone() }
    val text = if (date == LocalDate.now(clock)) {
        stringResource(R.string.review_date_today, PhotoDates.shortDate(date, clock))
    } else {
        PhotoDates.fullDate(date, clock)
    }
    ReviewRow(onClick = onClick, spoken = stringResource(R.string.review_date_description, text)) {
        Icon(painterResource(PewcepsIcons.CalendarToday), contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        Text(
            stringResource(R.string.review_row_date),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onSurface,
            modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
        // The accent marks a value that can be tapped.
        Text(text, style = MaterialTheme.typography.bodyLarge, color = colors.primary)
    }
}

/** A 56 dp tappable row. One node for TalkBack, spoken as [spoken]. */
@Composable
private fun ReviewRow(onClick: () -> Unit, spoken: String, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * The note: one multi-line field in the card, three lines visible at most, [ProgressPhoto.MaxNoteLength] characters at
 * most. The counter shows only near the limit. The text lives in a [androidx.compose.foundation.text.input.TextFieldState]
 * so typing never recomposes the rest of the screen; each change is passed on to [onNote].
 */
@Composable
private fun NoteRow(initial: String, showCounter: Boolean, length: Int, onNote: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val hint = stringResource(R.string.review_note_hint)
    val state = rememberTextFieldState(initial)
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.collect(onNote) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(PhotoIcons.Notes), contentDescription = null, modifier = Modifier.padding(top = 2.dp).size(20.dp), tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            BasicTextField(
                state = state,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                inputTransformation = InputTransformation.maxLength(ProgressPhoto.MaxNoteLength),
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 3),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                decorator = { inner ->
                    Box {
                        if (state.text.isEmpty()) {
                            Text(hint, style = MaterialTheme.typography.bodyLarge, color = LocalPewcepsColors.current.textSuggested)
                        }
                        inner()
                    }
                },
            )
            if (showCounter) {
                Text(
                    stringResource(R.string.review_note_counter, length, ProgressPhoto.MaxNoteLength),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.End).padding(top = 4.dp),
                )
            }
        }
    }
}
