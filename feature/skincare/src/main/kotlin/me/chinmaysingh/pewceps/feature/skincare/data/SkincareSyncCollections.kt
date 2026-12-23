package me.chinmaysingh.pewceps.feature.skincare.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import me.chinmaysingh.pewceps.core.sync.LocalDoc
import me.chinmaysingh.pewceps.core.sync.RemoteDoc
import me.chinmaysingh.pewceps.core.sync.SyncCollection
import javax.inject.Inject

private fun JsonObject.str(key: String): String? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.content
private fun JsonObject.lng(key: String): Long? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.longOrNull
private fun JsonObject.num(key: String): Int? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.intOrNull
private fun JsonObject.bool(key: String): Boolean? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.booleanOrNull

private fun jsonOpt(v: Number?): JsonElement = v?.let(::JsonPrimitive) ?: JsonNull

/** Syncs skincare products and plan history under collection `skincare_products`. */
class SkincareProductSyncCollection @Inject constructor(
    private val dao: SkincareDao,
) : SyncCollection {
    override val name: String = "skincare_products"

    override suspend fun snapshot(): List<LocalDoc> {
        val products = dao.allProductsIncludingArchived()
        if (products.isEmpty()) return emptyList()
        val plansByProduct = dao.allProductPlans().groupBy { it.productId }
        return products.map { p ->
            LocalDoc(p.id, p.updatedAt, p.toJson(plansByProduct[p.id].orEmpty()))
        }
    }

    override suspend fun applyRemote(doc: RemoteDoc, blob: ByteArray?) {
        val d = doc.data ?: return
        val product = ProductEntity(
            id = doc.id,
            name = d.str("name") ?: "Product",
            category = d.str("category") ?: "OTHER",
            morning = d.bool("morning") ?: false,
            evening = d.bool("evening") ?: false,
            days = d.num("days") ?: 127,
            addedOn = d.lng("addedOn") ?: 0L,
            createdAt = d.lng("createdAt") ?: doc.updatedAt,
            updatedAt = doc.updatedAt,
            archivedAt = d.lng("archivedAt"),
        )
        val plans = d["plans"]?.jsonArray.orEmpty().mapNotNull { el ->
            val obj = el.jsonObject
            ProductPlanEntity(
                productId = doc.id,
                effectiveFrom = obj.lng("effectiveFrom") ?: return@mapNotNull null,
                morning = obj.bool("morning") ?: false,
                evening = obj.bool("evening") ?: false,
                days = obj.num("days") ?: 127,
            )
        }
        dao.replaceProductGraph(product, plans)
    }

    override suspend fun deleteLocal(id: String) = dao.deleteProduct(id)

    private fun ProductEntity.toJson(plans: List<ProductPlanEntity>) = JsonObject(
        mapOf(
            "name" to JsonPrimitive(name),
            "category" to JsonPrimitive(category),
            "morning" to JsonPrimitive(morning),
            "evening" to JsonPrimitive(evening),
            "days" to JsonPrimitive(days),
            "addedOn" to JsonPrimitive(addedOn),
            "createdAt" to JsonPrimitive(createdAt),
            "archivedAt" to jsonOpt(archivedAt),
            "plans" to JsonArray(
                plans.map { pl ->
                    JsonObject(
                        mapOf(
                            "effectiveFrom" to JsonPrimitive(pl.effectiveFrom),
                            "morning" to JsonPrimitive(pl.morning),
                            "evening" to JsonPrimitive(pl.evening),
                            "days" to JsonPrimitive(pl.days),
                        ),
                    )
                },
            ),
        ),
    )
}

/** Syncs skincare usage logs (`date_period_productId`) under collection `skincare_logs`. */
class SkincareLogSyncCollection @Inject constructor(
    private val dao: SkincareDao,
) : SyncCollection {
    override val name: String = "skincare_logs"

    override suspend fun snapshot(): List<LocalDoc> =
        dao.allUsageLogs().map { log ->
            LocalDoc(
                id = "${log.date}_${log.period}_${log.productId}",
                updatedAt = log.updatedAt,
                data = log.toJson(),
            )
        }

    override suspend fun applyRemote(doc: RemoteDoc, blob: ByteArray?) {
        val d = doc.data ?: return
        val log = UsageLogEntity(
            date = d.lng("date") ?: return,
            period = d.str("period") ?: return,
            productId = d.str("productId") ?: return,
            status = d.str("status") ?: "USED",
            updatedAt = doc.updatedAt,
        )
        dao.upsertUsageLog(log)
    }

    override suspend fun deleteLocal(id: String) {
        val parts = id.split('_', limit = 3)
        if (parts.size != 3) return
        val date = parts[0].toLongOrNull() ?: return
        dao.deleteUsageLog(date, parts[1], parts[2])
    }

    private fun UsageLogEntity.toJson() = JsonObject(
        mapOf(
            "date" to JsonPrimitive(date),
            "period" to JsonPrimitive(period),
            "productId" to JsonPrimitive(productId),
            "status" to JsonPrimitive(status),
        ),
    )
}

/** Syncs skincare check-ins (`date_period`) under collection `skincare_checkins`. */
class SkincareCheckInSyncCollection @Inject constructor(
    private val dao: SkincareDao,
) : SyncCollection {
    override val name: String = "skincare_checkins"

    override suspend fun snapshot(): List<LocalDoc> =
        dao.allCheckIns().map { ci ->
            LocalDoc(
                id = "${ci.date}_${ci.period}",
                updatedAt = ci.updatedAt,
                data = ci.toJson(),
            )
        }

    override suspend fun applyRemote(doc: RemoteDoc, blob: ByteArray?) {
        val d = doc.data ?: return
        val entity = CheckInEntity(
            date = d.lng("date") ?: return,
            period = d.str("period") ?: return,
            feel = d.str("feel"),
            symptoms = d.str("symptoms") ?: "",
            note = d.str("note") ?: "",
            updatedAt = doc.updatedAt,
        )
        dao.upsertCheckIn(entity)
    }

    override suspend fun deleteLocal(id: String) {
        val parts = id.split('_', limit = 2)
        if (parts.size != 2) return
        val date = parts[0].toLongOrNull() ?: return
        dao.deleteCheckIn(date, parts[1])
    }

    private fun CheckInEntity.toJson() = JsonObject(
        mapOf(
            "date" to JsonPrimitive(date),
            "period" to JsonPrimitive(period),
            "feel" to (feel?.let(::JsonPrimitive) ?: JsonNull),
            "symptoms" to JsonPrimitive(symptoms),
            "note" to JsonPrimitive(note),
        ),
    )
}
