package org.fb2player.library

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LibraryTest {
    private val fixtures = File(System.getProperty("projectRoot"), "test-data/books")
    private fun fixture(name: String) = File(fixtures, name)
    private fun decode(s: String) = String(Base64.getDecoder().decode(s), Charsets.UTF_8)
    @Test fun windowsGoldenAndMappings() {
        val prep = TextPreparation()
        javaClass.getResourceAsStream("/windows-golden.tsv")!!.bufferedReader().useLines { lines -> lines.forEach { line ->
            val fields = line.split('\t'); val source = decode(fields[0])
            val expected = fields.drop(1).map { val (lang, text) = it.split(':', limit = 2); lang.uppercase() to decode(text) }
            val actual = prep.prepare(source, 17, 100000)
            // Deliberate bug fix: standalone numeric/punctuation paragraphs route to Russian.
            if (source.isNotEmpty() && expected.isEmpty()) assertEquals(source, actual.joinToString("") { it.text })
            else assertEquals(source, expected, actual.map { it.language.name to it.text })
            actual.forEach { fragment ->
                assertEquals(0, fragment.mappings.first().output.start)
                assertEquals(fragment.text.length, fragment.mappings.last().output.endExclusive)
                fragment.mappings.forEach { m ->
                    assertTrue(m.source.start >= 17); assertTrue(m.source.endExclusive <= 17 + source.length)
                    if (!m.replacement) assertEquals(source.substring(m.source.start - 17, m.source.endExclusive - 17), fragment.text.substring(m.output.start, m.output.endExclusive))
                }
            }
        } }
        val expanded = prep.prepare("API").single()
        assertEquals("вай фай", prep.prepare("WiFi ").single().text)
        assertEquals(SpeechLanguage.RU, prep.prepare("WiFi ").single().language)
        assertEquals("Wi", prep.prepare("Wi").single().text)
        assertEquals("мак", prep.prepare("MAC").single().text)
        assertEquals("эф пи эс", prep.prepare("FPS").single().text)
        assertEquals("ю ай/ю икс", prep.prepare("UI/UX").single().text)
        assertEquals(SourceRange(0, 3), expanded.sourceAt(2))
        val long = prep.prepare("Русский текст с H и 😀. ".repeat(200), maxFragmentChars = 32)
        assertTrue(long.all { it.text.length <= 32 && !Character.isLowSurrogate(it.text.first()) && !Character.isHighSurrogate(it.text.last()) })
        assertEquals(prep.prepare("Русский текст с H и 😀. ".repeat(200), maxFragmentChars = 100000).joinToString("") { it.text }, long.joinToString("") { it.text })
    }
    @Test fun encodingsChaptersAndNotes() {
        for (name in listOf("short-utf8.fb2", "short-cp1251.fb2", "long-utf8.fb2")) {
            val book = fixture(name).inputStream().use { Fb2Parser().parse(it) }
            assertTrue(book.metadata.title.isNotBlank())
            assertEquals(3, book.chapters.size)
            assertEquals(book.chapters[0].id, book.chapters[1].parentId)
            assertFalse(book.paragraphs.any { "Тестовая сноска" in it.text })
            assertEquals("#note1", book.paragraphs.flatMap { it.references }.single().target)
            book.paragraphs.zipWithNext().forEach { (a, b) -> assertEquals(a.start + a.text.length + 1, b.start) }
            val joined = book.paragraphs.joinToString("\n") { it.text }
            assertTrue(joined.indexOf("начало, середина, конец") < joined.indexOf("Это вторая глава"))
            assertTrue(joined.contains("амперсанд &"))
        }
    }
    @Test fun zipSelectionPersistenceAndSourceDeletion() {
        val dir = Files.createTempDirectory("fb2-library").toFile()
        try {
            val library = BookLibrary(dir)
            val source = File(dir, "source.zip"); fixture("multiple.zip").copyTo(source)
            val id = library.stage(source.name, source.inputStream()).use { pending ->
                assertEquals(listOf("one/book.fb2", "two/book.fb2"), pending.candidates.map { it.key })
                library.importBook(pending, pending.candidates[1].key).id
            }
            source.delete()
            val doc = library.load(id); val p = doc.paragraphs[3]
            val pos = ReadingPosition(id, p.chapterId, p.start + 2)
            library.savePosition(pos)
            assertEquals(pos, BookLibrary(dir).open(id).second)
            assertEquals("Вторая книга в архиве", BookLibrary(dir).list().single().metadata.title)
            library.stage("same.fb2", libraryFile(dir, id).inputStream()).use { assertEquals(id, library.importBook(it, it.candidates.single().key).id) }
            assertEquals(pos, library.open(id).second)
            assertEquals(1, library.list().size)
            assertTrue(File(dir, "staging").listFiles()!!.isEmpty())
        } finally { dir.deleteRecursively() }
    }
    @Test fun placesSurviveSchemaOneReimportAndNavigationProtectsUtf16() {
        val dir = Files.createTempDirectory("fb2-places").toFile()
        try {
            val library = BookLibrary(dir)
            val entry = library.stage("book.fb2", fixture("short-utf8.fb2").inputStream()).use { library.importBook(it, it.candidates.single().key) }
            val doc = library.load(entry.id)
            val p = doc.paragraphs[2]
            val origin = ReadingPosition(entry.id, p.chapterId, p.start)
            library.savePosition(origin)
            val oldIndex = File(dir, "books/${entry.id}.properties").readBytes()
            val bookmark = library.addPlace(origin, "Место 😀")
            library.addPlace(origin, "До перехода", true)
            library.addPlace(origin, "Повтор", true)
            assertEquals(1, library.places(entry.id, true).size)
            assertArrayEquals(oldIndex, File(dir, "books/${entry.id}.properties").readBytes())
            val reopened = BookLibrary(dir)
            assertEquals(bookmark, reopened.places(entry.id).single())
            assertEquals(origin, reopened.open(entry.id).second)
            reopened.stage("same.fb2", libraryFile(dir, entry.id).inputStream()).use { reopened.importBook(it, it.candidates.single().key) }
            assertEquals(bookmark, reopened.places(entry.id).single())
            repeat(205) { n -> reopened.addPlace(ReadingPosition(entry.id, doc.paragraphAt(n % doc.textLength).chapterId, n % doc.textLength), history = true) }
            assertEquals(200, reopened.places(entry.id, true).size)
            reopened.removePlace(entry.id, bookmark.id)
            assertTrue(BookLibrary(dir).places(entry.id).isEmpty())
            assertEquals(200, BookLibrary(dir).places(entry.id, true).size)
            File(dir, "books/${entry.id}.1234.tmp").writeText("tmp")
            reopened.removeBook(entry.id)
            assertTrue(BookLibrary(dir).list().isEmpty())
            assertFalse(File(dir, "books/${entry.id}.fb2").exists())
            assertFalse(File(dir, "books/${entry.id}.properties").exists())
            assertFalse(File(dir, "books/${entry.id}.places").exists())
            assertFalse(File(dir, "books/${entry.id}.1234.tmp").exists())
            val synthetic = BookDocument(BookMetadata("", emptyList(), ""), listOf(
                Chapter("a", null, "A", 0, 2004), Chapter("b", "a", "B", 1000, 2004), Chapter("empty", null, "", 2004, 2004)),
                listOf(Paragraph("a", 0, "a".repeat(900) + "😀" + "b".repeat(1102))))
            assertEquals(900, BookNavigation.minute(synthetic, 1, 1, 1f))
            assertEquals(1800, BookNavigation.minute(synthetic, 0, 1, 2f))
            assertEquals(0, BookNavigation.minute(synthetic, 10, -1, 1f))
            assertEquals(1000, BookNavigation.chapter(synthetic, 0, 1))
            assertEquals(0, BookNavigation.chapter(synthetic, 1000, -1))
            assertEquals(1000, BookNavigation.chapter(synthetic, 1000, 1))
        } finally { dir.deleteRecursively() }
    }
    private fun libraryFile(dir: File, id: String) = File(dir, "books/$id.fb2")
    @Test fun emptySectionsUtf16AndBlockLimits() {
        val xml = """<?xml version="1.0" encoding="UTF-16"?><FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0"><body><section><p>A &amp; B 😀</p></section><section/></body></FictionBook>"""
        val book = Fb2Parser().parse(xml.toByteArray(Charsets.UTF_16).inputStream())
        assertEquals("A & B 😀", book.paragraphs.single().text)
        assertTrue(book.chapters.all { it.start <= it.endExclusive && it.endExclusive <= book.textLength })
        assertThrows(BookImportException::class.java) { Fb2Parser(ImportLimits(maxParagraphChars = 3)).parse(xml.toByteArray(Charsets.UTF_16).inputStream()) }
        val dir = Files.createTempDirectory("fb2-recovery").toFile()
        try {
            val library = BookLibrary(dir)
            val abandoned = File(dir, "staging/import-abandoned.tmp").apply { writeText("partial") }
            library.clearAbandonedImports()
            assertFalse(abandoned.exists())
        } finally { dir.deleteRecursively() }
    }
    @Test fun hostileAndBrokenInputsLeaveNoBooks() {
        val dir = Files.createTempDirectory("fb2-invalid").toFile()
        try {
            val library = BookLibrary(dir)
            for (name in listOf("broken.fb2", "broken.zip", "no-books.zip")) {
                assertThrows(Exception::class.java) { library.stage(name, fixture(name).inputStream()).use { library.importBook(it, it.candidates.single().key) } }
            }
            val xml = """<?xml version="1.0"?><!DOCTYPE FictionBook [<!ENTITY x SYSTEM "file:///etc/passwd">]><FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0"><body><section><p>&x;</p></section></body></FictionBook>"""
            assertThrows(BookImportException::class.java) { Fb2Parser().parse(xml.byteInputStream()) }
            assertThrows(BookImportException::class.java) { Fb2Parser(ImportLimits(maxTextChars = 10)).parse(fixture("short-utf8.fb2").inputStream()) }
            assertThrows(BookImportException::class.java) { BookLibrary(dir, ImportLimits(maxSourceBytes = 10)).stage("large", fixture("short-utf8.fb2").inputStream()) }
            val zip = File(dir, "many.zip")
            ZipOutputStream(zip.outputStream()).use { z -> repeat(3) { z.putNextEntry(ZipEntry("$it.fb2")); z.write(byteArrayOf(1)); z.closeEntry() } }
            assertThrows(BookImportException::class.java) { BookLibrary(dir, ImportLimits(maxZipEntries = 2)).stage("many.zip", zip.inputStream()) }
            assertTrue(library.list().isEmpty())
            assertTrue(File(dir, "staging").listFiles()!!.isEmpty())
        } finally { dir.deleteRecursively() }
    }
    @Test fun realBooksPreserveOrderAndHaveBoundedFragments() {
        val real = File(System.getProperty("projectRoot"), "test-data/real-books").listFiles().orEmpty()
        assertTrue(real.isNotEmpty())
        val dir = Files.createTempDirectory("fb2-real").toFile()
        try {
            val library = BookLibrary(dir)
            real.forEach { file -> library.stage(file.name, file.inputStream()).use { pending ->
                val entry = library.importBook(pending, pending.candidates.single().key)
                val doc = library.load(entry.id)
                assertTrue(doc.paragraphs.size > 100)
                val prep = TextPreparation()
                doc.paragraphs.forEach { p ->
                    val fragments = prep.prepare(p.text, p.start)
                    assertTrue(fragments.isNotEmpty())
                    assertEquals(p.start, fragments.first().mappings.first().source.start)
                    assertEquals(p.start + p.text.length, fragments.last().mappings.last().source.endExclusive)
                }
            } }
        } finally { dir.deleteRecursively() }
    }
}
