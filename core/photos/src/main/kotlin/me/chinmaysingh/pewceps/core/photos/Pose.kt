package me.chinmaysingh.pewceps.core.photos

/** Which library a pose belongs to. [key] is what a nav argument carries, never the enum name. */
enum class PoseGroup(val key: String) {
    BODY("body"),
    SKIN("skin"),
    ;

    companion object {
        fun fromKey(key: String?): PoseGroup? = entries.firstOrNull { it.key == key }
    }
}

/**
 * A progress-photo pose. [key] is the stable storage string, never the ordinal: new poses are appended, keys are
 * never reused. Declaration order is display order.
 */
enum class Pose(val key: String) {
    FRONT("front"),
    BACK("back"),
    SIDE_LEFT("side_left"),
    SIDE_RIGHT("side_right"),
    BICEPS_LEFT("biceps_left"),
    BICEPS_RIGHT("biceps_right"),
    ABS("abs"),
    QUADS("quads"),
    CALVES("calves"),
    SHOULDERS("shoulders"),
    FACE_FRONT("face_front"),
    FACE_LEFT("face_left"),
    FACE_RIGHT("face_right"),
    ;

    /** [PoseGroup.SKIN] for the face poses, [PoseGroup.BODY] for the rest. */
    val group: PoseGroup
        get() = when (this) {
            FACE_FRONT, FACE_LEFT, FACE_RIGHT -> PoseGroup.SKIN
            else -> PoseGroup.BODY
        }

    companion object {
        private val byKey = entries.associateBy { it.key }

        fun fromKey(key: String): Pose? = byKey[key]

        /** The poses of [group], in display order. */
        fun of(group: PoseGroup): List<Pose> = entries.filter { it.group == group }
    }
}
