package org.fb2player.check

import org.fb2player.library.*
import org.junit.Assert.*
import org.junit.Test

class ReaderTextWindowTest {
    private fun document(vararg paragraphs: String): BookDocument {
        var start = 0
        return BookDocument(BookMetadata("Title", emptyList(), "ru"), emptyList(), paragraphs.map {
            Paragraph(null, start, it).also { start += it.text.length + 1 }
        })
    }

    @Test fun previewFillsFromFollowingParagraphsInSourceCoordinates() {
        val doc = document("Первый.", "Second paragraph.", "Третий 😀 абзац.")
        val source = doc.paragraphs.joinToString("\n") { it.text }
        for (start in source.indices.filter { !source[it].isLowSurrogate() }) {
            val slice = ReaderTextWindow.slice(doc, start, 12)
            assertEquals(start, slice.start)
            assertEquals(source.substring(start, slice.end), slice.text)
            assertTrue(slice.text.length <= 12)
            assertFalse(slice.text.lastOrNull()?.isHighSurrogate() == true)
        }
        assertEquals("\nSecond", ReaderTextWindow.slice(doc, 7, 7).text)
        assertEquals(source, ReaderTextWindow.slice(doc, 0).text)
    }

    @Test fun previewsAreBoundedAndNeverSplitSurrogatePairs() {
        val doc = document("а😀".repeat(50000), "конец")
        assertEquals("а", ReaderTextWindow.slice(doc, 0, 2).text)
        assertEquals(1, ReaderTextWindow.slice(doc, 2, 2).start)
        assertEquals("😀", ReaderTextWindow.slice(doc, 2, 2).text)
        assertTrue(ReaderTextWindow.slice(doc, 0).text.length <= 8192)
        assertEquals("", ReaderTextWindow.slice(doc, doc.textLength).text)
        val many = document(*(0..5000).map { "Абзац $it" }.toTypedArray())
        for (index in many.paragraphs.indices step 17) {
            assertEquals(index, ReaderTextWindow.paragraphIndex(many, many.paragraphs[index].start))
        }
    }

    @Test fun windowIsStationaryUntilBottomLineAndFollowsNavigation() {
        for (offset in listOf(100, 101, 200, 449)) {
            assertEquals(100, ReaderTextWindow.nextStart(100, 500, 450, offset, 2000))
        }
        assertEquals(450, ReaderTextWindow.nextStart(100, 500, 450, 450, 2000))
        assertEquals(1700, ReaderTextWindow.nextStart(100, 500, 450, 1700, 2000))
        assertEquals(50, ReaderTextWindow.nextStart(100, 500, 450, 50, 2000))
        assertEquals(1800, ReaderTextWindow.nextStart(1800, 2000, 1950, 2000, 2000))
        assertEquals(1600, ReaderTextWindow.nextStart(100, 500, 450, 2000, 2000))
        // A one-line landscape window stays still until its end, avoiding per-tick replacement.
        assertEquals(100, ReaderTextWindow.nextStart(100, 150, 100, 120, 2000))
        assertEquals(150, ReaderTextWindow.nextStart(100, 150, 100, 150, 2000))
    }
}
