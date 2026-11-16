package com.dante.dispensalud.data.sync

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "sync_records", primaryKeys = ["collection", "id"])
data class SyncRecord(
    val collection: String,
    val id: String,
    val payload: String,
    val deleted: Boolean,
    val mutationId: String,
    val baseVersion: Long = 0,
    val updateTime: String? = null,
    val dirty: Boolean = true,
    val conflictPayload: String? = null,
    val conflictDeleted: Boolean = false,
)

@Dao
interface SyncDao {
    @Query("SELECT * FROM sync_records WHERE collection = :collection AND id = :id")
    suspend fun find(collection: String, id: String): SyncRecord?
    @Query("SELECT * FROM sync_records ORDER BY collection, id") suspend fun all(): List<SyncRecord>
    @Query("SELECT * FROM sync_records WHERE dirty = 1 AND conflictPayload IS NULL ORDER BY collection, id")
    suspend fun pending(): List<SyncRecord>
    @Query("SELECT COUNT(*) FROM sync_records WHERE dirty = 1") fun observePendingCount(): Flow<Int>
    @Upsert suspend fun put(record: SyncRecord)
}
