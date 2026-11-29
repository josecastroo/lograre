package com.lograre.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.lograre.app.domain.model.AppLimitMode
import com.lograre.app.domain.model.TrackedApp

@Entity(tableName = "tracked_apps")
data class TrackedAppEntity(
    @PrimaryKey
    val packageName: String,
    val dailyLimitMinutes: Int,
    val usedMillisToday: Long = 0L,
    val extraMillisToday: Long = 0L,
    val ignoredToday: Boolean = false,
    val warningSentToday: Boolean = false,
    val lastUpdatedDayId: Long = 0L,
    val addedAtMillis: Long = 0L,
    @ColumnInfo(defaultValue = "'PIN'")
    val mode: String = AppLimitMode.PIN.storageValue
)

fun TrackedAppEntity.toDomain(): TrackedApp = TrackedApp(
    packageName = packageName,
    dailyLimitMinutes = dailyLimitMinutes,
    usedMillisToday = usedMillisToday,
    extraMillisToday = extraMillisToday,
    ignoredToday = ignoredToday,
    warningSentToday = warningSentToday,
    lastUpdatedDayId = lastUpdatedDayId,
    addedAtMillis = addedAtMillis,
    mode = AppLimitMode.fromStorageValue(mode)
)

fun TrackedApp.toEntity(): TrackedAppEntity = TrackedAppEntity(
    packageName = packageName,
    dailyLimitMinutes = dailyLimitMinutes,
    usedMillisToday = usedMillisToday,
    extraMillisToday = extraMillisToday,
    ignoredToday = ignoredToday,
    warningSentToday = warningSentToday,
    lastUpdatedDayId = lastUpdatedDayId,
    addedAtMillis = addedAtMillis,
    mode = mode.storageValue
)
