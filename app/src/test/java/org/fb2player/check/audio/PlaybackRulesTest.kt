package org.fb2player.check.audio

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PlaybackRulesTest {
    @Test fun pauseBoundaryAndCrossFragmentRewind() {
        val durations = listOf(2000L, 3000L, 8000L)
        assertEquals(2 to 1000L, PlaybackRules.resume(2, 1000, durations, 30000))
        assertEquals(0 to 1000L, PlaybackRules.resume(2, 1000, durations, 30001))
        assertEquals(0 to 0L, PlaybackRules.resume(0, 1000, durations, 90000))
        assertEquals(2 to 2000L, PlaybackRules.resume(2, 7000, durations, 90000))
        assertEquals((5..20).map { it / 10f }, (5..20).map { PlaybackRules.speed(it) })
    }
    @Test fun mandatorySleepTimerCountsOnlySuppliedSoundingTimeAndRearms() {
        val timer = SleepTimer()
        assertEquals(900_000L, timer.remainingMs)
        assertFalse(timer.consume(0)) // pause/buffering at any speed
        assertFalse(timer.consume(899_999))
        assertEquals(1L, timer.remainingMs)
        assertTrue(timer.consume(1))
        assertTrue(timer.expired)
        assertFalse(timer.consume(1000))
        timer.reset() // explicit Resume, book change or service restart
        assertEquals(900_000L, timer.remainingMs)
        for (minutes in SleepTimer.choices) {
            timer.select(minutes)
            assertEquals(minutes * 60_000L, timer.remainingMs)
            assertTrue(timer.consume(minutes * 60_000L + 250))
            assertEquals(0L, timer.remainingMs)
        }
        assertThrows(IllegalArgumentException::class.java) { timer.select(0) }
        assertThrows(IllegalArgumentException::class.java) { timer.consume(-1) }
        assertEquals(300_000L, SleepTimer(5).remainingMs)
    }
    @Test fun cacheEvictsOldUnpinnedAndRejectsOversize() {
        val dir = java.nio.file.Files.createTempDirectory("audio-cache").toFile()
        try {
            val cache = AudioCache(dir, 200)
            val a = cache.file("a").apply { writeBytes(ByteArray(80)); setLastModified(1) }
            val b = cache.file("b").apply { writeBytes(ByteArray(80)); setLastModified(2) }
            val temp = File(dir, "new.tmp").apply { writeBytes(ByteArray(80)) }
            cache.commit(temp, "c", setOf(a))
            assertTrue(a.exists()); assertFalse(b.exists())
            assertEquals(160, dir.listFiles()!!.sumOf { it.length() })
            assertThrows(IllegalArgumentException::class.java) {
                cache.commit(File(dir, "oversize.tmp").apply { writeBytes(ByteArray(201)) }, "d", emptySet())
            }
        } finally { dir.deleteRecursively() }
    }
    @Test fun sleepFadeUsesRemainingSoundingTimeAndResets() {
        val timer = SleepTimer(5)
        assertEquals(1f, timer.gain, 0f)
        timer.consume(290000)
        assertEquals(1f, timer.gain, 0f)
        timer.consume(5000)
        assertEquals(.5f, timer.gain, .0001f)
        timer.consume(0) // pause and buffering hold both timer and gain
        assertEquals(.5f, timer.gain, .0001f)
        timer.consume(4999)
        assertEquals(.0001f, timer.gain, .00001f)
        timer.consume(1)
        assertEquals(0f, timer.gain, 0f)
        timer.reset()
        assertEquals(1f, timer.gain, 0f)
    }
}
