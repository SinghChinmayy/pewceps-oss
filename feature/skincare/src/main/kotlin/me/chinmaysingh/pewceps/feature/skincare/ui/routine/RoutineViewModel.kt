package me.chinmaysingh.pewceps.feature.skincare.ui.routine

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Product
import me.chinmaysingh.pewceps.feature.skincare.data.SkincareRepository
import me.chinmaysingh.pewceps.feature.skincare.ui.common.daysText
import javax.inject.Inject

@Immutable
data class PlanRow(val id: String, val name: String, /** "Cleanse · Every day". */ val detail: String)

@Immutable
data class PlanSection(val period: Period, val rows: List<PlanRow>)

@Immutable
data class RoutineUiState(val loaded: Boolean = false, val sections: List<PlanSection> = emptyList())

/** The plan: every product under the routines it is in, in application order. */
@HiltViewModel
class RoutineViewModel @Inject constructor(repository: SkincareRepository) : ViewModel() {
    val uiState: StateFlow<RoutineUiState> = repository.products
        .map(::buildPlan)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RoutineUiState())
}

internal fun buildPlan(products: List<Product>): RoutineUiState {
    val ordered = products.sortedBy { it.rank }
    return RoutineUiState(
        loaded = true,
        sections = Period.entries.mapNotNull { period ->
            val rows = ordered.filter { period in it.periods }.map { PlanRow(it.id, it.name, "${it.stepLabel} · ${daysText(it.days)}") }
            rows.takeIf { it.isNotEmpty() }?.let { PlanSection(period, it) }
        },
    )
}
