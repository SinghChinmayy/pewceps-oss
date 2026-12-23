package me.chinmaysingh.pewceps.feature.photos.camera

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.feature.photos.R
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoImage
import me.chinmaysingh.pewceps.feature.photos.ui.nameRes
import me.chinmaysingh.pewceps.feature.photos.ui.rememberPhotoImage

/** Decode size for the 48 dp thumbnails (about 3x on a dense phone). */
private const val StripThumbPx = 160

/**
 * The shots of this visit (design m3b 1b item 4): 48 dp thumbnails, newest last, the count at the end. A tap opens the
 * review on that photo, or on the newest from the count. With no shots it says so, in the same height.
 */
@Composable
internal fun SessionStrip(session: List<ProgressPhoto>, onOpen: (String?) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    if (session.isEmpty()) {
        Box(modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
            Text(stringResource(R.string.session_none), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        return
    }
    val listState = rememberLazyListState()
    // The newest is always in view.
    LaunchedEffect(session.size) { listState.scrollToItem(session.lastIndex) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        val stripDescription = stringResource(R.string.session_strip_description)
        LazyRow(
            modifier = Modifier.weight(1f).semantics { contentDescription = stripDescription },
            state = listState,
            contentPadding = PaddingValues(end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(session, key = { _, photo -> photo.id }) { index, photo ->
                val pose = photo.pose?.let { stringResource(it.nameRes) } ?: ""
                StripThumb(
                    photo = photo,
                    description = stringResource(R.string.session_thumb_description, pose, index + 1, session.size),
                    onClick = { onOpen(photo.id) },
                )
            }
        }
        Box(
            Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = { onOpen(null) }).padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (session.size == 1) stringResource(R.string.session_count_one) else stringResource(R.string.session_count_many, session.size),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/** A 48 dp square thumbnail that opens the review. Missing files show the flat placeholder colour. */
@Composable
private fun StripThumb(photo: ProgressPhoto, description: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.extraSmall
    val image = rememberPhotoImage(photo.file, StripThumbPx)
    Box(
        Modifier
            .size(48.dp)
            .clip(shape)
            .background(colors.surfaceContainerHigh)
            .border(1.dp, colors.outlineVariant, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        if (image is PhotoImage.Ready) {
            Image(bitmap = image.bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}
