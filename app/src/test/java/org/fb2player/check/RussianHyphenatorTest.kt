package org.fb2player.check

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class RussianHyphenatorTest {
    private fun loadHyphenator(): RussianHyphenator {
        val file = listOf(
            File("src/main/assets/hyphenation/ru.pattern"),
            File("app/src/main/assets/hyphenation/ru.pattern")
        ).first { it.exists() }
        return file.inputStream().use { RussianHyphenator.parse(it) }
    }

    @Test fun parsesPatternsAndHyphenatesRussianWords() {
        val h = loadHyphenator()
        val word = "достопримечательность"
        val pts = h.hyphenationPoints(word)
        assertEquals(word.length, pts.size)
        assertTrue("Expected at least one hyphenation point in $word", pts.any { it })
        assertFalse("Should not break after first char", pts[0])
        assertFalse("Should not leave single char at end", pts[word.length - 2])

        val longWord = "рентгеноэлектрокардиографический"
        val longPts = h.hyphenationPoints(longWord)
        assertTrue("Expected multiple breaks in $longWord", longPts.count { it } >= 5)
    }

    @Test fun insertsHyphenOnlyWhenSpaceExceedsThresholdAndKeepsExactMapping() {
        val h = loadHyphenator()
        val source = "слова: достопримечательность, электропромышленность"
        // Fixed width = 10f per char, line width = 200f (20 chars), threshold = 50f (5 chars).
        val res = HyphenatedText.format(
            source = source,
            widthPx = 200,
            maxLines = 10,
            thresholdPx = 50f,
            hyphenator = h,
            measureWidth = { it.length * 10f }
        )
        assertTrue("Expected hyphenated line break in:\n${res.display}", res.display.contains("-\n"))
        assertEquals(0, res.toDisplay(0))
        assertEquals(source.length, res.endOrig)
        // Mapping must be monotonically non-decreasing.
        for (i in 1..source.length) {
            assertTrue("origToDisplay not monotonic at $i", res.origToDisplay[i] >= res.origToDisplay[i - 1])
        }
        for (i in 1 until res.displayToOrig.size) {
            assertTrue("displayToOrig not monotonic at $i", res.displayToOrig[i] >= res.displayToOrig[i - 1])
        }
    }

    @Test fun doesNotHyphenateWhenFreeSpaceIsSmall() {
        val h = loadHyphenator()
        val source = "один два три четыре пять шесть"
        // 13 chars = 130f, next word fits closely within 150f (free = 20f <= 50f).
        val res = HyphenatedText.format(
            source = source,
            widthPx = 150,
            maxLines = 10,
            thresholdPx = 50f,
            hyphenator = h,
            measureWidth = { it.length * 10f }
        )
        assertFalse("Should not hyphenate short words with small free space:\n${res.display}", res.display.contains("-\n"))
    }

    @Test fun doesNotHyphenateWordsWithFiveOrFewerLetters() {
        val h = loadHyphenator()
        assertFalse("слова must not hyphenate", h.hyphenationPoints("слова").any { it })
        assertFalse("книга must not hyphenate", h.hyphenationPoints("книга").any { it })
        assertFalse("дом must not hyphenate", h.hyphenationPoints("дом").any { it })

        // Even with huge free space, "слова:" (5 letters + punctuation) must move whole to next line.
        val source = "аааааааа слова: конец"
        val res = HyphenatedText.format(
            source = source,
            widthPx = 140,
            maxLines = 10,
            thresholdPx = 10f,
            hyphenator = h,
            measureWidth = { it.length * 10f }
        )
        assertFalse("Expected 'слова:' not to be hyphenated in:\n${res.display}", res.display.contains("-\n"))
    }
}
