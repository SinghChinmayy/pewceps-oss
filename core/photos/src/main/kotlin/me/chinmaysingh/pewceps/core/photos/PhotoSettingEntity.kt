package me.chinmaysingh.pewceps.core.photos

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** One keyed photo setting. Add a setting by adding a key, never a column. */
@Entity(tableName = "photo_setting")
data class PhotoSettingEntity(
    @PrimaryKey @ColumnInfo(name = "setting_key") val key: String,
    @ColumnInfo(name = "setting_value") val value: String,
)
