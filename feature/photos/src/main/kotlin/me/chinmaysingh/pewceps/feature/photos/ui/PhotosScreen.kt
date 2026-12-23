package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.photos.R
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.core.ui.component.Hairline

/**
 * Photos home. [onTakePhoto] opens the camera, given the library chip that is on (null for All); [onLabel] opens Label photos with the
 * picked Uris (as strings), or with an empty list for the photos that have no pose. [onSkincareCheckIn], when provided, adds a
 * shortcut to today's skincare check-in inside the "+" sheet.
 */
@Composable
fun Photos(
    onBack: () -> Unit,
    onTakePhoto: (PoseGroup?) -> Unit,
    onOpenPhoto: (String) -> Unit,
    onLabel: (List<String>) -> Unit,
    onCompare: (Pose) -> Unit,
    modifier: Modifier = Modifier,
    onOpenCheckInSettings: () -> Unit = {},
    onSkincareCheckIn: (() -> Unit)? = null,
    viewModel: PhotosViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbarHost = remember { SnackbarHostState() }
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) onLabel(uris.map { it.toString() })
    }
    val import = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(message) {
        val text = when (message) {
            PhotosMessage.PhotoDeleted -> "Photo deleted"
            PhotosMessage.ImportFailed -> "Couldn't import photos. Try again."
            null -> return@LaunchedEffect
        }
        viewModel.messageShown()
        snackbarHost.currentSnackbarData?.dismiss()
        snackbarHost.showSnackbar(text)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val text = when (event) {
                is PhotosEvent.Deleted -> context.resources.getQuantityString(R.plurals.label_deleted, event.count, event.count)
                PhotosEvent.DeleteFailed -> context.getString(R.string.label_delete_failed)
            }
            snackbarHost.currentSnackbarData?.dismiss()
            snackbarHost.showSnackbar(text)
        }
    }
    // System back leaves selection mode first, and only then the page.
    BackHandler(enabled = state.selection.active, onBack = viewModel::exitSelection)

    PhotosScreen(
        state = state,
        snackbarHost = snackbarHost,
        onBack = onBack,
        onAdd = { showAdd = true },
        onSelectGroup = { viewModel.selectGroup(it?.key) },
        onSelectFilter = { viewModel.selectFilter(it.key) },
        onToggleStack = { viewModel.setStacked(!state.stacked) },
        onOpenStack = viewModel::openStack,
        onOpenPhoto = onOpenPhoto,
        onLabel = { onLabel(emptyList()) },
        // With the Skin chip on, the camera opens on the face poses; Body and All open the body rail.
        onTakePhoto = { onTakePhoto(state.group) },
        onImport = import,
        onRetry = viewModel::retry,
        onCompare = onCompare,
        onOpenCheckInSettings = onOpenCheckInSettings,
        onStartSelecting = viewModel::startSelecting,
        onToggleSelected = viewModel::toggleSelected,
        onExitSelection = viewModel::exitSelection,
        onDelete = { showDelete = true },
        modifier = modifier,
    )

    if (!state.selection.active) state.openStack?.let { StackSheet(it, onOpenPhoto, onDismiss = viewModel::closeStack) }

    if (showDelete && state.selection.active && state.selection.count > 0) {
        DeletePhotosDialog(
            count = state.selection.count,
            onConfirm = {
                showDelete = false
                viewModel.deleteSelected()
            },
            onDismiss = { showDelete = false },
        )
    }

    if (showAdd) {
        PhotosAddSheet(
            onDismiss = { showAdd = false },
            onTakePhoto = {
                showAdd = false
                onTakePhoto(state.group)
            },
            onImport = {
                showAdd = false
                import()
            },
            onSkincareCheckIn = onSkincareCheckIn?.let { open ->
                {
                    showAdd = false
                    open()
                }
            },
        )
    }
}

@Composable
internal fun PhotosAddSheet(
    onDismiss: () -> Unit,
    onTakePhoto: () -> Unit,
    onImport: () -> Unit,
    onSkincareCheckIn: (() -> Unit)? = null,
) {
    PhotoSheet(onDismiss = onDismiss) {
        SheetRow(
            title = "Take photo",
            subtitle = "Camera with pose guide and overlay",
            icon = PhotoIcons.PhotoCamera,
            onClick = onTakePhoto,
        )
        Hairline()
        SheetRow(
            title = "Import from gallery",
            subtitle = "Pick several, then label them",
            icon = PhotoIcons.AddPhotoAlternate,
            onClick = onImport,
        )
        if (onSkincareCheckIn != null) {
            Hairline()
            SheetRow(
                title = stringResource(R.string.photo_add_skincare_title),
                subtitle = stringResource(R.string.photo_add_skincare_subtitle),
                icon = PewcepsIcons.Skincare,
                onClick = onSkincareCheckIn,
            )
        }
    }
}

@Composable
internal fun PhotosScreen(
    state: PhotosUiState,
    snackbarHost: SnackbarHostState,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onSelectFilter: (PhotoFilter) -> Unit,
    onOpenPhoto: (String) -> Unit,
    onLabel: () -> Unit,
    onTakePhoto: () -> Unit,
    onImport: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectGroup: (PoseGroup?) -> Unit = {},
    onCompare: (Pose) -> Unit = {},
    onOpenCheckInSettings: () -> Unit = {},
    onToggleStack: () -> Unit = {},
    onOpenStack: (String) -> Unit = {},
    onStartSelecting: (String) -> Unit = {},
    onToggleSelected: (String) -> Unit = {},
    onExitSelection: () -> Unit = {},
    onDelete: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    var showPoses by rememberSaveable { mutableStateOf(false) }
    val openPoses = { showPoses = true }
    Box(modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize()) {
            if (state.selection.active) {
                SelectionAppBar(state.selection, onClose = onExitSelection, onDelete = onDelete)
            } else PhotoAppBar(title = "Progress photos", onBack = onBack) {
                val comparePose = state.comparePose
                if (comparePose != null) {
                    val compareLabel = stringResource(R.string.compare_action)
                    IconButton(
                        onClick = { onCompare(comparePose) },
                        modifier = Modifier.size(48.dp).semantics { contentDescription = compareLabel },
                    ) {
                        Icon(painterResource(PewcepsIcons.Compare), contentDescription = null, tint = colors.onSurface)
                    }
                }
                IconButton(onClick = onAdd, modifier = Modifier.size(48.dp).semantics { contentDescription = "Add photos" }) {
                    Icon(painterResource(PewcepsIcons.Add), contentDescription = null, tint = colors.onSurface)
                }
                PhotosOverflowMenu(onOpenCheckInSettings)
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = PhotoContentMaxWidth).fillMaxSize()) {
                    when (val body = state.body) {
                        PhotosBody.Loading -> PhotoFilters(state, onSelectGroup, onSelectFilter, openPoses, onToggleStack)
                        PhotosBody.Empty -> EmptyPhotos(onTakePhoto, onImport)
                        PhotosBody.Error -> {
                            PhotoFilters(state, onSelectGroup, onSelectFilter, openPoses, onToggleStack)
                            Message("Couldn't load your photos.", null, "Try again", onRetry)
                        }
                        PhotosBody.EmptyFilter -> {
                            PhotoFilters(state, onSelectGroup, onSelectFilter, openPoses, onToggleStack)
                            val name = when (val f = state.filter) {
                                is PhotoFilter.Of -> stringResource(f.pose.nameRes)
                                else -> when (state.group) {
                                    PoseGroup.BODY -> "body"
                                    PoseGroup.SKIN -> "skin"
                                    null -> ""
                                }
                            }
                            Message(
                                if (name.isEmpty()) "No photos yet" else "No $name photos yet",
                                "Tap + to take or import one.",
                                null,
                                {},
                            )
                        }
                        is PhotosBody.Content -> PhotoGrid(
                            state, body, onSelectGroup, onSelectFilter, openPoses, onToggleStack, onOpenPhoto, onOpenStack, onLabel,
                            onStartSelecting, onToggleSelected,
                        )
                    }
                }
            }
        }
        val showCapture = !state.selection.active && (state.body is PhotosBody.Content || state.body == PhotosBody.EmptyFilter)
        if (showCapture) {
            CaptureButton(onTakePhoto, Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 16.dp, bottom = 16.dp))
        }
        // The snackbar rides above the capture button, so it never covers it.
        SnackbarHost(
            snackbarHost,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (showCapture) CaptureClearance else 16.dp),
        )
    }
    if (showPoses) {
        PosePickerSheet(
            state,
            onSelect = {
                showPoses = false
                onSelectFilter(it)
            },
            onDismiss = { showPoses = false },
        )
    }
}

/** The app bar's "more" menu: Check-in settings. */
@Composable
private fun PhotosOverflowMenu(onOpenCheckInSettings: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val description = stringResource(R.string.menu_more_description)
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(48.dp).semantics { contentDescription = description }) {
            Icon(painterResource(PewcepsIcons.MoreVert), contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_checkin_settings)) },
                onClick = {
                    open = false
                    onOpenCheckInSettings()
                },
            )
        }
    }
}

/** Space the grid keeps free at its end so the capture button never hides the last row: 56 dp button + 16 + 16. */
private val CaptureClearance = 88.dp

/**
 * The quick-capture button: a round amber camera button at the bottom end that opens the camera at once.
 * Import stays in the + menu. Flat like every surface here (no shadow), 56 dp, announced as "Take photo".
 */
@Composable
private fun CaptureButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.capture_button_label)
    FloatingActionButton(
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = label },
        shape = CircleShape,
        containerColor = colors.primary,
        contentColor = colors.onPrimary,
        elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
    ) {
        Icon(painterResource(PhotoIcons.PhotoCamera), contentDescription = null)
    }
}

@Composable
private fun PhotoGrid(
    state: PhotosUiState,
    content: PhotosBody.Content,
    onSelectGroup: (PoseGroup?) -> Unit,
    onSelectFilter: (PhotoFilter) -> Unit,
    onOpenPoses: () -> Unit,
    onToggleStack: () -> Unit,
    onOpenPhoto: (String) -> Unit,
    onOpenStack: (String) -> Unit,
    onLabel: () -> Unit,
    onStartSelecting: (String) -> Unit,
    onToggleSelected: (String) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val selecting = state.selection.active
    // One State for every tile: a tile reads it through derivedStateOf, so a tap redraws only the tiles that change.
    val selection = rememberUpdatedState(state.selection.ids).takeIf { selecting }
    val span: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 104.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + CaptureClearance,
        ),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(key = "chips", span = span, contentType = "chips") {
            // The chip row carries its own 16 dp gutters, so pull it back out of the grid's.
            PhotoFilters(state, onSelectGroup, onSelectFilter, onOpenPoses, onToggleStack, Modifier.layoutOutsideGutters())
        }
        content.banner?.let { banner ->
            item(key = "banner", span = span, contentType = "banner") {
                Column {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics(mergeDescendants = true) { contentDescription = "$banner. Label" },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painterResource(PhotoIcons.LabelOff),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            banner,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f).padding(start = 12.dp),
                        )
                        TextButton(onClick = onLabel, modifier = Modifier.heightIn(min = 48.dp)) { Text("Label") }
                    }
                    Hairline(inset = 0.dp)
                }
            }
        }
        content.days.forEach { day ->
            item(key = "day-${day.key}", span = span, contentType = "header") { DateHeader(day.label, day.count) }
            items(day.items, key = { it.key }, contentType = { "thumb" }) { item ->
                val startSelecting = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onStartSelecting(item.key)
                }
                when (item) {
                    is SingleItem -> PhotoThumb(
                        tile = item.tile,
                        onClick = { if (selecting) onToggleSelected(item.key) else onOpenPhoto(item.tile.id) },
                        modifier = Modifier.aspectSquare(),
                        selection = selection,
                        onLongClick = startSelecting,
                        onSelect = if (selecting) null else ({ onStartSelecting(item.key) }),
                    )
                    is StackItem -> PhotoThumb(
                        tile = item.cover,
                        onClick = { if (selecting) onToggleSelected(item.key) else onOpenStack(item.key) },
                        modifier = Modifier.aspectSquare(),
                        selection = selection,
                        stackCount = item.count,
                        tileIds = item.photoIds,
                        onLongClick = startSelecting,
                        onSelect = if (selecting) null else ({ onStartSelecting(item.key) }),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyPhotos(onTakePhoto: () -> Unit, onImport: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(PhotoIcons.PhotoCamera), contentDescription = null, modifier = Modifier.size(24.dp), tint = colors.onSurfaceVariant)
        Text("No progress photos yet", style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
        Text(
            "Take one with the camera, or import from your gallery.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onTakePhoto, modifier = Modifier.heightIn(min = 48.dp)) { Text("Take photo") }
            OutlinedButton(onClick = onImport, modifier = Modifier.heightIn(min = 48.dp)) { Text("Import") }
        }
    }
}

@Composable
private fun Message(title: String, detail: String?, action: String?, onAction: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        if (action != null) TextButton(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) { Text(action) }
    }
}
