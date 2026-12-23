package org.fb2player.check

import android.content.Context
import java.io.InputStream
import java.util.Locale

/**
 * Liang–Knuth hyphenator using Russian TeX patterns (ru.pattern, LPPL 1.2+).
 * Pure Kotlin implementation; no GPL code from FBReader is copied.
 */
internal class RussianHyphenator(
    private val patterns: Map<String, ByteArray>,
    private val maxPatternLength: Int
) {
    /**
     * Returns a boolean array of length [word].length where `result[i] == true`
     * means a hyphenation break is allowed after character `word[i]`
     * (between `word[i]` and `word[i + 1]`).
     * Enforces at least 2 characters on each side of the break.
     */
    fun hyphenationPoints(word: String): BooleanArray {
        val n = word.length
        val result = BooleanArray(n)
        if (n < 6 || patterns.isEmpty()) return result

        val lower = word.lowercase(Locale.ROOT)
        val padded = " $lower "
        val pLen = padded.length
        val values = ByteArray(pLen + 1)

        for (offset in 0 until pLen) {
            val maxLen = minOf(maxPatternLength, pLen - offset)
            for (len in 1..maxLen) {
                val pat = patterns[padded.substring(offset, offset + len)] ?: continue
                for (i in pat.indices) {
                    if (pat[i] > values[offset + i]) {
                        values[offset + i] = pat[i]
                    }
                }
            }
        }

        // padded[0] is ' ', word[0] is padded[1].
        // Boundary between word[k] and word[k + 1] corresponds to values[k + 2].
        for (k in 1..n - 3) {
            if ((values[k + 2].toInt() and 1) == 1) {
                result[k] = true
            }
        }
        return result
    }

    companion object {
        private val PATTERN_REGEX = Regex("<pattern>(.*?)</pattern>")

        @Volatile
        private var cached: RussianHyphenator? = null

        fun loadFromAssets(context: Context): RussianHyphenator {
            cached?.let { return it }
            return synchronized(this) {
                cached ?: runCatching {
                    context.assets.open("hyphenation/ru.pattern").use { parse(it) }
                }.getOrElse {
                    RussianHyphenator(emptyMap(), 0)
                }.also { cached = it }
            }
        }

        fun parse(input: InputStream): RussianHyphenator {
            val map = HashMap<String, ByteArray>(8192)
            var maxLen = 0
            input.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    val match = PATTERN_REGEX.find(line) ?: continue
                    val raw = match.groupValues[1]
                    if (raw.isEmpty()) continue
                    val symbols = StringBuilder(raw.length)
                    var symCount = 0
                    for (c in raw) {
                        if (c !in '0'..'9') symCount++
                    }
                    val weights = ByteArray(symCount + 1)
                    var idx = 0
                    for (c in raw) {
                        if (c in '0'..'9') {
                            weights[idx] = (c - '0').toByte()
                        } else {
                            symbols.append(c)
                            idx++
                        }
                    }
                    val key = symbols.toString()
                    map[key] = weights
                    if (key.length > maxLen) maxLen = key.length
                }
            }
            return RussianHyphenator(map, maxLen)
        }
    }
}
