package me.chinmaysingh.pewceps.feature.body.ui.common

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors

/**
 * Sheet top bar: Cancel, title directly after it (left-aligned), Save at the end. 56 dp, grows when the
 * title wraps. It never moves when the keyboard opens.
 */
@Composable
internal fun SheetTopBar(
    title: String,
    saveEnabled: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surfaceContainer)
            .heightIn(min = 56.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = onCancel,
            modifier = Modifier.heightIn(min = 48.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant),
        ) {
            Text("Cancel")
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = colors.onSurface,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp)
                .semantics { heading() },
        )
        TextButton(
            onClick = onSave,
            enabled = saveEnabled,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics { if (!saveEnabled) stateDescription = "Enter a value to save" },
            colors = ButtonDefaults.textButtonColors(
                contentColor = colors.primary,
                disabledContentColor = LocalPewcepsColors.current.textDisabled,
                containerColor = Color.Transparent,
            ),
        ) {
            Text("Save")
        }
    }
}
