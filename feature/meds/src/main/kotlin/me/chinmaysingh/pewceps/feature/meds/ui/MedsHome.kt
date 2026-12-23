package me.chinmaysingh.pewceps.feature.meds.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import me.chinmaysingh.pewceps.core.ui.component.EmptyState
import me.chinmaysingh.pewceps.core.ui.component.PushedTopBar
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.meds.data.MedsRepository
import javax.inject.Inject

/** What the Meds home shows. Today, slots and the item list arrive in the next jobs (meds plan M2, M3). */
sealed interface MedsHomeState {
    data object Loading : MedsHomeState
    data object Empty : MedsHomeState
    data class Items(val count: Int) : MedsHomeState
}

@HiltViewModel
class MedsHomeViewModel @Inject constructor(repository: MedsRepository) : ViewModel() {
    val state: StateFlow<MedsHomeState> = repository.items
        .map { if (it.isEmpty()) MedsHomeState.Empty else MedsHomeState.Items(it.size) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MedsHomeState.Loading)
}

@Composable
fun MedsHome(onBack: () -> Unit, viewModel: MedsHomeViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MedsHomeScreen(state, onBack)
}

@Composable
fun MedsHomeScreen(state: MedsHomeState, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
        PushedTopBar("Meds", onBack)
        when (state) {
            MedsHomeState.Loading -> Unit
            MedsHomeState.Empty -> EmptyState(
                icon = PewcepsIcons.Medication,
                title = "No meds or supplements yet",
                body = "Adding them comes in the next update.",
            )
            is MedsHomeState.Items -> EmptyState(
                icon = PewcepsIcons.Medication,
                title = if (state.count == 1) "1 item saved" else "${state.count} items saved",
                body = "Today's doses come in the next update.",
            )
        }
    }
}
