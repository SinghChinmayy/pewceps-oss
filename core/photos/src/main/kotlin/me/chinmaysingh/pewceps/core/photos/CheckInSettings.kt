package me.chinmaysingh.pewceps.core.photos

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** Photo settings that decide what a complete check-in is. */
interface CheckInSettings {
    /**
     * The body poses a complete body photo check-in needs, in [Pose] display order. Never empty: until the user
     * chooses, it is [DefaultBodyPoses].
     */
    fun observeBodyPoses(): Flow<List<Pose>>

    /**
     * Saves [poses] as the body check-in poses. Throws [IllegalArgumentException] when [poses] is empty or holds a
     * pose that is not a [PoseGroup.BODY] pose; nothing is written then.
     */
    suspend fun setBodyPoses(poses: Set<Pose>)

    companion object {
        /** Front, Back, Side left, Side right. */
        val DefaultBodyPoses: List<Pose> = listOf(Pose.FRONT, Pose.BACK, Pose.SIDE_LEFT, Pose.SIDE_RIGHT)
    }
}

class RoomCheckInSettings @Inject constructor(private val dao: PhotoSettingDao) : CheckInSettings {
    override fun observeBodyPoses(): Flow<List<Pose>> =
        dao.observe(BODY_POSES_KEY).map(::decode).distinctUntilChanged()

    override suspend fun setBodyPoses(poses: Set<Pose>) {
        require(poses.isNotEmpty()) { "At least one body pose is required" }
        require(poses.all { it.group == PoseGroup.BODY }) { "Only body poses can be check-in poses" }
        val ordered = Pose.entries.filter { it in poses }
        dao.upsert(PhotoSettingEntity(BODY_POSES_KEY, ordered.joinToString(",") { it.key }))
    }

    /** Unknown keys (a future version's pose) and non-body poses are dropped; nothing left reads as the default. */
    private fun decode(stored: String?): List<Pose> {
        val poses = stored.orEmpty().split(',').mapNotNull(Pose::fromKey).filter { it.group == PoseGroup.BODY }.toSet()
        return if (poses.isEmpty()) CheckInSettings.DefaultBodyPoses else Pose.entries.filter { it in poses }
    }

    private companion object {
        const val BODY_POSES_KEY = "checkin_body_poses"
    }
}
