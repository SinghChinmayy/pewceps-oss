package me.chinmaysingh.pewceps.feature.skincare.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable
import me.chinmaysingh.pewceps.feature.photos.navigation.PhotoDetailRoute
import me.chinmaysingh.pewceps.feature.photos.navigation.skinCameraRoute
import me.chinmaysingh.pewceps.feature.skincare.ui.history.SkincareCheckInHistory
import me.chinmaysingh.pewceps.feature.skincare.ui.product.SkincareProduct
import me.chinmaysingh.pewceps.feature.skincare.ui.routine.SkincareRoutine
import me.chinmaysingh.pewceps.feature.skincare.ui.settings.SkincareCheckInSettings
import me.chinmaysingh.pewceps.feature.skincare.ui.today.SkincareToday

/** Skincare home: the week overview and today's routines. Pushed from the Home hub. */
@Serializable
data object SkincareRoute

/** Add products ([id] null) or edit one. The property name must match `ProductViewModel.ARG_ID`. */
@Serializable
data class SkincareProductRoute(val id: String? = null)

/** The plan: every product by routine. */
@Serializable
data object SkincarePlanRoute

/** Past skin check-ins, newest first. Opened from the Today screen. */
@Serializable
data object SkincareCheckInsRoute

/** "Skin check-in needs": which face poses and whether feel counts. Opened from the Today screen's overflow menu. */
@Serializable
data object SkincareCheckInSettingsRoute

fun NavGraphBuilder.skincareGraph(navController: NavController) {
    composable<SkincareRoute> {
        SkincareToday(
            onBack = navController::popBackStack,
            onAddProduct = { navController.navigate(SkincareProductRoute()) },
            onOpenProduct = { id -> navController.navigate(SkincareProductRoute(id)) },
            onEditPlan = { navController.navigate(SkincarePlanRoute) },
            onOpenCheckIns = { navController.navigate(SkincareCheckInsRoute) },
            onTakePhotos = { navController.navigate(skinCameraRoute()) },
            onOpenPhoto = { id -> navController.navigate(PhotoDetailRoute(id)) },
            onOpenCheckInSettings = { navController.navigate(SkincareCheckInSettingsRoute) },
        )
    }
    composable<SkincareCheckInSettingsRoute> {
        SkincareCheckInSettings(onBack = navController::popBackStack)
    }
    composable<SkincareCheckInsRoute> {
        SkincareCheckInHistory(onBack = navController::popBackStack)
    }
    composable<SkincareProductRoute> {
        SkincareProduct(
            onClose = navController::popBackStack,
            onEdit = { id -> navController.navigate(SkincareProductRoute(id)) },
        )
    }
    composable<SkincarePlanRoute> {
        SkincareRoutine(
            onBack = navController::popBackStack,
            onAddProduct = { navController.navigate(SkincareProductRoute()) },
            onEditProduct = { id -> navController.navigate(SkincareProductRoute(id)) },
        )
    }
}
