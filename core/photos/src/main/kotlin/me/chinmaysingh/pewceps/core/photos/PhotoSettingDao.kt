package me.chinmaysingh.pewceps.core.photos

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PhotoSettingDao {
    /** Emits the stored value of [key] (null while unset) and again on every change. */
    @Query("SELECT setting_value FROM photo_setting WHERE setting_key = :key")
    fun observe(key: String): Flow<String?>

    @Upsert
    suspend fun upsert(entity: PhotoSettingEntity)
}
