package me.chinmaysingh.pewceps.feature.photos.compare

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.photos.Milestone
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.core.photos.ProgressPhotoRepository
import me.chinmaysingh.pewceps.core.photos.firstBefore
import me.chinmaysingh.pewceps.core.photos.milestoneBefore
import me.chinmaysingh.pewceps.feature.photos.ui.groupByDay
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoDates
import me.chinmaysingh.pewceps.feature.photos.navigation.CompareRoute
import java.time.Clock
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlin.math.abs

private const val POSE_KEY = "pose"
private const val MODE_KEY = "mode"
private const val BEFORE_KEY = "before"
private const val AFTER_KEY = "after"
private const val MILESTONE_KEY = "milestone"

/**
 * Compare: one pose, a Before and an After photo, a mode and an optional milestone chip. All of it lives in the
 * [SavedStateHandle], so it survives rotation and process death. The photos themselves come from Room, so a photo
 * deleted elsewhere simply stops matching and the selection falls back to the defaults.
 *
 * Only the ids of hand-picked photos are stored. With none, After is the newest photo of the pose and Before is the
 * oldest other one; with a chip, Before is the chip's photo against the current After.
 */
@HiltViewModel
class CompareViewModel internal constructor(
    args: CompareArgs,
    private val savedState: SavedStateHandle,
    private val photos: ProgressPhotoRepository,
    private val clock: Clock,
    private val computeDispatcher: CoroutineDispatcher,
) : ViewModel() {
    @Inject
    constructor(
        savedState: SavedStateHandle,
        photos: ProgressPhotoRepository,
        clock: Clock,
    ) : this(
        savedState.toRoute<CompareRoute>().let { CompareArgs(it.pose, it.afterId, it.beforeId) },
        savedState,
        photos,
        clock,
        Dispatchers.Default,
    )

    init {
        // The route's arguments are only the starting point; once saved, the saved state is the truth.
        if (POSE_KEY !in savedState) savedState[POSE_KEY] = args.pose
        if (AFTER_KEY !in savedState) savedState[AFTER_KEY] = args.afterId
        if (BEFORE_KEY !in savedState) savedState[BEFORE_KEY] = args.beforeId
    }

    private class Selection(
        val pose: Pose?,
        val mode: CompareMode,
        val beforeId: String?,
        val afterId: String?,
        val milestone: Milestone?,
    )

    private val selection: Flow<Selection> = combine(
        savedState.getStateFlow<String?>(POSE_KEY, null),
        savedState.getStateFlow<String?>(MODE_KEY, null),
        savedState.getStateFlow<String?>(BEFORE_KEY, null),
        savedState.getStateFlow<String?>(AFTER_KEY, null),
        savedState.getStateFlow<String?>(MILESTONE_KEY, null),
    ) { pose, mode, before, after, milestone ->
        Selection(pose?.let(Pose::fromKey), CompareMode.fromKey(mode), before, after, milestoneFromKey(milestone))
    }

    private val allPhotos: Flow<List<ProgressPhoto>> = photos.observeAll().catch { emit(emptyList()) }

    val uiState: StateFlow<CompareUiState> = combine(allPhotos, selection) { all, selection -> build(all, selection) }
        .flowOn(computeDispatcher)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            CompareUiState(
                pose = savedState.get<String?>(POSE_KEY)?.let(Pose::fromKey) ?: Pose.FRONT,
                mode = CompareMode.fromKey(savedState[MODE_KEY]),
                poseCounts = emptyMap(),
                body = CompareBody.Loading,
            ),
        )

    /** A new pose resets Before, After and the chip to the defaults. The mode stays. */
    fun setPose(pose: Pose) {
        savedState[POSE_KEY] = pose.key
        savedState[BEFORE_KEY] = null
        savedState[AFTER_KEY] = null
        savedState[MILESTONE_KEY] = null
    }

    fun setMode(mode: CompareMode) {
        savedState[MODE_KEY] = mode.key
    }

    /** Sets Before to the chip's photo. A chip with no photo near its date does nothing. */
    fun selectMilestone(milestone: Milestone) {
        viewModelScope.launch {
            val resolved = resolve(allPhotos.first(), currentSelection())
            if (resolved.matches[milestone] == null) return@launch
            savedState[MILESTONE_KEY] = milestone.key
            savedState[BEFORE_KEY] = null
        }
    }

    /**
     * Picks [id] for [side] by hand, which clears the chip. A photo of another pose, or the photo the other side
     * already shows, is ignored, so Before and After are never the same photo.
     */
    fun pick(side: CompareSide, id: String) {
        viewModelScope.launch {
            val resolved = resolve(allPhotos.first(), currentSelection())
            val before = resolved.before ?: return@launch
            val after = resolved.after ?: return@launch
            if (resolved.photos.none { it.id == id }) return@launch
            when (side) {
                CompareSide.Before -> {
                    if (id == after.id) return@launch
                    savedState[BEFORE_KEY] = id
                }
                CompareSide.After -> {
                    if (id == before.id) return@launch
                    savedState[AFTER_KEY] = id
                    savedState[BEFORE_KEY] = before.id
                }
            }
            savedState[MILESTONE_KEY] = null
        }
    }

    private fun currentSelection() = Selection(
        pose = savedState.get<String?>(POSE_KEY)?.let(Pose::fromKey),
        mode = CompareMode.fromKey(savedState[MODE_KEY]),
        beforeId = savedState[BEFORE_KEY],
        afterId = savedState[AFTER_KEY],
        milestone = milestoneFromKey(savedState[MILESTONE_KEY]),
    )

    /** The pose, its photos oldest first, and (with two or more) the chosen Before and After. */
    private class Resolved(
        val pose: Pose,
        val photos: List<ProgressPhoto>,
        val before: ProgressPhoto?,
        val after: ProgressPhoto?,
        val matches: Map<Milestone, ProgressPhoto?>,
        val chosenMilestone: Milestone?,
    )

    private fun resolve(all: List<ProgressPhoto>, selection: Selection): Resolved {
        val pose = selection.pose ?: poseWithMostPhotos(all) ?: Pose.FRONT
        val ofPose = all.filter { it.pose == pose }.sortedWith(OldestFirst)
        if (ofPose.size < 2) return Resolved(pose, ofPose, null, null, emptyMap(), null)
        val after = ofPose.firstOrNull { it.id == selection.afterId } ?: ofPose.last()
        val matches = Milestone.entries.associateWith { match(ofPose, after, it) }
        val chip = selection.milestone?.takeIf { matches[it] != null }
        val before = chip?.let { matches[it] }
            ?: ofPose.firstOrNull { it.id == selection.beforeId && it.id != after.id }
            ?: firstBefore(ofPose, after)!!
        return Resolved(pose, ofPose, before, after, matches, chip)
    }

    private fun match(ofPose: List<ProgressPhoto>, after: ProgressPhoto, milestone: Milestone): ProgressPhoto? =
        when (val days = milestone.days) {
            null -> firstBefore(ofPose, after)
            else -> milestoneBefore(ofPose, after, days)
        }

    private fun build(all: List<ProgressPhoto>, selection: Selection): CompareUiState {
        val resolved = resolve(all, selection)
        val counts = all.mapNotNull { it.pose }.groupingBy { it }.eachCount()
        val before = resolved.before
        val after = resolved.after
        val body = if (before == null || after == null) {
            CompareBody.NeedMore(resolved.photos.size)
        } else {
            CompareBody.Ready(
                before = before.toComparePhoto(),
                after = after.toComparePhoto(),
                daysApart = abs(ChronoUnit.DAYS.between(before.date, after.date)).toInt(),
                chips = Milestone.entries.map {
                    MilestoneChip(it, enabled = resolved.matches[it] != null, selected = it == resolved.chosenMilestone)
                },
                days = groupByDay(resolved.photos.asReversed(), clock, newestFirst = true),
            )
        }
        return CompareUiState(resolved.pose, selection.mode, counts, body)
    }

    private fun ProgressPhoto.toComparePhoto(): ComparePhoto {
        val today = LocalDate.now(clock)
        return ComparePhoto(
            id = id,
            file = file,
            date = date,
            pillDate = if (date == today) "Today" else PhotoDates.shortDate(date, clock),
            tileDate = if (date == today) "Today" else PhotoDates.fullDate(date, clock),
        )
    }
}

private val Milestone.key: String
    get() = when (this) {
        Milestone.First -> "first"
        Milestone.OneYear -> "one_year"
        Milestone.SixMonths -> "six_months"
        Milestone.Days90 -> "days_90"
        Milestone.Days60 -> "days_60"
        Milestone.Days30 -> "days_30"
    }

private fun milestoneFromKey(key: String?): Milestone? = Milestone.entries.firstOrNull { it.key == key }
