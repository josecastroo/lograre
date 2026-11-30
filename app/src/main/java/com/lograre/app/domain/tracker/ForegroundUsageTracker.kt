package com.lograre.app.domain.tracker

import com.lograre.app.data.repository.AppLimitRepository
import com.lograre.app.domain.clock.DailyResetCoordinator
import com.lograre.app.domain.clock.DailyResetResult
import com.lograre.app.domain.clock.DeviceClock
import com.lograre.app.domain.model.AppLimitMode
import com.lograre.app.domain.model.TrackedApp
import com.lograre.app.domain.tracker.mode.ModeHandlerRegistry
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface TrackerAction {
    data object None : TrackerAction
    data class BlockRequired(val packageName: String) : TrackerAction
    data class PauseOnExpiryRequired(val packageName: String) : TrackerAction
    data class PauseOnOpenRequired(
        val packageName: String,
        val attemptCount24h: Int
    ) : TrackerAction
    data class FiveMinuteWarning(
        val packageName: String,
        val remainingMillis: Long
    ) : TrackerAction
}

data class ActiveForegroundSession(
    val packageName: String,
    val mode: AppLimitMode,
    val lastTickElapsedMillis: Long
)

class ForegroundUsageTracker(
    private val deviceClock: DeviceClock,
    private val appLimitRepository: AppLimitRepository,
    private val dailyResetCoordinator: DailyResetCoordinator,
    private val protectedPackagesProvider: () -> Set<String> = { ProtectedPackages.STATIC_CRITICAL_PACKAGES },
    private val modeRegistry: ModeHandlerRegistry = ModeHandlerRegistry()
) {
    private val mutex = Mutex()
    private var activeSession: ActiveForegroundSession? = null

    suspend fun currentActivePackage(): String? = mutex.withLock {
        activeSession?.packageName
    }

    suspend fun hasActiveSession(): Boolean = mutex.withLock {
        activeSession != null
    }

    suspend fun onForegroundPackageChanged(packageName: String): TrackerAction = mutex.withLock {
        val previous = activeSession
        if (previous != null && previous.packageName == packageName) {
            return@withLock tickLocked(endSession = false)
        }

        val nowElapsed = deviceClock.elapsedRealtimeMillis()
        if (previous != null) {
            tickLocked(endSession = true)
            modeRegistry.handlerFor(previous.mode)
                .onAppLeft(previous.packageName, nowElapsed, exitedFromOverlay = false)
        }

        if (packageName.isBlank() || packageName in protectedPackagesProvider()) {
            activeSession = null
            return@withLock TrackerAction.None
        }

        val resetResult = dailyResetCoordinator.checkAndPerformDailyReset()
        val (currentDayId, nowTrustedUtc) = dayIdAndUtcFrom(resetResult)

        val app = appLimitRepository.getApp(packageName)
            ?: return@withLock TrackerAction.None

        val handler = modeRegistry.handlerFor(app.mode)
        val result = handler.onAppEntered(
            app = app,
            dayId = currentDayId,
            nowElapsedMillis = nowElapsed,
            nowTrustedUtcMillis = nowTrustedUtc,
            repository = appLimitRepository
        )
        activeSession = if (result.keepSessionActive) {
            ActiveForegroundSession(
                packageName = packageName,
                mode = app.mode,
                lastTickElapsedMillis = nowElapsed
            )
        } else {
            null
        }
        result.action
    }

    suspend fun onPauseOnOpenContinued(packageName: String) = mutex.withLock {
        modeRegistry.pauseOnOpenHandler()
            ?.onContinuedFromPause(packageName, deviceClock.elapsedRealtimeMillis())
    }

    suspend fun onPauseOnOpenExited(packageName: String) = mutex.withLock {
        modeRegistry.pauseOnOpenHandler()?.onExitedFromPause(packageName)
    }

    suspend fun tick(): TrackerAction = mutex.withLock {
        tickLocked(endSession = false)
    }

    suspend fun onScreenOff(): TrackerAction = mutex.withLock {
        val previous = activeSession
        val action = tickLocked(endSession = true)
        if (previous != null) {
            modeRegistry.handlerFor(previous.mode)
                .onAppLeft(previous.packageName, deviceClock.elapsedRealtimeMillis(), exitedFromOverlay = false)
        }
        action
    }

    suspend fun onServiceStopped(): TrackerAction = mutex.withLock {
        val previous = activeSession
        val action = tickLocked(endSession = true)
        if (previous != null) {
            modeRegistry.handlerFor(previous.mode)
                .onAppLeft(previous.packageName, deviceClock.elapsedRealtimeMillis(), exitedFromOverlay = false)
        }
        action
    }

    private suspend fun tickLocked(endSession: Boolean): TrackerAction {
        val session = activeSession ?: return TrackerAction.None
        val nowElapsed = deviceClock.elapsedRealtimeMillis()
        val deltaMillis = (nowElapsed - session.lastTickElapsedMillis).coerceAtLeast(0L)

        val resetResult = dailyResetCoordinator.checkAndPerformDailyReset()
        val (currentDayId, nowTrustedUtc) = dayIdAndUtcFrom(resetResult)

        if (resetResult is DailyResetResult.ResetPerformed) {
            val freshApp = appLimitRepository.getApp(session.packageName)
            if (freshApp == null) {
                activeSession = null
                return TrackerAction.None
            }
            if (!freshApp.mode.hasDailyLimit) {
                activeSession = if (!endSession) {
                    session.copy(mode = freshApp.mode, lastTickElapsedMillis = nowElapsed)
                } else {
                    null
                }
                return TrackerAction.None
            }
            val handler = modeRegistry.handlerFor(freshApp.mode)
            val reEntry = handler.onAppEntered(
                app = freshApp,
                dayId = currentDayId,
                nowElapsedMillis = nowElapsed,
                nowTrustedUtcMillis = nowTrustedUtc,
                repository = appLimitRepository
            )
            activeSession = if (!endSession && reEntry.keepSessionActive) {
                session.copy(mode = freshApp.mode, lastTickElapsedMillis = nowElapsed)
            } else {
                null
            }
            return reEntry.action
        }

        val app = appLimitRepository.getApp(session.packageName)
        if (app == null) {
            activeSession = null
            return TrackerAction.None
        }

        val handler = modeRegistry.handlerFor(app.mode)
        val result = handler.onAppTick(app, deltaMillis, currentDayId, appLimitRepository)
        activeSession = if (!endSession && result.keepSessionActive) {
            session.copy(mode = app.mode, lastTickElapsedMillis = nowElapsed)
        } else {
            null
        }
        return result.action
    }

    private fun dayIdAndUtcFrom(result: DailyResetResult): Pair<Long, Long> = when (result) {
        is DailyResetResult.ResetPerformed -> result.newDayId to result.snapshot.utcMillis
        is DailyResetResult.NoResetNeeded -> result.currentDayId to result.snapshot.utcMillis
    }

    companion object {
        const val WARNING_THRESHOLD_MINUTES: Int = 5
        const val WARNING_THRESHOLD_MILLIS: Long = WARNING_THRESHOLD_MINUTES * TrackedApp.MILLIS_PER_MINUTE
    }
}
