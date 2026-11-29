package com.lograre.app.domain.model

enum class AppLimitMode(
    val storageValue: String,
    val hasDailyLimit: Boolean
) {
    PIN("PIN", hasDailyLimit = true),
    PAUSE_ON_EXPIRY("PAUSE_ON_EXPIRY", hasDailyLimit = true),
    PAUSE_ON_OPEN("PAUSE_ON_OPEN", hasDailyLimit = false);

    companion object {
        fun fromStorageValue(raw: String?): AppLimitMode =
            entries.firstOrNull { it.storageValue == raw } ?: PIN
    }
}
