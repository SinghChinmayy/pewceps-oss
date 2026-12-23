package me.chinmaysingh.pewceps.feature.workouts.data

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Checks the real bundled seed, so a bad build of tool/exercise-seed fails here and not on a phone. */
@RunWith(RobolectricTestRunner::class)
class SeedAssetTest {
    private val assets = RuntimeEnvironment.getApplication().assets
    private val seed by lazy { assets.open("exercises/seed.json").use(::readSeed) }

    @Test
    fun `the version file matches the seed`() {
        assertEquals(seed.seedVersion, AssetSeedSource(RuntimeEnvironment.getApplication()).version())
    }

    @Test
    fun `the seed is large, has unique ids and every enum value is known`() {
        assertTrue(seed.exercises.size > 1000, "only ${seed.exercises.size} exercises")
        assertEquals(seed.exercises.size, seed.exercises.map { it.id }.toSet().size)
        seed.exercises.forEach { e ->
            e.equipment.forEach { Equipment.valueOf(it) }
            (e.primaryMuscles + e.secondaryMuscles).forEach { Muscle.valueOf(it) }
            LogType.valueOf(e.logType)
            ExerciseCategory.valueOf(e.category)
            assertTrue(e.name.isNotBlank(), e.id)
        }
    }

    @Test
    fun `every illustration the seed names is bundled`() {
        val bundled = assets.list("exercises/img")!!.toSet()
        seed.exercises.flatMap { it.images.values }.forEach { assertTrue(it in bundled, "missing $it") }
    }

    @Test
    fun `the seed converts to rows without error`() {
        seed.exercises.forEach { it.toEntity().toExercise() }
    }
}
