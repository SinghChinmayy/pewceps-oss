package me.chinmaysingh.pewceps.feature.body.data.bmt

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.InputStream
import javax.inject.Inject

data class BmtOpenedFile(
    val displayName: String,
    val inputStream: InputStream,
)

interface BmtFileOpener {
    fun open(uriString: String): BmtOpenedFile
}

class AndroidBmtFileOpener @Inject constructor(
    @ApplicationContext private val context: Context,
) : BmtFileOpener {
    override fun open(uriString: String): BmtOpenedFile {
        val uri = Uri.parse(uriString)
        val displayName = resolveDisplayName(uri)
        val stream = when (uri.scheme) {
            "file" -> {
                val path = uri.path ?: throw FileNotFoundException("Missing file path for $uriString")
                FileInputStream(File(path))
            }
            else -> context.contentResolver.openInputStream(uri)
                ?: throw FileNotFoundException("Unable to open $uriString")
        }
        return BmtOpenedFile(displayName = displayName, inputStream = stream)
    }

    private fun resolveDisplayName(uri: Uri): String {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).name }?.takeIf { it.isNotBlank() } ?: "bmt_export.csv"
        }
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "bmt_export.csv"
    }
}
