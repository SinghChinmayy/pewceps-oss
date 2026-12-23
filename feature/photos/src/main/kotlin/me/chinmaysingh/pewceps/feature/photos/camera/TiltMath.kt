package me.chinmaysingh.pewceps.feature.photos.camera

import kotlin.math.asin

/**
 * Pitch from vertical in degrees, from a 3x3 row-major device-to-world rotation matrix (the shape
 * `SensorManager.getRotationMatrixFromVector` fills). Element 8 is the world-up part of the screen normal: 0 when the
 * phone is upright, 1 when it lies face up. So 0 is upright, positive is the top leaning away from the user, negative
 * is the top leaning towards the user (same sign as [angleCue]).
 */
internal fun pitchDegrees(rotationMatrix: FloatArray): Float =
    Math.toDegrees(asin(rotationMatrix[8].coerceIn(-1f, 1f).toDouble())).toFloat()

/** Exponential low-pass filter. The first sample passes through; later ones move [alpha] of the way. Not thread-safe. */
internal class LowPass(private val alpha: Float) {
    private var value = 0f
    private var primed = false

    fun filter(sample: Float): Float {
        value = if (primed) value + alpha * (sample - value) else sample
        primed = true
        return value
    }
}
