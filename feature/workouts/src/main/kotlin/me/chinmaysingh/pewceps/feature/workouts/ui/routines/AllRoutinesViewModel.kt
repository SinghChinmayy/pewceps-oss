package me.chinmaysingh.pewceps.feature.workouts.ui.routines

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineFolder
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineSummary
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutsRepository
import javax.inject.Inject

/** One block of the list: the unfiled routines ([folder] null) or one folder with its routines. */
@Immutable
data class RoutineSection(val folder: RoutineFolder?, val routines: List<RoutineSummary>)

@Immutable
data class AllRoutinesUiState(
    /** False until the database has answered once. */
    val loaded: Boolean = false,
    val query: String = "",
    val editing: Boolean = false,
    val totalCount: Int = 0,
    val folders: List<RoutineFolder> = emptyList(),
    /** Unfiled routines first (only when there are any), then one section per folder in folder order. */
    val sections: List<RoutineSection> = emptyList(),
    /** A flat list while the query is not blank, else null. */
    val searchResults: List<RoutineSummary>? = null,
    /** Set while a folder is being dragged: the screen folds the folders up so whole folders can be moved. */
    val draggingFolderId: String? = null,
) {
    val hasFolders: Boolean get() = folders.isNotEmpty()
}

enum class FolderNameError { Blank, Duplicate }

/** Null when [name] can be used. A folder keeps its own name when renamed ([ignoreId]). */
fun folderNameError(name: String, folders: List<RoutineFolder>, ignoreId: String? = null): FolderNameError? {
    val trimmed = name.trim()
    return when {
        trimmed.isEmpty() -> FolderNameError.Blank
        folders.any { it.id != ignoreId && it.name.trim().equals(trimmed, ignoreCase = true) } -> FolderNameError.Duplicate
        else -> null
    }
}

private data class Upstream(val folders: List<RoutineFolder>, val routines: List<RoutineSummary>)

/** An order the user is dragging towards, not written yet. Keys are folder ids (null: unfiled). */
private data class Draft(val routines: Map<String?, List<String>> = emptyMap(), val folders: List<String>? = null)

private data class Local(
    val query: String = "",
    val editing: Boolean = false,
    val draft: Draft? = null,
    val draggingFolderId: String? = null,
)

@HiltViewModel
class AllRoutinesViewModel @Inject constructor(private val repository: WorkoutsRepository) : ViewModel() {
    private val upstream = MutableStateFlow<Upstream?>(null)
    private val local = MutableStateFlow(Local())

    init {
        viewModelScope.launch {
            combine(repository.folders, repository.routines) { f, r -> Upstream(f, r) }.collect { upstream.value = it }
        }
    }

    val uiState: StateFlow<AllRoutinesUiState> = combine(upstream, local) { up, loc ->
        if (up == null) return@combine AllRoutinesUiState(query = loc.query, editing = loc.editing)
        val (folders, routines) = apply(up, loc.draft)
        val sections = buildList {
            val unfiled = routines.filter { it.folderId == null || folders.none { f -> f.id == it.folderId } }
            if (unfiled.isNotEmpty()) add(RoutineSection(null, unfiled))
            folders.forEach { f -> add(RoutineSection(f, routines.filter { it.folderId == f.id })) }
        }
        val needle = loc.query.trim()
        AllRoutinesUiState(
            loaded = true,
            query = loc.query,
            editing = loc.editing,
            totalCount = routines.size,
            folders = folders,
            sections = sections,
            searchResults = if (needle.isEmpty() || loc.editing) null else routines.filter { it.name.contains(needle, ignoreCase = true) },
            draggingFolderId = loc.draggingFolderId,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AllRoutinesUiState())

    fun onQueryChange(query: String) = local.update { it.copy(query = query) }

    fun onEditingChange(editing: Boolean) = local.update { it.copy(editing = editing, query = if (editing) "" else it.query) }

    fun moveRoutineToFolder(id: String, folderId: String?) {
        viewModelScope.launch { repository.moveRoutine(id, folderId) }
    }

    fun deleteRoutine(id: String) {
        viewModelScope.launch { repository.deleteRoutine(id) }
    }

    fun createFolder(name: String) {
        viewModelScope.launch {
            if (folderNameError(name, repository.folders.first()) == null) repository.createFolder(name)
        }
    }

    fun renameFolder(id: String, name: String) {
        viewModelScope.launch {
            if (folderNameError(name, repository.folders.first(), ignoreId = id) == null) repository.renameFolder(id, name)
        }
    }

    fun deleteFolder(id: String) {
        viewModelScope.launch { repository.deleteFolder(id) }
    }

    /** Accessible reorder: moves a routine one place ([delta] -1 up, +1 down) inside its section and saves at once. */
    fun moveRoutineBy(id: String, delta: Int) {
        val up = upstream.value ?: return
        val ids = sectionIds(apply(up, null).second, up, id) ?: return
        val from = ids.indexOf(id)
        val to = from + delta
        if (to !in ids.indices) return
        viewModelScope.launch { repository.reorderRoutines(ids.moved(from, to)) }
    }

    fun moveFolderBy(id: String, delta: Int) {
        val ids = upstream.value?.folders?.map { it.id } ?: return
        val from = ids.indexOf(id)
        val to = from + delta
        if (from < 0 || to !in ids.indices) return
        viewModelScope.launch { repository.reorderFolders(ids.moved(from, to)) }
    }

    fun onFolderDragStart(id: String) = local.update { it.copy(draggingFolderId = id) }

    /** [dragged] is now over [target] in the same section: put it there. Nothing is written until [onDragEnd]. */
    fun onRoutineDragOver(dragged: String, target: String) {
        val up = upstream.value ?: return
        val current = local.value.draft
        val routines = apply(up, current).second
        val ids = sectionIds(routines, up, dragged) ?: return
        val from = ids.indexOf(dragged)
        val to = ids.indexOf(target)
        if (to < 0 || from == to) return
        val key = routines.first { it.id == dragged }.folderId
        local.update { it.copy(draft = (it.draft ?: Draft()).let { d -> d.copy(routines = d.routines + (key to ids.moved(from, to))) }) }
    }

    fun onFolderDragOver(dragged: String, target: String) {
        val up = upstream.value ?: return
        val ids = apply(up, local.value.draft).first.map { it.id }
        val from = ids.indexOf(dragged)
        val to = ids.indexOf(target)
        if (from < 0 || to < 0 || from == to) return
        local.update { it.copy(draft = (it.draft ?: Draft()).copy(folders = ids.moved(from, to))) }
    }

    fun onDragEnd() {
        val draft = local.value.draft
        local.update { it.copy(draggingFolderId = null) }
        val up = upstream.value
        if (draft == null || up == null) return
        viewModelScope.launch {
            draft.routines.forEach { (key, ids) ->
                if (ids != up.routines.filter { it.folderId == key }.map { it.id }) repository.reorderRoutines(ids)
            }
            draft.folders?.let { if (it != up.folders.map { f -> f.id }) repository.reorderFolders(it) }
            // Keep showing the dragged order until the database reports it, so the list does not flick back.
            withTimeoutOrNull(2_000) { upstream.first { it != null && matches(it, draft) } }
            local.update { if (it.draft === draft) it.copy(draft = null) else it }
        }
    }

    fun onDragCancel() = local.update { it.copy(draft = null, draggingFolderId = null) }

    private fun sectionIds(routines: List<RoutineSummary>, up: Upstream, id: String): List<String>? {
        val routine = routines.firstOrNull { it.id == id } ?: return null
        val key = routine.folderId?.takeIf { f -> up.folders.any { it.id == f } }
        return routines.filter { (it.folderId?.takeIf { f -> up.folders.any { x -> x.id == f } }) == key }.map { it.id }
    }

    private fun apply(up: Upstream, draft: Draft?): Pair<List<RoutineFolder>, List<RoutineSummary>> {
        if (draft == null) return up.folders to up.routines
        val folders = draft.folders?.let { order -> up.folders.sortedBy { f -> order.indexOf(f.id).let { if (it < 0) Int.MAX_VALUE else it } } }
            ?: up.folders
        val routines = (listOf<String?>(null) + folders.map { it.id }).flatMap { key ->
            val section = up.routines.filter { it.folderId == key }
            val order = draft.routines[key] ?: return@flatMap section
            section.sortedBy { r -> order.indexOf(r.id).let { if (it < 0) Int.MAX_VALUE else it } }
        }
        return folders to routines
    }

    private fun matches(up: Upstream, draft: Draft): Boolean =
        draft.routines.all { (key, ids) -> up.routines.filter { it.folderId == key }.map { it.id } == ids } &&
            (draft.folders == null || draft.folders == up.folders.map { it.id })
}

private fun List<String>.moved(from: Int, to: Int): List<String> = toMutableList().also { it.add(to, it.removeAt(from)) }
