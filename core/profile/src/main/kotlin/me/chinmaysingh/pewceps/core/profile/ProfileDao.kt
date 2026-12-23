package me.chinmaysingh.pewceps.core.profile

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
abstract class ProfileDao {
    @Query("SELECT * FROM profile WHERE id = :id")
    abstract fun observe(id: String): Flow<ProfileEntity?>

    @Query("SELECT * FROM profile WHERE id = :id")
    abstract suspend fun get(id: String): ProfileEntity?

    // Single fixed row, so replacing it on conflict never changes an id.
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsert(entity: ProfileEntity)

    @Query("DELETE FROM profile WHERE id = :id")
    abstract suspend fun delete(id: String)

    /** Read, transform and write in one transaction so concurrent updates cannot lose each other. */
    @Transaction
    open suspend fun modify(id: String, transform: (ProfileEntity?) -> ProfileEntity) {
        upsert(transform(get(id)))
    }
}
