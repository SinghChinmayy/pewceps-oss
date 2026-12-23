package me.chinmaysingh.pewceps.feature.workouts.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.chinmaysingh.pewceps.core.common.Uuid7
import javax.inject.Inject

interface ExerciseRepository {
    /** Every exercise that is not archived, by name. The first collection applies the bundled seed if it is new. */
    val exercises: Flow<List<ExerciseSummary>>

    suspend fun exercise(id: String): Exercise?

    /** Saves a user-made exercise and returns its id (`usr:...`). */
    suspend fun createCustom(draft: ExerciseDraft): String
}

class RoomExerciseRepository @Inject constructor(
    private val dao: ExerciseDao,
    private val seeder: ExerciseSeeder,
) : ExerciseRepository {
    private val seedLock = Mutex()
    @Volatile private var seeded = false

    private suspend fun ensureSeeded() {
        if (seeded) return
        seedLock.withLock {
            if (!seeded) {
                seeder.seedIfNeeded()
                seeded = true
            }
        }
    }

    override val exercises: Flow<List<ExerciseSummary>> = flow {
        ensureSeeded()
        emitAll(dao.observeList().map { rows -> rows.map { it.toSummary() } })
    }

    override suspend fun exercise(id: String): Exercise? {
        ensureSeeded()
        return dao.get(id)?.toExercise()
    }

    override suspend fun createCustom(draft: ExerciseDraft): String {
        ensureSeeded()
        val id = "usr:" + Uuid7.next()
        dao.upsert(draft.toEntity(id))
        return id
    }
}
