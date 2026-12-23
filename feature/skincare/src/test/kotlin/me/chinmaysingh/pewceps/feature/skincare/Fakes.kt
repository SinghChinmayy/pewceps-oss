package me.chinmaysingh.pewceps.feature.skincare

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import android.net.Uri
import me.chinmaysingh.pewceps.core.photos.ImportResult
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.core.photos.ProgressPhotoRepository
import me.chinmaysingh.pewceps.feature.skincare.data.CheckIn
import me.chinmaysingh.pewceps.feature.skincare.data.CheckInSettings
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Product
import me.chinmaysingh.pewceps.feature.skincare.data.ProductDraft
import me.chinmaysingh.pewceps.feature.skincare.data.ProductPlan
import me.chinmaysingh.pewceps.feature.skincare.data.SkincareRepository
import me.chinmaysingh.pewceps.feature.skincare.data.UsageLog
import me.chinmaysingh.pewceps.feature.skincare.data.UsageStatus
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Wednesday 16 Dec 2026, 08:00: a morning. */
val Today: LocalDate = LocalDate.of(2026, 12, 16)
val MorningClock: Clock = Clock.fixed(Instant.parse("2026-12-16T08:00:00Z"), ZoneOffset.UTC)
val EveningClock: Clock = Clock.fixed(Instant.parse("2026-12-16T21:00:00Z"), ZoneOffset.UTC)

/** A clock a test can move. */
class MutableClock(var now: Instant) : Clock() {
    override fun getZone() = ZoneOffset.UTC

    override fun withZone(zone: java.time.ZoneId) = this

    override fun instant() = now
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    val dispatcher = UnconfinedTestDispatcher()

    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) = Dispatchers.resetMain()
}

class FakeSkincareRepository(initial: List<Product> = emptyList()) : SkincareRepository {
    private val productState = MutableStateFlow(initial)
    private val logState = MutableStateFlow<List<UsageLog>>(emptyList())
    private val checkInState = MutableStateFlow<List<CheckIn>>(emptyList())
    private val settingsState = MutableStateFlow(CheckInSettings.Default)
    private var nextId = 1

    val currentProducts: List<Product> get() = productState.value
    val logs: List<UsageLog> get() = logState.value
    val checkIns: List<CheckIn> get() = checkInState.value
    var checkInWrites = 0
        private set

    /** When set, every write throws it. */
    var failure: Throwable? = null

    override val products: Flow<List<Product>> = productState

    override val checkInSettings: Flow<CheckInSettings> = settingsState

    val settings: CheckInSettings get() = settingsState.value

    override fun observeLogs(from: LocalDate, to: LocalDate): Flow<List<UsageLog>> =
        logState.map { all -> all.filter { !it.date.isBefore(from) && !it.date.isAfter(to) } }

    override fun observeCheckIns(from: LocalDate, to: LocalDate): Flow<List<CheckIn>> =
        checkInState.map { all -> all.filter { !it.date.isBefore(from) && !it.date.isAfter(to) } }

    override fun observeAllCheckIns(): Flow<List<CheckIn>> =
        checkInState.map { all -> all.sortedWith(compareByDescending<CheckIn> { it.date }.thenBy { it.period }) }

    override suspend fun product(id: String): Product? = productState.value.firstOrNull { it.id == id }

    override suspend fun saveProduct(id: String?, draft: ProductDraft): String {
        failure?.let { throw it }
        val existing = id?.let { product(it) }
        val plan = ProductPlan(Today, draft.periods, draft.days)
        val saved = Product(
            id = existing?.id ?: "p${nextId++}",
            name = draft.name.trim(),
            category = draft.category,
            periods = draft.periods,
            days = draft.days,
            addedOn = existing?.addedOn ?: Today,
            plans = existing?.plans.orEmpty().filterNot { it.effectiveFrom == Today } + plan,
        )
        productState.update { list -> if (existing != null) list.map { if (it.id == saved.id) saved else it } else list + saved }
        return saved.id
    }

    override suspend fun deleteProduct(id: String) {
        failure?.let { throw it }
        productState.update { list -> list.filterNot { it.id == id } }
    }

    override suspend fun setUsage(date: LocalDate, period: Period, productIds: Collection<String>, status: UsageStatus?) {
        failure?.let { throw it }
        logState.update { list ->
            val kept = list.filterNot { it.date == date && it.period == period && it.productId in productIds }
            if (status == null) kept else kept + productIds.map { UsageLog(date, period, it, status) }
        }
    }

    override suspend fun saveCheckIn(checkIn: CheckIn) {
        failure?.let { throw it }
        checkInWrites++
        checkInState.update { list ->
            val kept = list.filterNot { it.date == checkIn.date && it.period == checkIn.period }
            if (checkIn.isEmpty) kept else kept + checkIn
        }
    }

    override suspend fun saveCheckInSettings(settings: CheckInSettings) {
        failure?.let { throw it }
        settingsState.value = settings
    }

    fun putLog(log: UsageLog) = logState.update { it + log }
}

/** In-memory [ProgressPhotoRepository] for the skin card: only the skin read is real, the writes are not used here. */
class FakeSkinPhotos(seed: List<ProgressPhoto> = emptyList()) : ProgressPhotoRepository {
    private val rows = MutableStateFlow(seed)
    private var tick = seed.size.toLong()

    /** Adds a photo of [pose] dated [date]; later calls are newer. */
    fun photo(pose: Pose?, date: LocalDate, id: String = "photo${tick + 1}"): ProgressPhoto {
        tick++
        return ProgressPhoto(id, pose, date, File("/fake/$id.jpg"), createdAt = tick).also { added -> rows.update { it + added } }
    }

    override fun observeSkinPhotos(from: LocalDate, to: LocalDate): Flow<List<ProgressPhoto>> = rows.map { all ->
        all.filter { it.pose?.group == PoseGroup.SKIN && !it.date.isBefore(from) && !it.date.isAfter(to) }
            .sortedWith(compareByDescending<ProgressPhoto> { it.date }.thenByDescending { it.createdAt })
    }

    override fun observeAll(): Flow<List<ProgressPhoto>> = rows

    override fun observePosesOn(date: LocalDate): Flow<Set<Pose>> =
        rows.map { all -> all.filter { it.date == date }.mapNotNull { it.pose }.toSet() }

    override fun observeByPose(pose: Pose): Flow<List<ProgressPhoto>> = rows.map { all -> all.filter { it.pose == pose } }

    override suspend fun add(bytes: ByteArray, pose: Pose?, date: LocalDate?, note: String?, tiltDeg: Double?): ProgressPhoto =
        error("not used")

    override suspend fun import(uris: List<Uri>, pose: Pose?, date: LocalDate?): ImportResult = error("not used")

    override suspend fun setPose(id: String, pose: Pose?) = error("not used")

    override suspend fun setDate(id: String, date: LocalDate) = error("not used")

    override suspend fun updateNote(id: String, note: String?) = error("not used")

    override suspend fun delete(id: String) = error("not used")

    override suspend fun latestForPose(pose: Pose): ProgressPhoto? = error("not used")

    override suspend fun newestWithTiltForPose(pose: Pose): ProgressPhoto? = error("not used")

    override suspend fun photosForPose(pose: Pose): List<ProgressPhoto> = error("not used")
}

class FakeSkincareReminderRepository : me.chinmaysingh.pewceps.core.common.reminder.ReminderRepository {
    private val configs = MutableStateFlow<Map<String, me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig>>(emptyMap())
    var failure: Throwable? = null

    override fun observe(kind: String): Flow<me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig> =
        configs.map { it[kind] ?: me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig.Default }

    override suspend fun get(kind: String) =
        configs.value[kind] ?: me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig.Default

    override suspend fun save(kind: String, config: me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig) {
        failure?.let { throw it }
        configs.update { it + (kind to config) }
    }

    override suspend fun rescheduleAll() = Unit
}
