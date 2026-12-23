package me.chinmaysingh.pewceps.feature.workouts.ui.settings

/**
 * Developer helpers shown at the bottom of Workout settings. Debug builds bind a real one; release builds bind one with
 * [available] false, so the section never shows.
 */
interface WorkoutsDebugTools {
    val available: Boolean

    /** Writes sample finished workouts when there are none. Returns how many were added (0 when workouts already exist). */
    suspend fun addSampleWorkouts(): Int
}
