package com.lograre.app.data.preferences

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PauseDurations(
    val pauseOnExpirySeconds: Int = DEFAULT_PAUSE_ON_EXPIRY_SECONDS,
    val pauseOnOpenSeconds: Int = DEFAULT_PAUSE_ON_OPEN_SECONDS
) {
    companion object {
        const val MIN_PAUSE_ON_EXPIRY_SECONDS: Int = 60
        const val DEFAULT_PAUSE_ON_EXPIRY_SECONDS: Int = 60
        const val MAX_PAUSE_ON_EXPIRY_SECONDS: Int = 600

        const val MIN_PAUSE_ON_OPEN_SECONDS: Int = 15
        const val DEFAULT_PAUSE_ON_OPEN_SECONDS: Int = 15
        const val MAX_PAUSE_ON_OPEN_SECONDS: Int = 120

        fun clampPauseOnExpiry(seconds: Int): Int =
            seconds.coerceIn(MIN_PAUSE_ON_EXPIRY_SECONDS, MAX_PAUSE_ON_EXPIRY_SECONDS)

        fun clampPauseOnOpen(seconds: Int): Int =
            seconds.coerceIn(MIN_PAUSE_ON_OPEN_SECONDS, MAX_PAUSE_ON_OPEN_SECONDS)
    }
}

interface PausePreferenceStorage {
    fun readDurations(): PauseDurations
    fun writePauseOnExpirySeconds(seconds: Int)
    fun writePauseOnOpenSeconds(seconds: Int)
}

class SharedPrefsPauseStorage(context: Context) : PausePreferenceStorage {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun readDurations(): PauseDurations = PauseDurations(
        pauseOnExpirySeconds = PauseDurations.clampPauseOnExpiry(
            prefs.getInt(KEY_PAUSE_ON_EXPIRY_SECONDS, PauseDurations.DEFAULT_PAUSE_ON_EXPIRY_SECONDS)
        ),
        pauseOnOpenSeconds = PauseDurations.clampPauseOnOpen(
            prefs.getInt(KEY_PAUSE_ON_OPEN_SECONDS, PauseDurations.DEFAULT_PAUSE_ON_OPEN_SECONDS)
        )
    )

    override fun writePauseOnExpirySeconds(seconds: Int) {
        prefs.edit()
            .putInt(KEY_PAUSE_ON_EXPIRY_SECONDS, PauseDurations.clampPauseOnExpiry(seconds))
            .apply()
    }

    override fun writePauseOnOpenSeconds(seconds: Int) {
        prefs.edit()
            .putInt(KEY_PAUSE_ON_OPEN_SECONDS, PauseDurations.clampPauseOnOpen(seconds))
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "lograre_pause_prefs"
        private const val KEY_PAUSE_ON_EXPIRY_SECONDS = "pause_on_expiry_seconds"
        private const val KEY_PAUSE_ON_OPEN_SECONDS = "pause_on_open_seconds"
    }
}

class PausePreferenceRepository(
    private val storage: PausePreferenceStorage
) {
    private val _durations = MutableStateFlow(storage.readDurations())
    val durations: StateFlow<PauseDurations> = _durations.asStateFlow()

    fun getCurrentSync(): PauseDurations = _durations.value

    fun setPauseOnExpirySeconds(seconds: Int) {
        val clamped = PauseDurations.clampPauseOnExpiry(seconds)
        storage.writePauseOnExpirySeconds(clamped)
        _durations.value = _durations.value.copy(pauseOnExpirySeconds = clamped)
    }

    fun setPauseOnOpenSeconds(seconds: Int) {
        val clamped = PauseDurations.clampPauseOnOpen(seconds)
        storage.writePauseOnOpenSeconds(clamped)
        _durations.value = _durations.value.copy(pauseOnOpenSeconds = clamped)
    }
}
