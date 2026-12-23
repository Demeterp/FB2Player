package org.fb2player.check

/**
 * Formats a bounded source slice with explicit "-\n" hyphenation breaks when
 * a line would otherwise leave more than [thresholdPx] empty space at the end
 * (or when a single word is wider than [widthPx]).
 *
 * Maintains bidirectional UTF-16 index maps between the original [source]
 * and the rendered [display] string so cursor highlighting, bottom-line
 * detection, and tap paging remain exact in source coordinates.
 */
internal object HyphenatedText {
    class Result(
        val display: String,
        val displayToOrig: IntArray,
        val origToDisplay: IntArray,
        val bottomLineStartOrig: Int,
        val endOrig: Int,
        val lineCount: Int
    ) {
        fun toDisplay(origIndex: Int): Int {
            if (origToDisplay.isEmpty()) return 0
            return origToDisplay[origIndex.coerceIn(0, origToDisplay.lastIndex)]
        }

        fun toOrig(displayIndex: Int): Int {
            if (displayToOrig.isEmpty()) return 0
            return displayToOrig[displayIndex.coerceIn(0, displayToOrig.lastIndex)]
        }
    }

    fun format(
        source: String,
        widthPx: Int,
        maxLines: Int,
        thresholdPx: Float,
        hyphenator: RussianHyphenator,
        measureWidth: (String) -> Float
    ): Result {
        if (source.isEmpty() || widthPx <= 0 || maxLines <= 0) {
            return Result("", intArrayOf(0), IntArray(source.length + 1) { 0 }, 0, 0, 0)
        }

        val widthCache = HashMap<String, Float>(256)
        fun widthOf(s: String): Float = if (s.isEmpty()) 0f else widthCache.getOrPut(s) { measureWidth(s) }

        val spaceWidth = widthOf(" ")
        val maxW = widthPx.toFloat()

        val out = StringBuilder(source.length + 64)
        val d2o = ArrayList<Int>(source.length + 64)
        val o2d = IntArray(source.length + 1) { -1 }

        var lineCount = 0
        var lineStartOrig = 0
        var lastLineStartOrig = 0
        var lineWidth = 0f
        var lineHasContent = false

        fun emitChar(ch: Char, origIdx: Int) {
            if (origIdx in 0 until source.length && o2d[origIdx] == -1) {
                o2d[origIdx] = out.length
            }
            out.append(ch)
            d2o.add(origIdx.coerceIn(0, source.length))
        }

        fun emitInserted(ch: Char, origIdx: Int) {
            out.append(ch)
            d2o.add(origIdx.coerceIn(0, source.length))
        }

        fun finishLine(newlineOrigIdx: Int, isExplicitNewline: Boolean): Boolean {
            lineCount++
            if (lineCount >= maxLines) return true
            if (isExplicitNewline) {
                emitChar('\n', newlineOrigIdx)
            } else {
                emitInserted('\n', newlineOrigIdx)
            }
            lineWidth = 0f
            lineHasContent = false
            return false
        }

        var pos = 0
        var stopped = false

        while (pos < source.length && !stopped) {
            val ch = source[pos]
            if (ch == '\n') {
                if (!lineHasContent) {
                    lastLineStartOrig = pos
                }
                if (finishLine(pos, isExplicitNewline = true)) {
                    stopped = true
                }
                pos++
                continue
            }

            if (ch == ' ' || ch == '\t') {
                // Skip leading spaces after a wrapped line break; preserve within line.
                if (lineHasContent) {
                    // Look ahead to see if there's a word on this paragraph after spaces.
                    val wsStart = pos
                    var wsEnd = pos
                    while (wsEnd < source.length && (source[wsEnd] == ' ' || source[wsEnd] == '\t')) wsEnd++
                    if (wsEnd == source.length || source[wsEnd] == '\n') {
                        pos = wsEnd
                        continue
                    }
                    // Defer emitting whitespace until we decide whether the next word stays on this line.
                    val wsStr = source.substring(wsStart, wsEnd)
                    val wsWidth = if (wsStr == " ") spaceWidth else widthOf(wsStr)
                    pos = wsEnd

                    // Read next word token.
                    val wordStart = pos
                    var wordEnd = pos
                    while (wordEnd < source.length && source[wordEnd] != ' ' && source[wordEnd] != '\t' && source[wordEnd] != '\n') {
                        wordEnd++
                    }
                    val word = source.substring(wordStart, wordEnd)
                    val wordWidth = widthOf(word)

                    if (lineWidth + wsWidth + wordWidth <= maxW) {
                        for (i in wsStart until wsEnd) emitChar(source[i], i)
                        for (i in wordStart until wordEnd) emitChar(source[i], i)
                        lineWidth += wsWidth + wordWidth
                        pos = wordEnd
                    } else {
                        val freeWidth = maxW - lineWidth - wsWidth
                        val breakIdx = if (freeWidth > thresholdPx) {
                            findBestHyphenBreak(word, freeWidth, hyphenator, ::widthOf, allowHardBreak = false)
                        } else -1

                        if (breakIdx >= 0) {
                            for (i in wsStart until wsEnd) emitChar(source[i], i)
                            for (i in 0..breakIdx) emitChar(word[i], wordStart + i)
                            emitInserted('-', wordStart + breakIdx + 1)
                            if (finishLine(wordStart + breakIdx + 1, isExplicitNewline = false)) {
                                pos = wordStart + breakIdx + 1
                                stopped = true
                            } else {
                                pos = wordStart + breakIdx + 1
                                lastLineStartOrig = pos
                            }
                        } else {
                            // Map the skipped space to the line break boundary so its offset stays monotonic.
                            if (o2d[wsStart] == -1) o2d[wsStart] = out.length
                            for (i in wsStart + 1 until wsEnd) {
                                if (o2d[i] == -1) o2d[i] = out.length
                            }
                            if (finishLine(wordStart, isExplicitNewline = false)) {
                                pos = wordStart
                                stopped = true
                            } else {
                                pos = wordStart
                                lastLineStartOrig = pos
                            }
                        }
                    }
                } else {
                    if (o2d[pos] == -1) o2d[pos] = out.length
                    pos++
                }
                continue
            }

            // Start of a word at the beginning of a line (no preceding space emitted).
            val wordStart = pos
            var wordEnd = pos
            while (wordEnd < source.length && source[wordEnd] != ' ' && source[wordEnd] != '\t' && source[wordEnd] != '\n') {
                wordEnd++
            }
            if (!lineHasContent) {
                lineStartOrig = wordStart
                lastLineStartOrig = lineStartOrig
            }
            val word = source.substring(wordStart, wordEnd)
            val wordWidth = widthOf(word)

            if (wordWidth <= maxW) {
                for (i in wordStart until wordEnd) emitChar(source[i], i)
                lineWidth = wordWidth
                lineHasContent = true
                pos = wordEnd
            } else {
                // Single word is wider than the entire line: break at best hyphenation point, or force break.
                val breakIdx = findBestHyphenBreak(word, maxW, hyphenator, ::widthOf, allowHardBreak = true)
                if (breakIdx >= 0) {
                    for (i in 0..breakIdx) emitChar(word[i], wordStart + i)
                    emitInserted('-', wordStart + breakIdx + 1)
                    if (finishLine(wordStart + breakIdx + 1, isExplicitNewline = false)) {
                        pos = wordStart + breakIdx + 1
                        stopped = true
                    } else {
                        pos = wordStart + breakIdx + 1
                        lastLineStartOrig = pos
                    }
                } else {
                    // Fallback: emit entire word.
                    for (i in wordStart until wordEnd) emitChar(source[i], i)
                    lineWidth = wordWidth
                    lineHasContent = true
                    pos = wordEnd
                }
            }
        }

        if (!stopped && lineHasContent) {
            lineCount++
        }

        val endOrig = pos.coerceIn(0, source.length)
        d2o.add(endOrig)

        // Fill any unmapped indices in o2d monotonically.
        var lastMapped = 0
        for (i in 0..source.length) {
            if (o2d[i] == -1) {
                o2d[i] = lastMapped
            } else {
                lastMapped = o2d[i]
            }
        }
        o2d[endOrig] = out.length
        for (i in endOrig + 1..source.length) {
            o2d[i] = out.length
        }

        return Result(
            display = out.toString(),
            displayToOrig = d2o.toIntArray(),
            origToDisplay = o2d,
            bottomLineStartOrig = lastLineStartOrig.coerceIn(0, endOrig),
            endOrig = endOrig,
            lineCount = lineCount
        )
    }

    /**
     * Finds the largest index `k` in [word] such that `word.substring(0, k + 1) + "-"`
     * fits within [maxWidthPx].
     */
    private fun findBestHyphenBreak(
        word: String,
        maxWidthPx: Float,
        hyphenator: RussianHyphenator,
        widthOf: (String) -> Float,
        allowHardBreak: Boolean
    ): Int {
        if (maxWidthPx <= 0f || word.length < 2) return -1

        // Strip leading/trailing punctuation so hyphenation runs on the pure word core.
        var coreStart = 0
        while (coreStart < word.length && !word[coreStart].isLetter()) coreStart++
        var coreEnd = word.length
        while (coreEnd > coreStart && !word[coreEnd - 1].isLetter()) coreEnd--

        if (coreEnd - coreStart >= 6) {
            val core = word.substring(coreStart, coreEnd)
            val points = hyphenator.hyphenationPoints(core)
            for (k in points.lastIndex downTo 0) {
                if (!points[k]) continue
                val wordIdx = coreStart + k
                val candidate = word.substring(0, wordIdx + 1) + "-"
                if (widthOf(candidate) <= maxWidthPx) {
                    return wordIdx
                }
            }
        }

        if (!allowHardBreak) return -1

        // Word is wider than the whole line and has no fitting hyphenation point: break before overflow.
        var best = -1
        for (i in 0 until word.length - 1) {
            val c = word[i]
            if (c.isHighSurrogate()) continue
            val candidate = word.substring(0, i + 1) + "-"
            if (widthOf(candidate) <= maxWidthPx) {
                best = i
            } else {
                break
            }
        }
        return best.coerceAtLeast(0)
    }
}
