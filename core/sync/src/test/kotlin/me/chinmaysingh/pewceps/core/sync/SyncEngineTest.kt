package me.chinmaysingh.pewceps.core.sync

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** In-memory server with the same rules as the real one: last write wins, `seq` per write, tombstones. */
private class FakeServer : SyncApi {
    class Doc(val id: String, var seq: Long, var updatedAt: Long, var deleted: Boolean, var data: JsonObject?)
    val docs = mutableMapOf<String, MutableMap<String, Doc>>()
    val blobs = mutableMapOf<String, ByteArray>()
    private var seq = 0L
    var serverId: String? = "db-1"
    override suspend fun serverState() = serverId?.let { ServerState(it, seq) }

    /** A fresh, empty database at the same address. */
    fun replaceDatabase(id: String?) { docs.clear(); blobs.clear(); seq = 0; serverId = id }
    override suspend fun pair(address: String, code: String, deviceName: String) = "fake-token"
    override suspend fun ping() {}
    override suspend fun putDocs(collection: String, docs: List<DocUpload>): List<RemoteDoc> {
        val c = this.docs.getOrPut(collection) { mutableMapOf() }
        val stale = mutableListOf<RemoteDoc>()
        for (d in docs) {
            val cur = c[d.id]
            if (cur != null && cur.updatedAt > d.updatedAt) { stale += RemoteDoc(cur.id, cur.seq, cur.updatedAt, cur.deleted, cur.data); continue }
            c[d.id] = Doc(d.id, ++seq, d.updatedAt, d.deleted, d.data)
        }
        return stale
    }
    override suspend fun pullDocs(collection: String, after: Long): RemotePage {
        val rows = docs[collection].orEmpty().values.filter { it.seq > after }.sortedBy { it.seq }
        return RemotePage(rows.map { RemoteDoc(it.id, it.seq, it.updatedAt, it.deleted, it.data) }, null)
    }
    override suspend fun blobIds() = blobs.keys.toSet()
    override suspend fun putBlob(id: String, bytes: ByteArray) { blobs[id] = bytes }
    override suspend fun getBlob(id: String) = blobs[id]
    override suspend fun putHealth(payload: JsonObject) = HealthSyncResult(0, 0, 0, 0, 0)
}

private class FakeState : SyncStateStore {
    val map = mutableMapOf<String, CollectionState>()
    override suspend fun load(collection: String) = map[collection] ?: CollectionState()
    override suspend fun save(collection: String, state: CollectionState) { map[collection] = state }
    var id: String? = null
    override suspend fun serverId() = id
    override suspend fun saveServerId(id: String) { this.id = id }
    override suspend fun clear() = map.clear()
}

private class FakeCollection(override val name: String, override val hasBlobs: Boolean = false) : SyncCollection {
    val rows = mutableMapOf<String, LocalDoc>()
    val files = mutableMapOf<String, ByteArray>()
    fun put(id: String, updatedAt: Long, v: String = "x") { rows[id] = LocalDoc(id, updatedAt, JsonObject(mapOf("v" to JsonPrimitive(v)))) }
    override suspend fun snapshot() = rows.values.toList()
    override suspend fun applyRemote(doc: RemoteDoc, blob: ByteArray?) {
        rows[doc.id] = LocalDoc(doc.id, doc.updatedAt, doc.data!!)
        if (blob != null) files[doc.id] = blob
    }
    override suspend fun deleteLocal(id: String) { rows.remove(id); files.remove(id) }
    override suspend fun readBlob(id: String) = files[id]
    override suspend fun hasLocalBlob(id: String) = id in files
}

class SyncEngineTest {
    private val clock = Clock.fixed(Instant.ofEpochMilli(10_000), ZoneOffset.UTC)

    private fun engine(c: SyncCollection, server: FakeServer, state: FakeState = FakeState()) =
        SyncEngine(setOf(c), server, state, clock)

    @Test fun `first sync pushes local rows and a second device pulls them`() = runTest {
        val server = FakeServer()
        val a = FakeCollection("measurements").apply { put("m1", 100); put("m2", 100) }
        engine(a, server).syncAll()
        val b = FakeCollection("measurements")
        val report = engine(b, server).syncAll()
        assertEquals(setOf("m1", "m2"), b.rows.keys)
        assertEquals(2, report.collections.single().pulled)
    }

    @Test fun `second run with no change sends and receives nothing`() = runTest {
        val server = FakeServer()
        val a = FakeCollection("measurements").apply { put("m1", 100) }
        val e = engine(a, server)
        e.syncAll()
        assertEquals("Up to date", e.syncAll().summary)
    }

    @Test fun `a new server database gets everything again and participants are reset`() = runTest {
        val server = FakeServer()
        val state = FakeState()
        var resets = 0
        val participant = object : SyncParticipant {
            override val name = "health_connect"
            override suspend fun sync(api: SyncApi) = CollectionReport(name, 0, 0, 0, 0, 0)
            override suspend fun reset() { resets++ }
        }
        val a = FakeCollection("measurements").apply { put("m1", 100) }
        val engine = SyncEngine(setOf(a), setOf(participant), server, state, clock)
        engine.syncAll(); engine.syncAll()
        assertEquals(0, resets, "the same database must not be reset")

        server.replaceDatabase("db-2")
        state.clear() // what changing the server address does
        engine.syncAll()

        assertEquals(setOf("m1"), server.docs["measurements"]!!.keys)
        assertEquals(1, resets)
        assertEquals("db-2", state.id)
    }

    @Test fun `a cursor past the server's last seq resends even when the id is unchanged or unrecorded`() = runTest {
        for (recordedId in listOf("db-1", null)) {
            val server = FakeServer()
            val state = FakeState()
            val a = FakeCollection("measurements").apply { put("m1", 100) }
            engine(a, server, state).syncAll()
            state.id = recordedId

            server.replaceDatabase("db-1") // restored to before anything was sent
            engine(a, server, state).syncAll()

            assertEquals(setOf("m1"), server.docs["measurements"]!!.keys, "recorded id: $recordedId")
        }
    }

    @Test fun `a server that cannot say which database it is keeps the sync memory`() = runTest {
        val server = FakeServer().apply { serverId = null }
        val state = FakeState()
        val a = FakeCollection("measurements").apply { put("m1", 100) }
        engine(a, server, state).syncAll()

        val report = engine(a, server, state).syncAll()

        assertEquals(0, report.collections.single().pushed)
    }

    @Test fun `newer edit wins in both directions`() = runTest {
        val server = FakeServer()
        val aState = FakeState(); val bState = FakeState()
        val a = FakeCollection("measurements").apply { put("m1", 100, "old") }
        val b = FakeCollection("measurements")
        engine(a, server, aState).syncAll(); engine(b, server, bState).syncAll()
        a.put("m1", 300, "from-a"); engine(a, server, aState).syncAll()
        engine(b, server, bState).syncAll()
        assertEquals(JsonPrimitive("from-a"), b.rows["m1"]!!.data["v"])
        b.put("m1", 200, "stale-b"); engine(b, server, bState).syncAll() // older than the server copy
        assertEquals(JsonPrimitive("from-a"), b.rows["m1"]!!.data["v"], "stale local edit must lose")
    }

    @Test fun `a delete on one device removes the row on the other`() = runTest {
        val server = FakeServer()
        val aState = FakeState(); val bState = FakeState()
        val a = FakeCollection("measurements").apply { put("m1", 100) }
        val b = FakeCollection("measurements")
        engine(a, server, aState).syncAll(); engine(b, server, bState).syncAll()
        a.rows.remove("m1")
        val r = engine(a, server, aState).syncAll()
        assertEquals(1, r.collections.single().pushed)
        val rb = engine(b, server, bState).syncAll()
        assertTrue(b.rows.isEmpty())
        assertEquals(1, rb.collections.single().deleted)
    }

    @Test fun `a row edited after a remote delete comes back`() = runTest {
        val server = FakeServer()
        val aState = FakeState(); val bState = FakeState()
        val a = FakeCollection("measurements").apply { put("m1", 100) }
        val b = FakeCollection("measurements")
        engine(a, server, aState).syncAll(); engine(b, server, bState).syncAll()
        a.rows.remove("m1"); engine(a, server, aState).syncAll()      // tombstone at clock=10_000
        b.put("m1", 50_000, "edited-later")                           // newer than the tombstone
        engine(b, server, bState).syncAll(); engine(a, server, aState).syncAll()
        assertEquals(JsonPrimitive("edited-later"), a.rows["m1"]!!.data["v"])
    }

    @Test fun `photos upload missing blobs only and download them on the other device`() = runTest {
        val server = FakeServer()
        val a = FakeCollection("photos", hasBlobs = true).apply { put("p1", 100); files["p1"] = byteArrayOf(1, 2, 3) }
        val r1 = engine(a, server).syncAll()
        assertEquals(1, r1.collections.single().blobsUp)
        assertEquals(0, engine(a, server).syncAll().collections.single().blobsUp)
        val b = FakeCollection("photos", hasBlobs = true)
        val r2 = engine(b, server).syncAll()
        assertEquals(1, r2.collections.single().blobsDown)
        assertEquals(listOf<Byte>(1, 2, 3), b.files["p1"]!!.toList())
    }

    @Test fun `a doc whose file is not on the server yet is retried, not skipped forever`() = runTest {
        val server = FakeServer()
        server.putDocs("photos", listOf(DocUpload("p1", 100, false, JsonObject(mapOf("v" to JsonPrimitive("x"))))))
        val b = FakeCollection("photos", hasBlobs = true)
        val state = FakeState()
        engine(b, server, state).syncAll()
        assertNull(b.rows["p1"])
        server.blobs["p1"] = byteArrayOf(9)
        engine(b, server, state).syncAll()
        assertEquals(listOf<Byte>(9), b.files["p1"]!!.toList())
    }

    @Test fun `syncAll runs registered SyncParticipants and includes their counts`() = runTest {
        val server = FakeServer()
        val participant = object : SyncParticipant {
            override val name = "health_connect"
            override suspend fun sync(api: SyncApi) = CollectionReport(name, pushed = 4, pulled = 0, deleted = 0, blobsUp = 0, blobsDown = 0)
        }
        val report = SyncEngine(emptySet(), setOf(participant), server, FakeState(), clock).syncAll()
        assertEquals("Sent 4, received 0, removed 0", report.summary)
    }

    @Test fun `photos upload blob before doc metadata`() = runTest {
        val events = mutableListOf<String>()
        val api = object : SyncApi {
            override suspend fun pair(address: String, code: String, deviceName: String) = ""
            override suspend fun ping() {}
            override suspend fun putDocs(collection: String, docs: List<DocUpload>): List<RemoteDoc> {
                events += "putDocs:${docs.map { it.id }}"
                return emptyList()
            }
            override suspend fun pullDocs(collection: String, after: Long) = RemotePage(emptyList(), null)
            override suspend fun blobIds() = emptySet<String>()
            override suspend fun putBlob(id: String, bytes: ByteArray) { events += "putBlob:$id" }
            override suspend fun getBlob(id: String): ByteArray? = null
            override suspend fun putHealth(payload: JsonObject) = HealthSyncResult(0, 0, 0, 0, 0)
        }
        val a = FakeCollection("photos", hasBlobs = true).apply {
            put("p1", 100)
            files["p1"] = byteArrayOf(1, 2, 3)
        }
        SyncEngine(setOf(a), emptySet(), api, FakeState(), clock).syncAll()
        assertEquals(listOf("putBlob:p1", "putDocs:[p1]"), events)
    }
}
