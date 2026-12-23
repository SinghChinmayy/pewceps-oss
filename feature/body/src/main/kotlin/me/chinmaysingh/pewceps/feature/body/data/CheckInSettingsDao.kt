package me.chinmaysingh.pewceps.feature.body.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
abstract class CheckInSettingsDao {
    @Query("SELECT * FROM checkin_site")
    abstract fun observeAll(): Flow<List<CheckInSiteEntity>>

    @Query("DELETE FROM checkin_site")
    abstract suspend fun clear()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertAll(rows: List<CheckInSiteEntity>)

    @Transaction
    open suspend fun replaceAll(rows: List<CheckInSiteEntity>) {
        clear()
        insertAll(rows)
    }
}
