package me.chinmaysingh.pewceps.feature.photos.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import javax.inject.Inject

/**
 * The phone's pitch from vertical in degrees (0 upright, positive = top leaning away from the user; see [angleCue]).
 *
 * [pitch] is cold: collecting starts the sensor and ending the collection stops it, so whoever collects decides when it
 * runs (the camera screen collects only while resumed). It emits a single `null` when the phone has no usable sensor.
 */
interface TiltSource {
    val pitch: Flow<Float?>
}

/**
 * Rotation-vector sensor, low-pass filtered and emitted about 15 times a second (not on every sensor event). The
 * listener is registered in `callbackFlow` and removed in `awaitClose`, so cancelling the collection never leaks it.
 */
class SensorTiltSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : TiltSource {
    override val pitch: Flow<Float?> = callbackFlow {
        val manager = context.getSystemService(SensorManager::class.java)
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (manager == null || sensor == null) {
            trySend(null)
            awaitClose { }
            return@callbackFlow
        }
        val matrix = FloatArray(9)
        val filter = LowPass(FilterAlpha)
        var lastEmitNanos = Long.MIN_VALUE
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                val filtered = filter.filter(pitchDegrees(matrix))
                if (lastEmitNanos == Long.MIN_VALUE || event.timestamp - lastEmitNanos >= EmitIntervalNanos) {
                    lastEmitNanos = event.timestamp
                    trySend(filtered)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        if (!manager.registerListener(listener, sensor, SamplingPeriodMicros)) trySend(null)
        awaitClose { manager.unregisterListener(listener) }
    }.conflate()

    private companion object {
        const val SamplingPeriodMicros = 66_667
        const val EmitIntervalNanos = 60_000_000L
        const val FilterAlpha = 0.25f
    }
}
