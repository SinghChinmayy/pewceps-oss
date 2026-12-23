package me.chinmaysingh.pewceps.feature.photos.ui

import android.content.Context
import android.media.ExifInterface
import android.net.Uri
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** The day a picked image was taken. Null when nothing can be read; callers fall back to today. */
interface PhotoDateReader {
    suspend fun dateTaken(uri: Uri): LocalDate?
}

/** Date taken (EXIF), else the media store's date taken, else its last-modified time. Never throws. */
class ContentPhotoDateReader @Inject constructor(
    @ApplicationContext private val context: Context,
) : PhotoDateReader {
    override suspend fun dateTaken(uri: Uri): LocalDate? = withContext(Dispatchers.IO) {
        runCatching { exifDate(uri) }.getOrNull()
            ?: runCatching { mediaStoreDate(uri) }.getOrNull()
    }

    private fun exifDate(uri: Uri): LocalDate? =
        context.contentResolver.openInputStream(uri)?.use { stream ->
            parseExifDate(ExifInterface(stream).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        }

    private fun mediaStoreDate(uri: Uri): LocalDate? {
        val columns = arrayOf(MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_MODIFIED)
        context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            val takenMs = cursor.getLongOrZero(0)
            val modifiedSec = cursor.getLongOrZero(1)
            val millis = when {
                takenMs > 0 -> takenMs
                modifiedSec > 0 -> modifiedSec * 1000
                else -> return null
            }
            return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
        }
        return null
    }

    private fun android.database.Cursor.getLongOrZero(index: Int): Long =
        if (isNull(index)) 0L else getLong(index)
}

/** EXIF dates look like "2026:12:08 10:11:12". Anything else, or an impossible day, is null. */
internal fun parseExifDate(value: String?): LocalDate? {
    val text = value?.trim() ?: return null
    if (text.length < 10) return null
    val parts = text.substring(0, 10).split(':')
    if (parts.size != 3) return null
    val year = parts[0].toIntOrNull() ?: return null
    val month = parts[1].toIntOrNull() ?: return null
    val day = parts[2].toIntOrNull() ?: return null
    return runCatching { LocalDate.of(year, month, day) }.getOrNull()?.takeIf { year >= 1990 }
}
