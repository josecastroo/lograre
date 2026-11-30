package com.lograre.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.lograre.app.data.local.entity.OpenAttemptEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface OpenAttemptDao {

    @Insert
    suspend fun insert(entity: OpenAttemptEntity): Long

    @Query(
        "SELECT COUNT(*) FROM open_attempts " +
            "WHERE packageName = :packageName " +
            "AND attemptTimestampUtcMillis >= :windowStartUtcMillis"
    )
    suspend fun countSince(packageName: String, windowStartUtcMillis: Long): Int

    @Query("SELECT * FROM open_attempts")
    fun observeAll(): Flow<List<OpenAttemptEntity>>

    @Query("DELETE FROM open_attempts WHERE attemptTimestampUtcMillis < :cutoffUtcMillis")
    suspend fun deleteOlderThan(cutoffUtcMillis: Long)

    @Query("DELETE FROM open_attempts WHERE packageName = :packageName")
    suspend fun deleteByPackageName(packageName: String)
}
