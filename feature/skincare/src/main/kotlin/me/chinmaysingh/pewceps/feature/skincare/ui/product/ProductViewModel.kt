package me.chinmaysingh.pewceps.feature.skincare.ui.product

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.feature.skincare.data.Category
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Product
import me.chinmaysingh.pewceps.feature.skincare.data.ProductDraft
import me.chinmaysingh.pewceps.feature.skincare.data.SkincareRepository
import me.chinmaysingh.pewceps.feature.skincare.data.Step
import me.chinmaysingh.pewceps.feature.skincare.ui.common.daysText
import me.chinmaysingh.pewceps.feature.skincare.ui.common.periodsText
import java.time.DayOfWeek
import javax.inject.Inject

@Immutable
data class StepTile(val step: Step, val label: String, val count: String?, val selected: Boolean)

@Immutable
data class CategoryChip(val category: Category, val label: String, val selected: Boolean)

@Immutable
data class AddedProduct(val id: String, val name: String, val detail: String)

@Immutable
data class ProductUiState(
    val loaded: Boolean = false,
    val editing: Boolean = false,
    val steps: List<StepTile> = emptyList(),
    /** The line under the step tiles. */
    val stepHint: String = "",
    val showMoreTypes: Boolean = false,
    val categories: List<CategoryChip> = emptyList(),
    val periods: Set<Period> = emptySet(),
    val days: Set<DayOfWeek> = emptySet(),
    /** "Mon, Wed, Fri · Evening". */
    val summary: String = "",
    /** True after "Save and add another": the schedule is the last product's. */
    val copiedSchedule: Boolean = false,
    val nameError: String? = null,
    val scheduleError: String? = null,
    /** Products already in the routine, in add mode; tap one to edit it. */
    val added: List<AddedProduct> = emptyList(),
)

sealed interface ProductEvent {
    /** "Save and add another" saved [name]; the form is ready for the next one. */
    data class Added(val name: String) : ProductEvent

    /** Leave the screen. */
    data object Close : ProductEvent

    data object WriteFailed : ProductEvent
}

/**
 * Add products one after another on one screen, or edit one. Name, step, time and days sit together, so a
 * product takes one save. After "Save and add another" the schedule stays for the next product.
 */
@HiltViewModel
class ProductViewModel @Inject constructor(
    private val repository: SkincareRepository,
    savedState: SavedStateHandle,
) : ViewModel() {
    /** The product being edited; null adds products. */
    private val editId: String? = savedState.get<String>(ARG_ID)

    val nameText: TextFieldState = TextFieldState()

    private data class Form(
        val loaded: Boolean = false,
        val category: Category? = null,
        val periods: Set<Period> = emptySet(),
        val days: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
        val showMoreTypes: Boolean = false,
        val copied: Boolean = false,
        val nameError: String? = null,
        val scheduleError: String? = null,
    )

    private val form = MutableStateFlow(Form(loaded = editId == null))
    private var original: ProductDraft? = null
    private var saving = false

    val uiState: StateFlow<ProductUiState> = combine(form, repository.products, ::toUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProductUiState())

    private val eventChannel = Channel<ProductEvent>(Channel.BUFFERED)
    val events: Flow<ProductEvent> = eventChannel.receiveAsFlow()

    init {
        if (editId != null) {
            viewModelScope.launch {
                val product = repository.product(editId)
                if (product == null) {
                    eventChannel.send(ProductEvent.Close)
                    return@launch
                }
                original = product.toDraft()
                nameText.setTextAndPlaceCursorAtEnd(product.name)
                form.value = Form(
                    loaded = true,
                    category = product.category.takeIf { it != Category.OTHER },
                    periods = product.periods,
                    days = product.days,
                    showMoreTypes = product.category.step == null && product.category != Category.OTHER,
                )
            }
        }
    }

    /** Call when the name changed: clears its error. */
    fun onNameEdited() {
        if (form.value.nameError != null && nameText.text.isNotBlank()) form.update { it.copy(nameError = null) }
    }

    /** Picks the step's usual type; tapping the chosen step again clears it. Protect starts on Morning. */
    fun chooseStep(step: Step) = form.update { f ->
        if (f.category?.step == step) {
            f.copy(category = null)
        } else {
            f.copy(
                category = step.defaultCategory,
                periods = if (step == Step.PROTECT && f.periods.isEmpty()) setOf(Period.MORNING) else f.periods,
            )
        }
    }

    fun chooseCategory(category: Category) = form.update { it.copy(category = if (it.category == category) null else category) }

    fun toggleMoreTypes() = form.update { it.copy(showMoreTypes = !it.showMoreTypes) }

    fun togglePeriod(period: Period) = form.update { f ->
        val periods = if (period in f.periods) f.periods - period else f.periods + period
        f.copy(periods = periods, scheduleError = null, copied = false)
    }

    fun toggleDay(day: DayOfWeek) = form.update { f ->
        val days = if (day in f.days) f.days - day else f.days + day
        f.copy(days = days, scheduleError = null, copied = false)
    }

    fun everyDay() = form.update { it.copy(days = DayOfWeek.entries.toSet(), scheduleError = null) }

    /** Add mode: saves and clears the name and type for the next product; the schedule stays. */
    fun saveAndAddAnother() {
        val draft = validDraft() ?: return
        persist(draft) {
            nameText.clearText()
            form.update { it.copy(category = null, showMoreTypes = false, copied = true) }
            eventChannel.send(ProductEvent.Added(draft.name.trim()))
        }
    }

    /** Add mode "Done": with nothing typed it just closes; with a name it saves that product first. */
    fun done() {
        if (nameText.text.isBlank()) {
            eventChannel.trySend(ProductEvent.Close)
            return
        }
        save()
    }

    /** Saves the product (add or edit) and closes. */
    fun save() {
        val draft = validDraft() ?: return
        persist(draft) { eventChannel.send(ProductEvent.Close) }
    }

    fun delete() {
        val id = editId ?: return
        viewModelScope.launch {
            try {
                repository.deleteProduct(id)
                eventChannel.send(ProductEvent.Close)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                eventChannel.send(ProductEvent.WriteFailed)
            }
        }
    }

    /** True when leaving would lose typed input: a name in add mode, any change in edit mode. */
    fun hasUnsavedInput(): Boolean {
        val f = form.value
        val current = ProductDraft(nameText.text.toString().trim(), f.category ?: Category.OTHER, f.periods, f.days)
        return when (val before = original) {
            null -> editId == null && nameText.text.isNotBlank()
            else -> current != before
        }
    }

    private fun validDraft(): ProductDraft? {
        val f = form.value
        val name = nameText.text.toString().trim()
        val nameError = if (name.isEmpty()) "Enter a product name" else null
        val scheduleError = when {
            f.periods.isEmpty() -> "Choose morning, evening or both"
            f.days.isEmpty() -> "Choose at least one day"
            else -> null
        }
        if (nameError != null || scheduleError != null) {
            form.update { it.copy(nameError = nameError, scheduleError = scheduleError) }
            return null
        }
        return ProductDraft(name, f.category ?: Category.OTHER, f.periods, f.days)
    }

    private fun persist(draft: ProductDraft, after: suspend () -> Unit) {
        if (saving) return
        saving = true
        viewModelScope.launch {
            try {
                repository.saveProduct(editId, draft)
                after()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                eventChannel.send(ProductEvent.WriteFailed)
            } finally {
                saving = false
            }
        }
    }

    private fun toUiState(f: Form, products: List<Product>): ProductUiState {
        val step = f.category?.step
        val hint = when {
            f.category != null && f.category != step?.defaultCategory -> {
                val base = step?.hint ?: "Comes after the four steps"
                "${f.category.label} · $base"
            }
            step != null -> step.hint
            else -> "Optional. Sets the order in your routine"
        }
        return ProductUiState(
            loaded = f.loaded,
            editing = editId != null,
            steps = Step.entries.map { s ->
                val countLabel = if (editId == null) {
                    val count = products.count { it.category.step == s }
                    if (count == 0) "None yet" else "$count added"
                } else {
                    null
                }
                StepTile(s, s.label, countLabel, selected = step == s)
            },
            stepHint = hint,
            showMoreTypes = f.showMoreTypes,
            categories = ExtraCategories.map { CategoryChip(it, it.label, it == f.category) },
            periods = f.periods,
            days = f.days,
            summary = when {
                f.days.isEmpty() -> "Pick at least one day"
                f.periods.isEmpty() -> daysText(f.days)
                else -> "${daysText(f.days)} · ${periodsText(f.periods)}"
            },
            copiedSchedule = f.copied,
            nameError = f.nameError,
            scheduleError = f.scheduleError,
            added = if (editId == null) {
                products.sortedBy { it.rank }.map { AddedProduct(it.id, it.name, "${it.stepLabel} · ${daysText(it.days)}") }
            } else {
                emptyList()
            },
        )
    }

    companion object {
        /** The nav argument holding the product id (the route's property name). */
        const val ARG_ID = "id"

        private val ExtraCategories = Category.entries.filter { it != it.step?.defaultCategory }
    }
}

private fun Product.toDraft() = ProductDraft(name, category, periods, days)
