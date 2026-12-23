package me.chinmaysingh.pewceps.feature.meds.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable
import me.chinmaysingh.pewceps.feature.meds.ui.MedsHome

/** Meds home: today's doses. Pushed from the Home hub. */
@Serializable
data object MedsRoute

fun NavGraphBuilder.medsGraph(navController: NavController) {
    composable<MedsRoute> {
        MedsHome(onBack = navController::popBackStack)
    }
}
