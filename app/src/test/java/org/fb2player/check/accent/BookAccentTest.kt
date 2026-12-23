package org.fb2player.check.accent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class BookAccentTest {
    @Test
    fun renderPlusAndAcuteModes() {
        assertEquals("зам+ок и з+амок", BookAccent.render("зам+ок и з+амок", BookAccent.Mode.PLUS))
        assertEquals("замо\u0301к и за\u0301мок", BookAccent.render("зам+ок и з+амок", BookAccent.Mode.ACUTE))
    }

    @Test
    fun editsTransferStressAndYoKeepingCase() {
        val src = "Зеленый замок стоял на горе."
        val accented = listOf("зелёный з+амок сто+ял на гор+е.")
        val edits = BookAccent.edits(src, accented)
        assertEquals("Зелёный за\u0301мок стоя\u0301л на горе\u0301.", BookAccent.apply(src, edits, BookAccent.Mode.ACUTE))
    }

    @Test
    fun editsHomographFilterSkipsNonHomographs() {
        val src = "Замок стоял на горе."
        val accented = listOf("з+амок сто+ял на гор+е.")
        val edits = BookAccent.edits(src, accented) { it == "замок" }
        assertEquals("За\u0301мок стоял на горе.", BookAccent.apply(src, edits, BookAccent.Mode.ACUTE))
    }

    @Test
    fun editsMonosyllabicWordsHaveNoStress() {
        val src = "Он и я дом."
        val accented = listOf("+он +и +я д+ом.")
        val edits = BookAccent.edits(src, accented)
        assertEquals("Он и я дом.", BookAccent.apply(src, edits, BookAccent.Mode.ACUTE))
    }

    @Test
    fun fb2SupportsCancellation() {
        val xml = "<?xml version=\"1.0\" encoding=\"windows-1251\"?><FictionBook><description/><body><p>Первый абзац</p><p>Второй</p></body></FictionBook>"
        val result = BookAccent.fb2(xml, BookAccent.Mode.ACUTE, hardE = false, abbr = true, progress = { i, _ -> i == 0 }) { listOf(it) }
        assertNull(result)
    }

    @Test
    fun fb2RewritesEncodingToUtf8AndKeepsMarkup() {
        val xml = "<?xml version=\"1.0\" encoding=\"windows-1251\"?><FictionBook><description><title-info><book-title>Замок</book-title></title-info></description><body><p>Старый <b>замок</b>.</p></body></FictionBook>"
        val result = BookAccent.fb2(xml, BookAccent.Mode.ACUTE, hardE = false, abbr = true, progress = { _, _ -> true }) { listOf("ст+арый з+амок.") }!!
        assertTrue(result.contains("encoding=\"utf-8\""))
        assertTrue(result.contains("<book-title>Замок</book-title>"))
        assertTrue(result.contains("Ста\u0301рый <b>за\u0301мок</b>."))
    }

    @Test
    fun writeFb2ZipCreatesValidZipWithFb2Entry() {
        val xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?><FictionBook/>"
        val out = ByteArrayOutputStream()
        BookAccent.writeFb2Zip(xml, "book (ударения)", out)
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            val entry = zip.nextEntry!!
            assertEquals("book (ударения).fb2", entry.name)
            assertEquals(xml, zip.readBytes().toString(Charsets.UTF_8))
        }
    }

    @Test
    fun bookSourceStripsHtmlAndDecodesEntities() {
        assertEquals("Привет — мир!\n", BookSource.strip("<p>Привет &mdash; <b>мир</b>!</p>"))
    }
}
