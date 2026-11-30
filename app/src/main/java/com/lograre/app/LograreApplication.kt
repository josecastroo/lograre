package com.lograre.app

import android.app.Application
import com.lograre.app.data.apps.AndroidInstalledAppsProvider
import com.lograre.app.data.apps.InstalledAppsProvider
import com.lograre.app.data.local.LograreDatabase
import com.lograre.app.data.network.SntpClient
import com.lograre.app.data.preferences.PausePreferenceRepository
import com.lograre.app.data.preferences.SharedPrefsPauseStorage
import com.lograre.app.data.repository.AppLimitRepository
import com.lograre.app.data.repository.OpenAttemptRepository
import com.lograre.app.data.repository.TrustedClockStateRepository
import com.lograre.app.data.security.KeystorePinStorage
import com.lograre.app.data.security.PinRepository
import com.lograre.app.domain.boot.BootRestoreHandler
import com.lograre.app.domain.clock.AndroidDeviceClock
import com.lograre.app.domain.clock.DailyResetCoordinator
import com.lograre.app.domain.clock.DeviceClock
import com.lograre.app.domain.clock.NtpTimeProvider
import com.lograre.app.domain.clock.TrustedClock
import com.lograre.app.domain.tracker.AppBlockLauncher
import com.lograre.app.domain.tracker.FiveMinuteWarningNotifier
import com.lograre.app.domain.tracker.ForegroundUsageTracker
import com.lograre.app.domain.tracker.SystemPackageProvider
import com.lograre.app.domain.tracker.mode.ModeHandlerRegistry
import com.lograre.app.domain.tracker.mode.PauseOnExpiryModeHandler
import com.lograre.app.domain.tracker.mode.PauseOnOpenModeHandler
import com.lograre.app.domain.tracker.mode.PinModeHandler
import com.lograre.app.notification.AndroidFiveMinuteWarningNotifier
import com.lograre.app.service.AndroidSystemPackageProvider
import com.lograre.app.ui.lock.ActivityAppBlockLauncher
import com.lograre.app.ui.theme.SharedPrefsThemeStorage
import com.lograre.app.ui.theme.ThemePreferenceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LograreContainer(application: Application) {
    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: LograreDatabase = LograreDatabase.create(application)
    val appLimitRepository: AppLimitRepository = AppLimitRepository(database.trackedAppDao())
    val openAttemptRepository: OpenAttemptRepository = OpenAttemptRepository(database.openAttemptDao())
    val trustedClockStateRepository: TrustedClockStateRepository =
        TrustedClockStateRepository(database.trustedClockDao())
    val pinRepository: PinRepository = PinRepository(KeystorePinStorage(application))

    val deviceClock: DeviceClock = AndroidDeviceClock(application)
    val ntpTimeProvider: NtpTimeProvider = SntpClient()
    val trustedClock: TrustedClock = TrustedClock(
        deviceClock = deviceClock,
        stateRepository = trustedClockStateRepository,
        ntpTimeProvider = ntpTimeProvider
    )
    val dailyResetCoordinator: DailyResetCoordinator = DailyResetCoordinator(
        trustedClock = trustedClock,
        appLimitRepository = appLimitRepository
    )

    val systemPackageProvider: SystemPackageProvider = AndroidSystemPackageProvider(application)
    val installedAppsProvider: InstalledAppsProvider = AndroidInstalledAppsProvider(
        context = application,
        systemPackageProvider = systemPackageProvider
    )
    val foregroundUsageTracker: ForegroundUsageTracker = ForegroundUsageTracker(
        deviceClock = deviceClock,
        appLimitRepository = appLimitRepository,
        dailyResetCoordinator = dailyResetCoordinator,
        protectedPackagesProvider = { systemPackageProvider.getProtectedPackages() },
        modeRegistry = ModeHandlerRegistry(
            listOf(
                PinModeHandler(),
                PauseOnExpiryModeHandler(),
                PauseOnOpenModeHandler(openAttemptRepository)
            )
        )
    )

    val bootRestoreHandler: BootRestoreHandler = BootRestoreHandler(
        dailyResetCoordinator = dailyResetCoordinator,
        foregroundUsageTracker = foregroundUsageTracker
    )

    val appBlockLauncher: AppBlockLauncher = ActivityAppBlockLauncher(application)

    val themePreferenceRepository: ThemePreferenceRepository =
        ThemePreferenceRepository(SharedPrefsThemeStorage(application))

    val pausePreferenceRepository: PausePreferenceRepository =
        PausePreferenceRepository(SharedPrefsPauseStorage(application))

    private val androidWarningNotifier = AndroidFiveMinuteWarningNotifier(application)
    val warningNotifier: FiveMinuteWarningNotifier = androidWarningNotifier

    fun initialize() {
        androidWarningNotifier.ensureNotificationChannel()
    }
}

class LograreApplication : Application() {
    lateinit var container: LograreContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = LograreContainer(this)
        container.initialize()
        container.applicationScope.launch {
            container.dailyResetCoordinator.checkAndPerformDailyReset(attemptNtpSync = true)
        }
    }
}
