package me.chinmaysingh.pewceps.core.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assume.assumeNotNull
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Opt-in: talks to a real running `server/`. Run with
 * `PEWCEPS_E2E_URL=http://127.0.0.1:8787 PEWCEPS_E2E_TOKEN=... ./gradlew :core:sync:testDebugUnitTest`.
 * Skipped when the variables are missing, so CI and normal runs never need a server.
 */
class HttpSyncApiServerTest {
    private val url = System.getenv("PEWCEPS_E2E_URL")
    private val token = System.getenv("PEWCEPS_E2E_TOKEN")

    private fun api(token: String = this.token) = HttpSyncApi(
        object : SyncSettingsRepository {
            private val s = SyncSettings(address = url, token = token)
            override val settings: Flow<SyncSettings> = flowOf(s)
            override suspend fun current() = s
            override suspend fun save(settings: SyncSettings) = Unit
        },
    )

    private fun data(v: String) = JsonObject(mapOf("v" to JsonPrimitive(v)))

    @Test
    fun `speaks the server protocol end to end`() = runTest {
        assumeNotNull(url, token)
        val api = api()
        api.ping()
        assertFailsWith<SyncException> { api("wrong-token-wrong-token").ping() }

        val id = "e2e" + System.nanoTime()
        assertTrue(api.putDocs("measurements", listOf(DocUpload(id, 100, false, data("a")))).isEmpty())
        val stale = api.putDocs("measurements", listOf(DocUpload(id, 50, false, data("old"))))
        assertEquals(listOf(100L), stale.map { it.updatedAt })
        assertEquals(JsonPrimitive("a"), stale.single().data!!["v"])

        api.putDocs("measurements", listOf(DocUpload(id, 200, true, null)))
        val page = api.pullDocs("measurements", 0)
        val mine = page.docs.single { it.id == id }
        assertTrue(mine.deleted)
        assertNull(mine.data)

        val blob = byteArrayOf(1, 2, 3, -1)
        assertNull(api.getBlob(id))
        api.putBlob(id, blob)
        assertTrue(id in api.blobIds())
        assertEquals(blob.toList(), api.getBlob(id)!!.toList())
    }
}
