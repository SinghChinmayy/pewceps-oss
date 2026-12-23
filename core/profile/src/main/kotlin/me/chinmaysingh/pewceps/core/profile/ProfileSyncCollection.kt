package me.chinmaysingh.pewceps.core.profile

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import me.chinmaysingh.pewceps.core.sync.LocalDoc
import me.chinmaysingh.pewceps.core.sync.RemoteDoc
import me.chinmaysingh.pewceps.core.sync.SyncCollection
import me.chinmaysingh.pewceps.core.sync.SyncVersionTracker
import javax.inject.Inject

/** Syncs the user's single profile row (`id = "me"`) via `:core:sync`. */
class ProfileSyncCollection @Inject constructor(
    private val dao: ProfileDao,
    private val versions: SyncVersionTracker,
) : SyncCollection {
    override val name: String = "profile"

    override suspend fun snapshot(): List<LocalDoc> {
        val row = dao.get(PROFILE_ID) ?: return emptyList()
        val data = row.toJson()
        val updatedAt = versions.stableUpdatedAt(name, row.id, data)
        return listOf(LocalDoc(row.id, updatedAt, data))
    }

    override suspend fun applyRemote(doc: RemoteDoc, blob: ByteArray?) {
        val d = doc.data ?: return
        val entity = ProfileEntity(
            id = doc.id,
            sex = d["sex"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.content,
            birthDate = d["birthDate"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.longOrNull,
            heightCm = d["heightCm"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.doubleOrNull,
            weightUnit = d.getValue("weightUnit").jsonPrimitive.content,
            lengthUnit = d.getValue("lengthUnit").jsonPrimitive.content,
        )
        dao.upsert(entity)
        versions.recordRemoteVersion(name, doc.id, entity.toJson(), doc.updatedAt)
    }

    override suspend fun deleteLocal(id: String) {
        dao.delete(id)
        versions.removeVersion(name, id)
    }

    private fun ProfileEntity.toJson() = JsonObject(
        mapOf(
            "sex" to (sex?.let(::JsonPrimitive) ?: JsonNull),
            "birthDate" to (birthDate?.let(::JsonPrimitive) ?: JsonNull),
            "heightCm" to (heightCm?.let(::JsonPrimitive) ?: JsonNull),
            "weightUnit" to JsonPrimitive(weightUnit),
            "lengthUnit" to JsonPrimitive(lengthUnit),
        ),
    )
}
