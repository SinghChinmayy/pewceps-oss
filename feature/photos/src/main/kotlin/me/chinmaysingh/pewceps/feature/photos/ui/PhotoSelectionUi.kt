package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.photos.R

/**
 * The app bar while Photos home is selecting: close (X) at the start, "3 selected" (a polite live region), then
 * **Delete** in the error role. There is deliberately no "Select all": one tap must not be able to wipe every photo.
 * Delete is disabled with nothing selected and while a delete runs; the bar stays open at 0 selected until X or back.
 */
@Composable
internal fun SelectionAppBar(
    selection: PhotoSelection,
    onClose: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val closeLabel = stringResource(R.string.select_close)
    Row(
        modifier.fillMaxWidth().background(colors.background).statusBarsPadding()
            .heightIn(min = 56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose, modifier = Modifier.size(48.dp).semantics { contentDescription = closeLabel }) {
            Icon(painterResource(PewcepsIcons.Close), contentDescription = null, tint = colors.onSurface)
        }
        Text(
            text = pluralStringResource(R.plurals.select_title, selection.count, selection.count),
            style = MaterialTheme.typography.titleLarge,
            color = colors.onSurface,
            modifier = Modifier.weight(1f).padding(start = 4.dp).semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
        )
        TextButton(
            onClick = onDelete,
            enabled = selection.count > 0 && !selection.deleting,
            modifier = Modifier.heightIn(min = 48.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
        ) {
            Text(stringResource(R.string.label_delete_action))
        }
    }
}

/** "Delete 3 photos?" with Cancel and a danger Delete. Shared by Photos home and Label photos. */
@Composable
internal fun DeletePhotosDialog(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.label_delete_title, count, count)) },
        text = { Text(pluralStringResource(R.plurals.label_delete_body, count)) },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.label_delete_cancel)) } },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
            ) { Text(stringResource(R.string.label_delete_action)) }
        },
    )
}
