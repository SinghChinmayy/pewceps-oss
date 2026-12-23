package me.chinmaysingh.pewceps.core.profile

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

interface ProfileRepository {
    val profile: Flow<Profile>

    /** Reads the current profile, applies [transform] and writes the result as one atomic step. */
    suspend fun update(transform: (Profile) -> Profile)
}

class RoomProfileRepository @Inject constructor(
    private val dao: ProfileDao,
) : ProfileRepository {
    override val profile: Flow<Profile> = dao.observe(PROFILE_ID)
        .map { it?.toProfile() ?: Profile() }
        .distinctUntilChanged()

    override suspend fun update(transform: (Profile) -> Profile) {
        dao.modify(PROFILE_ID) { current -> transform(current?.toProfile() ?: Profile()).toEntity() }
    }
}
