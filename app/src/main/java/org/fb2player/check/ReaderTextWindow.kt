package org.fb2player.check

import org.fb2player.library.BookDocument

/** Bounded source preview; no speech preparation, positions or library writes. */
internal object ReaderTextWindow {
    data class Slice(val start: Int, val text: String) { val end get() = start + text.length }

    fun paragraphIndex(document: BookDocument, offset: Int): Int {
        var low = 0
        var high = document.paragraphs.lastIndex
        while (low < high) {
            val middle = (low + high + 1) ushr 1
            if (document.paragraphs[middle].start <= offset) low = middle else high = middle - 1
        }
        return low
    }

    fun slice(document: BookDocument, requested: Int, limit: Int = 8192): Slice {
        require(limit >= 2)
        val at = requested.coerceIn(0, document.textLength)
        var index = paragraphIndex(document, at)
        val first = document.paragraphs[index]
        var local = (at - first.start).coerceIn(0, first.text.length)
        if (local < first.text.length && first.text[local].isLowSurrogate() && local > 0 && first.text[local - 1].isHighSurrogate()) local--
        val start = first.start + local
        val text = buildString {
            while (index < document.paragraphs.size && length < limit) {
                val paragraph = document.paragraphs[index]
                val end = (local + limit - length).coerceAtMost(paragraph.text.length)
                append(paragraph.text, local, end)
                if (length == limit) break
                index++
                local = 0
                if (index < document.paragraphs.size) append('\n')
            }
        }.let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
        return Slice(start, text)
    }

    /** Keep the source window stationary until the cursor reaches its bottom line. */
    fun nextStart(start: Int, end: Int, bottomLineStart: Int, offset: Int, bookEnd: Int): Int = when {
        offset == bookEnd && end == bookEnd -> start
        offset == bookEnd -> (bookEnd - (end - start).coerceAtLeast(1)).coerceAtLeast(start + 1)
        offset < start -> offset
        offset >= end && end < bookEnd -> offset
        bottomLineStart > start && offset >= bottomLineStart && offset > start -> offset
        else -> start
    }

    /** Manual single-tap paging: move window back by one screen length without touching playback. */
    fun previousStart(document: BookDocument, currentStart: Int, pageChars: Int): Int {
        val raw = (currentStart - pageChars.coerceAtLeast(1)).coerceIn(0, document.textLength)
        return alignToCodePoint(document, raw)
    }

    /** Manual single-tap paging: move window forward by one screen length without touching playback. */
    fun forwardStart(document: BookDocument, currentStart: Int, pageChars: Int): Int {
        val raw = (currentStart + pageChars.coerceAtLeast(1)).coerceIn(0, document.textLength)
        return alignToCodePoint(document, raw)
    }

    private fun alignToCodePoint(document: BookDocument, requested: Int): Int {
        val at = requested.coerceIn(0, document.textLength)
        if (document.paragraphs.isEmpty()) return 0
        val paragraph = document.paragraphs[paragraphIndex(document, at)]
        var local = (at - paragraph.start).coerceIn(0, paragraph.text.length)
        if (local < paragraph.text.length && paragraph.text[local].isLowSurrogate() && local > 0 && paragraph.text[local - 1].isHighSurrogate()) local--
        return paragraph.start + local
    }
}
