package org.fb2player.library

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream

/** Streaming, namespace-aware XML. Does not resolve DTDs or fetch external resources. */
class Fb2Parser(private val limits: ImportLimits = ImportLimits()) {
    fun parse(input: InputStream): BookDocument = try { parseXml(input) }
        catch (e: BookImportException) { throw e }
        catch (e: Exception) { throw BookImportException("Повреждённый или неподдерживаемый FB2", e) }

    private fun parseXml(input: InputStream): BookDocument {
        val p = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
        if (p.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)) p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        p.setInput(LimitedInput(input, limits.maxExpandedBytes), null)
        val path = mutableListOf<String>()
        val paragraphs = mutableListOf<Paragraph>()
        data class Section(val id: String, val parent: String?, var title: String, val start: Int, var end: Int = start)
        val sections = mutableListOf<Section>()
        val stack = mutableListOf<Section>()
        var title = ""; var lang = ""; val authors = mutableListOf<String>(); var author = mutableListOf<String>()
        var bodyDepth = -1; var mainBody = false; var bodyCount = 0
        var blockDepth = -1; var blockTag = ""; var blockTitle = false
        var block = StringBuilder(); var meta = StringBuilder(); var metaTag: String? = null
        var position = 0; var totalChars = 0; var root = false
        val refs = mutableListOf<NoteReference>(); var refStart = -1; var refTarget = ""
        val ns = "http://www.gribuser.ru/xml/fictionbook/2.0"
        fun fail(message: String): Nothing = throw BookImportException(message)
        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.DOCDECL -> fail("DTD и внешние сущности запрещены")
                XmlPullParser.ENTITY_REF -> {
                    val value = p.text ?: fail("Неизвестная XML-сущность")
                    if (blockDepth >= 0) block.append(value)
                    if (metaTag != null) meta.append(value)
                }
                XmlPullParser.START_TAG -> {
                    if (p.depth > limits.maxDepth) fail("Слишком глубокая структура XML")
                    if (!root) {
                        if (p.name != "FictionBook" || p.namespace != ns) fail("Ожидался FB2 с пространством имён FictionBook")
                        root = true
                    }
                    val name = p.name
                    path += name
                    if (p.namespace != ns) fail("Неподдерживаемое пространство имён элемента")
                    if (name == "body" && p.depth == 2) {
                        bodyDepth = p.depth
                        // Named notes/comments bodies are kept outside the reading sequence.
                        mainBody = p.getAttributeValue(null, "name").isNullOrEmpty()
                        if (mainBody) bodyCount++
                    }
                    if (mainBody && name == "section") {
                        val section = Section("section-${sections.size}", stack.lastOrNull()?.id, "", position)
                        sections += section; stack += section
                    }
                    if (mainBody && name in setOf("p", "v", "subtitle", "text-author", "th", "td")) {
                        if (blockDepth >= 0) fail("Вложенные текстовые блоки не поддерживаются")
                        blockDepth = p.depth; blockTag = name; blockTitle = "title" in path
                        block = StringBuilder(); refs.clear()
                    }
                    if (mainBody && name == "empty-line" && blockDepth < 0 && paragraphs.isNotEmpty()) {
                        // Paragraph boundaries already carry one canonical newline.
                    }
                    if (blockDepth >= 0 && name == "a" && p.getAttributeValue(null, "type") == "note") {
                        refStart = block.length
                        refTarget = p.getAttributeValue("http://www.w3.org/1999/xlink", "href") ?: ""
                    }
                    val inTitleInfo = path.take(3) == listOf("FictionBook", "description", "title-info")
                    if (inTitleInfo && name == "author") author = mutableListOf()
                    if (inTitleInfo && name in setOf("book-title", "lang", "first-name", "middle-name", "last-name", "nickname")) {
                        metaTag = name; meta = StringBuilder()
                    }
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.IGNORABLE_WHITESPACE -> {
                    totalChars += p.text.length
                    if (totalChars > limits.maxTextChars) fail("Превышен лимит текста FB2")
                    if (blockDepth >= 0) block.append(p.text)
                    if (metaTag != null) meta.append(p.text)
                }
                XmlPullParser.END_TAG -> {
                    val name = p.name
                    if (metaTag == name) {
                        val value = meta.toString().trim()
                        when (name) { "book-title" -> title = value; "lang" -> lang = value; else -> if (value.isNotEmpty()) author += value }
                        metaTag = null
                    }
                    if (name == "author" && path.take(3) == listOf("FictionBook", "description", "title-info") && author.isNotEmpty()) authors += author.joinToString(" ")
                    if (name == "a" && refStart >= 0) {
                        refs += NoteReference(refTarget, SourceRange(position + refStart, position + block.length)); refStart = -1
                    }
                    if (p.depth == blockDepth && name == blockTag) {
                        // Preserve text inside a block, including inline spaces and note markers.
                        val text = block.toString()
                        if (text.isNotBlank()) {
                            if (paragraphs.size >= limits.maxParagraphs) fail("Слишком много абзацев")
                            paragraphs += Paragraph(stack.lastOrNull()?.id, position, text, refs.toList())
                            position += text.length + 1
                            if (blockTitle) stack.lastOrNull()?.let { it.title = (it.title + " " + text).trim() }
                        }
                        blockDepth = -1
                    }
                    if (mainBody && name == "section") {
                        val s = stack.removeAt(stack.lastIndex); s.end = position
                    }
                    if (p.depth == bodyDepth && name == "body") { mainBody = false; bodyDepth = -1 }
                    path.removeAt(path.lastIndex)
                }
            }
            if (block.length > limits.maxParagraphChars || meta.length > limits.maxParagraphChars) fail("Слишком длинный текстовый блок")
            event = p.nextToken()
        }
        if (!root || bodyCount == 0 || paragraphs.isEmpty() || path.isNotEmpty()) fail("Нет основного текста книги")
        return BookDocument(BookMetadata(title.ifBlank { "Без названия" }, authors, lang),
            sections.map { Chapter(it.id, it.parent, it.title.ifBlank { "Раздел ${it.id.substringAfter('-').toInt() + 1}" }, minOf(it.start, position - 1), minOf(it.end, position - 1)) }, paragraphs)
    }
}

internal class LimitedInput(input: InputStream, private val limit: Long) : java.io.FilterInputStream(input) {
    private var count = 0L
    private fun add(n: Int) { if (n > 0) { count += n; if (count > limit) throw BookImportException("Превышен лимит размера файла") } }
    override fun read(): Int = `in`.read().also { if (it >= 0) add(1) }
    override fun read(b: ByteArray, off: Int, len: Int): Int = `in`.read(b, off, len).also { add(it) }
    override fun skip(n: Long): Long { val buffer = ByteArray(8192); var left = n; while (left > 0) { val got = read(buffer, 0, minOf(left, buffer.size.toLong()).toInt()); if (got < 0) break; left -= got }; return n - left }
}
