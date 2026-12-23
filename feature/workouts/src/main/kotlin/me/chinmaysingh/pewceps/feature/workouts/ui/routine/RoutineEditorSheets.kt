package me.chinmaysingh.pewceps.feature.workouts.ui.routine

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.ui.component.sheetScrim
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsSpacing
import me.chinmaysingh.pewceps.feature.workouts.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorSheet(onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.(dismiss: () -> Unit) -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 0.dp,
        contentWindowInsets = { WindowInsets(0) },
        scrimColor = sheetScrim(),
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            content { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }
        }
    }
}

/** Rest timer choices (Off, 0:30 ... 5:00). The choice applies on Done; dismissing the sheet keeps the old value. */
@Composable
internal fun RestSheet(current: Int?, onDone: (Int?) -> Unit, onDismiss: () -> Unit) {
    var pending by remember { mutableStateOf(current) }
    EditorSheet(onDismiss) { dismiss ->
        Text(
            stringResource(R.string.routine_rest_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = PewcepsSpacing.l).semantics { heading() },
        )
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).selectableGroup()) {
            RestOptions.forEach { option ->
                val selected = option == pending
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { pending = option })
                        .padding(horizontal = PewcepsSpacing.l),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (option == null) stringResource(R.string.routine_editor_rest_off) else formatDuration(option),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) Icon(painterResource(PewcepsIcons.Check), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                }
            }
        }
        Button(
            onClick = { onDone(pending); dismiss() },
            modifier = Modifier.fillMaxWidth().padding(PewcepsSpacing.l).heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.routine_rest_done)) }
    }
}

/** What the exercise menu offers for one block. */
internal data class ExerciseMenuState(val canMoveUp: Boolean, val canMoveDown: Boolean, val canSupersetNext: Boolean, val inSuperset: Boolean)

@Composable
internal fun ExerciseMenuSheet(
    state: ExerciseMenuState,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onReplace: () -> Unit,
    onSupersetNext: () -> Unit,
    onRemoveSuperset: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    EditorSheet(onDismiss) { dismiss ->
        val act = { action: () -> Unit -> { action(); dismiss() } }
        Column(Modifier.padding(bottom = PewcepsSpacing.s)) {
            if (state.canMoveUp) MenuRow(R.string.routine_menu_move_up, PewcepsIcons.ArrowUpward, act(onMoveUp))
            if (state.canMoveDown) MenuRow(R.string.routine_menu_move_down, PewcepsIcons.ArrowDownward, act(onMoveDown))
            MenuRow(R.string.routine_menu_replace, PewcepsIcons.SwapHoriz, act(onReplace))
            if (state.canSupersetNext) MenuRow(R.string.routine_menu_superset_next, PewcepsIcons.Layers, act(onSupersetNext))
            if (state.inSuperset) MenuRow(R.string.routine_menu_superset_remove, PewcepsIcons.Close, act(onRemoveSuperset))
            MenuRow(R.string.routine_menu_remove, PewcepsIcons.Delete, act(onRemove), destructive = true)
        }
    }
}

@Composable
private fun MenuRow(label: Int, icon: Int, onClick: () -> Unit, destructive: Boolean = false) {
    val color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(horizontal = PewcepsSpacing.l),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
        Text(stringResource(label), style = MaterialTheme.typography.bodyLarge, color = color, modifier = Modifier.padding(start = PewcepsSpacing.l))
    }
}
