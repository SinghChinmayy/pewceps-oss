package me.chinmaysingh.pewceps.feature.workouts.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import javax.inject.Inject

/** Where the seed comes from. The app reads its assets; tests pass a string. */
interface SeedSource {
    /** The seed version, cheap to read. */
    fun version(): String

    /** The whole seed file. */
    fun open(): InputStream
}

class AssetSeedSource @Inject constructor(@ApplicationContext private val context: Context) : SeedSource {
    override fun version(): String = context.assets.open("exercises/seed.version").bufferedReader().use { it.readText().trim() }

    override fun open(): InputStream = context.assets.open("exercises/seed.json")
}

/**
 * Copies the bundled exercise seed into the database when its version differs from the one last applied. Seeded rows the user
 * edited are left alone, seeded rows no longer in the seed are archived (never deleted, so logged sets keep their exercise),
 * and exercises the user created are never touched.
 */
class ExerciseSeeder @Inject constructor(
    private val dao: ExerciseDao,
    private val source: SeedSource,
) {
    /** Returns true if the seed was applied. */
    suspend fun seedIfNeeded(): Boolean = withContext(Dispatchers.IO) {
        val version = source.version()
        if (dao.meta(ExerciseDao.SEED_VERSION_KEY) == version) return@withContext false
        val seed = source.open().use(::readSeed)
        val edited = dao.editedIds().toSet()
        val rows = seed.exercises.filter { it.id !in edited }.map { it.toEntity() }
        val inSeed = seed.exercises.mapTo(HashSet()) { it.id }
        val gone = dao.seededIds().filter { it !in inSeed }
        dao.applySeed(rows, gone, version)
        true
    }
}
