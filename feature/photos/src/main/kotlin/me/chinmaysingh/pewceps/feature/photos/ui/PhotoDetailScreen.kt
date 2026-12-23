package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.photos.R
import me.chinmaysingh.pewceps.feature.photos.compare.CompareTarget
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import java.time.LocalDate
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.core.ui.component.Hairline

/** A note shows its "n/200" counter from this many characters (review and detail). */
internal const val NoteCounterFrom = 180

/**
 * One photo large, with relabel, change date and delete. [onDeleted] runs after the photo is gone. For a skin photo
 * [onOpenSkinDay] adds a "Skin check-in · <date>" row that opens that day in Skincare; with null there is no such row.
 */
@Composable
fun PhotoDetail(
    onBack: () -> Unit,
    onDeleted: () -> Unit,
    onCompare: (CompareTarget) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSkinDay: ((LocalDate) -> Unit)? = null,
    viewModel: PhotoDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val confirming by viewModel.confirmingDelete.collectAsStateWithLifecycle()
    val snackbarHost = remember { SnackbarHostState() }
    var showPose by rememberSaveable { mutableStateOf(false) }
    var showDate by rememberSaveable { mutableStateOf(false) }
    var showNote by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            snackbarHost.currentSnackbarData?.dismiss()
            snackbarHost.showSnackbar(
                when (event) {
                    PhotoDetailEvent.SaveFailed -> "Couldn't save the change. Try again."
                    PhotoDetailEvent.DeleteFailed -> "Couldn't delete. Try again."
                },
            )
        }
    }
    LaunchedEffect(state) {
        when (state) {
            PhotoDetailState.Deleted -> onDeleted()
            PhotoDetailState.Gone -> onBack()
            else -> Unit
        }
    }

    val colors = MaterialTheme.colorScheme
    Box(modifier.fillMaxSize().background(colors.background)) {
        when (val s = state) {
            is PhotoDetailState.Content -> {
                DetailContent(
                    content = s,
                    onBack = onBack,
                    onPose = { showPose = true },
                    onDate = { showDate = true },
                    onNote = { showNote = true },
                    onCompare = { s.compare?.let(onCompare) },
                    onDelete = viewModel::askDelete,
                    onOpenSkinDay = onOpenSkinDay,
                )
                if (showPose) PoseSheet(selected = s.pose, onSelect = viewModel::setPose, onDismiss = { showPose = false })
                if (showDate) {
                    PhotoDatePickerDialog(
                        selected = s.date,
                        onPick = {
                            showDate = false
                            viewModel.setDate(it)
                        },
                        onCancel = { showDate = false },
                    )
                }
                if (showNote) {
                    NoteDialog(
                        initial = s.note.orEmpty(),
                        onSave = {
                            showNote = false
                            viewModel.setNote(it)
                        },
                        onCancel = { showNote = false },
                    )
                }
                if (confirming) {
                    val name = s.pose?.let { stringResource(it.nameRes) } ?: "Unlabelled"
                    AlertDialog(
                        onDismissRequest = viewModel::cancelDelete,
                        title = { Text("Delete this photo?") },
                        text = { Text("$name, ${s.dateText}, will be removed from this phone. This can't be undone.") },
                        dismissButton = { TextButton(onClick = viewModel::cancelDelete) { Text("Cancel") } },
                        confirmButton = {
                            Button(
                                onClick = viewModel::confirmDelete,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                            ) { Text("Delete") }
                        },
                    )
                }
            }
            PhotoDetailState.Error -> Column(Modifier.fillMaxSize()) {
                PhotoAppBar(title = "", onBack = onBack)
                Column(Modifier.padding(16.dp)) {
                    Text("Couldn't load this photo.", style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                    TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text("Back") }
                }
            }
            else -> Column(Modifier.fillMaxSize()) {
                PhotoAppBar(title = "", onBack = onBack)
                Box(Modifier.weight(1f).fillMaxWidth().background(colors.surfaceContainerHigh))
            }
        }
        SnackbarHost(snackbarHost, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp))
    }
}

@Composable
internal fun DetailContent(
    content: PhotoDetailState.Content,
    onBack: () -> Unit,
    onPose: () -> Unit,
    onDate: () -> Unit,
    onNote: () -> Unit,
    onCompare: () -> Unit,
    onDelete: () -> Unit,
    onOpenSkinDay: ((LocalDate) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val screen = LocalContext.current.resources.displayMetrics
    val image = rememberPhotoImage(content.file, maxOf(screen.widthPixels, screen.heightPixels))
    val poseText = content.pose?.let { stringResource(it.nameRes) }
    val poseSpoken = content.pose?.let { stringResource(it.spokenRes) }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        PhotoAppBar(title = poseText ?: "Unlabelled", onBack = onBack, modifier = Modifier.fillMaxWidth())
        Box(
            Modifier.weight(1f).widthIn(max = PhotoContentMaxWidth).fillMaxWidth().background(colors.surfaceContainerLowest),
            contentAlignment = Alignment.Center,
        ) {
            when (image) {
                is PhotoImage.Ready -> Image(
                    bitmap = image.bitmap,
                    contentDescription = "${poseSpoken ?: "Unlabelled"} photo, ${content.dateText}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                PhotoImage.Loading -> PhotoPlaceholder(missing = false, modifier = Modifier.fillMaxSize())
                PhotoImage.Missing -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(painterResource(PhotoIcons.ImageNotSupported), contentDescription = null, modifier = Modifier.size(24.dp), tint = colors.onSurfaceVariant)
                    Text("This photo's file is missing.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
        }
        Column(Modifier.widthIn(max = PhotoContentMaxWidth).fillMaxWidth().navigationBarsPadding()) {
            Hairline(inset = 0.dp)
            InfoRow("Pose", poseText ?: "Not set", valueMuted = poseText == null, spoken = "Pose, ${poseSpoken ?: "not set"}. Change", onClick = onPose)
            Hairline()
            InfoRow("Date", content.dateText, valueMuted = false, spoken = "Date, ${content.dateText}. Change", onClick = onDate)
            Hairline()
            // A skin photo links to its day's check-ins by date (plan decision 4); no link without a target to open.
            if (onOpenSkinDay != null && content.pose?.group == PoseGroup.SKIN) {
                val checkIn = stringResource(R.string.skin_check_in_row, content.dateText)
                InfoRow(
                    checkIn,
                    "",
                    valueMuted = false,
                    spoken = stringResource(R.string.skin_check_in_spoken, content.dateText),
                    onClick = { onOpenSkinDay(content.date) },
                )
                Hairline()
            }
            if (content.compare != null) {
                val compareLabel = stringResource(R.string.compare_action)
                InfoRow(compareLabel, "", valueMuted = false, spoken = stringResource(R.string.compare_detail_row_spoken), onClick = onCompare)
                Hairline()
            }
            if (content.note != null) {
                Text(
                    content.note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                )
                Hairline()
            }
            val noteAction = stringResource(if (content.note == null) R.string.note_add else R.string.note_edit)
            Row(
                Modifier.fillMaxWidth().combinedClick(onNote).heightIn(min = 56.dp).padding(start = 16.dp, end = 12.dp)
                    .semantics(mergeDescendants = true) { role = Role.Button; contentDescription = noteAction },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(noteAction, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
                Icon(
                    painterResource(PewcepsIcons.ChevronRight),
                    contentDescription = null,
                    modifier = Modifier.padding(start = 8.dp).size(20.dp),
                    tint = colors.onSurfaceVariant,
                )
            }
            Hairline()
            Row(
                Modifier.fillMaxWidth().combinedClick(onDelete).heightIn(min = 56.dp).padding(horizontal = 16.dp)
                    .semantics { role = Role.Button; contentDescription = "Delete photo" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Delete photo", style = MaterialTheme.typography.bodyLarge, color = colors.error)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClick(onClick: () -> Unit): Modifier = combinedClickable(onClick = onClick)

@Composable
private fun InfoRow(label: String, value: String, valueMuted: Boolean, spoken: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().combinedClick(onClick).heightIn(min = 56.dp).padding(start = 16.dp, end = 12.dp)
            .semantics(mergeDescendants = true) { role = Role.Button; contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge, color = if (valueMuted) colors.onSurfaceVariant else colors.onSurface)
        Icon(
            painterResource(PewcepsIcons.ChevronRight),
            contentDescription = null,
            modifier = Modifier.padding(start = 8.dp).size(20.dp),
            tint = colors.onSurfaceVariant,
        )
    }
}

/** Small dialog to add, change or clear the note: the same 200-character field as the review. Blank clears it. */
@Composable
private fun NoteDialog(initial: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
    val state = rememberTextFieldState(initial)
    val length = state.text.length
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.note_dialog_title)) },
        text = {
            OutlinedTextField(
                state = state,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.note_hint)) },
                inputTransformation = InputTransformation.maxLength(ProgressPhoto.MaxNoteLength),
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 4),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                supportingText = {
                    if (length >= NoteCounterFrom) {
                        Text(stringResource(R.string.review_note_counter, length, ProgressPhoto.MaxNoteLength))
                    }
                },
            )
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.note_cancel)) } },
        confirmButton = { TextButton(onClick = { onSave(state.text.toString()) }) { Text(stringResource(R.string.note_save)) } },
    )
}
