package me.chinmaysingh.pewceps.feature.workouts.ui.detail

import me.chinmaysingh.pewceps.feature.workouts.data.Muscle

/** A point in the body drawing's own space: 100 wide, 200 tall, centre line at x = 50. */
data class Pt(val x: Float, val y: Float)

private fun p(x: Int, y: Int) = Pt(x.toFloat(), y.toFloat())

enum class BodySide { FRONT, BACK }

/**
 * One drawn patch of the body. [shapes] are outlines of the LEFT half of the drawing (x below 50);
 * when [mirrored] is true the same shapes are also drawn flipped to the right half.
 */
enum class BodyRegion(
    val side: BodySide,
    val mirrored: Boolean,
    val shapes: List<List<Pt>>,
) {
    FRONT_NECK(BodySide.FRONT, true, listOf(listOf(p(50, 23), p(44, 23), p(43, 31), p(50, 33)))),
    FRONT_TRAPS(BodySide.FRONT, true, listOf(listOf(p(43, 31), p(36, 35), p(31, 39), p(40, 38), p(44, 34)))),
    FRONT_DELTS(BodySide.FRONT, true, listOf(listOf(p(36, 36), p(28, 38), p(24, 46), p(26, 55), p(33, 54), p(37, 46)))),
    FRONT_CHEST(BodySide.FRONT, true, listOf(listOf(p(49, 40), p(39, 41), p(37, 49), p(41, 57), p(49, 57)))),
    FRONT_BICEPS(BodySide.FRONT, true, listOf(listOf(p(26, 57), p(33, 56), p(32, 77), p(25, 77)))),
    FRONT_FOREARMS(BodySide.FRONT, true, listOf(listOf(p(24, 80), p(32, 80), p(29, 107), p(21, 105)))),
    FRONT_ABS(
        BodySide.FRONT, true,
        listOf(
            listOf(p(49, 60), p(43, 60), p(43, 70), p(49, 70)),
            listOf(p(49, 73), p(43, 73), p(43, 83), p(49, 83)),
            listOf(p(49, 86), p(43, 86), p(43, 98), p(49, 98)),
        ),
    ),
    FRONT_OBLIQUES(BodySide.FRONT, true, listOf(listOf(p(41, 62), p(37, 60), p(36, 96), p(41, 98)))),
    FRONT_HIP_FLEXORS(BodySide.FRONT, true, listOf(listOf(p(49, 101), p(40, 101), p(38, 110), p(46, 117), p(49, 114)))),
    FRONT_QUADS(BodySide.FRONT, true, listOf(listOf(p(46, 112), p(37, 112), p(35, 134), p(39, 153), p(46, 153)))),
    FRONT_ADDUCTORS(BodySide.FRONT, true, listOf(listOf(p(49, 118), p(47, 120), p(47, 146), p(49, 140)))),
    FRONT_CALVES(BodySide.FRONT, true, listOf(listOf(p(46, 158), p(38, 158), p(39, 190), p(45, 190)))),

    BACK_NECK(BodySide.BACK, true, listOf(listOf(p(50, 23), p(44, 23), p(43, 29), p(50, 31)))),
    BACK_TRAPS(BodySide.BACK, true, listOf(listOf(p(50, 29), p(43, 31), p(33, 38), p(41, 45), p(50, 47)))),
    BACK_DELTS(BodySide.BACK, true, listOf(listOf(p(36, 38), p(28, 40), p(24, 47), p(26, 55), p(33, 54), p(37, 47)))),
    BACK_UPPER(BodySide.BACK, true, listOf(listOf(p(49, 50), p(41, 48), p(40, 60), p(49, 65)))),
    BACK_LATS(BodySide.BACK, true, listOf(listOf(p(39, 62), p(35, 52), p(33, 62), p(37, 84), p(46, 88), p(46, 76)))),
    BACK_LOWER(BodySide.BACK, true, listOf(listOf(p(49, 86), p(43, 90), p(42, 100), p(49, 104)))),
    BACK_TRICEPS(BodySide.BACK, true, listOf(listOf(p(26, 57), p(33, 56), p(32, 77), p(25, 77)))),
    BACK_FOREARMS(BodySide.BACK, true, listOf(listOf(p(24, 80), p(32, 80), p(29, 107), p(21, 105)))),
    BACK_GLUTES(BodySide.BACK, true, listOf(listOf(p(49, 105), p(38, 106), p(36, 119), p(43, 126), p(49, 122)))),
    BACK_ABDUCTORS(BodySide.BACK, true, listOf(listOf(p(37, 104), p(33, 110), p(34, 123), p(36, 125)))),
    BACK_HAMSTRINGS(BodySide.BACK, true, listOf(listOf(p(48, 129), p(37, 128), p(36, 150), p(40, 154), p(47, 153)))),
    BACK_CALVES(BodySide.BACK, true, listOf(listOf(p(46, 158), p(38, 158), p(37, 172), p(41, 190), p(46, 184)))),
}

/** Which patches of the drawing light up for a muscle. Every [Muscle] must return something. */
fun regionsFor(muscle: Muscle): Set<BodyRegion> = when (muscle) {
    Muscle.CHEST -> setOf(BodyRegion.FRONT_CHEST)
    Muscle.SHOULDERS -> setOf(BodyRegion.FRONT_DELTS, BodyRegion.BACK_DELTS)
    Muscle.LATS -> setOf(BodyRegion.BACK_LATS)
    Muscle.UPPER_BACK -> setOf(BodyRegion.BACK_UPPER)
    Muscle.LOWER_BACK -> setOf(BodyRegion.BACK_LOWER)
    Muscle.TRAPS -> setOf(BodyRegion.FRONT_TRAPS, BodyRegion.BACK_TRAPS)
    Muscle.NECK -> setOf(BodyRegion.FRONT_NECK, BodyRegion.BACK_NECK)
    Muscle.BICEPS -> setOf(BodyRegion.FRONT_BICEPS)
    Muscle.TRICEPS -> setOf(BodyRegion.BACK_TRICEPS)
    Muscle.FOREARMS -> setOf(BodyRegion.FRONT_FOREARMS, BodyRegion.BACK_FOREARMS)
    Muscle.ABS -> setOf(BodyRegion.FRONT_ABS)
    Muscle.OBLIQUES -> setOf(BodyRegion.FRONT_OBLIQUES)
    Muscle.GLUTES -> setOf(BodyRegion.BACK_GLUTES)
    Muscle.QUADS -> setOf(BodyRegion.FRONT_QUADS)
    Muscle.HAMSTRINGS -> setOf(BodyRegion.BACK_HAMSTRINGS)
    Muscle.CALVES -> setOf(BodyRegion.FRONT_CALVES, BodyRegion.BACK_CALVES)
    Muscle.ADDUCTORS -> setOf(BodyRegion.FRONT_ADDUCTORS)
    Muscle.ABDUCTORS -> setOf(BodyRegion.BACK_ABDUCTORS)
    Muscle.HIP_FLEXORS -> setOf(BodyRegion.FRONT_HIP_FLEXORS)
}

enum class Emphasis { PRIMARY, SECONDARY }

/** Region colouring for the map. A region that is both main and helping counts as main. */
fun regionEmphasis(primary: List<Muscle>, secondary: List<Muscle>): Map<BodyRegion, Emphasis> {
    val result = mutableMapOf<BodyRegion, Emphasis>()
    secondary.forEach { m -> regionsFor(m).forEach { result[it] = Emphasis.SECONDARY } }
    primary.forEach { m -> regionsFor(m).forEach { result[it] = Emphasis.PRIMARY } }
    return result
}

/** Muscles with no drawn patch; the screen lists these beside the map. Empty today, kept for muscles added later. */
fun musclesWithoutRegion(muscles: Collection<Muscle>): List<Muscle> = muscles.filter { regionsFor(it).isEmpty() }
