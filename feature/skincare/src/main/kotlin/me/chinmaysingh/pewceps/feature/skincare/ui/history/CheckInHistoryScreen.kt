package me.chinmaysingh.pewceps.feature.skincare.ui.history

import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import me.chinmaysingh.pewceps.core.ui.component.EmptyState
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.component.PushedTopBar
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.skincare.ui.day.DaySheet

private val ContentMaxWidth = 600.dp

/** Past skin check-ins, newest first. [skinPhotos] is the day sheet's slot for skin photos; empty for now. */
@Composable
fun SkincareCheckInHistory(
    onBack: () -> Unit,
    skinPhotos: @Composable (date: LocalDate) -> Unit = {},
    viewModel: CheckInHistoryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    CheckInHistoryScreen(state, onBack, viewModel::openDay, viewModel::closeDay, skinPhotos)
}

@Composable
fun CheckInHistoryScreen(
    state: CheckInHistoryUiState,
    onBack: () -> Unit,
    onOpenDay: (LocalDate) -> Unit,
    onCloseDay: () -> Unit,
    skinPhotos: @Composable (date: LocalDate) -> Unit = {},
) {
    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.canScrollBackward } }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PushedTopBar("Check-in history", onBack, scrolled = scrolled)
        if (state.loaded) {
            if (state.days.isEmpty()) {
                EmptyState(
                    icon = PewcepsIcons.Skincare,
                    title = "No check-ins yet",
                    body = "Skin check-ins you save on the Skincare screen show up here.",
                    modifier = Modifier.padding(top = 8.dp),
                )
            } else {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.widthIn(max = ContentMaxWidth).fillMaxSize().navigationBarsPadding(),
                    ) {
                        items(state.days, key = { it.date.toEpochDay() }) { day ->
                            HistoryDayRow(day, onClick = { onOpenDay(day.date) })
                            Hairline()
                        }
                    }
                }
            }
        }
    }
    state.dayDetail?.let { detail -> DaySheet(detail, onCloseDay, skinPhotos = skinPhotos) }
}

@Composable
private fun HistoryDayRow(day: HistoryDay, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClickLabel = "Open day", role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = day.description }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(day.label, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
        day.entries.forEach { entry ->
            Text(
                text = "${entry.routine} · ${entry.summary}",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (entry.note.isNotBlank()) {
                Text(entry.note, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
            }
        }
    }
}
