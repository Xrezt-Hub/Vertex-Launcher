package com.xrezt.vertexlauncher.core.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface InstanceDao {
    @Query("SELECT * FROM instances ORDER BY lastPlayedAt DESC, createdAt DESC")
    fun observeAll(): Flow<List<InstanceEntity>>

    @Query("SELECT * FROM instances WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): InstanceEntity?

    @Query("SELECT * FROM instances ORDER BY lastPlayedAt DESC, createdAt DESC")
    suspend fun getAll(): List<InstanceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: InstanceEntity)

    @Query("UPDATE instances SET isInstalled = :installed, resolvedVersionId = :resolvedVersionId WHERE id = :id")
    suspend fun markInstalled(id: String, installed: Boolean, resolvedVersionId: String)

    @Query("UPDATE instances SET lastPlayedAt = :timestamp WHERE id = :id")
    suspend fun updateLastPlayed(id: String, timestamp: Long)

    @Query("DELETE FROM instances WHERE id = :id")
    suspend fun deleteById(id: String)
}
