package me.chinmaysingh.pewceps.feature.skincare.ui.day

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.component.sheetScrim

/**
 * A day's record: both routines with each product's status, both skin check-ins, and the day's skin photos. A
 * future day shows the plan only. Read-only: today's logging happens on the screen behind it.
 *
 * [skinPhotos] is the slot for the skin photos of the day. It draws nothing until the photos module is wired in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DaySheet(
    detail: DayDetail,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    skinPhotos: @Composable (date: LocalDate) -> Unit = {},
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = sheetState,
        containerColor = colors.surfaceContainer,
        tonalElevation = 0.dp,
        contentWindowInsets = { WindowInsets(0) },
        scrimColor = sheetScrim(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            Text(
                text = detail.title,
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Text(text = detail.subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            detail.sections.forEachIndexed { index, section ->
                DaySectionBlock(section, first = index == 0)
            }
            skinPhotos(detail.date)
            TextButton(
                onClick = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } },
                modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant),
            ) {
                Text("Close")
            }
        }
    }
}

@Composable
private fun DaySectionBlock(section: DaySection, first: Boolean) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(top = if (first) 16.dp else 24.dp).heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = section.title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = section.summary,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
    section.rows.forEachIndexed { index, row ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = row.name,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurface,
                modifier = Modifier.weight(1f).padding(end = 12.dp, top = 8.dp, bottom = 8.dp),
            )
            Text(text = row.status, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        if (index < section.rows.lastIndex) Hairline(inset = 0.dp)
    }
    if (section.checkIn != null) {
        Column(Modifier.fillMaxWidth().padding(top = 12.dp).semantics(mergeDescendants = true) {}) {
            Text("Skin check-in", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            Text(section.checkIn, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (section.note.isNotBlank()) {
                Text(section.note, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}
