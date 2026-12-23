package me.chinmaysingh.pewceps.feature.photos.camera

import kotlin.math.abs
import kotlin.math.ceil

/** What the angle plate says. See [angleCue]. */
sealed interface AngleCue {
    /** No sensor or no reading: the plate and the level are not shown. */
    data object NoSensor : AngleCue

    /** No saved angle and the phone is more than [HoldUprightTolerance] from vertical. */
    data object HoldUpright : AngleCue

    /** No saved angle and the phone is near vertical: nothing to say. */
    data object Hidden : AngleCue

    /** Raise the pitch by [deg] whole degrees: tilt the top of the phone away from you. */
    data class TiltAway(val deg: Int) : AngleCue

    /** Lower the pitch by [deg] whole degrees: tilt the top of the phone towards you. */
    data class TiltTowards(val deg: Int) : AngleCue

    /** Within [MatchTolerance] of the saved angle. */
    data object Matches : AngleCue
}

internal const val MatchTolerance = 2.0
internal const val HoldUprightTolerance = 3.0

/**
 * The angle plate state for a live pitch and the saved pitch of the last photo of this pose.
 *
 * Pitch is the tilt of the phone from vertical, in degrees: 0 is upright (screen vertical, facing you), positive is the
 * top of the phone leaning away from you (the screen turns to face the ceiling), negative is the top leaning towards you.
 *
 * With a saved angle the gap is `saved - current`. A gap of 2.0 degrees or less (either way) is [AngleCue.Matches]. A
 * positive gap means the phone must be pitched further back: [AngleCue.TiltAway]. A negative gap means
 * [AngleCue.TiltTowards]. The degrees are the gap rounded up to a whole number, so a cue never reads "2" and fails to match.
 *
 * Without a saved angle the target is vertical: more than 3.0 degrees off says [AngleCue.HoldUpright], else [AngleCue.Hidden].
 */
fun angleCue(current: Float?, saved: Double?): AngleCue {
    if (current == null) return AngleCue.NoSensor
    val now = current.toDouble()
    if (saved == null) return if (abs(now) > HoldUprightTolerance) AngleCue.HoldUpright else AngleCue.Hidden
    val gap = saved - now
    return when {
        abs(gap) <= MatchTolerance -> AngleCue.Matches
        gap > 0 -> AngleCue.TiltAway(ceil(gap).toInt())
        else -> AngleCue.TiltTowards(ceil(-gap).toInt())
    }
}
