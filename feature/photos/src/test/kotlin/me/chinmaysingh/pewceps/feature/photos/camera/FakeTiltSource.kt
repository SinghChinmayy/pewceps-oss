package me.chinmaysingh.pewceps.feature.photos.camera

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart

/** A [TiltSource] the test drives by hand. `null` means no sensor. [collectors] counts live collections. */
class FakeTiltSource(initial: Float? = null) : TiltSource {
    val value = MutableStateFlow(initial)

    var collectors = 0
        private set

    override val pitch: Flow<Float?> = value
        .onStart { collectors++ }
        .onCompletion { collectors-- }
}
