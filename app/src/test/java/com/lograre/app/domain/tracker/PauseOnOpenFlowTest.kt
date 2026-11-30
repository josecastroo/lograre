package com.lograre.app.domain.tracker

import com.lograre.app.data.local.dao.OpenAttemptDao
import com.lograre.app.data.local.entity.OpenAttemptEntity
import com.lograre.app.data.repository.AppLimitRepository
import com.lograre.app.data.repository.OpenAttemptRepository
import com.lograre.app.data.repository.TrustedClockStateRepository
import com.lograre.app.domain.clock.DailyResetCoordinator
import com.lograre.app.domain.clock.FakeDeviceClock
import com.lograre.app.domain.clock.FakeNtpTimeProvider
import com.lograre.app.domain.clock.InMemoryTrackedAppDao
import com.lograre.app.domain.clock.InMemoryTrustedClockDao
import com.lograre.app.domain.clock.TrustedClock
import com.lograre.app.domain.model.AppLimitMode
import com.lograre.app.domain.tracker.mode.ModeHandlerRegistry
import com.lograre.app.domain.tracker.mode.PauseOnExpiryModeHandler
import com.lograre.app.domain.tracker.mode.PauseOnOpenModeHandler
import com.lograre.app.domain.tracker.mode.PinModeHandler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class PauseOnOpenFlowTest {

    private class InMemoryOpenAttemptDao : OpenAttemptDao {
        private var nextId = 1L
        private val rows = MutableStateFlow<List<OpenAttemptEntity>>(emptyList())

        val storedRowCount: Int
            get() = rows.value.size

        override suspend fun insert(entity: OpenAttemptEntity): Long {
            val id = nextId++
            rows.value = rows.value + entity.copy(id = id)
            return id
        }

        override suspend fun countSince(packageName: String, windowStartUtcMillis: Long): Int =
            rows.value.count {
                it.packageName == packageName && it.attemptTimestampUtcMillis >= windowStartUtcMillis
            }

        override fun observeAll(): Flow<List<OpenAttemptEntity>> = rows

        override suspend fun deleteOlderThan(cutoffUtcMillis: Long) {
            rows.value = rows.value.filter { it.attemptTimestampUtcMillis >= cutoffUtcMillis }
        }

        override suspend fun deleteByPackageName(packageName: String) {
            rows.value = rows.value.filterNot { it.packageName == packageName }
        }
    }

    private val mexicoZone = ZoneId.of("America/Mexico_City")

    private fun utcMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, mexicoZone).toInstant().toEpochMilli()

    private class Harness(startUtcMillis: Long) {
        val deviceClock = FakeDeviceClock(
            elapsedMillis = 100_000L,
            systemUtcMillis = startUtcMillis,
            zoneId = ZoneId.of("America/Mexico_City")
        )
        val appRepo = AppLimitRepository(InMemoryTrackedAppDao())
        val attemptDao = InMemoryOpenAttemptDao()
        val openAttemptRepo = OpenAttemptRepository(attemptDao)
        val trustedClock = TrustedClock(
            deviceClock = deviceClock,
            stateRepository = TrustedClockStateRepository(InMemoryTrustedClockDao()),
            ntpTimeProvider = FakeNtpTimeProvider(null)
        )
        val dailyResetCoordinator = DailyResetCoordinator(trustedClock, appRepo)
        val tracker = ForegroundUsageTracker(
            deviceClock = deviceClock,
            appLimitRepository = appRepo,
            dailyResetCoordinator = dailyResetCoordinator,
            protectedPackagesProvider = { ProtectedPackages.STATIC_CRITICAL_PACKAGES + "com.example.launcher" },
            modeRegistry = ModeHandlerRegistry(
                listOf(
                    PinModeHandler(),
                    PauseOnExpiryModeHandler(),
                    PauseOnOpenModeHandler(openAttemptRepo)
                )
            )
        )
    }

    @Test
    fun `exiting from pause gives zero grace and counts a new attempt immediately on reopen`() = runTest {
        val start = utcMillis(2026, 11, 22, 12, 0)
        val h = Harness(start)
        val dayId = h.trustedClock.now().dayId
        val pkg = "com.instagram.android"

        h.appRepo.addOrUpdateApp(pkg, dailyLimitMinutes = 0, currentDayId = dayId, nowMillis = start, mode = AppLimitMode.PAUSE_ON_OPEN)

        assertEquals(TrackerAction.PauseOnOpenRequired(pkg, 1), h.tracker.onForegroundPackageChanged(pkg))
        // Duplicate burst while overlay is launching does not double-count
        h.deviceClock.advanceRealTime(100L)
        assertEquals(TrackerAction.None, h.tracker.onForegroundPackageChanged(pkg))
        assertEquals(1, h.attemptDao.storedRowCount)

        // User exits from pause screen -> no grace period
        h.tracker.onPauseOnOpenExited(pkg)
        h.tracker.onForegroundPackageChanged("com.example.launcher")

        // Reopens 1 second later -> immediate pause and attempt #2
        h.deviceClock.advanceRealTime(1_000L)
        assertEquals(TrackerAction.PauseOnOpenRequired(pkg, 2), h.tracker.onForegroundPackageChanged(pkg))
        assertEquals(0L, h.appRepo.getApp(pkg)!!.usedMillisToday)
    }

    @Test
    fun `ten second grace period skips pause on quick return and triggers pause at 10s or later`() = runTest {
        val start = utcMillis(2026, 11, 22, 12, 0)
        val h = Harness(start)
        val dayId = h.trustedClock.now().dayId
        val pkg = "com.instagram.android"

        h.appRepo.addOrUpdateApp(pkg, dailyLimitMinutes = 0, currentDayId = dayId, nowMillis = start, mode = AppLimitMode.PAUSE_ON_OPEN)

        // First open -> pause #1 -> user waits and taps Continuar
        assertEquals(TrackerAction.PauseOnOpenRequired(pkg, 1), h.tracker.onForegroundPackageChanged(pkg))
        h.deviceClock.advanceRealTime(15_000L)
        h.tracker.onPauseOnOpenContinued(pkg)

        // Returns to app right after Continuar -> active session, no pause, no usage counted
        h.deviceClock.advanceRealTime(100L)
        assertEquals(TrackerAction.None, h.tracker.onForegroundPackageChanged(pkg))
        assertTrue(h.tracker.hasActiveSession())

        // Stays inside app for 2 minutes -> still no usage counted
        h.deviceClock.advanceRealTime(120_000L)
        assertEquals(TrackerAction.None, h.tracker.tick())
        assertEquals(0L, h.appRepo.getApp(pkg)!!.usedMillisToday)

        // Leaves to launcher and returns in 9.999 s (< 10 s) -> within grace, no pause!
        h.tracker.onForegroundPackageChanged("com.example.launcher")
        h.deviceClock.advanceRealTime(PauseOnOpenModeHandler.REOPEN_GRACE_MILLIS - 1L)
        assertEquals(TrackerAction.None, h.tracker.onForegroundPackageChanged(pkg))
        assertEquals(1, h.attemptDao.storedRowCount)

        // Turns screen off and returns in 5 s (< 10 s) -> within grace, no pause!
        h.tracker.onScreenOff()
        h.deviceClock.advanceRealTime(5_000L)
        assertEquals(TrackerAction.None, h.tracker.onForegroundPackageChanged(pkg))
        assertEquals(1, h.attemptDao.storedRowCount)

        // Leaves to launcher and returns after exactly 10 s -> grace expired, pause #2!
        h.tracker.onForegroundPackageChanged("com.example.launcher")
        h.deviceClock.advanceRealTime(PauseOnOpenModeHandler.REOPEN_GRACE_MILLIS)
        assertEquals(TrackerAction.PauseOnOpenRequired(pkg, 2), h.tracker.onForegroundPackageChanged(pkg))
        assertFalse(h.tracker.hasActiveSession())
    }

    @Test
    fun `rolling 24h window spans midnight, isolates apps, and purges attempts older than 24h`() = runTest {
        val start = utcMillis(2026, 11, 22, 23, 30)
        val h = Harness(start)
        val dayId = h.trustedClock.now().dayId
        val instagram = "com.instagram.android"
        val tiktok = "com.zhiliaoapp.musically"

        h.appRepo.addOrUpdateApp(instagram, 0, dayId, start, mode = AppLimitMode.PAUSE_ON_OPEN)
        h.appRepo.addOrUpdateApp(tiktok, 0, dayId, start, mode = AppLimitMode.PAUSE_ON_OPEN)

        // 23:30 -> attempt #1 on Instagram, attempt #1 on TikTok
        assertEquals(TrackerAction.PauseOnOpenRequired(instagram, 1), h.tracker.onForegroundPackageChanged(instagram))
        h.tracker.onPauseOnOpenExited(instagram)
        assertEquals(TrackerAction.PauseOnOpenRequired(tiktok, 1), h.tracker.onForegroundPackageChanged(tiktok))
        h.tracker.onPauseOnOpenExited(tiktok)

        // Cross midnight to 00:30 (+1 hour) -> Instagram count is still rolling (attempt #2, NOT reset!)
        h.deviceClock.advanceRealTime(60 * 60_000L)
        assertEquals(TrackerAction.PauseOnOpenRequired(instagram, 2), h.tracker.onForegroundPackageChanged(instagram))
        h.tracker.onPauseOnOpenExited(instagram)

        // Advance 23 hours + 1 minute (total 24h 1m since 23:30; 23h 1m since 00:30):
        // 23:30 attempts for Instagram and TikTok are purged, 00:30 Instagram attempt remains!
        h.deviceClock.advanceRealTime(23 * 60 * 60_000L + 60_000L)
        assertEquals(TrackerAction.PauseOnOpenRequired(instagram, 2), h.tracker.onForegroundPackageChanged(instagram))
        h.tracker.onPauseOnOpenExited(instagram)
        // Purged both 23:30 rows, leaving only 00:30 + current Instagram row
        assertEquals(2, h.attemptDao.storedRowCount)
    }

    @Test
    fun `manipulating phone wall clock forward or backward does not erase 24h attempt history`() = runTest {
        val start = utcMillis(2026, 11, 22, 14, 0)
        val h = Harness(start)
        val dayId = h.trustedClock.now().dayId
        val pkg = "com.instagram.android"

        h.appRepo.addOrUpdateApp(pkg, 0, dayId, start, mode = AppLimitMode.PAUSE_ON_OPEN)

        // Attempt #1 and #2
        assertEquals(TrackerAction.PauseOnOpenRequired(pkg, 1), h.tracker.onForegroundPackageChanged(pkg))
        h.tracker.onPauseOnOpenExited(pkg)
        h.deviceClock.advanceRealTime(60_000L)
        assertEquals(TrackerAction.PauseOnOpenRequired(pkg, 2), h.tracker.onForegroundPackageChanged(pkg))
        h.tracker.onPauseOnOpenExited(pkg)

        // User tampers with system clock: jumps forward 3 days while only 1 real minute passes
        h.deviceClock.advanceRealTime(60_000L)
        h.deviceClock.systemUtcMillis += 3L * 24L * 60L * 60_000L

        assertEquals(TrackerAction.PauseOnOpenRequired(pkg, 3), h.tracker.onForegroundPackageChanged(pkg))
        h.tracker.onPauseOnOpenExited(pkg)

        // User tampers with system clock backward 5 days while 1 real minute passes
        h.deviceClock.advanceRealTime(60_000L)
        h.deviceClock.systemUtcMillis -= 5L * 24L * 60L * 60_000L

        assertEquals(TrackerAction.PauseOnOpenRequired(pkg, 4), h.tracker.onForegroundPackageChanged(pkg))
        assertEquals(4, h.attemptDao.storedRowCount)
    }
}
