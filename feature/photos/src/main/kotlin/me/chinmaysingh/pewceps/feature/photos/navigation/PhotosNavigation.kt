package me.chinmaysingh.pewceps.feature.photos.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable
import java.time.LocalDate
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.feature.photos.camera.Camera
import me.chinmaysingh.pewceps.feature.photos.compare.Compare
import me.chinmaysingh.pewceps.feature.photos.compare.CompareSide
import me.chinmaysingh.pewceps.feature.photos.ui.LabelPhotos
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoCheckInSettings
import me.chinmaysingh.pewceps.feature.photos.ui.PHOTOS_MESSAGE_KEY
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoDetail
import me.chinmaysingh.pewceps.feature.photos.ui.Photos
import me.chinmaysingh.pewceps.feature.photos.ui.PhotosMessage

/**
 * Photos home: the grid by day. Reached from the Home hub. [group] is a `PoseGroup.key` that starts the All / Body / Skin
 * chips on that group; null starts on All. Use [skinPhotosRoute] to open the library on Skin.
 */
@Serializable
data class PhotosRoute(val group: String? = null)

/** Photos home with the Skin chip on, for another module to open (through `:app`). */
fun skinPhotosRoute(): PhotosRoute = PhotosRoute(group = PoseGroup.SKIN.key)

/** The camera in skin mode: only Face front, Face left and Face right, starting on Face front. */
fun skinCameraRoute(): CameraRoute = CameraRoute(group = PoseGroup.SKIN.key)

/**
 * The camera. [pose] is a `Pose.key` to start on. [group] is a `PoseGroup.key` that limits the pose rail: "skin" offers only
 * Face front, Face left and Face right (starting on Face front); null or "body" is the body rail (no face poses). With a
 * [group] of null, a face [pose] still opens the skin rail. Null [pose] starts on the first pose of the rail.
 */
@Serializable
data class CameraRoute(val pose: String? = null, val group: String? = null)

/** Check-in settings: which body poses make a complete body photo check-in. Reached from the library's overflow menu. */
@Serializable
data object CheckInSettingsRoute

/** Photo detail for one photo. */
@Serializable
data class PhotoDetailRoute(val id: String)

/**
 * Label photos. With [uris] (content Uris from the system picker) the files are imported first; with none it opens
 * the photos that are unlabelled right now.
 */
@Serializable
data class LabelPhotosRoute(val uris: List<String> = emptyList())

/**
 * Compare two photos of one pose. [pose] is a `Pose.key` (null opens the pose with the most photos); [afterId] and
 * [beforeId] start the selection on those photos, either one or neither.
 */
@Serializable
data class CompareRoute(val pose: String? = null, val afterId: String? = null, val beforeId: String? = null)

/**
 * The Photos destinations. [onOpenSkinDay] is what a skin photo's "Skin check-in · <date>" row calls with that photo's
 * date; `:app` passes the Skincare navigation. [onSkincareCheckIn] opens the skincare check-in from the "+" sheet.
 * With null (the default) those shortcuts are not shown.
 */
fun NavGraphBuilder.photosGraph(
    navController: NavController,
    onOpenSkinDay: ((LocalDate) -> Unit)? = null,
    onSkincareCheckIn: (() -> Unit)? = null,
) {
    composable<PhotosRoute> {
        Photos(
            onBack = navController::popBackStack,
            onTakePhoto = { group -> navController.navigate(CameraRoute(group = group?.key)) },
            onOpenPhoto = { id -> navController.navigate(PhotoDetailRoute(id)) },
            onLabel = { uris -> navController.navigate(LabelPhotosRoute(uris)) },
            onCompare = { pose -> navController.navigate(CompareRoute(pose = pose.key)) },
            onOpenCheckInSettings = { navController.navigate(CheckInSettingsRoute) },
            onSkincareCheckIn = onSkincareCheckIn,
        )
    }

    composable<CheckInSettingsRoute> {
        PhotoCheckInSettings(onBack = navController::popBackStack)
    }

    composable<CameraRoute> {
        Camera(
            onBack = navController::popBackStack,
            onImport = { uris ->
                // Replace the camera with the label screen, so back from labelling returns to Photos home.
                navController.navigate(LabelPhotosRoute(uris)) { popUpTo<CameraRoute> { inclusive = true } }
            },
        )
    }

    composable<CompareRoute> {
        Compare(
            onBack = navController::popBackStack,
            onTakePhoto = { pose -> navController.navigate(CameraRoute(pose.key)) },
            onImport = { uris -> navController.navigate(LabelPhotosRoute(uris)) },
        )
    }

    composable<PhotoDetailRoute> {
        PhotoDetail(
            onBack = navController::popBackStack,
            onOpenSkinDay = onOpenSkinDay,
            onCompare = { target ->
                navController.navigate(
                    CompareRoute(
                        pose = target.pose.key,
                        afterId = target.photoId.takeIf { target.side == CompareSide.After },
                        beforeId = target.photoId.takeIf { target.side == CompareSide.Before },
                    ),
                )
            },
            onDeleted = {
                navController.previousBackStackEntry?.savedStateHandle?.set(PHOTOS_MESSAGE_KEY, PhotosMessage.PhotoDeleted.key)
                navController.popBackStack()
            },
        )
    }

    composable<LabelPhotosRoute> {
        LabelPhotos(
            onDone = navController::popBackStack,
            onImportFailed = {
                navController.previousBackStackEntry?.savedStateHandle?.set(PHOTOS_MESSAGE_KEY, PhotosMessage.ImportFailed.key)
                navController.popBackStack()
            },
        )
    }
}
