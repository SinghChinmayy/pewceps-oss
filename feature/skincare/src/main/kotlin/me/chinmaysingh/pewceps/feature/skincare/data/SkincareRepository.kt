package me.chinmaysingh.pewceps.feature.skincare.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import me.chinmaysingh.pewceps.core.common.Uuid7
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

interface SkincareRepository {
    /** Products in the routine, oldest first. Deleted products are left out. */
    val products: Flow<List<Product>>

    /** Logs from [from] to [to], both included. */
    fun observeLogs(from: LocalDate, to: LocalDate): Flow<List<UsageLog>>

    /** Check-ins from [from] to [to], both included. */
    fun observeCheckIns(from: LocalDate, to: LocalDate): Flow<List<CheckIn>>

    /** Every saved check-in, newest day first. */
    fun observeAllCheckIns(): Flow<List<CheckIn>>

    /** What the skin check-in needs. The defaults until the user changes them. */
    val checkInSettings: Flow<CheckInSettings>

    suspend fun product(id: String): Product?

    /**
     * Adds a product (null [id]) or replaces one. Returns its id. The name is trimmed. Also writes (or replaces) the
     * plan history entry that takes effect today; earlier days keep the plan they had.
     */
    suspend fun saveProduct(id: String?, draft: ProductDraft): String

    /** Takes the product out of the routine. Its logged days stay. */
    suspend fun deleteProduct(id: String)

    /** Sets the status of [productIds] in one routine; null clears it (not recorded). */
    suspend fun setUsage(date: LocalDate, period: Period, productIds: Collection<String>, status: UsageStatus?)

    /** Writes the check-in; an empty one is removed. */
    suspend fun saveCheckIn(checkIn: CheckIn)

    /** Saves what the skin check-in needs. Only face poses are kept. */
    suspend fun saveCheckInSettings(settings: CheckInSettings)
}

class RoomSkincareRepository @Inject constructor(
    private val dao: SkincareDao,
    private val clock: Clock,
) : SkincareRepository {
    override val products: Flow<List<Product>> = combine(dao.observeProducts(), dao.observePlans()) { rows, plans ->
        val byProduct = plans.groupBy { it.productId }
        rows.map { it.toProduct(byProduct[it.id].orEmpty()) }
    }

    override fun observeLogs(from: LocalDate, to: LocalDate): Flow<List<UsageLog>> =
        dao.observeLogs(from.toEpochDay(), to.toEpochDay()).map { rows -> rows.mapNotNull { it.toLog() } }

    override fun observeCheckIns(from: LocalDate, to: LocalDate): Flow<List<CheckIn>> =
        dao.observeCheckIns(from.toEpochDay(), to.toEpochDay()).map { rows -> rows.mapNotNull { it.toCheckIn() } }

    override fun observeAllCheckIns(): Flow<List<CheckIn>> =
        dao.observeAllCheckIns().map { rows ->
            // The query sorts days; within a day morning comes before evening.
            rows.mapNotNull { it.toCheckIn() }.sortedWith(compareByDescending<CheckIn> { it.date }.thenBy { it.period })
        }

    override val checkInSettings: Flow<CheckInSettings> =
        dao.observeCheckInSettings().map { it?.toSettings() ?: CheckInSettings.Default }

    override suspend fun product(id: String): Product? = dao.getProduct(id)?.let { it.toProduct(dao.getPlans(it.id)) }

    override suspend fun saveProduct(id: String?, draft: ProductDraft): String {
        val now = clock.millis()
        val existing = id?.let { dao.getProduct(it) }
        val entity = ProductEntity(
            id = existing?.id ?: Uuid7.next(now),
            name = draft.name.trim(),
            category = draft.category.key,
            morning = Period.MORNING in draft.periods,
            evening = Period.EVENING in draft.periods,
            days = draft.days.toMask(),
            addedOn = existing?.addedOn ?: LocalDate.now(clock).toEpochDay(),
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        val plan = ProductPlanEntity(
            productId = entity.id,
            effectiveFrom = LocalDate.now(clock).toEpochDay(),
            morning = entity.morning,
            evening = entity.evening,
            days = entity.days,
        )
        dao.saveProduct(entity, plan)
        return entity.id
    }

    override suspend fun deleteProduct(id: String) = dao.archiveProduct(id, clock.millis())

    override suspend fun setUsage(date: LocalDate, period: Period, productIds: Collection<String>, status: UsageStatus?) {
        if (productIds.isEmpty()) return
        val now = clock.millis()
        val ids = productIds.toList()
        val logs = status?.let { s -> ids.map { UsageLogEntity(date.toEpochDay(), period.key, it, s.key, now) } }.orEmpty()
        dao.replaceLogs(date.toEpochDay(), period.key, ids, logs)
    }

    override suspend fun saveCheckIn(checkIn: CheckIn) {
        val date = checkIn.date.toEpochDay()
        if (checkIn.isEmpty) {
            dao.deleteCheckIn(date, checkIn.period.key)
            return
        }
        dao.upsertCheckIn(
            CheckInEntity(
                date = date,
                period = checkIn.period.key,
                feel = checkIn.feel?.key,
                // Symptoms only mean something with "Changes".
                symptoms = if (checkIn.feel == Feel.CHANGES) checkIn.symptoms.joinToString(",") { it.key } else "",
                note = checkIn.note.trim(),
                updatedAt = clock.millis(),
            ),
        )
    }

    override suspend fun saveCheckInSettings(settings: CheckInSettings) = dao.upsertCheckInSettings(settings.toEntity())
}
