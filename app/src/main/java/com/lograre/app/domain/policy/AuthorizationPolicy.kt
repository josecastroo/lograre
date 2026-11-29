package com.lograre.app.domain.policy

import com.lograre.app.domain.model.AppLimitMode
import com.lograre.app.domain.model.TrackedApp

object AuthorizationPolicy {

    fun requiresPinToAddApp(): Boolean = false

    fun requiresPinToEditLimit(currentApp: TrackedApp, newLimitMinutes: Int): Boolean =
        currentApp.mode == AppLimitMode.PIN && newLimitMinutes > currentApp.dailyLimitMinutes

    fun requiresPinToRemoveApp(currentApp: TrackedApp): Boolean =
        currentApp.mode == AppLimitMode.PIN

    fun requiresPinToChangeMode(currentMode: AppLimitMode, newMode: AppLimitMode): Boolean =
        currentMode == AppLimitMode.PIN && newMode != AppLimitMode.PIN

    fun requiresPinToSaveChanges(
        currentApp: TrackedApp,
        newMode: AppLimitMode,
        newLimitMinutes: Int?
    ): Boolean {
        if (requiresPinToChangeMode(currentApp.mode, newMode)) return true
        if (currentApp.mode == AppLimitMode.PIN &&
            newMode == AppLimitMode.PIN &&
            newLimitMinutes != null &&
            newLimitMinutes > currentApp.dailyLimitMinutes
        ) {
            return true
        }
        return false
    }
}
