package me.chinmaysingh.pewceps.feature.photos.camera

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.photos.R
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoContentMaxWidth
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoIcons
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoImage
import me.chinmaysingh.pewceps.feature.photos.ui.nameRes
import me.chinmaysingh.pewceps.feature.photos.ui.rememberPhotoImage
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

private const val CameraPermissionName = Manifest.permission.CAMERA

/**
 * The camera (design m3 section 2). [onImport] receives picked gallery Uris (as strings) when the user chooses
 * "Import instead"; the caller opens Label photos with them.
 */
@Composable
fun Camera(
    onBack: () -> Unit,
    onImport: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CameraViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHost = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current
    var showTimer by rememberSaveable { mutableStateOf(false) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    // Permission. `requested` survives rotation and process death; the rest is re-read on every resume, so a
    // grant made in the system settings shows straight away.
    var requested by rememberSaveable { mutableStateOf(false) }
    var granted by remember { mutableStateOf(context.hasCameraPermission()) }
    var canAskAgain by remember { mutableStateOf(context.canAskCameraPermissionAgain()) }
    LifecycleResumeEffect(Unit) {
        granted = context.hasCameraPermission()
        canAskAgain = context.canAskCameraPermissionAgain()
        onPauseOrDispose { }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { result ->
        requested = true
        granted = result
        canAskAgain = context.canAskCameraPermissionAgain()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) onImport(uris.map { it.toString() })
    }
    val importInstead = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val permission = cameraPermission(granted, requested, canAskAgain)
    val hasCamera = remember { context.hasAnyCamera() }

    // Leaving the screen, or the app going to the background, ends a countdown.
    DisposableEffect(viewModel) { onDispose { viewModel.cancelCountdown() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.cancelCountdown() }
    // The review screen covers the camera for an unsaved shot and for the saved photos of this visit.
    val focus = state.focus
    BackHandler(enabled = focus != null) {
        if (focus is ReviewFocus.Saved) viewModel.leaveSessionView() else viewModel.retake()
    }

    val executor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(executor) { onDispose { executor.shutdown() } }

    val currentCapture by rememberUpdatedStateOf(imageCapture)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                CameraEvent.Tick -> haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                CameraEvent.CaptureNow -> {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    val capture = currentCapture
                    if (capture == null) viewModel.onCaptureFailed() else capture.takeJpeg(executor, viewModel)
                }
                is CameraEvent.Saved -> snackbarHost.show(context.getString(R.string.review_saved_to, context.getString(event.pose.nameRes)))
                is CameraEvent.NoEarlierPhoto -> snackbarHost.show("No earlier photo of ${context.getString(event.pose.nameRes)} yet")
                CameraEvent.DeleteFailed -> snackbarHost.show(context.getString(R.string.session_delete_failed))
                CameraEvent.EditFailed -> snackbarHost.show(context.getString(R.string.session_edit_failed))
                is CameraEvent.SaveFailed -> snackbarHost.show(
                    if (event.lowStorage) "Couldn't save the photo. Free up space on your phone." else "Couldn't save the photo. Try again.",
                )
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    val live = permission == CameraPermission.Granted && hasCamera &&
        (state.camera == CameraStatus.Starting || state.camera == CameraStatus.Ready)

    Box(modifier.fillMaxSize().background(colors.background)) {
        // The review covers the live camera, which keeps running underneath; TalkBack must not reach it.
        Column(if (focus != null) Modifier.fillMaxSize().clearAndSetSemantics { } else Modifier.fillMaxSize()) {
            CameraTopBar(
                session = state.session,
                showSession = live,
                onBack = onBack,
                onOpenSession = viewModel::openSession,
            )
            if (live) {
                PoseRail(
                    poses = state.poses,
                    selected = state.pose,
                    shot = state.shotPoses,
                    enabled = !state.counting && !state.capturing,
                    autoAdvance = state.autoAdvance,
                    onSelect = viewModel::selectPose,
                    onAutoAdvance = viewModel::setAutoAdvance,
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (live) {
                    Box(Modifier.widthIn(max = PhotoContentMaxWidth).aspectRatio(3f / 4f).background(colors.surfaceContainerLowest)) {
                        CameraPreview(
                            attempt = attempt,
                            callbacks = remember {
                                CameraCallbacks(
                                    onImageCapture = { imageCapture = it },
                                    onStreaming = viewModel::onCameraReady,
                                    onError = viewModel::onCameraError,
                                    onNoCamera = viewModel::onNoCamera,
                                )
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (state.overlayVisible) {
                            val file = state.overlayPhoto
                            if (file != null) {
                                val width = LocalContext.current.resources.displayMetrics.widthPixels
                                val ghost = rememberPhotoImage(file, width)
                                if (ghost is PhotoImage.Ready) {
                                    Image(
                                        bitmap = ghost.bitmap,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = state.ghostAlpha },
                                    )
                                }
                            }
                        }
                        Box(Modifier.fillMaxSize().then(if (state.pose.group == PoseGroup.SKIN) Modifier.faceOvalGuide() else Modifier.distanceFrame()))
                        AngleGuides(viewModel.cue, viewModel.pitch, state.savedTiltDeg)
                        if (state.showFirstPhotoHint) {
                            FirstPhotoHint(
                                poseName = stringResource(state.pose.nameRes),
                                face = state.pose.group == PoseGroup.SKIN,
                                onDismiss = viewModel::dismissHint,
                                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 44.dp),
                            )
                        }
                        state.countdown?.let { CountdownPlate(it, state.timer.seconds, Modifier.align(Alignment.Center)) }
                    }
                } else {
                    StatusPanel(
                        permission = permission,
                        hasCamera = hasCamera,
                        camera = state.camera,
                        modifier = Modifier.widthIn(max = PhotoContentMaxWidth).fillMaxSize(),
                    )
                }
            }
            if (live) {
                GhostRow(
                    level = state.ghostLevel,
                    noEarlierPhoto = state.noEarlierPhoto,
                    poseName = stringResource(state.pose.nameRes),
                    enabled = !state.ghostLoading,
                    onSelect = viewModel::setGhostLevel,
                )
                Hairline(inset = 0.dp)
                ControlBar(
                    state = state,
                    onTimer = {
                        viewModel.cancelCountdown()
                        showTimer = true
                    },
                    onShutter = viewModel::onShutter,
                    onOverlay = viewModel::toggleOverlay,
                )
            } else {
                Hairline(inset = 0.dp)
                ActionBar(
                    permission = permission,
                    hasCamera = hasCamera,
                    camera = state.camera,
                    onAllow = { permissionLauncher.launch(CameraPermissionName) },
                    onOpenSettings = { context.openAppSettings() },
                    onRetry = {
                        attempt++
                        viewModel.onCameraStarting()
                    },
                    onImport = importInstead,
                    onBack = onBack,
                )
            }
        }
        if (focus != null) {
            ReviewScreen(
                focus = focus,
                draft = state.review,
                session = state.session,
                poses = state.poses,
                saving = state.saving,
                actions = remember(viewModel) {
                    ReviewActions(
                        onDraftPose = viewModel::setReviewPose,
                        onDraftDate = viewModel::setReviewDate,
                        onDraftNote = viewModel::setReviewNote,
                        onRetake = viewModel::retake,
                        onSave = viewModel::save,
                        onView = viewModel::viewSessionShot,
                        onRelabel = viewModel::relabel,
                        onSavedDate = viewModel::setSavedDate,
                        onSavedNote = viewModel::setSavedNote,
                        onDelete = viewModel::deleteSessionShot,
                        onDone = viewModel::leaveSessionView,
                    )
                },
            )
        }
        SnackbarHost(snackbarHost, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 128.dp))
    }

    if (showTimer) TimerSheet(selected = state.timer, onSelect = viewModel::setTimer, onDismiss = { showTimer = false })
}

@Composable
private fun <T> rememberUpdatedStateOf(value: T) = androidx.compose.runtime.rememberUpdatedState(value)

private suspend fun SnackbarHostState.show(message: String) {
    currentSnackbarData?.dismiss()
    showSnackbar(message)
}

/** Takes one JPEG into memory. CameraX writes the EXIF rotation and the view-port crop. Runs off the main thread. */
private fun ImageCapture.takeJpeg(executor: java.util.concurrent.Executor, viewModel: CameraViewModel) {
    val out = ByteArrayOutputStream()
    takePicture(
        ImageCapture.OutputFileOptions.Builder(out).build(),
        executor,
        object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) = viewModel.onCaptured(out.toByteArray())

            override fun onError(exception: ImageCaptureException) = viewModel.onCaptureFailed()
        },
    )
}

@Composable
private fun CameraTopBar(
    session: List<ProgressPhoto>,
    showSession: Boolean,
    onBack: () -> Unit,
    onOpenSession: (String?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(colors.background).statusBarsPadding().height(56.dp).padding(start = 4.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(painterResource(PewcepsIcons.ArrowBack), contentDescription = "Back", tint = colors.onSurface)
        }
        if (showSession) SessionStrip(session = session, onOpen = onOpenSession, modifier = Modifier.weight(1f).padding(start = 4.dp))
    }
}

@Composable
private fun CountdownPlate(seconds: Int, total: Int, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    // Announced once at the start and at the last second, not every tick.
    val announcement = when (seconds) {
        total -> "Taking photo in $seconds seconds"
        1 -> "1"
        else -> ""
    }
    Box(
        modifier
            .size(96.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surfaceContainer)
            .border(1.dp, colors.outlineVariant, RoundedCornerShape(16.dp))
            .clearAndSetSemantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = announcement
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(seconds.toString(), style = MaterialTheme.typography.displaySmall, color = colors.onSurface)
    }
}

@Composable
private fun ControlBar(state: CameraUiState, onTimer: () -> Unit, onShutter: () -> Unit, onOverlay: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(colors.background).navigationBarsPadding().height(112.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            val timerLabel = state.timer.buttonLabel
            RoundButton(
                icon = PhotoIcons.Timer,
                container = colors.surfaceContainerHigh,
                tint = colors.onSurfaceVariant,
                description = if (state.timer == TimerOption.OFF) "Timer, off" else "Timer, ${state.timer.seconds} seconds",
                onClick = onTimer,
                enabled = !state.counting,
            )
            Text(
                timerLabel ?: "Timer",
                style = MaterialTheme.typography.labelMedium,
                color = if (timerLabel != null) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Shutter(counting = state.counting, secondsLeft = state.countdown, enabled = state.canTakePhoto || state.counting, onClick = onShutter)
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            val on = state.overlayVisible
            RoundButton(
                icon = PhotoIcons.FramePerson,
                container = if (on) colors.primaryContainer else colors.surfaceContainerHigh,
                tint = if (on) colors.onPrimaryContainer else colors.onSurfaceVariant,
                description = if (on) "Overlay, on" else "Overlay, off",
                stateText = if (state.noEarlierPhoto) "No earlier photo" else null,
                onClick = onOverlay,
                enabled = !state.counting,
                dimmed = state.noEarlierPhoto,
            )
            Text("Overlay", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun RoundButton(
    icon: Int,
    container: androidx.compose.ui.graphics.Color,
    tint: androidx.compose.ui.graphics.Color,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean,
    stateText: String? = null,
    dimmed: Boolean = false,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(48.dp)
            .graphicsLayer { alpha = if (dimmed) 0.5f else 1f }
            .background(container, CircleShape)
            .semantics {
                contentDescription = description
                if (stateText != null) stateDescription = stateText
            },
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(24.dp), tint = tint)
    }
}

@Composable
private fun Shutter(counting: Boolean, secondsLeft: Int?, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val description = if (counting) "Cancel countdown, $secondsLeft seconds left" else "Take photo"
    Box(
        Modifier
            .size(72.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f }
            .border(3.dp, colors.primary, CircleShape)
            .padding(8.dp)
            .clip(CircleShape)
            .background(colors.primary)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (counting) Icon(painterResource(PewcepsIcons.Close), contentDescription = null, modifier = Modifier.size(24.dp), tint = colors.onPrimary)
    }
}

@Composable
private fun StatusPanel(permission: CameraPermission, hasCamera: Boolean, camera: CameraStatus, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val (title, body) = when {
        !hasCamera || camera == CameraStatus.NoCamera ->
            "This phone has no camera" to "You can still import photos from your gallery."
        permission == CameraPermission.Needed ->
            "Camera access" to "Pewceps uses the camera only to take your progress photos. They stay on this phone."
        permission == CameraPermission.DeniedOnce ->
            "Camera access is off" to "Allow it to take photos here. You can still import from your gallery."
        permission == CameraPermission.Blocked ->
            "Camera access is blocked" to "Turn it on in the phone's settings to take photos here."
        else -> "Couldn't start the camera." to "Close any other app using it, then try again."
    }
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(PhotoIcons.PhotoCamera), contentDescription = null, modifier = Modifier.size(24.dp), tint = colors.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, modifier = Modifier.semantics { heading() })
        Text(body, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
    }
}

@Composable
private fun ActionBar(
    permission: CameraPermission,
    hasCamera: Boolean,
    camera: CameraStatus,
    onAllow: () -> Unit,
    onOpenSettings: () -> Unit,
    onRetry: () -> Unit,
    onImport: () -> Unit,
    onBack: () -> Unit,
) {
    val noCamera = !hasCamera || camera == CameraStatus.NoCamera
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            noCamera -> Unit
            permission == CameraPermission.Needed || permission == CameraPermission.DeniedOnce ->
                Button(onClick = onAllow, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Allow camera") }
            permission == CameraPermission.Blocked ->
                Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Open settings") }
            else -> Button(onClick = onRetry, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Try again") }
        }
        if (!noCamera && permission == CameraPermission.Granted && camera == CameraStatus.Error) {
            TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Back") }
        } else {
            TextButton(onClick = onImport, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Import instead") }
        }
    }
}

private fun Context.hasCameraPermission() = checkSelfPermission(CameraPermissionName) == PackageManager.PERMISSION_GRANTED

private fun Context.canAskCameraPermissionAgain(): Boolean =
    findActivity()?.shouldShowRequestPermissionRationale(CameraPermissionName) == true

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun Context.openAppSettings() {
    startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
