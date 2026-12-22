package org.fb2player.check.audio

object PlaybackRules {
    fun speed(tenths: Int): Float { require(tenths in 5..20); return tenths / 10f }
    fun resume(index: Int, positionMs: Long, durations: List<Long>, pauseMs: Long): Pair<Int, Long> {
        if (pauseMs <= 30000) return index to positionMs
        var i = index; var position = positionMs - 5000
        while (position < 0 && i > 0) { i--; position += durations[i].coerceAtLeast(0) }
        return i to position.coerceAtLeast(0)
    }
}
