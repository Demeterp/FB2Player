package org.fb2player.check.audio

/** Receives monotonic wall-time deltas only while the player is actually sounding. */
class SleepTimer(minutes: Int = 15) {
    companion object { val choices = listOf(5, 10, 15, 20, 30, 90) }
    var minutes = minutes; private set
    var remainingMs = minutes * 60_000L; private set
    val expired get() = remainingMs == 0L
    /** Player-local gain; never changes the device media volume. */
    val gain get() = (remainingMs / 10_000f).coerceIn(0f, 1f)
    init { require(minutes in choices) }
    fun select(value: Int) { require(value in choices); minutes = value; reset() }
    fun reset() { remainingMs = minutes * 60_000L }
    /** True exactly on expiry, not on subsequent paused ticks. */
    fun consume(soundingMs: Long): Boolean {
        require(soundingMs >= 0)
        if (expired) return false
        remainingMs = (remainingMs - soundingMs).coerceAtLeast(0)
        return expired
    }
}
