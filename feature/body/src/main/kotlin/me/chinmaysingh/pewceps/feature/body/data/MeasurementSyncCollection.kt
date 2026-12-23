package me.chinmaysingh.pewceps.feature.body.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import me.chinmaysingh.pewceps.core.sync.LocalDoc
import me.chinmaysingh.pewceps.core.sync.RemoteDoc
import me.chinmaysingh.pewceps.core.sync.SyncCollection
import javax.inject.Inject

/** Body measurements for server sync. Doc id is the row id; `updated_at` decides last-write-wins. */
class MeasurementSyncCollection @Inject constructor(
    private val dao: MeasurementDao,
) : SyncCollection {
    override val name = "measurements"

    override suspend fun snapshot(): List<LocalDoc> = dao.all().map { LocalDoc(it.id, it.updatedAt, it.toJson()) }

    override suspend fun applyRemote(doc: RemoteDoc, blob: ByteArray?) {
        val d = doc.data ?: return
        dao.upsert(
            MeasurementEntity(
                id = doc.id,
                site = d.getValue("site").jsonPrimitive.content,
                date = d.getValue("date").jsonPrimitive.long,
                value = d.getValue("value").jsonPrimitive.double,
                createdAt = d.getValue("createdAt").jsonPrimitive.long,
                updatedAt = doc.updatedAt,
            ),
        )
    }

    override suspend fun deleteLocal(id: String) = dao.delete(id)

    private fun MeasurementEntity.toJson() = JsonObject(
        mapOf(
            "site" to JsonPrimitive(site),
            "date" to JsonPrimitive(date),
            "value" to JsonPrimitive(value),
            "createdAt" to JsonPrimitive(createdAt),
        ),
    )
}
