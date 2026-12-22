package org.fb2player.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AndroidLibraryTest {
    @Test fun androidParserDictionaryZipAndDurability() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val root = File(instrumentation.targetContext.cacheDir, "library-test-${System.nanoTime()}")
        try {
            val library = BookLibrary(root)
            for (name in listOf("short-utf8.fb2", "short-cp1251.fb2", "single.fb2.zip")) {
                library.stage(name, instrumentation.context.assets.open(name)).use { pending ->
                    val entry = library.importBook(pending, pending.candidates.single().key)
                    val document = library.load(entry.id)
                    assertEquals(3, document.chapters.size)
                    assertTrue(document.paragraphs.any { "амперсанд &" in it.text })
                    val p = document.paragraphs[2]
                    val position = ReadingPosition(entry.id, p.chapterId, p.start + 1)
                    library.savePosition(position)
                    assertEquals(position, BookLibrary(root).open(entry.id).second)
                    assertTrue(library.fragments(document, 1).isNotEmpty())
                }
            }
            assertEquals(2, library.list().size)
            assertEquals("аш фау вэ", TextPreparation().prepare("Русский текст: H V W").joinToString("") { it.text }.substringAfter(": "))
            assertEquals("Русский текст: 𐐀API", TextPreparation().prepare("Русский текст: 𐐀API").joinToString("") { it.text })
            val xml = """<!DOCTYPE FictionBook [<!ENTITY x SYSTEM "https://example.invalid/">]><FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0"><body><section><p>&x;</p></section></body></FictionBook>"""
            assertThrows(BookImportException::class.java) { Fb2Parser().parse(xml.byteInputStream()) }
        } finally { root.deleteRecursively() }
    }
}
