package me.chinmaysingh.pewceps.core.photos

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import me.chinmaysingh.pewceps.core.sync.LocalDoc
import me.chinmaysingh.pewceps.core.sync.RemoteDoc
import me.chinmaysingh.pewceps.core.sync.SyncCollection
import javax.inject.Inject

/**
 * Progress photos for server sync: row metadata travels as a doc, the image file as a blob under the same id.
 * File names are local; a pulled photo gets a fresh name from the [PhotoStore].
 */
class PhotoSyncCollection @Inject constructor(
    private val dao: ProgressPhotoDao,
    private val store: PhotoStore,
) : SyncCollection {
    override val name = "photos"
    override val hasBlobs = true

    override suspend fun snapshot(): List<LocalDoc> = dao.all().map { LocalDoc(it.id, it.updatedAt, it.toJson()) }

    override suspend fun applyRemote(doc: RemoteDoc, blob: ByteArray?) {
        val d = doc.data ?: return
        val existing = dao.get(doc.id)
        val keepFile = existing?.fileName?.takeIf { store.file(it).exists() }
        val fileName = keepFile ?: blob?.let { store.saveBytes(it) } ?: return
        dao.upsert(
            ProgressPhotoEntity(
                id = doc.id,
                pose = d["pose"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.content,
                date = d.getValue("date").jsonPrimitive.long,
                fileName = fileName,
                createdAt = d.getValue("createdAt").jsonPrimitive.long,
                updatedAt = doc.updatedAt,
                tiltDeg = d["tiltDeg"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.doubleOrNull,
                note = d["note"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.content,
            ),
        )
    }

    override suspend fun deleteLocal(id: String) {
        val row = dao.get(id) ?: return
        dao.delete(id)
        store.delete(row.fileName)
    }

    override suspend fun readBlob(id: String): ByteArray? =
        dao.get(id)?.let { store.file(it.fileName) }?.takeIf { it.exists() }?.readBytes()

    override suspend fun hasLocalBlob(id: String): Boolean =
        dao.get(id)?.let { store.file(it.fileName).exists() } ?: false

    private fun ProgressPhotoEntity.toJson() = JsonObject(
        mapOf(
            "pose" to (pose?.let(::JsonPrimitive) ?: JsonNull),
            "date" to JsonPrimitive(date),
            "createdAt" to JsonPrimitive(createdAt),
            "tiltDeg" to (tiltDeg?.let(::JsonPrimitive) ?: JsonNull),
            "note" to (note?.let(::JsonPrimitive) ?: JsonNull),
        ),
    )
}
