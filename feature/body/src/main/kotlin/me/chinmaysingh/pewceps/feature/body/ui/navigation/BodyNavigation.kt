package me.chinmaysingh.pewceps.feature.body.ui.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable
import me.chinmaysingh.pewceps.feature.body.ui.checkin.CheckInSettings
import me.chinmaysingh.pewceps.feature.body.ui.importbmt.BmtImportScreenRoot
import me.chinmaysingh.pewceps.feature.body.ui.measurements.Measurements

/** The Measurements screen (the route keeps its old name so `:app` compiles unchanged). Pushed from the Home hub. */
@Serializable
data object BodyOverviewRoute

/** Check-in settings: which sites a measurements check-in needs. Reached from the Measurements app bar. */
@Serializable
data object BodyCheckInSettingsRoute

/** Import measurements from a Body Measurement Tracker (BMT) CSV export. */
@Serializable
data class BodyBmtImportRoute(val initialUri: String? = null)

fun NavController.navigateToBodyBmtImport(initialUri: String? = null) {
    navigate(BodyBmtImportRoute(initialUri)) {
        popUpTo<BodyBmtImportRoute> { inclusive = true }
    }
}

fun NavGraphBuilder.bodyGraph(navController: NavController) {
    composable<BodyOverviewRoute> {
        Measurements(
            onBack = navController::popBackStack,
            onOpenCheckInSettings = { navController.navigate(BodyCheckInSettingsRoute) },
        )
    }
    composable<BodyCheckInSettingsRoute> { CheckInSettings(onBack = navController::popBackStack) }
    composable<BodyBmtImportRoute> { entry ->
        val route = entry.toRoute<BodyBmtImportRoute>()
        BmtImportScreenRoot(
            initialUri = route.initialUri,
            onBack = navController::popBackStack,
        )
    }
}
