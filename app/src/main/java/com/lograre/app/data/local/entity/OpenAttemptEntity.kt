package com.lograre.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "open_attempts",
    indices = [Index(value = ["packageName", "attemptTimestampUtcMillis"])]
)
data class OpenAttemptEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val packageName: String,
    val attemptTimestampUtcMillis: Long
)
