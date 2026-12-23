package me.chinmaysingh.pewceps.feature.workouts.ui.detail

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsSpacing
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.workouts.R
import me.chinmaysingh.pewceps.feature.workouts.data.Equipment
import me.chinmaysingh.pewceps.feature.workouts.data.Exercise
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseCategory
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.Muscle

private val ContentMaxWidth = 600.dp

/** Switches the in-app YouTube player. Off while the app has no INTERNET permission: the card then opens YouTube instead. */
object ExerciseDetailFlags {
    const val InAppVideo: Boolean = false
}

@Composable
fun ExerciseDetailScreenRoot(onBack: () -> Unit, viewModel: ExerciseDetailViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    ExerciseDetailScreen(
        state = state,
        onBack = onBack,
        onOpenVideo = { openInYouTube(context, it) },
        inAppVideo = ExerciseDetailFlags.InAppVideo,
    )
}

private fun openInYouTube(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No app or browser can open the link; nothing to do.
    }
}

@Composable
fun ExerciseDetailScreen(
    state: ExerciseDetailUiState,
    onBack: () -> Unit,
    onOpenVideo: (String) -> Unit,
    inAppVideo: Boolean = ExerciseDetailFlags.InAppVideo,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp).padding(horizontal = PewcepsSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val backLabel = stringResource(R.string.exercise_detail_back)
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp).semantics { contentDescription = backLabel }) {
                Icon(painterResource(PewcepsIcons.ArrowBack), contentDescription = null, tint = colors.onSurface)
            }
            if (state is ExerciseDetailUiState.Loaded) {
                Text(
                    text = state.exercise.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurface,
                    maxLines = 2,
                    modifier = Modifier.padding(start = PewcepsSpacing.xs, end = PewcepsSpacing.l).semantics { heading() },
                )
            }
        }
        when (state) {
            ExerciseDetailUiState.Loading -> Unit
            ExerciseDetailUiState.NotFound -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                NotFound(Modifier.widthIn(max = ContentMaxWidth))
            }
            is ExerciseDetailUiState.Loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                ExerciseContent(state.exercise, onOpenVideo, inAppVideo, Modifier.widthIn(max = ContentMaxWidth))
            }
        }
    }
}

@Composable
private fun NotFound(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(PewcepsSpacing.l)) {
        Icon(painterResource(PewcepsIcons.FitnessCenter), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(24.dp))
        Text(
            stringResource(R.string.exercise_detail_not_found_title),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onSurface,
            modifier = Modifier.padding(top = PewcepsSpacing.m),
        )
        Text(
            stringResource(R.string.exercise_detail_not_found_body),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(top = PewcepsSpacing.xs),
        )
    }
}

@Composable
private fun ExerciseContent(exercise: Exercise, onOpenVideo: (String) -> Unit, inAppVideo: Boolean, modifier: Modifier = Modifier) {
    val videoId = parseYouTubeVideoId(exercise.videoUrl)
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(horizontal = PewcepsSpacing.l).padding(bottom = PewcepsSpacing.xl),
    ) {
        Illustrations(exercise)
        MuscleMapSection(exercise)
        Facts(exercise)
        if (exercise.description.isNotBlank()) {
            SectionHeader(R.string.exercise_detail_section_about)
            Text(exercise.description, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        }
        if (exercise.instructions.isNotEmpty()) {
            SectionHeader(R.string.exercise_detail_section_instructions)
            exercise.instructions.forEachIndexed { index, step -> NumberedStep(index + 1, step) }
        }
        if (exercise.tips.isNotEmpty()) {
            SectionHeader(R.string.exercise_detail_section_tips)
            exercise.tips.forEach {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = PewcepsSpacing.s),
                )
            }
        }
        if (videoId != null) {
            SectionHeader(R.string.exercise_detail_section_video)
            VideoSection(exercise.name, videoId, exercise.videoUrl.orEmpty(), inAppVideo, onOpenVideo)
        }
    }
}

@Composable
private fun SectionHeader(@StringRes title: Int) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = PewcepsSpacing.xl, bottom = PewcepsSpacing.s).semantics { heading() },
    )
}

/** Start and end illustrations, or the single main one. Nothing at all when the exercise has none. */
@Composable
private fun Illustrations(exercise: Exercise) {
    val pair = listOfNotNull(
        exercise.imageStart?.let { it to R.string.exercise_detail_image_start },
        exercise.imagePeak?.let { it to R.string.exercise_detail_image_peak },
    )
    val images = pair.ifEmpty { listOfNotNull(exercise.imageMain?.let { it to R.string.exercise_detail_image_main }) }
    if (images.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().padding(top = PewcepsSpacing.s),
        horizontalArrangement = Arrangement.spacedBy(PewcepsSpacing.s),
    ) {
        images.forEach { (file, label) ->
            AsyncImage(
                model = "file:///android_asset/exercises/img/$file",
                contentDescription = stringResource(label, exercise.name),
                contentScale = ContentScale.Fit,
                modifier = Modifier.weight(1f).clip(MaterialTheme.shapes.medium),
            )
        }
    }
}

@Composable
private fun MuscleMapSection(exercise: Exercise) {
    val all = exercise.primaryMuscles + exercise.secondaryMuscles
    if (all.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = PewcepsSpacing.xl)) {
        MuscleMap(exercise.primaryMuscles, exercise.secondaryMuscles, Modifier.fillMaxWidth())
        val unmapped = musclesWithoutRegion(all)
        if (unmapped.isNotEmpty()) {
            Text(
                stringResource(R.string.exercise_detail_map_unmapped, unmapped.joinToString { it.label }),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = PewcepsSpacing.s),
            )
        }
    }
}

@Composable
private fun Facts(exercise: Exercise) {
    val rows = buildList {
        add(R.string.exercise_detail_fact_equipment to equipmentText(exercise))
        if (exercise.primaryMuscles.isNotEmpty()) add(R.string.exercise_detail_fact_primary to exercise.primaryMuscles.joinToString { it.label })
        if (exercise.secondaryMuscles.isNotEmpty()) add(R.string.exercise_detail_fact_secondary to exercise.secondaryMuscles.joinToString { it.label })
        add(R.string.exercise_detail_fact_log_type to exercise.logType.label)
        add(R.string.exercise_detail_fact_category to stringResource(categoryLabel(exercise.category)))
    }.filter { it.second.isNotBlank() }
    SectionHeader(R.string.exercise_detail_section_details)
    rows.forEachIndexed { index, (label, value) ->
        if (index > 0) Hairline(inset = 0.dp)
        Column(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = PewcepsSpacing.s), verticalArrangement = Arrangement.Center) {
            Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

private fun equipmentText(exercise: Exercise): String {
    val labels = exercise.equipment.joinToString { it.label }
    val detail = exercise.equipmentDetail?.takeIf { it.isNotBlank() }
    return if (detail != null && exercise.equipment.none { it.label.equals(detail, ignoreCase = true) }) {
        if (labels.isEmpty()) detail else "$labels ($detail)"
    } else {
        labels
    }
}

@StringRes
private fun categoryLabel(category: ExerciseCategory): Int = when (category) {
    ExerciseCategory.STRENGTH -> R.string.exercise_detail_category_strength
    ExerciseCategory.STRETCHING -> R.string.exercise_detail_category_stretching
    ExerciseCategory.CARDIO -> R.string.exercise_detail_category_cardio
    ExerciseCategory.OLYMPIC -> R.string.exercise_detail_category_olympic
    ExerciseCategory.PLYOMETRICS -> R.string.exercise_detail_category_plyometrics
    ExerciseCategory.STRONGMAN -> R.string.exercise_detail_category_strongman
}

@Composable
private fun NumberedStep(number: Int, text: String) {
    Row(Modifier.fillMaxWidth().padding(bottom = PewcepsSpacing.m)) {
        Text(
            "$number",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 28.dp),
        )
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun VideoSection(name: String, videoId: String, url: String, inAppVideo: Boolean, onOpenVideo: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var playing by rememberSaveable(videoId) { mutableStateOf(false) }
    if (inAppVideo && playing) {
        YouTubePlayer(videoId, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium))
    } else {
        val play = stringResource(R.string.exercise_detail_video_play)
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(colors.surfaceContainerHigh)
                .clickable(role = Role.Button, onClickLabel = play) { if (inAppVideo) playing = true else onOpenVideo(url) }
                .semantics { contentDescription = play },
        ) {
            Box(Modifier.align(Alignment.Center).size(56.dp).clip(CircleShape).background(colors.primary), contentAlignment = Alignment.Center) {
                Icon(painterResource(PewcepsIcons.PlayArrow), contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(32.dp))
            }
            Text(
                stringResource(R.string.exercise_detail_video_card_label, name),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.align(Alignment.BottomStart).padding(PewcepsSpacing.m),
            )
        }
    }
    if (inAppVideo) {
        Text(
            stringResource(R.string.exercise_detail_video_note),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(top = PewcepsSpacing.s),
        )
    }
    TextButton(onClick = { onOpenVideo(url) }, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.exercise_detail_video_open))
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubePlayer(videoId: String, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                webViewClient = WebViewClient()
                loadUrl(youTubeEmbedUrl(videoId))
            }
        },
        onRelease = { it.destroy() },
    )
}

private val PreviewExercise = Exercise(
    id = "rdb:bench-press",
    name = "Barbell bench press",
    aliases = emptyList(),
    equipment = listOf(Equipment.BARBELL, Equipment.BENCH),
    equipmentDetail = null,
    primaryMuscles = listOf(Muscle.CHEST),
    secondaryMuscles = listOf(Muscle.TRICEPS, Muscle.SHOULDERS),
    logType = LogType.WEIGHT_REPS,
    category = ExerciseCategory.STRENGTH,
    description = "A compound press that builds the chest, shoulders and triceps.",
    instructions = listOf("Lie on the bench with your feet flat.", "Lower the bar to mid chest.", "Press back up until your arms are straight."),
    tips = listOf("Keep your shoulder blades pinched together."),
    videoUrl = "https://www.youtube.com/watch?v=wm47Swzn_98",
    imageStart = null,
    imagePeak = null,
    imageMain = null,
    license = null,
    isCustom = false,
)

@Preview(showBackground = true, heightDp = 900)
@Composable
private fun ExerciseDetailLoadedPreview() {
    PewcepsTheme(darkTheme = false) {
        ExerciseDetailScreen(ExerciseDetailUiState.Loaded(PreviewExercise), onBack = {}, onOpenVideo = {})
    }
}

@Preview(showBackground = true, heightDp = 900)
@Composable
private fun ExerciseDetailBareDarkPreview() {
    PewcepsTheme(darkTheme = true) {
        val bare = PreviewExercise.copy(description = "", instructions = emptyList(), tips = emptyList(), videoUrl = null)
        ExerciseDetailScreen(ExerciseDetailUiState.Loaded(bare), onBack = {}, onOpenVideo = {})
    }
}

@Preview(showBackground = true)
@Composable
private fun ExerciseDetailNotFoundPreview() {
    PewcepsTheme(darkTheme = false) { ExerciseDetailScreen(ExerciseDetailUiState.NotFound, onBack = {}, onOpenVideo = {}) }
}
