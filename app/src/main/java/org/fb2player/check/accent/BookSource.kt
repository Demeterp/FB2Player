package org.fb2player.check.accent

import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream

/**
 * Текст книги для обёртки txt/epub в простой fb2 (порт из ruvoice-tts Book.kt).
 */
object BookSource {
    fun text(bytes: ByteArray): String {
        if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) return zip(bytes)
        val s = decode(bytes)
        return if ("<FictionBook" in s.take(2000)) fb2(s) else s
    }

    private fun fb2(s: String) = strip(s.replace(fb2Skip, ""))

    /**
     * Кодировка из заголовка XML (fb2 часто в cp1251), иначе UTF-8 или cp1251.
     * Управляющие символы, запрещённые в XML, удаляются; NUL становится переводом строки.
     */
    fun decode(bytes: ByteArray): String {
        val head = String(bytes, 0, minOf(bytes.size, 200), Charsets.ISO_8859_1)
        val enc = encRe.find(head)?.groupValues?.get(1)
        val s = try {
            if (enc != null) String(bytes, charset(enc)) else decodeUtf8OrCp1251(bytes)
        } catch (_: Exception) {
            decodeUtf8OrCp1251(bytes)
        }
        return s.replace('\u0000', '\n').replace(controlRe, "")
    }

    private fun decodeUtf8OrCp1251(bytes: ByteArray): String = try {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
    } catch (_: Exception) {
        String(bytes, Charset.forName("windows-1251"))
    }

    /** epub — главы по spine из .opf; без .opf и для fb2.zip — порядок архива. */
    private fun zip(bytes: ByteArray): String = buildString {
        val files = LinkedHashMap<String, ByteArray>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.forEach { e ->
                val ext = e.name.lowercase().substringAfterLast('.')
                if (ext in setOf("xhtml", "html", "htm", "fb2", "opf")) files[e.name] = zip.readBytes()
            }
        }
        val order = spine(files) ?: files.keys.toList()
        for (name in order) {
            val b = files[name] ?: continue
            when (name.lowercase().substringAfterLast('.')) {
                "xhtml", "html", "htm" -> append(strip(decode(b))).append('\n')
                "fb2" -> append(fb2(decode(b))).append('\n')
            }
        }
    }

    private fun spine(files: Map<String, ByteArray>): List<String>? {
        val (opfName, opfBytes) = files.entries.firstOrNull { it.key.lowercase().endsWith(".opf") } ?: return null
        val opf = decode(opfBytes)
        val dir = opfName.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        val hrefs = itemRe.findAll(opf).mapNotNull { m ->
            val id = attr(m.value, "id"); val href = attr(m.value, "href")
            if (id != null && href != null) id to href else null
        }.toMap()
        val order = itemrefRe.findAll(opf).mapNotNull { attr(it.value, "idref")?.let(hrefs::get) }
            .map { href -> java.net.URLDecoder.decode(href.substringBefore('#'), "UTF-8") }
            .map { href -> normalize(dir + href) }.toList()
        return order.takeIf { it.isNotEmpty() }
    }

    private fun attr(tag: String, name: String) =
        Regex("\\s$name\\s*=\\s*[\"']([^\"']*)[\"']").find(tag)?.groupValues?.get(1)

    private fun normalize(path: String): String {
        val out = ArrayList<String>()
        for (p in path.split('/')) when (p) {
            "", "." -> {}
            ".." -> if (out.isNotEmpty()) out.removeAt(out.size - 1)
            else -> out += p
        }
        return out.joinToString("/")
    }

    private val itemRe = Regex("<(?:\\w+:)?item\\b[^>]*>")
    private val itemrefRe = Regex("<(?:\\w+:)?itemref\\b[^>]*>")

    fun strip(html: String): String = html.replace(skipRe, "").replace(breakRe, "\n").replace(tagRe, "")
        .replace(entityRe) { m -> entity(m.groupValues[1]) ?: m.value }

    fun entity(e: String): String? = when {
        e.startsWith("#x") -> e.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
        e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) }
        else -> entities[e]
    }

    private val encRe = Regex("encoding=[\"']([^\"']+)")
    private val controlRe = Regex("[\\x01-\\x08\\x0B\\x0C\\x0E-\\x1F\\uFFFE\\uFFFF]")
    private val fb2Skip = Regex("<(description|binary|body name=\"(notes|comments)\")[\\s\\S]*?</(description|binary|body)>")
    private val skipRe = Regex("<(head|style|script)\\b[\\s\\S]*?</\\1>|<!--[\\s\\S]*?-->", RegexOption.IGNORE_CASE)
    private val breakRe = Regex("</(p|v|div|h[1-6]|li|title|subtitle|text-author|tr)>|<br\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val tagRe = Regex("<[^>]+>")
    val entityRe = Regex("&(#x?[0-9a-fA-F]+|[a-zA-Z]+);")
    private val entities = mapOf(
        "lt" to "<", "gt" to ">", "amp" to "&", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "mdash" to "—", "ndash" to "–", "laquo" to "«", "raquo" to "»", "hellip" to "…", "shy" to ""
    )
}
