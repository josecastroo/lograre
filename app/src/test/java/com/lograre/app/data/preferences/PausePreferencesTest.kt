package com.lograre.app.data.preferences

import org.junit.Assert.assertEquals
import org.junit.Test

class PausePreferencesTest {

    private class InMemoryPauseStorage(
        private var current: PauseDurations = PauseDurations()
    ) : PausePreferenceStorage {
        override fun readDurations(): PauseDurations = current
        override fun writePauseOnExpirySeconds(seconds: Int) {
            current = current.copy(pauseOnExpirySeconds = seconds)
        }
        override fun writePauseOnOpenSeconds(seconds: Int) {
            current = current.copy(pauseOnOpenSeconds = seconds)
        }
    }

    @Test
    fun `defaults start at 60s for expiry pause and 15s for open pause`() {
        val repo = PausePreferenceRepository(InMemoryPauseStorage())
        assertEquals(60, repo.durations.value.pauseOnExpirySeconds)
        assertEquals(15, repo.durations.value.pauseOnOpenSeconds)
    }

    @Test
    fun `expiry pause clamps strictly between 60s and 600s`() {
        val storage = InMemoryPauseStorage()
        val repo = PausePreferenceRepository(storage)

        repo.setPauseOnExpirySeconds(10)
        assertEquals(PauseDurations.MIN_PAUSE_ON_EXPIRY_SECONDS, repo.durations.value.pauseOnExpirySeconds)

        repo.setPauseOnExpirySeconds(180)
        assertEquals(180, repo.durations.value.pauseOnExpirySeconds)
        assertEquals(180, storage.readDurations().pauseOnExpirySeconds)

        repo.setPauseOnExpirySeconds(999)
        assertEquals(PauseDurations.MAX_PAUSE_ON_EXPIRY_SECONDS, repo.durations.value.pauseOnExpirySeconds)
    }

    @Test
    fun `open pause clamps strictly between 15s and 120s`() {
        val storage = InMemoryPauseStorage()
        val repo = PausePreferenceRepository(storage)

        repo.setPauseOnOpenSeconds(0)
        assertEquals(PauseDurations.MIN_PAUSE_ON_OPEN_SECONDS, repo.durations.value.pauseOnOpenSeconds)

        repo.setPauseOnOpenSeconds(45)
        assertEquals(45, repo.durations.value.pauseOnOpenSeconds)

        repo.setPauseOnOpenSeconds(500)
        assertEquals(PauseDurations.MAX_PAUSE_ON_OPEN_SECONDS, repo.durations.value.pauseOnOpenSeconds)
    }
}
