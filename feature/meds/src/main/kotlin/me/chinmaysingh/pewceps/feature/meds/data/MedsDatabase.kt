package me.chinmaysingh.pewceps.feature.meds.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        ItemEntity::class,
        ItemPlanEntity::class,
        DosePlanEntity::class,
        ItemContentEntity::class,
        DoseLogEntity::class,
        LogIngredientEntity::class,
        IngredientEntity::class,
        CustomUnitEntity::class,
        MedsSettingsEntity::class,
    ],
    version = 1,
)
abstract class MedsDatabase : RoomDatabase() {
    abstract fun medsDao(): MedsDao
}
