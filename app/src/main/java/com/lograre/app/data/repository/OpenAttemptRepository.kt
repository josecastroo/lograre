package com.lograre.app.data.repository

import com.lograre.app.data.local.dao.OpenAttemptDao
import com.lograre.app.data.local.entity.OpenAttemptEntity
import kotlinx.coroutines.flow.Flow

class OpenAttemptRepository(
    private val openAttemptDao: OpenAttemptDao
) {
    suspend fun recordAttemptAndCountLast24h(
        packageName: String,
        nowTrustedUtcMillis: Long
    ): Int {
        require(packageName.isNotBlank()) { "packageName must not be blank" }
        val windowStart = windowStartFor(nowTrustedUtcMillis)
        openAttemptDao.deleteOlderThan(windowStart)
        openAttemptDao.insert(
            OpenAttemptEntity(
                packageName = packageName,
                attemptTimestampUtcMillis = nowTrustedUtcMillis
            )
        )
        return openAttemptDao.countSince(packageName, windowStart)
    }

    suspend fun countAttemptsLast24h(
        packageName: String,
        nowTrustedUtcMillis: Long
    ): Int {
        val windowStart = windowStartFor(nowTrustedUtcMillis)
        openAttemptDao.deleteOlderThan(windowStart)
        return openAttemptDao.countSince(packageName, windowStart)
    }

    suspend fun purgeOlderThan24h(nowTrustedUtcMillis: Long) {
        openAttemptDao.deleteOlderThan(windowStartFor(nowTrustedUtcMillis))
    }

    fun observeAllAttempts(): Flow<List<OpenAttemptEntity>> = openAttemptDao.observeAll()

    suspend fun clearForPackage(packageName: String) {
        openAttemptDao.deleteByPackageName(packageName)
    }

    companion object {
        const val ROLLING_WINDOW_MILLIS: Long = 24L * 60L * 60L * 1_000L

        fun windowStartFor(nowTrustedUtcMillis: Long): Long =
            nowTrustedUtcMillis - ROLLING_WINDOW_MILLIS

        fun countByPackageWithin24h(
            attempts: List<OpenAttemptEntity>,
            nowTrustedUtcMillis: Long
        ): Map<String, Int> {
            val windowStart = windowStartFor(nowTrustedUtcMillis)
            val counts = HashMap<String, Int>()
            attempts.forEach { attempt ->
                if (attempt.attemptTimestampUtcMillis >= windowStart) {
                    counts[attempt.packageName] = (counts[attempt.packageName] ?: 0) + 1
                }
            }
            return counts
        }
    }
}
