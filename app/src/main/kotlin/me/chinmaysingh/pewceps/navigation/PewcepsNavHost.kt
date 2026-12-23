package me.chinmaysingh.pewceps.navigation

import androidx.annotation.DrawableRes
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import me.chinmaysingh.pewceps.core.ui.component.AppIconBadge
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.body.ui.navigation.BodyOverviewRoute
import me.chinmaysingh.pewceps.feature.body.ui.navigation.bodyGraph
import me.chinmaysingh.pewceps.feature.body.ui.navigation.navigateToBodyBmtImport
import me.chinmaysingh.pewceps.feature.health.navigation.healthGraph
import me.chinmaysingh.pewceps.feature.health.navigation.navigateToHealthConnect
import me.chinmaysingh.pewceps.feature.photos.navigation.PhotosRoute
import me.chinmaysingh.pewceps.feature.photos.navigation.photosGraph
import me.chinmaysingh.pewceps.feature.settings.navigation.ProfileRoute
import me.chinmaysingh.pewceps.feature.settings.navigation.profileGraph
import me.chinmaysingh.pewceps.feature.meds.navigation.MedsRoute
import me.chinmaysingh.pewceps.feature.meds.navigation.medsGraph
import me.chinmaysingh.pewceps.feature.skincare.navigation.SkincareRoute
import me.chinmaysingh.pewceps.feature.skincare.navigation.skincareGraph
import me.chinmaysingh.pewceps.feature.workouts.navigation.WorkoutsRoute
import me.chinmaysingh.pewceps.feature.workouts.navigation.navigateToFitNotesImport
import me.chinmaysingh.pewceps.feature.workouts.navigation.workoutsGraph

data class SharedImport(
    val fileName: String,
    val uriString: String,
)

/** A root destination shown in the bottom bar (design system 4.x "Bottom navigation"). */
private enum class Tab(
    val label: String,
    val route: Any,
    @DrawableRes val icon: Int,
    @DrawableRes val iconSelected: Int,
) {
    Home("Home", HomeRoute, PewcepsIcons.Home, PewcepsIcons.HomeFilled),
    Profile("Profile", ProfileRoute, PewcepsIcons.Person, PewcepsIcons.PersonFilled),
    ;

    fun isIn(destination: NavDestination?): Boolean =
        destination?.hierarchy?.any { it.hasRoute(route::class) } == true
}

@Composable
fun PewcepsNavHost(
    modifier: Modifier = Modifier,
    sharedImport: SharedImport? = null,
    onConsumeSharedImport: () -> Unit = {},
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    // Pushed screens (Body overview, site history) take the whole screen; the bar only shows on a root tab.
    val showBar = destination == null || Tab.entries.any { it.isIn(destination) }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        // Each screen already pads for the status bar; the bar below pads for the navigation bar.
        contentWindowInsets = WindowInsets(0),
        bottomBar = { if (showBar) PewcepsBottomBar(navController, destination) },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = HomeRoute,
            modifier = Modifier.padding(innerPadding),
            // The default is a 700 ms crossfade, which makes every tab switch feel slow. Swap instantly.
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) {
            composable<HomeRoute> { HomeScreen(
                    onOpenMeasures = { navController.navigate(BodyOverviewRoute) },
                    onOpenPhotos = { navController.navigate(PhotosRoute()) },
                    onOpenSkincare = { navController.navigate(SkincareRoute) },
                    onOpenWorkouts = { navController.navigate(WorkoutsRoute) },
                    onOpenMeds = { navController.navigate(MedsRoute) },
                    onOpenHealth = { navController.navigateToHealthConnect() },
                ) }
            bodyGraph(navController = navController)
            healthGraph(navController = navController)
            photosGraph(
                navController = navController,
                onSkincareCheckIn = { navController.navigate(SkincareRoute) },
            )
            skincareGraph(navController = navController)
            workoutsGraph(navController = navController)
            medsGraph(navController = navController)
            profileGraph(
                onImportBmt = { navController.navigateToBodyBmtImport() },
                onImportFitNotes = { navController.navigateToFitNotesImport() },
                onOpenHealthConnect = { navController.navigateToHealthConnect() },
            )
        }
    }

    if (sharedImport != null) {
        SharedImportDialog(
            sharedImport = sharedImport,
            onImportBmt = {
                onConsumeSharedImport()
                navController.navigateToBodyBmtImport(initialUri = sharedImport.uriString)
            },
            onImportFitNotes = {
                onConsumeSharedImport()
                navController.navigateToFitNotesImport(initialUri = sharedImport.uriString)
            },
            onDismiss = onConsumeSharedImport,
        )
    }
}

@Composable
private fun SharedImportDialog(
    sharedImport: SharedImport,
    onImportBmt: () -> Unit,
    onImportFitNotes: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val isFitNotesFirst = sharedImport.fileName.endsWith(".fitnotes", ignoreCase = true) ||
        sharedImport.fileName.endsWith(".db", ignoreCase = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceContainer,
        title = {
            Text(
                text = "Import shared file",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = sharedImport.fileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(16.dp))
                val bmtOption = SharedOption(
                    icon = PewcepsIcons.AppBmt,
                    whiteBackdrop = true,
                    title = "Body measurements (BMT)",
                    subtitle = "Continue with this CSV in BMT importer",
                    onClick = onImportBmt,
                )
                val fitNotesOption = SharedOption(
                    icon = PewcepsIcons.AppFitNotes,
                    whiteBackdrop = false,
                    title = "Workouts (FitNotes)",
                    subtitle = "Continue with this backup in FitNotes importer",
                    onClick = onImportFitNotes,
                )
                val options = if (isFitNotesFirst) listOf(fitNotesOption, bmtOption) else listOf(bmtOption, fitNotesOption)
                options.forEachIndexed { index, option ->
                    if (index > 0) Spacer(Modifier.height(8.dp))
                    SharedImportOption(option)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

private data class SharedOption(
    val icon: Int,
    val whiteBackdrop: Boolean,
    val title: String,
    val subtitle: String,
    val onClick: () -> Unit,
)

@Composable
private fun SharedImportOption(option: SharedOption) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = option.title, role = Role.Button, onClick = option.onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIconBadge(icon = option.icon, whiteBackdrop = option.whiteBackdrop)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = option.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurface,
                )
                Text(
                    text = option.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Icon(
                painter = painterResource(PewcepsIcons.ChevronRight),
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun PewcepsBottomBar(navController: NavHostController, destination: NavDestination?) {
    val colors = MaterialTheme.colorScheme
    Column {
        HorizontalDivider(color = colors.outlineVariant)
        NavigationBar(
            containerColor = colors.background,
            contentColor = colors.onSurface,
            tonalElevation = 0.dp,
        ) {
            Tab.entries.forEach { tab ->
                val selected = tab.isIn(destination)
                NavigationBarItem(
                    selected = selected,
                    onClick = {
                        if (!selected) {
                            navController.navigate(tab.route) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    },
                    icon = {
                        Icon(painterResource(if (selected) tab.iconSelected else tab.icon), contentDescription = null)
                    },
                    label = { Text(tab.label) },
                    alwaysShowLabel = true,
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.primary,
                        selectedTextColor = colors.primary,
                        indicatorColor = colors.primary.copy(alpha = 0.12f),
                        unselectedIconColor = colors.onSurface,
                        unselectedTextColor = colors.onSurface,
                    ),
                )
            }
        }
    }
}
