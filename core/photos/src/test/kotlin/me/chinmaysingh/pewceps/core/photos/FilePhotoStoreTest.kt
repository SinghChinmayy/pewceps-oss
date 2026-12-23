package me.chinmaysingh.pewceps.core.photos

import android.net.Uri
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class FilePhotoStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var dir: File
    private lateinit var store: FilePhotoStore

    @Before
    fun setUp() {
        dir = File(tmp.root, "progress_photos")
        val clock = Clock.fixed(Instant.parse("2026-12-12T08:00:00Z"), ZoneOffset.UTC)
        store = FilePhotoStore(dir, RuntimeEnvironment.getApplication().contentResolver, clock)
    }

    @Test
    fun `saveBytes writes the bytes under a jpg name and leaves no temp file`() = runTest {
        val name = store.saveBytes(byteArrayOf(1, 2, 3))

        assertTrue(name.endsWith(".jpg"))
        assertContentEquals(byteArrayOf(1, 2, 3), store.file(name).readBytes())
        assertEquals(listOf(name), dir.list()!!.toList())
    }

    @Test
    fun `two saves get different names`() = runTest {
        assertNotEquals(store.saveBytes(byteArrayOf(1)), store.saveBytes(byteArrayOf(1)))
    }

    @Test
    fun `delete removes the file and a missing file is fine`() = runTest {
        val name = store.saveBytes(byteArrayOf(1))
        store.delete(name)
        assertFalse(store.file(name).exists())
        store.delete(name)
        store.delete("never-existed.jpg")
    }

    @Test
    fun `importFrom copies the stream into a new file`() = runTest {
        val source = tmp.newFile("pic.jpg").also { it.writeBytes(ByteArray(100_000) { i -> i.toByte() }) }

        val name = store.importFrom(Uri.fromFile(source))

        assertContentEquals(source.readBytes(), store.file(name).readBytes())
        assertEquals(listOf(name), dir.list()!!.toList())
    }

    @Test
    fun `importFrom with an unreadable uri throws and leaves nothing behind`() = runTest {
        assertFailsWith<IOException> { store.importFrom(Uri.fromFile(File(tmp.root, "missing.jpg"))) }
        assertEquals(emptyList(), dir.list()?.toList().orEmpty())
    }

    @Test
    fun `importFrom that fails mid-stream leaves no half file`() = runTest {
        val uri = Uri.parse("content://test/broken")
        shadowOf(RuntimeEnvironment.getApplication().contentResolver).registerInputStream(
            uri,
            object : InputStream() {
                private var served = 0

                override fun read(): Int = if (served++ < 10) 1 else throw IOException("boom")
            },
        )

        assertFailsWith<IOException> { store.importFrom(uri) }
        assertEquals(emptyList(), dir.list()?.toList().orEmpty())
    }
}
