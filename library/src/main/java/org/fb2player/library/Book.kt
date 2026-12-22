package org.fb2player.library

data class BookMetadata(val title: String, val authors: List<String>, val language: String)
data class Chapter(val id: String, val parentId: String?, val title: String, val start: Int, val endExclusive: Int)
data class NoteReference(val target: String, val range: SourceRange)
data class Paragraph(val chapterId: String?, val start: Int, val text: String, val references: List<NoteReference> = emptyList())
data class BookDocument(val metadata: BookMetadata, val chapters: List<Chapter>, val paragraphs: List<Paragraph>) {
    val textLength: Int get() = paragraphs.lastOrNull()?.let { it.start + it.text.length } ?: 0
    fun paragraphAt(offset: Int): Paragraph {
        require(offset in 0..textLength)
        return paragraphs.last { it.start <= offset }
    }
}
/** Durable position is independent of voice, speed, normalized text and audio cache. */
data class ReadingPosition(val bookId: String, val chapterId: String?, val sourceOffset: Int)
data class AudioResumePoint(val fragmentId: String, val preparationVersion: Int, val offsetMs: Long)
data class LibraryEntry(val id: String, val metadata: BookMetadata, val sourceName: String, val lastOpenedMs: Long, val position: ReadingPosition)
data class ImportLimits(
    val maxSourceBytes: Long = 64L * 1024 * 1024,
    val maxExpandedBytes: Long = 64L * 1024 * 1024,
    val maxZipEntries: Int = 1024,
    val maxTextChars: Int = 8 * 1024 * 1024,
    val maxDepth: Int = 128,
    val maxParagraphs: Int = 200000,
    val maxParagraphChars: Int = 128 * 1024
) {
    init { require(maxSourceBytes > 0 && maxExpandedBytes > 0 && maxZipEntries > 0 && maxTextChars > 0 && maxDepth > 0 && maxParagraphs > 0 && maxParagraphChars > 0) }
}
class BookImportException(message: String, cause: Throwable? = null) : java.io.IOException(message, cause)
