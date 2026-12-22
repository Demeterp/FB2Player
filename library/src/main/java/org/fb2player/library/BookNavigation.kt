package org.fb2player.library

/** Text-only navigation; no synthesis or audio index. */
object BookNavigation {
    fun offset(document: BookDocument, requested: Int): Int {
        var at = requested.coerceIn(0, document.textLength)
        val p = document.paragraphAt(at)
        val local = at - p.start
        if (local < p.text.length && Character.isLowSurrogate(p.text[local])) at--
        return at
    }
    fun chapters(document: BookDocument) = document.chapters.filter { it.start < it.endExclusive }.distinctBy { it.start }.sortedBy { it.start }
    fun chapter(document: BookDocument, source: Int, direction: Int): Int {
        val starts = chapters(document).map { it.start }
        return if (direction > 0) starts.firstOrNull { it > source } ?: source
        else starts.lastOrNull { it < source } ?: source
    }
    /** Approximation: 900 source UTF-16 units per minute at 1x, adjusted by playback speed. */
    fun minute(document: BookDocument, source: Int, direction: Int, speed: Float): Int =
        offset(document, source + (900 * speed.coerceIn(0.5f, 2f)).toInt() * direction.coerceIn(-1, 1))
}

data class SavedPlace(val id: String, val position: ReadingPosition, val createdMs: Long, val label: String)
