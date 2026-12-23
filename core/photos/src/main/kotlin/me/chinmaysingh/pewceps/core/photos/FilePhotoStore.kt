package me.chinmaysingh.pewceps.core.photos

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.chinmaysingh.pewceps.core.common.Uuid7
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.Clock

/**
 * [PhotoStore] over one directory, normally `filesDir/progress_photos/`.
 *
 * Every write goes to a `.tmp` file first and is renamed into place, so a crash leaves at most a
 * stray temp file, never a half-written photo under a real name.
 */
class FilePhotoStore(
    private val dir: File,
    private val resolver: ContentResolver,
    private val clock: Clock,
) : PhotoStore {
    override suspend fun saveBytes(bytes: ByteArray): String = write { out -> out.write(bytes) }

    override suspend fun importFrom(uri: Uri): String {
        val input = withContext(Dispatchers.IO) {
            resolver.openInputStream(uri) ?: throw IOException("Cannot open $uri")
        }
        return input.use { stream -> write { out -> stream.copyTo(out) } }
    }

    override fun file(name: String): File = File(dir, name)

    override fun delete(name: String) {
        File(dir, name).delete()
    }

    private suspend fun write(fill: (OutputStream) -> Unit): String = withContext(Dispatchers.IO) {
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) throw IOException("Cannot create $dir")
        val name = "${Uuid7.next(clock.millis())}.jpg"
        val temp = File(dir, "$name.tmp")
        try {
            temp.outputStream().use(fill)
            if (!temp.renameTo(File(dir, name))) throw IOException("Cannot rename $temp")
        } catch (t: Throwable) {
            temp.delete()
            throw t
        }
        name
    }
}
