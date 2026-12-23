package me.chinmaysingh.pewceps.feature.photos.api

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoImage
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoPlaceholder
import me.chinmaysingh.pewceps.feature.photos.ui.ThumbSizeTarget
import me.chinmaysingh.pewceps.feature.photos.ui.rememberPhotoImage

/**
 * A small crop-filled picture of [photo], for other modules (the skin check-in card, the day sheet). It reads the
 * file at a reduced size off the main thread, and draws a placeholder while it loads and when the file is missing.
 *
 * The caller sets the size and shape through [modifier] and any tap handling around it. [contentDescription] is what
 * TalkBack reads; pass null when a parent already describes the picture.
 */
@Composable
fun PhotoThumbnail(photo: ProgressPhoto, modifier: Modifier = Modifier, contentDescription: String?) {
    val image = rememberPhotoImage(photo.file, ThumbSizeTarget)
    Box(if (contentDescription != null) modifier.semantics { this.contentDescription = contentDescription } else modifier) {
        when (image) {
            is PhotoImage.Ready -> Image(
                bitmap = image.bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            PhotoImage.Loading -> PhotoPlaceholder(missing = false, modifier = Modifier.fillMaxSize())
            PhotoImage.Missing -> PhotoPlaceholder(missing = true, modifier = Modifier.fillMaxSize())
        }
    }
}
