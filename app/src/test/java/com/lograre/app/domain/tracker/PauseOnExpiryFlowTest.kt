package com.lograre.app.domain.tracker

import com.lograre.app.data.repository.AppLimitRepository
import com.lograre.app.data.repository.TrustedClockStateRepository
import com.lograre.app.domain.clock.DailyResetCoordinator
import com.lograre.app.domain.clock.FakeDeviceClock
import com.lograre.app.domain.clock.FakeNtpTimeProvider
import com.lograre.app.domain.clock.InMemoryTrackedAppDao
import com.lograre.app.domain.clock.InMemoryTrustedClockDao
import com.lograre.app.domain.clock.TrustedClock
import com.lograre.app.domain.model.AppLimitMode
import com.lograre.app.domain.model.AppLimitStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class PauseOnExpiryFlowTest {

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
            protectedPackagesProvider = { ProtectedPackages.STATIC_CRITICAL_PACKAGES + "com.example.launcher" }
        )
    }

    @Test
    fun `exhausting time triggers pause, adding time resumes, and exhausting again repeats pause`() = runTest {
        val start = utcMillis(2026, 11, 22, 16, 0)
        val h = Harness(start)
        val dayId = h.trustedClock.now().dayId
        val pkg = "com.instagram.android"

        h.appRepo.addOrUpdateApp(
            packageName = pkg,
            dailyLimitMinutes = 2,
            currentDayId = dayId,
            nowMillis = start,
            mode = AppLimitMode.PAUSE_ON_EXPIRY
        )

        assertEquals(TrackerAction.None, h.tracker.onForegroundPackageChanged(pkg))
        assertTrue(h.tracker.hasActiveSession())

        // Exhaust initial 2 minutes -> PauseOnExpiryRequired (not PIN BlockRequired)
        h.deviceClock.advanceRealTime(2 * 60_000L)
        assertEquals(TrackerAction.PauseOnExpiryRequired(pkg), h.tracker.tick())
        assertFalse(h.tracker.hasActiveSession())

        // Re-opening without adding time triggers pause again immediately
        assertEquals(TrackerAction.PauseOnExpiryRequired(pkg), h.tracker.onForegroundPackageChanged(pkg))

        // Add +5 extra minutes after pause finishes
        h.appRepo.addExtraMinutes(pkg, extraMinutes = 5, dayId = dayId)
        assertEquals(TrackerAction.None, h.tracker.onForegroundPackageChanged(pkg))
        assertTrue(h.tracker.hasActiveSession())

        // Use 4 minutes -> still active
        h.deviceClock.advanceRealTime(4 * 60_000L)
        assertEquals(TrackerAction.None, h.tracker.tick())

        // Use last 1 minute -> pause repeats
        h.deviceClock.advanceRealTime(60_000L)
        assertEquals(TrackerAction.PauseOnExpiryRequired(pkg), h.tracker.tick())
        assertFalse(h.tracker.hasActiveSession())
    }

    @Test
    fun `limit of zero minutes triggers pause immediately on first open`() = runTest {
        val start = utcMillis(2026, 11, 22, 16, 0)
        val h = Harness(start)
        val dayId = h.trustedClock.now().dayId
        val pkg = "com.zhiliaoapp.musically"

        h.appRepo.addOrUpdateApp(
            packageName = pkg,
            dailyLimitMinutes = 0,
            currentDayId = dayId,
            nowMillis = start,
            mode = AppLimitMode.PAUSE_ON_EXPIRY
        )

        assertEquals(TrackerAction.PauseOnExpiryRequired(pkg), h.tracker.onForegroundPackageChanged(pkg))
        assertFalse(h.tracker.hasActiveSession())

        // Granting +5 min allows usage until those 5 min run out
        h.appRepo.addExtraMinutes(pkg, extraMinutes = 5, dayId = dayId)
        assertEquals(TrackerAction.None, h.tracker.onForegroundPackageChanged(pkg))
        h.deviceClock.advanceRealTime(5 * 60_000L)
        assertEquals(TrackerAction.PauseOnExpiryRequired(pkg), h.tracker.tick())
    }

    @Test
    fun `midnight reset clears usage and extra time in PAUSE_ON_EXPIRY mode`() = runTest {
        val start = utcMillis(2026, 11, 22, 23, 58)
        val h = Harness(start)
        val day1 = h.trustedClock.now().dayId
        val pkg = "com.google.android.youtube"

        h.appRepo.addOrUpdateApp(
            packageName = pkg,
            dailyLimitMinutes = 10,
            currentDayId = day1,
            nowMillis = start,
            mode = AppLimitMode.PAUSE_ON_EXPIRY
        )
        h.appRepo.addUsageMillis(pkg, 10 * 60_000L, day1)
        h.appRepo.addExtraMinutes(pkg, 5, day1)
        h.appRepo.addUsageMillis(pkg, 5 * 60_000L, day1)

        // Exhausted before midnight -> pause required
        assertEquals(TrackerAction.PauseOnExpiryRequired(pkg), h.tracker.onForegroundPackageChanged(pkg))

        // Cross midnight to 00:01 next day -> fresh daily allowance, extra time cleared
        h.deviceClock.advanceRealTime(3 * 60_000L)
        assertEquals(TrackerAction.None, h.tracker.onForegroundPackageChanged(pkg))
        val afterMidnight = h.appRepo.getApp(pkg)!!
        assertEquals(0L, afterMidnight.usedMillisToday)
        assertEquals(0L, afterMidnight.extraMillisToday)
        assertEquals(day1 + 1, afterMidnight.lastUpdatedDayId)
        assertEquals(AppLimitStatus.ACTIVE, afterMidnight.status)
    }

    @Test
    fun `five minute warning respects limit threshold and ignoredToday does not bypass pause mode`() = runTest {
        val start = utcMillis(2026, 11, 22, 16, 0)
        val h = Harness(start)
        val dayId = h.trustedClock.now().dayId
        val pkg = "com.instagram.android"

        h.appRepo.addOrUpdateApp(
            packageName = pkg,
            dailyLimitMinutes = 10,
            currentDayId = dayId,
            nowMillis = start,
            mode = AppLimitMode.PAUSE_ON_EXPIRY
        )
        h.appRepo.ignoreForToday(pkg, dayId)
        assertEquals(AppLimitStatus.ACTIVE, h.appRepo.getApp(pkg)!!.status)

        assertEquals(TrackerAction.None, h.tracker.onForegroundPackageChanged(pkg))
        h.deviceClock.advanceRealTime(5 * 60_000L)
        val warning = h.tracker.tick()
        assertTrue(warning is TrackerAction.FiveMinuteWarning)

        h.deviceClock.advanceRealTime(5 * 60_000L)
        assertEquals(TrackerAction.PauseOnExpiryRequired(pkg), h.tracker.tick())
    }
}
