package com.lograre.app.ui.main

import com.lograre.app.data.apps.InstalledAppInfo
import com.lograre.app.data.apps.InstalledAppsProvider
import com.lograre.app.data.repository.AppLimitRepository
import com.lograre.app.data.repository.TrustedClockStateRepository
import com.lograre.app.data.security.PinHasher
import com.lograre.app.data.security.PinRepository
import com.lograre.app.data.security.PinStorage
import com.lograre.app.domain.clock.DailyResetCoordinator
import com.lograre.app.domain.clock.FakeDeviceClock
import com.lograre.app.domain.clock.FakeNtpTimeProvider
import com.lograre.app.domain.clock.InMemoryTrackedAppDao
import com.lograre.app.domain.clock.InMemoryTrustedClockDao
import com.lograre.app.domain.clock.TrustedClock
import com.lograre.app.domain.model.AppLimitMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MainScreenControllerTest {

    private class InMemoryPinStorage : PinStorage {
        private var record: String? = null
        override fun readRecord(): String? = record
        override fun writeRecord(serializedRecord: String) {
            record = serializedRecord
        }
        override fun clear() {
            record = null
        }
    }

    private class FakeInstalledAppsProvider(
        private val apps: List<InstalledAppInfo>
    ) : InstalledAppsProvider {
        override suspend fun getLaunchableApps(): List<InstalledAppInfo> = apps
    }

    private class Harness(
        initialPin: String? = null,
        installedApps: List<InstalledAppInfo> = listOf(
            InstalledAppInfo("com.instagram.android", "Instagram"),
            InstalledAppInfo("com.zhiliaoapp.musically", "TikTok"),
            InstalledAppInfo("com.google.android.youtube", "YouTube")
        )
    ) {
        val startUtc: Long = ZonedDateTime.of(
            2026, 11, 22, 18, 0, 0, 0, ZoneId.of("America/Mexico_City")
        ).toInstant().toEpochMilli()

        val deviceClock = FakeDeviceClock(
            elapsedMillis = 100_000L,
            systemUtcMillis = startUtc,
            zoneId = ZoneId.of("America/Mexico_City")
        )
        val appRepo = AppLimitRepository(InMemoryTrackedAppDao())
        val trustedClock = TrustedClock(
            deviceClock = deviceClock,
            stateRepository = TrustedClockStateRepository(InMemoryTrustedClockDao()),
            ntpTimeProvider = FakeNtpTimeProvider(null)
        )
        val dailyResetCoordinator = DailyResetCoordinator(trustedClock, appRepo)
        val pinRepo = PinRepository(
            storage = InMemoryPinStorage(),
            hasher = PinHasher(iterations = 2_000)
        ).also { repo ->
            if (initialPin != null) {
                repo.setupPin(initialPin, initialPin)
            }
        }
        val controller = MainScreenController(
            pinRepository = pinRepo,
            appLimitRepository = appRepo,
            dailyResetCoordinator = dailyResetCoordinator,
            installedAppsProvider = FakeInstalledAppsProvider(installedApps)
        )

        fun typePin(digits: String) {
            digits.forEach { controller.onPinDigitPressed(it) }
        }
    }

    @Test
    fun `first run starts at HOME without PIN and hides change PIN action until PIN exists`() {
        val h = Harness(initialPin = null)
        assertEquals(MainDestination.HOME, h.controller.uiState.value.destination)
        assertFalse(h.controller.uiState.value.isPinConfigured)
        assertEquals(
            listOf(AppLimitMode.PAUSE_ON_OPEN, AppLimitMode.PAUSE_ON_EXPIRY, AppLimitMode.PIN),
            h.controller.uiState.value.availableModes
        )

        h.controller.openChangePin()
        assertEquals(MainDestination.HOME, h.controller.uiState.value.destination)
    }

    @Test
    fun `adding first PIN app triggers deferred PIN setup and saves app upon completion`() = runTest {
        val h = Harness(initialPin = null)
        val instagram = InstalledAppInfo("com.instagram.android", "Instagram")

        h.controller.openAppPicker()
        h.controller.openModeSelectorForNewApp(instagram)
        assertEquals(MainDestination.MODE_SELECTOR, h.controller.uiState.value.destination)
        assertNull(h.controller.uiState.value.modeSelector?.selectedMode)
        assertFalse(h.controller.confirmSelectedMode())

        h.controller.selectModeOption(AppLimitMode.PIN)
        assertTrue(h.controller.confirmSelectedMode())

        val editor = h.controller.uiState.value.limitEditor!!
        assertNull(editor.resolvedMinutes)
        assertFalse(editor.canConfirm)

        h.controller.selectLimitPreset(30)
        assertEquals(30, h.controller.uiState.value.limitEditor!!.resolvedMinutes)
        assertTrue(h.controller.confirmLimitEditor())

        // Redirected to deferred PIN setup
        assertEquals(MainDestination.INITIAL_PIN_SETUP, h.controller.uiState.value.destination)
        assertNull(h.appRepo.getApp(instagram.packageName))

        // Reject short PIN
        h.typePin("123")
        assertFalse(h.controller.submitInitialPinStep())
        assertNotNull(h.controller.uiState.value.pinError)

        // Complete valid 6-digit PIN setup
        h.controller.onPinClearPressed()
        h.typePin("847291")
        assertTrue(h.controller.submitInitialPinStep())
        assertEquals(PinSetupStep.CONFIRM_NEW_PIN, h.controller.uiState.value.pinSetupStep)

        // Reject mismatch
        h.typePin("847290")
        assertFalse(h.controller.submitInitialPinStep())
        assertFalse(h.pinRepo.isPinConfigured())

        // Confirm matching PIN -> saves both PIN and pending app
        h.typePin("847291")
        assertTrue(h.controller.submitInitialPinStep())
        assertEquals(MainDestination.HOME, h.controller.uiState.value.destination)
        assertTrue(h.controller.uiState.value.isPinConfigured)
        assertTrue(h.pinRepo.verifyPin("847291"))

        val saved = h.appRepo.getApp(instagram.packageName)!!
        assertEquals(30, saved.dailyLimitMinutes)
        assertEquals(AppLimitMode.PIN, saved.mode)
    }

    @Test
    fun `limit editor rejects empty custom input and allows explicit zero`() = runTest {
        val h = Harness(initialPin = "2468")
        val instagram = InstalledAppInfo("com.instagram.android", "Instagram")

        h.controller.openAppPicker()
        h.controller.openModeSelectorForNewApp(instagram)
        h.controller.selectModeOption(AppLimitMode.PIN)
        assertTrue(h.controller.confirmSelectedMode())

        // No preset selected initially -> cannot confirm
        assertFalse(h.controller.uiState.value.limitEditor!!.canConfirm)
        assertFalse(h.controller.confirmLimitEditor())

        // Custom selected with empty input -> still cannot confirm (empty is NOT 0)
        h.controller.selectCustomLimitOption()
        assertFalse(h.controller.uiState.value.limitEditor!!.canConfirm)
        assertFalse(h.controller.confirmLimitEditor())

        // Explicit "0" is valid and blocks immediately
        h.controller.onLimitMinutesInputChanged("0")
        assertTrue(h.controller.uiState.value.limitEditor!!.canConfirm)
        assertEquals(0, h.controller.uiState.value.limitEditor!!.resolvedMinutes)
        assertTrue(h.controller.confirmLimitEditor())

        assertNull(h.controller.uiState.value.pendingProtectedAction)
        val saved = h.appRepo.getApp(instagram.packageName)!!
        assertEquals(0, saved.dailyLimitMinutes)
        assertTrue(saved.isBlocked)
        assertEquals(MainDestination.HOME, h.controller.uiState.value.destination)
    }

    @Test
    fun `decreasing PIN app limit is free while increasing limit and removing app require PIN`() = runTest {
        val h = Harness(initialPin = "5555")
        val dayId = h.trustedClock.now().dayId
        val youtube = "com.google.android.youtube"
        h.appRepo.addOrUpdateApp(youtube, dailyLimitMinutes = 30, currentDayId = dayId, nowMillis = h.startUtc)
        h.appRepo.addUsageMillis(youtube, 5 * 60_000L, dayId)

        // Decreasing limit (30 -> 15) saves directly WITHOUT PIN
        val initialApp = h.appRepo.getApp(youtube)!!
        h.controller.openEditAppLimitDialog(initialApp)
        h.controller.selectLimitPreset(15)
        assertFalse(h.controller.uiState.value.limitEditor!!.requiresPinOnConfirm)
        assertTrue(h.controller.confirmLimitEditor())
        assertNull(h.controller.uiState.value.pendingProtectedAction)

        val tightened = h.appRepo.getApp(youtube)!!
        assertEquals(15, tightened.dailyLimitMinutes)
        assertEquals(5 * 60_000L, tightened.usedMillisToday)

        // Increasing limit (15 -> 45) REQUIRES PIN
        h.controller.openEditAppLimitDialog(tightened)
        h.controller.selectLimitPreset(45)
        assertTrue(h.controller.uiState.value.limitEditor!!.requiresPinOnConfirm)
        assertTrue(h.controller.confirmLimitEditor())
        assertTrue(h.controller.uiState.value.pendingProtectedAction is PendingProtectedAction.UpdateApp)

        h.typePin("5555")
        assertTrue(h.controller.submitProtectedActionPin())
        val loosened = h.appRepo.getApp(youtube)!!
        assertEquals(45, loosened.dailyLimitMinutes)
        assertEquals(5 * 60_000L, loosened.usedMillisToday)

        // Removing PIN app REQUIRES PIN
        assertFalse(h.controller.requestRemoveApp(loosened))
        h.typePin("1111")
        assertFalse(h.controller.submitProtectedActionPin())
        assertNotNull(h.appRepo.getApp(youtube))

        h.typePin("5555")
        assertTrue(h.controller.submitProtectedActionPin())
        assertNull(h.appRepo.getApp(youtube))
    }

    @Test
    fun `change PIN flow verifies current PIN and updates to new PIN`() {
        val h = Harness(initialPin = "1234")
        assertTrue(h.controller.uiState.value.isPinConfigured)

        h.controller.openChangePin()
        assertEquals(MainDestination.CHANGE_PIN, h.controller.uiState.value.destination)
        assertEquals(ChangePinStep.VERIFY_CURRENT_PIN, h.controller.uiState.value.changePinStep)

        h.typePin("9999")
        assertFalse(h.controller.submitChangePinStep())
        assertEquals(ChangePinStep.VERIFY_CURRENT_PIN, h.controller.uiState.value.changePinStep)

        h.typePin("1234")
        assertTrue(h.controller.submitChangePinStep())
        assertEquals(ChangePinStep.ENTER_NEW_PIN, h.controller.uiState.value.changePinStep)

        h.typePin("87654321")
        assertTrue(h.controller.submitChangePinStep())
        assertEquals(ChangePinStep.CONFIRM_NEW_PIN, h.controller.uiState.value.changePinStep)

        h.typePin("87654321")
        assertTrue(h.controller.submitChangePinStep())
        assertEquals(MainDestination.HOME, h.controller.uiState.value.destination)
        assertFalse(h.pinRepo.verifyPin("1234"))
        assertTrue(h.pinRepo.verifyPin("87654321"))
    }

    @Test
    fun `app picker excludes already tracked apps and filters by search query`() = runTest {
        val h = Harness(initialPin = "1234")
        val dayId = h.trustedClock.now().dayId
        h.appRepo.addOrUpdateApp("com.instagram.android", 10, dayId, h.startUtc)
        h.controller.updateTrackedApps(h.appRepo.getAllApps())

        h.controller.openAppPicker()
        assertEquals(2, h.controller.uiState.value.availableAppsForPicker.size)

        h.controller.onAppSearchQueryChanged("you")
        val filtered = h.controller.uiState.value.availableAppsForPicker
        assertEquals(1, filtered.size)
        assertEquals("com.google.android.youtube", filtered.first().packageName)
    }

    @Test
    fun `DurationFormatter formats zero, seconds, minutes and hours cleanly`() {
        assertEquals("0 min", DurationFormatter.formatMinutes(0))
        assertEquals("15 min", DurationFormatter.formatMinutes(15))
        assertEquals("1h", DurationFormatter.formatMinutes(60))
        assertEquals("1h 30m", DurationFormatter.formatMinutes(90))
        assertEquals("45s", DurationFormatter.formatMillis(45_000L))
        assertEquals("2 min", DurationFormatter.formatMillis(120_000L))
        assertEquals("2m 5s", DurationFormatter.formatMillis(125_000L))
    }

    @Test
    fun `PAUSE_ON_EXPIRY app can be added, edited up or down, and removed without PIN`() = runTest {
        val h = Harness(initialPin = null)
        val instagram = InstalledAppInfo("com.instagram.android", "Instagram")

        h.controller.openAppPicker()
        h.controller.openModeSelectorForNewApp(instagram)
        h.controller.selectModeOption(AppLimitMode.PAUSE_ON_EXPIRY)
        assertTrue(h.controller.confirmSelectedMode())

        h.controller.selectLimitPreset(15)
        assertTrue(h.controller.confirmLimitEditor())
        assertEquals(MainDestination.HOME, h.controller.uiState.value.destination)
        assertFalse(h.pinRepo.isPinConfigured())

        val saved = h.appRepo.getApp(instagram.packageName)!!
        assertEquals(AppLimitMode.PAUSE_ON_EXPIRY, saved.mode)
        assertEquals(15, saved.dailyLimitMinutes)

        // Increasing limit in pause mode does not ask for PIN
        h.controller.openEditAppLimitDialog(saved)
        h.controller.selectLimitPreset(60)
        assertFalse(h.controller.uiState.value.limitEditor!!.requiresPinOnConfirm)
        assertTrue(h.controller.confirmLimitEditor())
        assertNull(h.controller.uiState.value.pendingProtectedAction)
        assertEquals(60, h.appRepo.getApp(instagram.packageName)!!.dailyLimitMinutes)

        // Removing pause app does not ask for PIN
        val updated = h.appRepo.getApp(instagram.packageName)!!
        assertTrue(h.controller.requestRemoveApp(updated))
        assertNull(h.appRepo.getApp(instagram.packageName))
    }

    @Test
    fun `switching from PIN to PAUSE_ON_EXPIRY requires PIN and keeps daily limit while reverse is free`() = runTest {
        val h = Harness(initialPin = "2468")
        val dayId = h.trustedClock.now().dayId
        val pkg = "com.google.android.youtube"
        h.appRepo.addOrUpdateApp(pkg, dailyLimitMinutes = 30, currentDayId = dayId, nowMillis = h.startUtc, mode = AppLimitMode.PIN)

        val pinApp = h.appRepo.getApp(pkg)!!
        h.controller.openModeSelectorForExistingApp(pinApp)
        h.controller.selectModeOption(AppLimitMode.PAUSE_ON_EXPIRY)
        assertTrue(h.controller.confirmSelectedMode())
        assertTrue(h.controller.uiState.value.pendingProtectedAction is PendingProtectedAction.UpdateApp)

        h.typePin("2468")
        assertTrue(h.controller.submitProtectedActionPin())
        val switchedToPause = h.appRepo.getApp(pkg)!!
        assertEquals(AppLimitMode.PAUSE_ON_EXPIRY, switchedToPause.mode)
        assertEquals(30, switchedToPause.dailyLimitMinutes)

        // Switching back PAUSE_ON_EXPIRY -> PIN is free and keeps limit
        h.controller.openModeSelectorForExistingApp(switchedToPause)
        h.controller.selectModeOption(AppLimitMode.PIN)
        assertTrue(h.controller.confirmSelectedMode())
        assertNull(h.controller.uiState.value.pendingProtectedAction)
        val backToPin = h.appRepo.getApp(pkg)!!
        assertEquals(AppLimitMode.PIN, backToPin.mode)
        assertEquals(30, backToPin.dailyLimitMinutes)
    }

    @Test
    fun `settings navigation returns to SETTINGS from subscreens opened inside Settings`() {
        val h = Harness(initialPin = "1234")
        h.controller.openSettings()
        assertEquals(MainDestination.SETTINGS, h.controller.uiState.value.destination)

        h.controller.openPermissionsGuide(fromSettings = true)
        assertEquals(MainDestination.PERMISSIONS_GUIDE, h.controller.uiState.value.destination)
        h.controller.navigateBackFromSettingsSubScreen()
        assertEquals(MainDestination.SETTINGS, h.controller.uiState.value.destination)

        h.controller.openChangePin(fromSettings = true)
        assertEquals(MainDestination.CHANGE_PIN, h.controller.uiState.value.destination)
        h.controller.navigateBackFromSettingsSubScreen()
        assertEquals(MainDestination.SETTINGS, h.controller.uiState.value.destination)

        h.controller.navigateHome()
        assertEquals(MainDestination.HOME, h.controller.uiState.value.destination)
    }

    @Test
    fun `PAUSE_ON_OPEN skips limit dialog on add, prompts for limit when switching to expiry, and PIN to PAUSE_ON_OPEN requires PIN`() = runTest {
        val h = Harness(initialPin = null)
        val tiktok = InstalledAppInfo("com.zhiliaoapp.musically", "TikTok")

        h.controller.openAppPicker()
        h.controller.openModeSelectorForNewApp(tiktok)
        h.controller.selectModeOption(AppLimitMode.PAUSE_ON_OPEN)
        assertTrue(h.controller.confirmSelectedMode())

        // No limit dialog, no PIN required
        assertNull(h.controller.uiState.value.limitEditor)
        assertEquals(MainDestination.HOME, h.controller.uiState.value.destination)
        assertFalse(h.pinRepo.isPinConfigured())
        val saved = h.appRepo.getApp(tiktok.packageName)!!
        assertEquals(AppLimitMode.PAUSE_ON_OPEN, saved.mode)

        // Switching PAUSE_ON_OPEN -> PAUSE_ON_EXPIRY asks for a daily limit
        h.controller.openModeSelectorForExistingApp(saved)
        h.controller.selectModeOption(AppLimitMode.PAUSE_ON_EXPIRY)
        assertTrue(h.controller.confirmSelectedMode())
        assertNotNull(h.controller.uiState.value.limitEditor)
        h.controller.selectLimitPreset(30)
        assertTrue(h.controller.confirmLimitEditor())
        assertEquals(AppLimitMode.PAUSE_ON_EXPIRY, h.appRepo.getApp(tiktok.packageName)!!.mode)
        assertEquals(30, h.appRepo.getApp(tiktok.packageName)!!.dailyLimitMinutes)

        // PIN -> PAUSE_ON_OPEN requires PIN
        val hPin = Harness(initialPin = "7777")
        val dayId = hPin.trustedClock.now().dayId
        hPin.appRepo.addOrUpdateApp(tiktok.packageName, 20, dayId, hPin.startUtc, mode = AppLimitMode.PIN)
        val pinApp = hPin.appRepo.getApp(tiktok.packageName)!!

        hPin.controller.openModeSelectorForExistingApp(pinApp)
        hPin.controller.selectModeOption(AppLimitMode.PAUSE_ON_OPEN)
        assertTrue(hPin.controller.confirmSelectedMode())
        assertTrue(hPin.controller.uiState.value.pendingProtectedAction is PendingProtectedAction.UpdateApp)

        hPin.typePin("7777")
        assertTrue(hPin.controller.submitProtectedActionPin())
        assertEquals(AppLimitMode.PAUSE_ON_OPEN, hPin.appRepo.getApp(tiktok.packageName)!!.mode)
    }

    @Test
    fun `cancelling PIN confirmation while changing mode returns cleanly to ModeSelectorScreen`() = runTest {
        val h = Harness(initialPin = "2468")
        val dayId = h.trustedClock.now().dayId
        val pkg = "com.instagram.android"
        h.appRepo.addOrUpdateApp(pkg, 20, dayId, h.startUtc, mode = AppLimitMode.PIN)
        val pinApp = h.appRepo.getApp(pkg)!!

        h.controller.openModeSelectorForExistingApp(pinApp)
        h.controller.selectModeOption(AppLimitMode.PAUSE_ON_OPEN)
        assertTrue(h.controller.confirmSelectedMode())
        assertNotNull(h.controller.uiState.value.pendingProtectedAction)

        h.controller.cancelProtectedAction()
        val afterCancel = h.controller.uiState.value
        assertNull(afterCancel.pendingProtectedAction)
        assertEquals(MainDestination.MODE_SELECTOR, afterCancel.destination)
        assertNotNull(afterCancel.modeSelector)
        assertEquals(AppLimitMode.PIN, h.appRepo.getApp(pkg)!!.mode)
    }
}
