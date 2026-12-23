package me.chinmaysingh.pewceps.feature.settings.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable
import me.chinmaysingh.pewceps.feature.settings.ui.SettingsScreen

/** The Profile tab root. It is a bottom-bar destination, so it has no back action. */
@Serializable
data object ProfileRoute

fun NavGraphBuilder.profileGraph(
    onImportBmt: (() -> Unit)? = null,
    onImportFitNotes: (() -> Unit)? = null,
    onOpenHealthConnect: (() -> Unit)? = null,
) {
    composable<ProfileRoute> {
        SettingsScreen(
            showBack = false,
            onImportBmt = onImportBmt,
            onImportFitNotes = onImportFitNotes,
            onOpenHealthConnect = onOpenHealthConnect,
        )
    }
}
