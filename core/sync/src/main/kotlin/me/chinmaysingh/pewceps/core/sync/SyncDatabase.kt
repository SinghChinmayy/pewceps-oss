package me.chinmaysingh.pewceps.core.sync

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction

private const val SQL_BIND_CHUNK = 400

@Entity(tableName = "sync_cursor")
data class SyncCursorEntity(
    @PrimaryKey val collection: String,
    @ColumnInfo(name = "after_seq") val afterSeq: Long,
    @ColumnInfo(name = "updated_at_millis") val updatedAtMillis: Long,
)

@Entity(
    tableName = "sync_known",
    primaryKeys = ["collection", "id"],
    indices = [Index(value = ["collection"])],
)
data class SyncKnownEntity(
    val collection: String,
    val id: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "sync_outbox",
    primaryKeys = ["collection", "id"],
    indices = [Index(value = ["collection", "queued_at_millis"])],
)
data class SyncOutboxEntity(
    val collection: String,
    val id: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    val deleted: Boolean,
    @ColumnInfo(name = "data_json") val dataJson: String?,
    @ColumnInfo(name = "queued_at_millis") val queuedAtMillis: Long,
)

@Entity(
    tableName = "sync_content_version",
    primaryKeys = ["collection", "id"],
)
data class SyncContentVersionEntity(
    val collection: String,
    val id: String,
    @ColumnInfo(name = "content_hash") val contentHash: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Dao
interface SyncStateDao {
    @Query("SELECT * FROM sync_cursor WHERE collection = :collection")
    suspend fun getCursor(collection: String): SyncCursorEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCursor(cursor: SyncCursorEntity)

    @Query("SELECT * FROM sync_known WHERE collection = :collection")
    suspend fun knownFor(collection: String): List<SyncKnownEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertKnown(rows: List<SyncKnownEntity>)

    @Query("DELETE FROM sync_known WHERE collection = :collection AND id IN (:ids)")
    suspend fun deleteKnownIds(collection: String, ids: List<String>)

    @Query("SELECT * FROM sync_outbox WHERE collection = :collection ORDER BY queued_at_millis ASC LIMIT :limit")
    suspend fun pendingOutbox(collection: String, limit: Int): List<SyncOutboxEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOutbox(rows: List<SyncOutboxEntity>)

    @Query("DELETE FROM sync_outbox WHERE collection = :collection AND id IN (:ids)")
    suspend fun deleteOutboxIds(collection: String, ids: List<String>)

    @Query("DELETE FROM sync_cursor")
    suspend fun clearCursors()

    @Query("DELETE FROM sync_known")
    suspend fun clearKnown()

    @Query("DELETE FROM sync_outbox")
    suspend fun clearOutbox()

    @Query("SELECT * FROM sync_content_version WHERE collection = :collection AND id = :id")
    suspend fun getContentVersion(collection: String, id: String): SyncContentVersionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContentVersion(row: SyncContentVersionEntity)

    @Query("DELETE FROM sync_content_version WHERE collection = :collection AND id = :id")
    suspend fun deleteContentVersion(collection: String, id: String)

    @Query("DELETE FROM sync_content_version")
    suspend fun clearContentVersions()

    @Transaction
    suspend fun saveCollectionState(
        collection: String,
        afterSeq: Long,
        known: Map<String, Long>,
        nowMillis: Long,
        ackedOutboxIds: List<String> = emptyList(),
    ) {
        upsertCursor(SyncCursorEntity(collection, afterSeq, nowMillis))
        val existing = knownFor(collection).associate { it.id to it.updatedAt }
        val toUpsert = known.entries
            .filter { (id, ts) -> existing[id] != ts }
            .map { (id, ts) -> SyncKnownEntity(collection, id, ts) }
        val toDelete = (existing.keys - known.keys).toList()

        toUpsert.chunked(SQL_BIND_CHUNK).forEach { upsertKnown(it) }
        toDelete.chunked(SQL_BIND_CHUNK).forEach { deleteKnownIds(collection, it) }
        ackedOutboxIds.chunked(SQL_BIND_CHUNK).forEach { deleteOutboxIds(collection, it) }
    }

    @Transaction
    suspend fun clearAll() {
        clearCursors()
        clearKnown()
        clearOutbox()
        clearContentVersions()
    }
}

@Database(
    entities = [SyncCursorEntity::class, SyncKnownEntity::class, SyncOutboxEntity::class, SyncContentVersionEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class SyncDatabase : RoomDatabase() {
    abstract fun syncStateDao(): SyncStateDao
}
