package com.lograre.app.domain.policy

import com.lograre.app.domain.model.AppLimitMode
import com.lograre.app.domain.model.TrackedApp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthorizationPolicyTest {

    private fun app(
        mode: AppLimitMode,
        limitMinutes: Int = 30
    ) = TrackedApp(
        packageName = "com.example.app",
        dailyLimitMinutes = limitMinutes,
        mode = mode
    )

    @Test
    fun `adding a new app never requires PIN`() {
        assertFalse(AuthorizationPolicy.requiresPinToAddApp())
    }

    @Test
    fun `PIN mode requires PIN only when increasing limit, never when decreasing or keeping equal`() {
        val pinApp = app(AppLimitMode.PIN, limitMinutes = 30)

        assertFalse(AuthorizationPolicy.requiresPinToEditLimit(pinApp, newLimitMinutes = 15))
        assertFalse(AuthorizationPolicy.requiresPinToEditLimit(pinApp, newLimitMinutes = 0))
        assertFalse(AuthorizationPolicy.requiresPinToEditLimit(pinApp, newLimitMinutes = 30))
        assertTrue(AuthorizationPolicy.requiresPinToEditLimit(pinApp, newLimitMinutes = 31))
        assertTrue(AuthorizationPolicy.requiresPinToEditLimit(pinApp, newLimitMinutes = 60))
    }

    @Test
    fun `pause modes never require PIN when editing limit`() {
        val pauseExpiryApp = app(AppLimitMode.PAUSE_ON_EXPIRY, limitMinutes = 30)
        val pauseOpenApp = app(AppLimitMode.PAUSE_ON_OPEN, limitMinutes = 0)

        assertFalse(AuthorizationPolicy.requiresPinToEditLimit(pauseExpiryApp, newLimitMinutes = 15))
        assertFalse(AuthorizationPolicy.requiresPinToEditLimit(pauseExpiryApp, newLimitMinutes = 90))
        assertFalse(AuthorizationPolicy.requiresPinToEditLimit(pauseOpenApp, newLimitMinutes = 60))
    }

    @Test
    fun `removing app requires PIN only in PIN mode`() {
        assertTrue(AuthorizationPolicy.requiresPinToRemoveApp(app(AppLimitMode.PIN)))
        assertFalse(AuthorizationPolicy.requiresPinToRemoveApp(app(AppLimitMode.PAUSE_ON_EXPIRY)))
        assertFalse(AuthorizationPolicy.requiresPinToRemoveApp(app(AppLimitMode.PAUSE_ON_OPEN)))
    }

    @Test
    fun `changing mode requires PIN only when leaving PIN mode`() {
        assertFalse(AuthorizationPolicy.requiresPinToChangeMode(AppLimitMode.PIN, AppLimitMode.PIN))
        assertTrue(AuthorizationPolicy.requiresPinToChangeMode(AppLimitMode.PIN, AppLimitMode.PAUSE_ON_EXPIRY))
        assertTrue(AuthorizationPolicy.requiresPinToChangeMode(AppLimitMode.PIN, AppLimitMode.PAUSE_ON_OPEN))

        assertFalse(AuthorizationPolicy.requiresPinToChangeMode(AppLimitMode.PAUSE_ON_EXPIRY, AppLimitMode.PIN))
        assertFalse(AuthorizationPolicy.requiresPinToChangeMode(AppLimitMode.PAUSE_ON_EXPIRY, AppLimitMode.PAUSE_ON_OPEN))
        assertFalse(AuthorizationPolicy.requiresPinToChangeMode(AppLimitMode.PAUSE_ON_OPEN, AppLimitMode.PIN))
        assertFalse(AuthorizationPolicy.requiresPinToChangeMode(AppLimitMode.PAUSE_ON_OPEN, AppLimitMode.PAUSE_ON_EXPIRY))
    }

    @Test
    fun `requiresPinToSaveChanges combines mode transition and limit increase rules`() {
        val pinApp = app(AppLimitMode.PIN, limitMinutes = 30)
        assertFalse(AuthorizationPolicy.requiresPinToSaveChanges(pinApp, AppLimitMode.PIN, 20))
        assertFalse(AuthorizationPolicy.requiresPinToSaveChanges(pinApp, AppLimitMode.PIN, 30))
        assertTrue(AuthorizationPolicy.requiresPinToSaveChanges(pinApp, AppLimitMode.PIN, 45))
        assertTrue(AuthorizationPolicy.requiresPinToSaveChanges(pinApp, AppLimitMode.PAUSE_ON_EXPIRY, 15))
        assertTrue(AuthorizationPolicy.requiresPinToSaveChanges(pinApp, AppLimitMode.PAUSE_ON_OPEN, null))

        val pauseExpiryApp = app(AppLimitMode.PAUSE_ON_EXPIRY, limitMinutes = 20)
        assertFalse(AuthorizationPolicy.requiresPinToSaveChanges(pauseExpiryApp, AppLimitMode.PAUSE_ON_EXPIRY, 60))
        assertFalse(AuthorizationPolicy.requiresPinToSaveChanges(pauseExpiryApp, AppLimitMode.PIN, 60))
        assertFalse(AuthorizationPolicy.requiresPinToSaveChanges(pauseExpiryApp, AppLimitMode.PAUSE_ON_OPEN, null))
    }
}
