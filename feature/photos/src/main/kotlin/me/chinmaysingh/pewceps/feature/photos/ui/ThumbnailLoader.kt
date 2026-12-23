package me.chinmaysingh.pewceps.feature.photos.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** What a photo file turned into. */
internal sealed interface PhotoImage {
    /** Not decoded yet. */
    data object Loading : PhotoImage

    /** The file is gone or unreadable. */
    data object Missing : PhotoImage

    data class Ready(val bitmap: ImageBitmap) : PhotoImage
}

/**
 * Decodes photos at a reduced size, off the main thread, and keeps them in a small memory cache. Grids ask for
 * about 256 px; the detail screen asks for the screen size. Nothing here ever decodes a full-size bitmap
 * for a thumbnail: `inSampleSize` shrinks the file while it is read.
 */
internal object PhotoImages {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    private fun key(file: File, maxSide: Int) = "${file.path}|${file.lastModified()}|$maxSide"

    /** The cached image, or null. Cheap enough for composition. */
    fun peek(file: File, maxSide: Int): PhotoImage.Ready? =
        cache.get(key(file, maxSide))?.let { PhotoImage.Ready(it.asImageBitmap()) }

    suspend fun load(file: File, maxSide: Int): PhotoImage = withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext PhotoImage.Missing
        val key = key(file, maxSide)
        cache.get(key)?.let { return@withContext PhotoImage.Ready(it.asImageBitmap()) }
        val bitmap = runCatching { decode(file, maxSide) }.getOrNull() ?: return@withContext PhotoImage.Missing
        cache.put(key, bitmap)
        PhotoImage.Ready(bitmap.asImageBitmap())
    }

    private fun decode(file: File, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val decoded = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val degrees = when (
            runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
        ) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return decoded
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { postRotate(degrees) }, true)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }
}

/** The image for [file]: from the cache at once when it is there, else decoded in the background. */
@Composable
internal fun rememberPhotoImage(file: File, maxSide: Int): PhotoImage {
    var image by remember(file, maxSide) { mutableStateOf<PhotoImage>(PhotoImages.peek(file, maxSide) ?: PhotoImage.Loading) }
    LaunchedEffect(file, maxSide) {
        if (image !is PhotoImage.Ready) image = PhotoImages.load(file, maxSide)
    }
    return image
}
