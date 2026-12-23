package me.chinmaysingh.pewceps.feature.meds.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import me.chinmaysingh.pewceps.core.common.Uuid7
import me.chinmaysingh.pewceps.feature.meds.domain.ContentAmount
import me.chinmaysingh.pewceps.feature.meds.domain.DoseLog
import me.chinmaysingh.pewceps.feature.meds.domain.DosePlan
import me.chinmaysingh.pewceps.feature.meds.domain.ItemForm
import me.chinmaysingh.pewceps.feature.meds.domain.ItemKind
import me.chinmaysingh.pewceps.feature.meds.domain.ItemPlan
import me.chinmaysingh.pewceps.feature.meds.domain.LogStatus
import me.chinmaysingh.pewceps.feature.meds.domain.MedsSettings
import me.chinmaysingh.pewceps.feature.meds.domain.ScheduleKind
import me.chinmaysingh.pewceps.feature.meds.domain.Slot
import me.chinmaysingh.pewceps.feature.meds.domain.ingredientsTaken
import me.chinmaysingh.pewceps.feature.meds.domain.planOn
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

interface MedsRepository {
    /** Every item, Active and Past, oldest first, with its plan history and contents. */
    val items: Flow<List<MedItem>>

    /** Training days and gym time; the defaults until saved. */
    val settings: Flow<MedsSettings>

    /** Units the user added, A to Z. */
    val customUnits: Flow<List<String>>

    /** Logs from [from] to [to], both included. */
    fun observeLogs(from: LocalDate, to: LocalDate): Flow<List<DoseLog>>

    /**
     * Adds an item (null [id]) or changes one from [effectiveFrom] on. Earlier days keep the plan they had; a second
     * save on the same day replaces that day's entry. Returns the item id. The name is trimmed.
     */
    suspend fun saveItem(id: String?, draft: ItemDraft, effectiveFrom: LocalDate): String

    /** Stops (moves to Past) or restarts an item from [from] on. The same item and its history are kept. */
    suspend fun setActive(id: String, active: Boolean, from: LocalDate)

    /**
     * Answers a dose. [doseIndex] null logs an extra dose; a planned dose's earlier answer is replaced. Taken doses
     * record [takenAt] (default now) and what they delivered from the item's contents. Returns the log id.
     */
    suspend fun logDose(
        date: LocalDate,
        itemId: String,
        doseIndex: Int?,
        status: LogStatus,
        amount: Double?,
        unit: String?,
        takenAt: Long? = null,
    ): String

    /** Clears a planned dose's answer, so it reads as unmarked again. */
    suspend fun clearDose(date: LocalDate, itemId: String, doseIndex: Int)

    /** Deletes one log for good. */
    suspend fun deleteLog(id: String)

    /** What a taken log delivered. */
    suspend fun ingredientsOf(logId: String): List<ContentAmount>

    /** Ingredients whose name or alias contains [query]; an empty query lists them all. */
    suspend fun searchIngredients(query: String): List<Ingredient>

    suspend fun addCustomUnit(name: String)

    suspend fun saveSettings(settings: MedsSettings)
}

class RoomMedsRepository @Inject constructor(
    private val dao: MedsDao,
    private val clock: Clock,
) : MedsRepository {

    override val items: Flow<List<MedItem>> = combine(
        dao.observeItems(),
        dao.observePlans(),
        dao.observeDosePlans(),
        dao.observeContents(),
    ) { items, plans, doses, contents ->
        val dosesByEntry = doses.groupBy { it.itemId to it.effectiveFrom }
        val contentsByItem = contents.groupBy { it.itemId }
        val plansByItem = plans.groupBy { it.itemId }
        items.map { item ->
            item.toItem(
                plans = plansByItem[item.id].orEmpty().map { it.toPlan(dosesByEntry[it.itemId to it.effectiveFrom].orEmpty()) },
                contents = contentsByItem[item.id].orEmpty()
                    .groupBy({ LocalDate.ofEpochDay(it.effectiveFrom) }) { ContentAmount(it.ingredientId, it.amount, it.unit) },
            )
        }
    }

    override val settings: Flow<MedsSettings> = dao.observeSettings().map { row ->
        row?.let { MedsSettings(it.trainingDaysMask.toDays(), it.gymTimeMin, it.sessionMin) } ?: MedsSettings()
    }

    override val customUnits: Flow<List<String>> = dao.observeCustomUnits()

    override fun observeLogs(from: LocalDate, to: LocalDate): Flow<List<DoseLog>> =
        dao.observeLogs(from.toEpochDay(), to.toEpochDay()).map { rows -> rows.map { it.toLog() } }

    override suspend fun saveItem(id: String?, draft: ItemDraft, effectiveFrom: LocalDate): String {
        val now = clock.millis()
        val existing = id?.let { dao.getItem(it) }
        val itemId = existing?.id ?: Uuid7.next(now)
        val day = effectiveFrom.toEpochDay()
        val previous = existing?.let { dao.getPlans(it.id).map { p -> p.toPlan(emptyList()) }.planOn(effectiveFrom) }
        val anchor = if (previous != null && previous.schedule == draft.schedule) previous.anchor else effectiveFrom
        dao.savePlanEntry(
            item = ItemEntity(
                id = itemId,
                name = draft.name.trim(),
                kind = draft.kind.key,
                form = draft.form.key,
                notes = draft.notes.trim(),
                servingAmount = draft.servingAmount,
                servingUnit = draft.servingUnit,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
            ),
            plan = ItemPlanEntity(
                itemId = itemId,
                effectiveFrom = day,
                active = previous?.active ?: true,
                schedule = draft.schedule.key,
                daysMask = draft.days.toMask(),
                everyX = draft.everyX.coerceAtLeast(1),
                anchorDay = anchor.toEpochDay(),
                courseEnd = draft.courseEnd?.toEpochDay(),
            ),
            doses = draft.doses.mapIndexed { index, dose -> dose.toEntity(itemId, day, index) },
            contents = draft.contents.distinctBy { it.ingredientId }
                .map { ItemContentEntity(itemId, day, it.ingredientId, it.amount, it.unit) },
        )
        return itemId
    }

    override suspend fun setActive(id: String, active: Boolean, from: LocalDate) {
        val item = dao.getItem(id) ?: return
        val plans = dao.getPlans(id)
        val current = plans.filter { it.effectiveFrom <= from.toEpochDay() }.maxByOrNull { it.effectiveFrom }
            ?: plans.minByOrNull { it.effectiveFrom }
            ?: return
        val day = from.toEpochDay()
        val doses = dao.getDosePlans(id, current.effectiveFrom).map { it.copy(effectiveFrom = day) }
        val contents = dao.getContents(id, current.effectiveFrom).map { it.copy(effectiveFrom = day) }
        dao.savePlanEntry(
            item = item.copy(updatedAt = clock.millis()),
            plan = current.copy(effectiveFrom = day, active = active),
            doses = doses,
            contents = contents,
        )
    }

    override suspend fun logDose(
        date: LocalDate,
        itemId: String,
        doseIndex: Int?,
        status: LogStatus,
        amount: Double?,
        unit: String?,
        takenAt: Long?,
    ): String {
        val now = clock.millis()
        val existing = doseIndex?.let { dao.getPlannedLog(date.toEpochDay(), itemId, it) }
        val id = existing?.id ?: Uuid7.next(now)
        val taken = status == LogStatus.TAKEN
        val delivered = if (taken) delivered(itemId, date, amount) else emptyList()
        dao.saveLog(
            log = DoseLogEntity(
                id = id,
                date = date.toEpochDay(),
                itemId = itemId,
                doseIndex = doseIndex,
                status = status.key,
                amount = if (taken) amount else null,
                unit = if (taken) unit else null,
                takenAt = if (taken) takenAt ?: now else null,
                updatedAt = now,
            ),
            ingredients = delivered.map { LogIngredientEntity(id, it.ingredientId, it.amount, it.unit) },
        )
        return id
    }

    /** The item's contents in force on [date], scaled to [amount] servings. */
    private suspend fun delivered(itemId: String, date: LocalDate, amount: Double?): List<ContentAmount> {
        val item = dao.getItem(itemId) ?: return emptyList()
        val entry = dao.getPlans(itemId).filter { it.effectiveFrom <= date.toEpochDay() }.maxByOrNull { it.effectiveFrom }
            ?: return emptyList()
        val contents = dao.getContents(itemId, entry.effectiveFrom).map { ContentAmount(it.ingredientId, it.amount, it.unit) }
        return ingredientsTaken(contents, item.servingAmount ?: 0.0, amount)
    }

    override suspend fun clearDose(date: LocalDate, itemId: String, doseIndex: Int) =
        dao.deletePlannedLog(date.toEpochDay(), itemId, doseIndex)

    override suspend fun deleteLog(id: String) = dao.deleteLog(id)

    override suspend fun ingredientsOf(logId: String): List<ContentAmount> =
        dao.getLogIngredients(logId).map { ContentAmount(it.ingredientId, it.amount, it.unit) }

    override suspend fun searchIngredients(query: String): List<Ingredient> =
        dao.searchIngredients(query.trim()).map { it.toIngredient() }

    override suspend fun addCustomUnit(name: String) {
        val unit = name.trim()
        if (unit.isNotEmpty()) dao.insertCustomUnit(CustomUnitEntity(unit))
    }

    override suspend fun saveSettings(settings: MedsSettings) =
        dao.upsertSettings(MedsSettingsEntity(1, settings.trainingDays.toMask(), settings.gymTimeMin, settings.sessionMin))
}

private fun ItemEntity.toItem(plans: List<ItemPlan>, contents: Map<LocalDate, List<ContentAmount>>) = MedItem(
    id = id,
    name = name,
    kind = ItemKind.of(kind),
    form = ItemForm.of(form),
    notes = notes,
    servingAmount = servingAmount,
    servingUnit = servingUnit,
    plans = plans,
    contents = contents,
)

private fun ItemPlanEntity.toPlan(doses: List<DosePlanEntity>) = ItemPlan(
    itemId = itemId,
    effectiveFrom = LocalDate.ofEpochDay(effectiveFrom),
    active = active,
    schedule = ScheduleKind.of(schedule),
    days = daysMask.toDays(),
    everyX = everyX,
    anchor = LocalDate.ofEpochDay(anchorDay),
    courseEnd = courseEnd?.let(LocalDate::ofEpochDay),
    doses = doses.sortedBy { it.doseIndex }.map { it.toDose() },
)

private fun DosePlanEntity.toDose() =
    DosePlan(doseIndex, Slot.of(slot), customLabel, timeMin, amount, unit, remind)

private fun DosePlan.toEntity(itemId: String, day: Long, index: Int) =
    DosePlanEntity(itemId, day, index, slot.key, customLabel, timeMin, amount, unit, remind)

private fun DoseLogEntity.toLog() = DoseLog(
    id = id,
    date = LocalDate.ofEpochDay(date),
    itemId = itemId,
    doseIndex = doseIndex,
    status = LogStatus.of(status),
    amount = amount,
    unit = unit,
    takenAt = takenAt,
)

private fun IngredientEntity.toIngredient() = Ingredient(
    id = id,
    name = name,
    aliases = aliases.split("|").filter { it.isNotBlank() },
    defaultUnit = defaultUnit,
    hcField = hcField,
    iuMcg = iuMcg,
    custom = custom,
)
