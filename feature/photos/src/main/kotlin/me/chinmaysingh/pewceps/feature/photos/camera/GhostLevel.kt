package me.chinmaysingh.pewceps.feature.photos.camera

/** The four ghost-overlay strengths, weakest first. [alpha] is the draw alpha of the earlier photo. */
enum class GhostLevel(val alpha: Float) {
    None(0f),
    Low(0.20f),
    Medium(0.40f),
    Strong(0.65f),
}
