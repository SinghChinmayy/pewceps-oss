package me.chinmaysingh.pewceps.core.photos

import android.net.Uri
import java.io.File

/** Private on-disk storage for progress photo files. Names, not paths, are what callers keep. */
interface PhotoStore {
    /** Writes [bytes] as a new photo and returns its file name. Throws on failure, leaving no file. */
    suspend fun saveBytes(bytes: ByteArray): String

    /** Stream-copies [uri] into a new photo and returns its file name. Throws on failure, leaving no file. */
    suspend fun importFrom(uri: Uri): String

    /** The file for [name]. It may not exist; check before reading. */
    fun file(name: String): File

    /** Deletes [name]. A missing file is not an error. */
    fun delete(name: String)
}
