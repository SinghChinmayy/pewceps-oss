package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.annotation.StringRes
import me.chinmaysingh.pewceps.feature.photos.R
import me.chinmaysingh.pewceps.core.photos.Pose

/** Display name, from resources and never from the enum name. */
@get:StringRes
internal val Pose.nameRes: Int
    get() = when (this) {
        Pose.FRONT -> R.string.pose_front
        Pose.BACK -> R.string.pose_back
        Pose.SIDE_LEFT -> R.string.pose_side_left
        Pose.SIDE_RIGHT -> R.string.pose_side_right
        Pose.BICEPS_LEFT -> R.string.pose_biceps_left
        Pose.BICEPS_RIGHT -> R.string.pose_biceps_right
        Pose.ABS -> R.string.pose_abs
        Pose.QUADS -> R.string.pose_quads
        Pose.CALVES -> R.string.pose_calves
        Pose.SHOULDERS -> R.string.pose_shoulders
        Pose.FACE_FRONT -> R.string.pose_face_front
        Pose.FACE_LEFT -> R.string.pose_face_left
        Pose.FACE_RIGHT -> R.string.pose_face_right
    }

/** What TalkBack says ("Left side"). */
@get:StringRes
internal val Pose.spokenRes: Int
    get() = when (this) {
        Pose.FRONT -> R.string.pose_spoken_front
        Pose.BACK -> R.string.pose_spoken_back
        Pose.SIDE_LEFT -> R.string.pose_spoken_side_left
        Pose.SIDE_RIGHT -> R.string.pose_spoken_side_right
        Pose.BICEPS_LEFT -> R.string.pose_spoken_biceps_left
        Pose.BICEPS_RIGHT -> R.string.pose_spoken_biceps_right
        Pose.ABS -> R.string.pose_spoken_abs
        Pose.QUADS -> R.string.pose_spoken_quads
        Pose.CALVES -> R.string.pose_spoken_calves
        Pose.SHOULDERS -> R.string.pose_spoken_shoulders
        Pose.FACE_FRONT -> R.string.pose_spoken_face_front
        Pose.FACE_LEFT -> R.string.pose_spoken_face_left
        Pose.FACE_RIGHT -> R.string.pose_spoken_face_right
    }
