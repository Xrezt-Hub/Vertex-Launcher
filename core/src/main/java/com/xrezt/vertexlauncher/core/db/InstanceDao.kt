package com.xrezt.vertexlauncher.core.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface InstanceDao {
    @Query("SELECT * FROM instances ORDER BY lastPlayedEpochMs DESC, createdAtEpochMs DESC")
    fun observeAll(): Flow<List<InstanceEntity>>

    @Query("SELECT * FROM instances ORDER BY lastPlayedEpochMs DESC, createdAtEpochMs DESC")
    suspend fun getAll(): List<InstanceEntity>

    @Query("SELECT * FROM instances WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): InstanceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(instance: InstanceEntity)

    @Query("UPDATE instances SET isInstalled = :installed, resolvedVersionId = :resolvedVersionId WHERE id = :id")
    suspend fun markInstalled(id: String, installed: Boolean, resolvedVersionId: String)

    @Query("UPDATE instances SET lastPlayedEpochMs = :timestampMs, totalPlaytimeMinutes = totalPlaytimeMinutes + :deltaMinutes WHERE id = :id")
    suspend fun recordPlaySession(id: String, timestampMs: Long, deltaMinutes: Long)

    @Query("DELETE FROM instances WHERE id = :id")
    suspend fun deleteById(id: String)
}
