package me.chinmaysingh.pewceps.navigation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.serialization.Serializable
import me.chinmaysingh.pewceps.R
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons

@Serializable
data object HomeRoute

private val ContentMaxWidth = 600.dp

/** The Home hub: one button per area of the app. Measures opens the Body overview, Photos opens progress photos, Skincare the routine, Workouts the training log, Meds today's doses. */
@Composable
fun HomeScreen(
    onOpenMeasures: () -> Unit,
    onOpenPhotos: () -> Unit,
    onOpenSkincare: () -> Unit,
    onOpenWorkouts: () -> Unit,
    onOpenMeds: () -> Unit,
    onOpenHealth: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDev = LocalContext.current.packageName.endsWith(".dev")
    Box(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 56.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Home",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() },
                )
                EnvironmentChip(isDev = isDev)
            }
            HomeButton(label = "Measures", icon = PewcepsIcons.Body, onClick = onOpenMeasures)
            Spacer(Modifier.height(8.dp))
            HomeButton(label = "Photos", icon = R.drawable.ic_home_photos, onClick = onOpenPhotos)
            Spacer(Modifier.height(8.dp))
            HomeButton(label = "Skincare", icon = PewcepsIcons.Skincare, onClick = onOpenSkincare)
            Spacer(Modifier.height(8.dp))
            HomeButton(label = "Workouts", icon = PewcepsIcons.FitnessCenter, onClick = onOpenWorkouts)
            Spacer(Modifier.height(8.dp))
            HomeButton(label = "Meds", icon = PewcepsIcons.Medication, onClick = onOpenMeds)
            Spacer(Modifier.height(8.dp))
            HomeButton(label = "Health", icon = PewcepsIcons.MonitorHeart, onClick = onOpenHealth)
        }
    }
}

@Composable
private fun EnvironmentChip(isDev: Boolean) {
    val colors = MaterialTheme.colorScheme
    val container = if (isDev) colors.primaryContainer else colors.surfaceContainerHigh
    val content = if (isDev) colors.onPrimaryContainer else colors.onSurfaceVariant
    val border = if (isDev) colors.primary else colors.outlineVariant
    val badgeBg = if (isDev) colors.primary else colors.onSurface
    val label = if (isDev) "Dev" else "Prod"

    Surface(
        shape = CircleShape,
        color = container,
        border = BorderStroke(1.dp, border),
        modifier = Modifier
            .heightIn(min = 32.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = if (isDev) "Pewceps Dev" else "Pewceps Prod"
            },
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = content,
            )
        }
    }
}

@Composable
private fun HomeButton(label: String, icon: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surfaceContainer)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = colors.onSurface, modifier = Modifier.size(24.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
    }
}
