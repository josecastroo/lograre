package com.lograre.app.ui.lock

import android.content.Context
import com.lograre.app.domain.model.AppLimitMode
import com.lograre.app.domain.tracker.AppBlockLauncher

class ActivityAppBlockLauncher(
    private val context: Context
) : AppBlockLauncher {

    override fun launchBlockScreen(packageName: String) {
        val intent = LockScreenActivity.createIntent(context, packageName, AppLimitMode.PIN)
        context.startActivity(intent)
    }

    override fun launchPauseOnExpiryScreen(packageName: String) {
        val intent = LockScreenActivity.createIntent(context, packageName, AppLimitMode.PAUSE_ON_EXPIRY)
        context.startActivity(intent)
    }

    override fun launchPauseOnOpenScreen(packageName: String, attemptCount24h: Int) {
        val intent = LockScreenActivity.createIntent(
            context = context,
            packageName = packageName,
            mode = AppLimitMode.PAUSE_ON_OPEN,
            openAttemptCount24h = attemptCount24h
        )
        context.startActivity(intent)
    }
}
