package me.chinmaysingh.pewceps.feature.health.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable
import me.chinmaysingh.pewceps.feature.health.ui.HealthScreen
import me.chinmaysingh.pewceps.feature.health.ui.HealthTypeDetailScreen

@Serializable
data object HealthRoute

@Serializable
data class HealthTypeDetailRoute(val typeKey: String)

fun NavHostController.navigateToHealthConnect() {
    navigate(HealthRoute)
}

fun NavGraphBuilder.healthGraph(navController: NavHostController) {
    composable<HealthRoute> {
        HealthScreen(
            onBack = { navController.popBackStack() },
            onOpenTypeDetail = { typeKey ->
                navController.navigate(HealthTypeDetailRoute(typeKey))
            },
        )
    }
    composable<HealthTypeDetailRoute> { entry ->
        val route = entry.toRoute<HealthTypeDetailRoute>()
        HealthTypeDetailScreen(
            typeKey = route.typeKey,
            onBack = { navController.popBackStack() },
        )
    }
}
