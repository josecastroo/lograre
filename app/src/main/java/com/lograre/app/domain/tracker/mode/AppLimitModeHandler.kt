package com.lograre.app.domain.tracker.mode

import com.lograre.app.data.repository.AppLimitRepository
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

class ModeHandlerRegistry(
    handlers: List<AppLimitModeHandler> = listOf(
        PinModeHandler(),
        PauseOnExpiryModeHandler()
    )
) {
    private val byMode: Map<AppLimitMode, AppLimitModeHandler> = handlers.associateBy { it.mode }
    private val fallback: AppLimitModeHandler = byMode[AppLimitMode.PIN] ?: PinModeHandler()

    fun handlerFor(mode: AppLimitMode): AppLimitModeHandler = byMode[mode] ?: fallback
}
