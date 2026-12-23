package me.chinmaysingh.pewceps.core.photos

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.time.LocalDate
import kotlin.test.assertEquals

/**
 * v1 → v2. The v1 file is built from the exported `schemas/.../1.json` (what shipped), filled with a photo, then
 * opened by Room at v2 with [PhotosMigrations]. Room itself checks the migrated tables against the v2 entities, so a
 * wrong migration fails the open.
 */
@RunWith(RobolectricTestRunner::class)
class PhotosMigrationTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val name = "migration-test.db"

    private fun schemaDir() = File("schemas/${PhotosDatabase::class.java.name}")

    private fun createV1() {
        context.deleteDatabase(name)
        val database = JSONObject(File(schemaDir(), "1.json").readText()).getJSONObject("database")
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(
                object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        val entities = database.getJSONArray("entities")
                        for (i in 0 until entities.length()) {
                            val entity = entities.getJSONObject(i)
                            val table = entity.getString("tableName")
                            db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                            val indices = entity.optJSONArray("indices") ?: continue
                            for (j in 0 until indices.length()) {
                                db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                            }
                        }
                        val setup = database.getJSONArray("setupQueries")
                        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
                        db.execSQL(
                            "INSERT INTO progress_photo (id, pose, date, file_name, created_at, updated_at) " +
                                "VALUES ('p1', 'front', 20800, 'a.jpg', 1, 1)",
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                },
            ).build(),
        )
        helper.writableDatabase.close()
        helper.close()
    }

    @Test
    fun `v1 photos survive and the settings table works`() = runTest {
        createV1()
        val database = Room.databaseBuilder(context, PhotosDatabase::class.java, name)
            .addMigrations(*PhotosMigrations.All)
            .allowMainThreadQueries()
            .build()
        try {
            val photos = database.progressPhotoDao().observeAll().first()
            assertEquals(listOf("p1"), photos.map { it.id })
            assertEquals(LocalDate.ofEpochDay(20800), LocalDate.ofEpochDay(photos.single().date))

            val settings = RoomCheckInSettings(database.photoSettingDao())
            assertEquals(CheckInSettings.DefaultBodyPoses, settings.observeBodyPoses().first())
            settings.setBodyPoses(setOf(Pose.FRONT, Pose.ABS))
            assertEquals(listOf(Pose.FRONT, Pose.ABS), settings.observeBodyPoses().first())
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }
}
