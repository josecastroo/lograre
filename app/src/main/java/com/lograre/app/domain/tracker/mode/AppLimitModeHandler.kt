package com.lograre.app.domain.tracker.mode

import com.lograre.app.data.repository.AppLimitRepository
import com.lograre.app.data.repository.OpenAttemptRepository
import com.lograre.app.domain.model.AppLimitMode
import com.lograre.app.domain.model.TrackedApp
import com.lograre.app.domain.tracker.ForegroundUsageTracker
import com.lograre.app.domain.tracker.TrackerAction

data class ModeStepResult(
    val action: TrackerAction,
    val keepSessionActive: Boolean
)

interface AppLimitModeHandler {
    val mode: AppLimitMode

    suspend fun onAppEntered(
        app: TrackedApp,
        dayId: Long,
        nowElapsedMillis: Long,
        nowTrustedUtcMillis: Long,
        repository: AppLimitRepository
    ): ModeStepResult

    suspend fun onAppTick(
        app: TrackedApp,
        deltaMillis: Long,
        dayId: Long,
        repository: AppLimitRepository
    ): ModeStepResult

    suspend fun onAppLeft(
        packageName: String,
        nowElapsedMillis: Long,
        exitedFromOverlay: Boolean
    ) {}
}

class PinModeHandler : AppLimitModeHandler {

    override val mode: AppLimitMode = AppLimitMode.PIN

    override suspend fun onAppEntered(
        app: TrackedApp,
        dayId: Long,
        nowElapsedMillis: Long,
        nowTrustedUtcMillis: Long,
        repository: AppLimitRepository
    ): ModeStepResult {
        if (app.ignoredToday) {
            return ModeStepResult(TrackerAction.None, keepSessionActive = false)
        }
        if (app.isBlocked) {
            return ModeStepResult(TrackerAction.BlockRequired(app.packageName), keepSessionActive = false)
        }
        if (shouldEmitFiveMinuteWarning(app)) {
            repository.markWarningSent(app.packageName, dayId)
            return ModeStepResult(
                TrackerAction.FiveMinuteWarning(app.packageName, app.remainingMillis),
                keepSessionActive = true
            )
        }
        return ModeStepResult(TrackerAction.None, keepSessionActive = true)
    }

    override suspend fun onAppTick(
        app: TrackedApp,
        deltaMillis: Long,
        dayId: Long,
        repository: AppLimitRepository
    ): ModeStepResult {
        if (app.ignoredToday) {
            return ModeStepResult(TrackerAction.None, keepSessionActive = false)
        }
        if (app.isBlocked) {
            return ModeStepResult(TrackerAction.BlockRequired(app.packageName), keepSessionActive = false)
        }

        val updatedApp = if (deltaMillis > 0L) {
            repository.addUsageMillis(app.packageName, deltaMillis, dayId)
            app.copy(
                usedMillisToday = app.usedMillisToday + deltaMillis,
                lastUpdatedDayId = dayId
            )
        } else {
            app
        }

        if (updatedApp.isBlocked) {
            return ModeStepResult(
                TrackerAction.BlockRequired(updatedApp.packageName),
                keepSessionActive = false
            )
        }

        if (shouldEmitFiveMinuteWarning(updatedApp)) {
            repository.markWarningSent(updatedApp.packageName, dayId)
            return ModeStepResult(
                TrackerAction.FiveMinuteWarning(updatedApp.packageName, updatedApp.remainingMillis),
                keepSessionActive = true
            )
        }

        return ModeStepResult(TrackerAction.None, keepSessionActive = true)
    }

    private fun shouldEmitFiveMinuteWarning(app: TrackedApp): Boolean {
        if (app.ignoredToday || app.warningSentToday) return false
        if (app.dailyLimitMinutes < ForegroundUsageTracker.WARNING_THRESHOLD_MINUTES) return false
        return app.remainingMillis in 1L..ForegroundUsageTracker.WARNING_THRESHOLD_MILLIS
    }
}

class PauseOnExpiryModeHandler : AppLimitModeHandler {

    override val mode: AppLimitMode = AppLimitMode.PAUSE_ON_EXPIRY

    override suspend fun onAppEntered(
        app: TrackedApp,
        dayId: Long,
        nowElapsedMillis: Long,
        nowTrustedUtcMillis: Long,
        repository: AppLimitRepository
    ): ModeStepResult {
        if (isExhausted(app)) {
            return ModeStepResult(
                TrackerAction.PauseOnExpiryRequired(app.packageName),
                keepSessionActive = false
            )
        }
        if (shouldEmitFiveMinuteWarning(app)) {
            repository.markWarningSent(app.packageName, dayId)
            return ModeStepResult(
                TrackerAction.FiveMinuteWarning(app.packageName, app.remainingMillis),
                keepSessionActive = true
            )
        }
        return ModeStepResult(TrackerAction.None, keepSessionActive = true)
    }

    override suspend fun onAppTick(
        app: TrackedApp,
        deltaMillis: Long,
        dayId: Long,
        repository: AppLimitRepository
    ): ModeStepResult {
        if (isExhausted(app)) {
            return ModeStepResult(
                TrackerAction.PauseOnExpiryRequired(app.packageName),
                keepSessionActive = false
            )
        }

        val updatedApp = if (deltaMillis > 0L) {
            repository.addUsageMillis(app.packageName, deltaMillis, dayId)
            app.copy(
                usedMillisToday = app.usedMillisToday + deltaMillis,
                lastUpdatedDayId = dayId
            )
        } else {
            app
        }

        if (isExhausted(updatedApp)) {
            return ModeStepResult(
                TrackerAction.PauseOnExpiryRequired(updatedApp.packageName),
                keepSessionActive = false
            )
        }

        if (shouldEmitFiveMinuteWarning(updatedApp)) {
            repository.markWarningSent(updatedApp.packageName, dayId)
            return ModeStepResult(
                TrackerAction.FiveMinuteWarning(updatedApp.packageName, updatedApp.remainingMillis),
                keepSessionActive = true
            )
        }

        return ModeStepResult(TrackerAction.None, keepSessionActive = true)
    }

    private fun isExhausted(app: TrackedApp): Boolean =
        app.effectiveLimitMillis == 0L || app.usedMillisToday >= app.effectiveLimitMillis

    private fun shouldEmitFiveMinuteWarning(app: TrackedApp): Boolean {
        if (app.warningSentToday) return false
        if (app.dailyLimitMinutes < ForegroundUsageTracker.WARNING_THRESHOLD_MINUTES) return false
        return app.remainingMillis in 1L..ForegroundUsageTracker.WARNING_THRESHOLD_MILLIS
    }
}

class PauseOnOpenModeHandler(
    private val openAttemptRepository: OpenAttemptRepository
) : AppLimitModeHandler {

    override val mode: AppLimitMode = AppLimitMode.PAUSE_ON_OPEN

    private data class ActiveOverlay(
        val attemptCount: Int,
        val launchedAtElapsedMillis: Long
    )

    private val graceAnchorElapsedByPackage = HashMap<String, Long>()
    private val activeOverlayByPackage = HashMap<String, ActiveOverlay>()

    override suspend fun onAppEntered(
        app: TrackedApp,
        dayId: Long,
        nowElapsedMillis: Long,
        nowTrustedUtcMillis: Long,
        repository: AppLimitRepository
    ): ModeStepResult {
        val activeOverlay = activeOverlayByPackage[app.packageName]
        if (activeOverlay != null) {
            if (nowElapsedMillis - activeOverlay.launchedAtElapsedMillis < OVERLAY_LAUNCH_DEBOUNCE_MILLIS) {
                return ModeStepResult(TrackerAction.None, keepSessionActive = false)
            }
            activeOverlayByPackage[app.packageName] =
                activeOverlay.copy(launchedAtElapsedMillis = nowElapsedMillis)
            return ModeStepResult(
                TrackerAction.PauseOnOpenRequired(app.packageName, activeOverlay.attemptCount),
                keepSessionActive = false
            )
        }

        val graceAnchor = graceAnchorElapsedByPackage.remove(app.packageName)
        if (graceAnchor != null) {
            val awayMillis = (nowElapsedMillis - graceAnchor).coerceAtLeast(0L)
            if (awayMillis < REOPEN_GRACE_MILLIS) {
                return ModeStepResult(TrackerAction.None, keepSessionActive = true)
            }
        }

        val count = openAttemptRepository.recordAttemptAndCountLast24h(
            packageName = app.packageName,
            nowTrustedUtcMillis = nowTrustedUtcMillis
        )
        activeOverlayByPackage[app.packageName] = ActiveOverlay(
            attemptCount = count,
            launchedAtElapsedMillis = nowElapsedMillis
        )
        return ModeStepResult(
            TrackerAction.PauseOnOpenRequired(app.packageName, count),
            keepSessionActive = false
        )
    }

    override suspend fun onAppTick(
        app: TrackedApp,
        deltaMillis: Long,
        dayId: Long,
        repository: AppLimitRepository
    ): ModeStepResult = ModeStepResult(TrackerAction.None, keepSessionActive = true)

    override suspend fun onAppLeft(
        packageName: String,
        nowElapsedMillis: Long,
        exitedFromOverlay: Boolean
    ) {
        if (exitedFromOverlay) {
            activeOverlayByPackage.remove(packageName)
            graceAnchorElapsedByPackage.remove(packageName)
        } else {
            graceAnchorElapsedByPackage[packageName] = nowElapsedMillis
        }
    }

    fun onContinuedFromPause(packageName: String, nowElapsedMillis: Long) {
        activeOverlayByPackage.remove(packageName)
        graceAnchorElapsedByPackage[packageName] = nowElapsedMillis
    }

    fun onExitedFromPause(packageName: String) {
        activeOverlayByPackage.remove(packageName)
        graceAnchorElapsedByPackage.remove(packageName)
    }

    companion object {
        const val REOPEN_GRACE_SECONDS: Int = 10
        const val REOPEN_GRACE_MILLIS: Long = REOPEN_GRACE_SECONDS * 1_000L
        private const val OVERLAY_LAUNCH_DEBOUNCE_MILLIS: Long = 1_500L
    }
}

class ModeHandlerRegistry(
    handlers: List<AppLimitModeHandler> = listOf(
        PinModeHandler(),
        PauseOnExpiryModeHandler()
    )
) {
    private val byMode: Map<AppLimitMode, AppLimitModeHandler> = handlers.associateBy { it.mode }
    private val fallback: AppLimitModeHandler = byMode[AppLimitMode.PIN] ?: PinModeHandler()

    fun handlerFor(mode: AppLimitMode): AppLimitModeHandler = byMode[mode] ?: fallback

    fun pauseOnOpenHandler(): PauseOnOpenModeHandler? =
        byMode[AppLimitMode.PAUSE_ON_OPEN] as? PauseOnOpenModeHandler
}
