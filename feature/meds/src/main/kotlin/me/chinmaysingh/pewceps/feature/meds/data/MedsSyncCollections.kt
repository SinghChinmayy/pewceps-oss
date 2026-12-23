package me.chinmaysingh.pewceps.feature.meds.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import me.chinmaysingh.pewceps.core.sync.LocalDoc
import me.chinmaysingh.pewceps.core.sync.RemoteDoc
import me.chinmaysingh.pewceps.core.sync.SyncCollection
import me.chinmaysingh.pewceps.core.sync.SyncVersionTracker
import javax.inject.Inject

private fun JsonObject.str(key: String): String? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.content
private fun JsonObject.lng(key: String): Long? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.longOrNull
private fun JsonObject.num(key: String): Int? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.intOrNull
private fun JsonObject.dbl(key: String): Double? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.doubleOrNull
private fun JsonObject.bool(key: String): Boolean? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.booleanOrNull

private fun jsonOpt(v: String?): JsonElement = v?.let(::JsonPrimitive) ?: JsonNull
private fun jsonOpt(v: Number?): JsonElement = v?.let(::JsonPrimitive) ?: JsonNull

/** Syncs meds & supplements (`ItemEntity` + plan history) under collection `meds_items`. */
class MedsItemSyncCollection @Inject constructor(
    private val dao: MedsDao,
) : SyncCollection {
    override val name: String = "meds_items"

    override suspend fun snapshot(): List<LocalDoc> {
        val items = dao.allItems()
        if (items.isEmpty()) return emptyList()
        val plansByItem = dao.allPlans().groupBy { it.itemId }
        val dosesByKey = dao.allDosePlans().groupBy { it.itemId to it.effectiveFrom }
        val contentsByKey = dao.allItemContents().groupBy { it.itemId to it.effectiveFrom }
        return items.map { item ->
            LocalDoc(
                id = item.id,
                updatedAt = item.updatedAt,
                data = item.toJson(plansByItem[item.id].orEmpty(), dosesByKey, contentsByKey),
            )
        }
    }

    override suspend fun applyRemote(doc: RemoteDoc, blob: ByteArray?) {
        val d = doc.data ?: return
        val item = ItemEntity(
            id = doc.id,
            name = d.str("name") ?: "Item",
            kind = d.str("kind") ?: "SUPPLEMENT",
            form = d.str("form") ?: "CAPSULE",
            notes = d.str("notes") ?: "",
            servingAmount = d.dbl("servingAmount"),
            servingUnit = d.str("servingUnit"),
            createdAt = d.lng("createdAt") ?: doc.updatedAt,
            updatedAt = doc.updatedAt,
        )
        val plans = mutableListOf<ItemPlanEntity>()
        val doses = mutableListOf<DosePlanEntity>()
        val contents = mutableListOf<ItemContentEntity>()
        for (pEl in d["plans"]?.jsonArray.orEmpty()) {
            val pObj = pEl.jsonObject
            val effectiveFrom = pObj.lng("effectiveFrom") ?: continue
            plans += ItemPlanEntity(
                itemId = doc.id,
                effectiveFrom = effectiveFrom,
                active = pObj.bool("active") ?: true,
                schedule = pObj.str("schedule") ?: "DAILY",
                daysMask = pObj.num("daysMask") ?: 127,
                everyX = pObj.num("everyX") ?: 1,
                anchorDay = pObj.lng("anchorDay") ?: effectiveFrom,
                courseEnd = pObj.lng("courseEnd"),
            )
            for (dpEl in pObj["doses"]?.jsonArray.orEmpty()) {
                val dpObj = dpEl.jsonObject
                doses += DosePlanEntity(
                    itemId = doc.id,
                    effectiveFrom = effectiveFrom,
                    doseIndex = dpObj.num("doseIndex") ?: continue,
                    slot = dpObj.str("slot") ?: "MORNING",
                    customLabel = dpObj.str("customLabel"),
                    timeMin = dpObj.num("timeMin") ?: 480,
                    amount = dpObj.dbl("amount"),
                    unit = dpObj.str("unit"),
                    remind = dpObj.bool("remind") ?: false,
                )
            }
            for (cEl in pObj["contents"]?.jsonArray.orEmpty()) {
                val cObj = cEl.jsonObject
                contents += ItemContentEntity(
                    itemId = doc.id,
                    effectiveFrom = effectiveFrom,
                    ingredientId = cObj.str("ingredientId") ?: continue,
                    amount = cObj.dbl("amount") ?: continue,
                    unit = cObj.str("unit") ?: "",
                )
            }
        }
        dao.replaceItemGraph(item, plans, doses, contents)
    }

    override suspend fun deleteLocal(id: String) = dao.deleteItem(id)

    private fun ItemEntity.toJson(
        plans: List<ItemPlanEntity>,
        dosesByKey: Map<Pair<String, Long>, List<DosePlanEntity>>,
        contentsByKey: Map<Pair<String, Long>, List<ItemContentEntity>>,
    ) = JsonObject(
        mapOf(
            "name" to JsonPrimitive(name),
            "kind" to JsonPrimitive(kind),
            "form" to JsonPrimitive(form),
            "notes" to JsonPrimitive(notes),
            "servingAmount" to jsonOpt(servingAmount),
            "servingUnit" to jsonOpt(servingUnit),
            "createdAt" to JsonPrimitive(createdAt),
            "plans" to JsonArray(
                plans.map { p ->
                    val key = p.itemId to p.effectiveFrom
                    JsonObject(
                        mapOf(
                            "effectiveFrom" to JsonPrimitive(p.effectiveFrom),
                            "active" to JsonPrimitive(p.active),
                            "schedule" to JsonPrimitive(p.schedule),
                            "daysMask" to JsonPrimitive(p.daysMask),
                            "everyX" to JsonPrimitive(p.everyX),
                            "anchorDay" to JsonPrimitive(p.anchorDay),
                            "courseEnd" to jsonOpt(p.courseEnd),
                            "doses" to JsonArray(
                                dosesByKey[key].orEmpty().map { dp ->
                                    JsonObject(
                                        mapOf(
                                            "doseIndex" to JsonPrimitive(dp.doseIndex),
                                            "slot" to JsonPrimitive(dp.slot),
                                            "customLabel" to jsonOpt(dp.customLabel),
                                            "timeMin" to JsonPrimitive(dp.timeMin),
                                            "amount" to jsonOpt(dp.amount),
                                            "unit" to jsonOpt(dp.unit),
                                            "remind" to JsonPrimitive(dp.remind),
                                        ),
                                    )
                                },
                            ),
                            "contents" to JsonArray(
                                contentsByKey[key].orEmpty().map { c ->
                                    JsonObject(
                                        mapOf(
                                            "ingredientId" to JsonPrimitive(c.ingredientId),
                                            "amount" to JsonPrimitive(c.amount),
                                            "unit" to JsonPrimitive(c.unit),
                                        ),
                                    )
                                },
                            ),
                        ),
                    )
                },
            ),
        ),
    )
}

/** Syncs logged doses and their ingredient snapshots under collection `meds_logs`. */
class MedsLogSyncCollection @Inject constructor(
    private val dao: MedsDao,
) : SyncCollection {
    override val name: String = "meds_logs"

    override suspend fun snapshot(): List<LocalDoc> {
        val logs = dao.allLogs()
        if (logs.isEmpty()) return emptyList()
        val ingredientsByLog = dao.allLogIngredients().groupBy { it.logId }
        return logs.map { log ->
            LocalDoc(log.id, log.updatedAt, log.toJson(ingredientsByLog[log.id].orEmpty()))
        }
    }

    override suspend fun applyRemote(doc: RemoteDoc, blob: ByteArray?) {
        val d = doc.data ?: return
        val log = DoseLogEntity(
            id = doc.id,
            date = d.lng("date") ?: return,
            itemId = d.str("itemId") ?: return,
            doseIndex = d.num("doseIndex"),
            status = d.str("status") ?: "TAKEN",
            amount = d.dbl("amount"),
            unit = d.str("unit"),
            takenAt = d.lng("takenAt"),
            updatedAt = doc.updatedAt,
        )
        val ingredients = d["ingredients"]?.jsonArray.orEmpty().mapNotNull { el ->
            val obj = el.jsonObject
            LogIngredientEntity(
                logId = doc.id,
                ingredientId = obj.str("ingredientId") ?: return@mapNotNull null,
                amount = obj.dbl("amount") ?: return@mapNotNull null,
                unit = obj.str("unit") ?: "",
            )
        }
        dao.saveLog(log, ingredients)
    }

    override suspend fun deleteLocal(id: String) = dao.deleteLog(id)

    private fun DoseLogEntity.toJson(ingredients: List<LogIngredientEntity>) = JsonObject(
        mapOf(
            "date" to JsonPrimitive(date),
            "itemId" to JsonPrimitive(itemId),
            "doseIndex" to jsonOpt(doseIndex),
            "status" to JsonPrimitive(status),
            "amount" to jsonOpt(amount),
            "unit" to jsonOpt(unit),
            "takenAt" to jsonOpt(takenAt),
            "ingredients" to JsonArray(
                ingredients.map { ing ->
                    JsonObject(
                        mapOf(
                            "ingredientId" to JsonPrimitive(ing.ingredientId),
                            "amount" to JsonPrimitive(ing.amount),
                            "unit" to JsonPrimitive(ing.unit),
                        ),
                    )
                },
            ),
        ),
    )
}

/** Syncs user-created custom ingredients under collection `meds_ingredients`. */
class MedsIngredientSyncCollection @Inject constructor(
    private val dao: MedsDao,
    private val versions: SyncVersionTracker,
) : SyncCollection {
    override val name: String = "meds_ingredients"

    override suspend fun snapshot(): List<LocalDoc> =
        dao.customIngredients().map { ing ->
            val data = ing.toJson()
            val updatedAt = versions.stableUpdatedAt(name, ing.id, data)
            LocalDoc(ing.id, updatedAt, data)
        }

    override suspend fun applyRemote(doc: RemoteDoc, blob: ByteArray?) {
        val d = doc.data ?: return
        val entity = IngredientEntity(
            id = doc.id,
            name = d.str("name") ?: return,
            aliases = d.str("aliases") ?: "",
            defaultUnit = d.str("defaultUnit") ?: "mg",
            hcField = d.str("hcField"),
            iuMcg = d.dbl("iuMcg"),
            custom = d.bool("custom") ?: true,
            catalogVersion = d.num("catalogVersion") ?: 0,
        )
        dao.upsertIngredient(entity)
        versions.recordRemoteVersion(name, doc.id, d, doc.updatedAt)
    }

    override suspend fun deleteLocal(id: String) {
        dao.deleteIngredient(id)
        versions.removeVersion(name, id)
    }

    private fun IngredientEntity.toJson() = JsonObject(
        mapOf(
            "name" to JsonPrimitive(name),
            "aliases" to JsonPrimitive(aliases),
            "defaultUnit" to JsonPrimitive(defaultUnit),
            "hcField" to jsonOpt(hcField),
            "iuMcg" to jsonOpt(iuMcg),
            "custom" to JsonPrimitive(custom),
            "catalogVersion" to JsonPrimitive(catalogVersion),
        ),
    )
}
