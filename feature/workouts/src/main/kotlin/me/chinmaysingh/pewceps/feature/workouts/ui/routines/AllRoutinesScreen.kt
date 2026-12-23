package me.chinmaysingh.pewceps.feature.workouts.ui.routines

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsSpacing
import me.chinmaysingh.pewceps.feature.workouts.R
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineFolder
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineSummary

private val ContentMaxWidth = 600.dp
private val TouchTarget = 48.dp
private val RowMinHeight = 56.dp

/** Everything the All routines screen can ask for. Defaults do nothing so a test sets only what it checks. */
class AllRoutinesActions(
    val onBack: () -> Unit = {},
    val onQueryChange: (String) -> Unit = {},
    val onEditingChange: (Boolean) -> Unit = {},
    val onOpenRoutine: (String) -> Unit = {},
    val onNewRoutine: () -> Unit = {},
    val onCreateFolder: (String) -> Unit = {},
    val onRenameFolder: (String, String) -> Unit = { _, _ -> },
    val onDeleteFolder: (String) -> Unit = {},
    val onMoveRoutineToFolder: (String, String?) -> Unit = { _, _ -> },
    val onDeleteRoutine: (String) -> Unit = {},
    val onMoveRoutineBy: (String, Int) -> Unit = { _, _ -> },
    val onMoveFolderBy: (String, Int) -> Unit = { _, _ -> },
    val onRoutineDragOver: (String, String) -> Unit = { _, _ -> },
    val onFolderDragStart: (String) -> Unit = {},
    val onFolderDragOver: (String, String) -> Unit = { _, _ -> },
    val onDragEnd: () -> Unit = {},
    val onDragCancel: () -> Unit = {},
)

@Composable
fun AllRoutinesScreenRoot(
    onBack: () -> Unit,
    onOpenRoutine: (String) -> Unit,
    onNewRoutine: () -> Unit,
    viewModel: AllRoutinesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val actions = remember(viewModel, onBack, onOpenRoutine, onNewRoutine) {
        AllRoutinesActions(
            onBack = onBack,
            onQueryChange = viewModel::onQueryChange,
            onEditingChange = viewModel::onEditingChange,
            onOpenRoutine = onOpenRoutine,
            onNewRoutine = onNewRoutine,
            onCreateFolder = viewModel::createFolder,
            onRenameFolder = viewModel::renameFolder,
            onDeleteFolder = viewModel::deleteFolder,
            onMoveRoutineToFolder = viewModel::moveRoutineToFolder,
            onDeleteRoutine = viewModel::deleteRoutine,
            onMoveRoutineBy = viewModel::moveRoutineBy,
            onMoveFolderBy = viewModel::moveFolderBy,
            onRoutineDragOver = viewModel::onRoutineDragOver,
            onFolderDragStart = viewModel::onFolderDragStart,
            onFolderDragOver = viewModel::onFolderDragOver,
            onDragEnd = viewModel::onDragEnd,
            onDragCancel = viewModel::onDragCancel,
        )
    }
    AllRoutinesScreen(state, actions)
}

private sealed interface RoutinesDialog {
    data object NewFolder : RoutinesDialog
    data class RenameFolder(val folder: RoutineFolder) : RoutinesDialog
    data class DeleteFolder(val folder: RoutineFolder) : RoutinesDialog
    data class MoveRoutine(val routine: RoutineSummary) : RoutinesDialog
    data class DeleteRoutine(val routine: RoutineSummary) : RoutinesDialog
}

/** All routines: search, unfiled routines then folders, and an Edit mode with drag handles. */
@Composable
fun AllRoutinesScreen(state: AllRoutinesUiState, actions: AllRoutinesActions, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    var dialog by remember { mutableStateOf<RoutinesDialog?>(null) }
    Column(modifier.fillMaxSize().background(colors.background)) {
        AppBar(state, actions, onNewFolder = { dialog = RoutinesDialog.NewFolder })
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = ContentMaxWidth).fillMaxSize()) {
                when {
                    !state.loaded -> LoadingState()
                    state.totalCount == 0 && !state.hasFolders -> MessageState(
                        title = stringResource(R.string.routines_empty_title),
                        body = stringResource(R.string.routines_empty_body),
                        action = stringResource(R.string.routines_new),
                        onAction = actions.onNewRoutine,
                    )
                    else -> {
                        if (!state.editing) SearchField(state.query, actions.onQueryChange)
                        val results = state.searchResults
                        when {
                            results != null && results.isEmpty() -> MessageState(
                                title = stringResource(R.string.routines_no_results_title),
                                body = stringResource(R.string.routines_no_results_body),
                                action = null,
                                onAction = {},
                            )
                            results != null -> SearchResultList(results, actions.onOpenRoutine, onMenu = { dialog = it })
                            else -> SectionList(state, actions, onDialog = { dialog = it })
                        }
                    }
                }
            }
        }
    }
    dialog?.let { current -> RoutinesDialogs(current, state, actions, onDismiss = { dialog = null }) }
}

@Composable
private fun AppBar(state: AllRoutinesUiState, actions: AllRoutinesActions, onNewFolder: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val backLabel = stringResource(R.string.routines_back)
    val addLabel = stringResource(R.string.routines_add)
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp).padding(horizontal = PewcepsSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = actions.onBack, modifier = Modifier.size(TouchTarget).semantics { contentDescription = backLabel }) {
            Icon(painterResource(PewcepsIcons.ArrowBack), contentDescription = null, tint = colors.onSurface)
        }
        Text(
            text = stringResource(R.string.routines_all_title),
            style = MaterialTheme.typography.titleLarge,
            color = colors.onSurface,
            modifier = Modifier.weight(1f).padding(start = PewcepsSpacing.xs).semantics { heading() },
        )
        if (!state.editing) {
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(TouchTarget).semantics { contentDescription = addLabel }) {
                    Icon(painterResource(PewcepsIcons.Add), contentDescription = null, tint = colors.onSurface)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.routines_new)) },
                        onClick = { menuOpen = false; actions.onNewRoutine() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.routines_new_folder)) },
                        onClick = { menuOpen = false; onNewFolder() },
                    )
                }
            }
        }
        if (state.totalCount > 0 || state.hasFolders) {
            TextButton(onClick = { actions.onEditingChange(!state.editing) }) {
                Text(stringResource(if (state.editing) R.string.routines_done else R.string.routines_edit))
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val hint = stringResource(R.string.routines_search_hint)
    val clearLabel = stringResource(R.string.routines_search_clear)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PewcepsSpacing.l)
            .height(TouchTarget)
            .clip(CircleShape)
            .background(colors.surfaceContainerHigh)
            .padding(start = PewcepsSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(PewcepsIcons.Search), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            modifier = Modifier.weight(1f).padding(horizontal = PewcepsSpacing.s).semantics { contentDescription = hint },
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(TouchTarget).semantics { contentDescription = clearLabel }) {
                Icon(painterResource(PewcepsIcons.Close), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun SearchResultList(results: List<RoutineSummary>, onOpen: (String) -> Unit, onMenu: (RoutinesDialog) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
        itemsIndexed(results, key = { _, r -> "s|${r.id}" }) { _, routine ->
            RoutineRow(
                routine = routine,
                editing = false,
                hasFolders = true,
                onOpen = { onOpen(routine.id) },
                onMove = { onMenu(RoutinesDialog.MoveRoutine(routine)) },
                onDelete = { onMenu(RoutinesDialog.DeleteRoutine(routine)) },
            )
        }
    }
}

// Lazy item keys are plain strings: "r|<folder id or ->|<routine id>", "f|<folder id>", "h|none" (No folder header), "e|<folder id>".
private fun routineKey(folderId: String?, id: String) = "r|${folderId ?: "-"}|$id"

private fun folderKey(id: String) = "f|$id"

/** Moves the dragged row by finger position. Rows only swap with rows of the same kind and section. */
private class DragController(val listState: LazyListState, val actions: () -> AllRoutinesActions) {
    var draggedKey by mutableStateOf<String?>(null)
    var pointerY by mutableFloatStateOf(0f)

    private fun infoFor(key: Any?) = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    fun start(key: String) {
        val info = infoFor(key) ?: return
        draggedKey = key
        pointerY = info.offset + info.size / 2f
        if (key.startsWith("f|")) actions().onFolderDragStart(key.removePrefix("f|"))
    }

    fun drag(delta: Float) {
        val key = draggedKey ?: return
        pointerY += delta
        val parts = key.split('|')
        val target = listState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
            val k = item.key as? String ?: return@firstOrNull false
            if (k == key || pointerY < item.offset || pointerY >= item.offset + item.size) return@firstOrNull false
            val p = k.split('|')
            p[0] == parts[0] && (parts[0] == "f" || p[1] == parts[1])
        }?.key as? String ?: return
        val tp = target.split('|')
        if (parts[0] == "f") actions().onFolderDragOver(parts[1], tp[1]) else actions().onRoutineDragOver(parts[2], tp[2])
    }

    fun end() {
        draggedKey = null
        actions().onDragEnd()
    }

    fun cancel() {
        draggedKey = null
        actions().onDragCancel()
    }

    /** How far the dragged row sits from where the list laid it out, so it follows the finger. */
    fun translationOf(key: String): Float {
        if (key != draggedKey) return 0f
        val info = infoFor(key) ?: return 0f
        return pointerY - (info.offset + info.size / 2f)
    }
}

@Composable
private fun SectionList(state: AllRoutinesUiState, actions: AllRoutinesActions, onDialog: (RoutinesDialog) -> Unit) {
    val listState = rememberLazyListState()
    val latestActions = rememberUpdatedState(actions)
    val drag = remember(listState) { DragController(listState) { latestActions.value } }
    val colors = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
        if (state.editing) {
            item(key = "hint") {
                Text(
                    stringResource(R.string.routines_edit_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.s),
                )
            }
        }
        state.sections.forEach { section ->
            val folder = section.folder
            if (folder == null) {
                if (state.hasFolders) {
                    item(key = "h|none") {
                        SectionHeader(stringResource(R.string.routines_no_folder), section.routines.size)
                    }
                }
            } else {
                val key = folderKey(folder.id)
                val index = state.folders.indexOfFirst { it.id == folder.id }
                item(key = key) {
                    val dragging = drag.draggedKey == key
                    FolderHeader(
                        folder = folder,
                        count = section.routines.size,
                        editing = state.editing,
                        dragging = dragging,
                        canUp = index > 0,
                        canDown = index < state.folders.lastIndex,
                        translation = { drag.translationOf(key) },
                        handleModifier = Modifier.dragHandle(key, drag),
                        onMoveBy = { actions.onMoveFolderBy(folder.id, it) },
                        onRename = { onDialog(RoutinesDialog.RenameFolder(folder)) },
                        onDelete = { onDialog(RoutinesDialog.DeleteFolder(folder)) },
                        modifier = if (dragging) Modifier else Modifier.animateItem(),
                    )
                }
            }
            val collapsed = folder != null && state.draggingFolderId != null
            if (collapsed) return@forEach
            if (folder != null && section.routines.isEmpty()) {
                item(key = "e|${folder.id}") {
                    Text(
                        stringResource(R.string.routines_folder_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.s),
                    )
                }
            }
            itemsIndexed(section.routines, key = { _, r -> routineKey(folder?.id, r.id) }) { index, routine ->
                val key = routineKey(folder?.id, routine.id)
                val dragging = drag.draggedKey == key
                RoutineRow(
                    routine = routine,
                    editing = state.editing,
                    hasFolders = state.hasFolders,
                    dragging = dragging,
                    canUp = index > 0,
                    canDown = index < section.routines.lastIndex,
                    translation = { drag.translationOf(key) },
                    handleModifier = Modifier.dragHandle(key, drag),
                    onMoveBy = { actions.onMoveRoutineBy(routine.id, it) },
                    onOpen = { actions.onOpenRoutine(routine.id) },
                    onMove = { onDialog(RoutinesDialog.MoveRoutine(routine)) },
                    onDelete = { onDialog(RoutinesDialog.DeleteRoutine(routine)) },
                    modifier = if (dragging) Modifier else Modifier.animateItem(),
                )
            }
        }
    }
}

/** Long press then drag. The key of the pointer input is the row key, which stays the same while rows swap places. */
private fun Modifier.dragHandle(key: String, drag: DragController): Modifier = pointerInput(key) {
    detectDragGesturesAfterLongPress(
        onDragStart = { drag.start(key) },
        onDrag = { change, amount ->
            change.consume()
            drag.drag(amount.y)
        },
        onDragEnd = { drag.end() },
        onDragCancel = { drag.cancel() },
    )
}

@Composable
private fun SectionHeader(title: String, count: Int, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().padding(start = PewcepsSpacing.l, end = PewcepsSpacing.l, top = PewcepsSpacing.xl, bottom = PewcepsSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, modifier = Modifier.weight(1f).semantics { heading() })
        Text(
            pluralStringResource(R.plurals.routines_folder_count, count, count),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun FolderHeader(
    folder: RoutineFolder,
    count: Int,
    editing: Boolean,
    dragging: Boolean,
    canUp: Boolean,
    canDown: Boolean,
    translation: () -> Float,
    handleModifier: Modifier,
    onMoveBy: (Int) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val optionsLabel = stringResource(R.string.routines_folder_options, folder.name)
    val reorderLabel = stringResource(R.string.routines_reorder, folder.name)
    val up = stringResource(R.string.routines_move_up)
    val down = stringResource(R.string.routines_move_down)
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (dragging) 1f else 0f)
            .graphicsLayer { translationY = translation() }
            .background(if (dragging) colors.surfaceContainerHigh else colors.background)
            .padding(start = PewcepsSpacing.l, top = PewcepsSpacing.s)
            .heightIn(min = RowMinHeight)
            .then(if (editing) Modifier.semantics(mergeDescendants = true) { customActions = moveActions(up, down, canUp, canDown, onMoveBy) } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                folder.name,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                pluralStringResource(R.plurals.routines_folder_count, count, count),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(TouchTarget).semantics { contentDescription = optionsLabel }) {
                Icon(painterResource(PewcepsIcons.MoreVert), contentDescription = null, tint = colors.onSurfaceVariant)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.routines_rename)) }, onClick = { menuOpen = false; onRename() })
                DropdownMenuItem(text = { Text(stringResource(R.string.routines_delete_folder)) }, onClick = { menuOpen = false; onDelete() })
            }
        }
        if (editing) {
            Icon(
                painterResource(PewcepsIcons.DragHandle),
                contentDescription = reorderLabel,
                tint = colors.onSurfaceVariant,
                modifier = handleModifier.size(TouchTarget).padding(PewcepsSpacing.m),
            )
        }
    }
}

private fun moveActions(up: String, down: String, canUp: Boolean, canDown: Boolean, onMoveBy: (Int) -> Unit): List<CustomAccessibilityAction> =
    listOfNotNull(
        if (canUp) CustomAccessibilityAction(up) { onMoveBy(-1); true } else null,
        if (canDown) CustomAccessibilityAction(down) { onMoveBy(1); true } else null,
    )

@Composable
private fun RoutineRow(
    routine: RoutineSummary,
    editing: Boolean,
    hasFolders: Boolean,
    onOpen: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    dragging: Boolean = false,
    canUp: Boolean = false,
    canDown: Boolean = false,
    translation: () -> Float = { 0f },
    handleModifier: Modifier = Modifier,
    onMoveBy: (Int) -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val optionsLabel = stringResource(R.string.routines_row_options, routine.name)
    val reorderLabel = stringResource(R.string.routines_reorder, routine.name)
    val up = stringResource(R.string.routines_move_up)
    val down = stringResource(R.string.routines_move_down)
    val secondary = routine.exerciseNames.joinToString(", ").ifEmpty { stringResource(R.string.routines_card_no_exercises) }
    var menuOpen by remember { mutableStateOf(false) }
    Column(
        modifier
            .zIndex(if (dragging) 1f else 0f)
            .graphicsLayer { translationY = translation() }
            .background(if (dragging) colors.surfaceContainerHigh else colors.background),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = RowMinHeight)
                .then(if (editing) Modifier.semantics(mergeDescendants = true) { customActions = moveActions(up, down, canUp, canDown, onMoveBy) } else Modifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .then(if (editing) Modifier else Modifier.clickable(onClick = onOpen))
                    .heightIn(min = RowMinHeight)
                    .padding(start = PewcepsSpacing.l, end = PewcepsSpacing.s, top = PewcepsSpacing.s, bottom = PewcepsSpacing.s),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                Text(routine.name, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(secondary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (editing) {
                Icon(
                    painterResource(PewcepsIcons.DragHandle),
                    contentDescription = reorderLabel,
                    tint = colors.onSurfaceVariant,
                    modifier = handleModifier.size(TouchTarget).padding(PewcepsSpacing.m),
                )
            } else {
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(TouchTarget).semantics { contentDescription = optionsLabel }) {
                        Icon(painterResource(PewcepsIcons.MoreVert), contentDescription = null, tint = colors.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (hasFolders) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.routines_move_to_folder)) }, onClick = { menuOpen = false; onMove() })
                        }
                        DropdownMenuItem(text = { Text(stringResource(R.string.routines_delete)) }, onClick = { menuOpen = false; onDelete() })
                    }
                }
            }
        }
        Hairline()
    }
}

@Composable
private fun RoutinesDialogs(dialog: RoutinesDialog, state: AllRoutinesUiState, actions: AllRoutinesActions, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val cancel = stringResource(R.string.routines_cancel)
    when (dialog) {
        RoutinesDialog.NewFolder -> FolderNameDialog(
            title = stringResource(R.string.routines_folder_dialog_new),
            confirmLabel = stringResource(R.string.routines_folder_create),
            initial = "",
            folders = state.folders,
            ignoreId = null,
            onConfirm = { actions.onCreateFolder(it); onDismiss() },
            onDismiss = onDismiss,
        )
        is RoutinesDialog.RenameFolder -> FolderNameDialog(
            title = stringResource(R.string.routines_folder_dialog_rename),
            confirmLabel = stringResource(R.string.routines_folder_save),
            initial = dialog.folder.name,
            folders = state.folders,
            ignoreId = dialog.folder.id,
            onConfirm = { actions.onRenameFolder(dialog.folder.id, it); onDismiss() },
            onDismiss = onDismiss,
        )
        is RoutinesDialog.DeleteFolder -> AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = colors.surfaceContainer,
            shape = MaterialTheme.shapes.large,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.routines_delete_folder_title)) },
            text = { Text(stringResource(R.string.routines_delete_folder_body, dialog.folder.name)) },
            confirmButton = {
                TextButton(onClick = { actions.onDeleteFolder(dialog.folder.id); onDismiss() }) {
                    Text(stringResource(R.string.routines_delete), color = colors.error)
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(cancel) } },
        )
        is RoutinesDialog.DeleteRoutine -> AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = colors.surfaceContainer,
            shape = MaterialTheme.shapes.large,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.routines_delete_title)) },
            text = { Text(stringResource(R.string.routines_delete_body, dialog.routine.name)) },
            confirmButton = {
                TextButton(onClick = { actions.onDeleteRoutine(dialog.routine.id); onDismiss() }) {
                    Text(stringResource(R.string.routines_delete), color = colors.error)
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(cancel) } },
        )
        is RoutinesDialog.MoveRoutine -> AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = colors.surfaceContainer,
            shape = MaterialTheme.shapes.large,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.routines_move_title)) },
            text = {
                val current = state.sections.firstOrNull { s -> s.routines.any { it.id == dialog.routine.id } }?.folder?.id
                Column {
                    MoveTarget(stringResource(R.string.routines_no_folder), selected = current == null, tag = "move-target-none") {
                        actions.onMoveRoutineToFolder(dialog.routine.id, null); onDismiss()
                    }
                    state.folders.forEach { f ->
                        MoveTarget(f.name, selected = current == f.id, tag = "move-target-${f.id}") {
                            actions.onMoveRoutineToFolder(dialog.routine.id, f.id); onDismiss()
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismiss) { Text(cancel) } },
        )
    }
}

@Composable
private fun MoveTarget(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = TouchTarget).testTag(tag).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
        if (selected) Icon(painterResource(PewcepsIcons.Check), contentDescription = null, tint = colors.primary)
    }
}

@Composable
private fun FolderNameDialog(
    title: String,
    confirmLabel: String,
    initial: String,
    folders: List<RoutineFolder>,
    ignoreId: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var text by remember { mutableStateOf(initial) }
    val error = folderNameError(text, folders, ignoreId)
    val fieldLabel = stringResource(R.string.routines_folder_name)
    val errorText = when (error) {
        FolderNameError.Blank -> stringResource(R.string.routines_folder_error_blank)
        FolderNameError.Duplicate -> stringResource(R.string.routines_folder_error_duplicate)
        null -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        tonalElevation = 0.dp,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text(fieldLabel) },
                isError = error != null && text.isNotEmpty(),
                supportingText = if (error != null && text.isNotEmpty()) ({ Text(errorText.orEmpty()) }) else null,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = fieldLabel },
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }, enabled = error == null) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.routines_cancel)) } },
    )
}

@Composable
private fun LoadingState() {
    val label = stringResource(R.string.routines_loading)
    Box(Modifier.fillMaxWidth().padding(top = PewcepsSpacing.xl), contentAlignment = Alignment.TopCenter) {
        CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun MessageState(title: String, body: String, action: String?, onAction: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.l)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = PewcepsSpacing.xs))
        if (action != null) TextButton(onClick = onAction, modifier = Modifier.padding(top = PewcepsSpacing.s)) { Text(action) }
    }
}
