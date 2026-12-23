package me.chinmaysingh.pewceps.feature.skincare.ui.day

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.feature.photos.api.PhotoThumbnail
import me.chinmaysingh.pewceps.feature.skincare.ui.today.slotLabel

/**
 * The day sheet's skin photos: a thumbnail per photo of the day, each opening its detail. Draws nothing when the day
 * has none, so a day without photos stays as short as before.
 */
@Composable
internal fun DaySkinPhotos(photos: List<ProgressPhoto>, onOpenPhoto: (String) -> Unit, modifier: Modifier = Modifier) {
    if (photos.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(top = 24.dp)) {
        Text(
            text = "Skin photos",
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface,
            modifier = Modifier.heightIn(min = 40.dp).semantics { heading() },
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            photos.forEach { photo ->
                val label = photo.pose?.slotLabel() ?: "Skin"
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    PhotoThumbnail(
                        photo = photo,
                        modifier = Modifier
                            .size(width = 72.dp, height = 96.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable(onClickLabel = "Open photo", role = Role.Button) { onOpenPhoto(photo.id) }
                            .semantics { contentDescription = "$label photo" },
                        contentDescription = null,
                    )
                    Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}
