package org.fb2player.library

enum class SpeechLanguage { RU, EN }
data class SourceRange(val start: Int, val endExclusive: Int)
data class TextMapping(val output: SourceRange, val source: SourceRange, val replacement: Boolean)
data class SpeechFragment(
    val language: SpeechLanguage, val text: String, val mappings: List<TextMapping>,
    val preparationVersion: Int = TextPreparation.VERSION
) {
    /** UTF-16 offsets; an expanded pronunciation maps to its entire original token. */
    fun sourceAt(offset: Int): SourceRange {
        require(offset in 0..text.length)
        val m = mappings.firstOrNull { offset < it.output.endExclusive } ?: mappings.last()
        return if (m.replacement) m.source else {
            val at = m.source.start + (offset - m.output.start).coerceIn(0, m.source.endExclusive - m.source.start)
            SourceRange(at, at)
        }
    }
}

/** Deterministic preparation only. No synthesis, Markdown stripping or transliteration. */
class TextPreparation {
    companion object { const val VERSION = 2 }
    private val entries = TextPreparation::class.java.getResourceAsStream("/abbreviations.tsv")!!.bufferedReader().useLines {
        it.map { line -> line.split('\t', limit = 2).let { p -> p[0] to p[1] } }.toList()
    }.sortedByDescending { it.first.length }
    private val boundary = "[\\p{L}\\p{N}_]"
    private val dictionary = Regex("(?<!$boundary)(?:${entries.joinToString("|") { Regex.escape(it.first) }})(?!$boundary)")
    private val pronunciations = entries.toMap()
    private val names = "а бэ цэ дэ е эф гэ аш и йот ка эль эм эн о пэ ку эр эс тэ у фау вэ икс и́грек зэт".split(' ')
    private data class UnitText(val text: String, val range: SourceRange, val replacement: Boolean)

    fun prepare(source: String, sourceOffset: Int = 0, maxFragmentChars: Int = 400): List<SpeechFragment> {
        require(sourceOffset >= 0 && sourceOffset <= Int.MAX_VALUE - source.length && maxFragmentChars >= 32)
        if (source.isEmpty()) return emptyList()
        // Majority is measured BEFORE dictionary expansion, exactly as in the Windows reference.
        val majority = source.count { it in 'А'..'я' || it == 'Ё' || it == 'ё' } >
            source.count { it in 'A'..'Z' || it in 'a'..'z' || it in "äöüßÄÖÜẞ" }
        val units = mutableListOf<UnitText>()
        fun unchanged(from: Int, to: Int) {
            var i = from
            while (i < to) {
                val n = Character.charCount(source.codePointAt(i))
                units += UnitText(source.substring(i, i + n), SourceRange(sourceOffset + i, sourceOffset + i + n), false)
                i += n
            }
        }
        var cursor = 0
        // JVM look-behind can see only the low surrogate of a supplementary letter.
        // Check real code points as well so Unicode token boundaries match Python.
        dictionary.findAll(source).filter { m ->
            (m.range.first == 0 || !wordBefore(source, m.range.first)) &&
                (m.range.last + 1 == source.length || !wordAfter(source, m.range.last + 1))
        }.forEach { m ->
            unchanged(cursor, m.range.first)
            units += UnitText(pronunciations.getValue(m.value), SourceRange(sourceOffset + m.range.first, sourceOffset + m.range.last + 1), true)
            cursor = m.range.last + 1
        }
        unchanged(cursor, source.length)
        if (majority) {
            val expanded = units.joinToString("") { it.text }
            var at = 0
            for (i in units.indices) {
                val u = units[i]
                if (!u.replacement && u.text.length == 1 && u.text[0].isAsciiLetter() &&
                    (at == 0 || !wordBefore(expanded, at)) &&
                    (at + 1 == expanded.length || !wordAfter(expanded, at + 1))) {
                    units[i] = u.copy(text = names[u.text[0].uppercaseChar() - 'A'], replacement = true)
                }
                at += u.text.length
            }
        }
        val text = units.joinToString("") { it.text }
        val mappings = mutableListOf<TextMapping>()
        var out = 0
        units.forEach { u ->
            val next = TextMapping(SourceRange(out, out + u.text.length), u.range, u.replacement)
            val prev = mappings.lastOrNull()
            if (prev != null && !prev.replacement && !next.replacement && prev.source.endExclusive == next.source.start) {
                mappings[mappings.lastIndex] = prev.copy(output = SourceRange(prev.output.start, next.output.endExclusive), source = SourceRange(prev.source.start, next.source.endExclusive))
            } else mappings += next
            out += u.text.length
        }
        val parts = mutableListOf<Pair<SpeechLanguage, IntRange>>()
        var begin = 0
        var language: SpeechLanguage? = null
        // Sentence boundaries matter: neutral prefixes stay with the next sentence's voice.
        val sentences = Regex("(?<=[.!?…])(?=\\s)|(?<=\\n)").split(text)
        var sentenceStart = 0
        for (sentence in sentences) {
            var current: SpeechLanguage? = null
            for (m in Regex("[\\u0400-\\u052f]+|[a-zA-ZäöüßÄÖÜẞ]+").findAll(sentence)) {
                val lang = if (m.value[0] in '\u0400'..'\u052f') SpeechLanguage.RU else SpeechLanguage.EN
                if (current != null && current != lang) {
                    parts += current to (begin until sentenceStart + m.range.first)
                    begin = sentenceStart + m.range.first
                }
                current = lang
            }
            sentenceStart += sentence.length
            if (current != null) {
                parts += current to (begin until sentenceStart)
                begin = sentenceStart
                language = current
            } else if (parts.isNotEmpty()) {
                val prev = parts.removeAt(parts.lastIndex)
                parts += prev.first to (prev.second.first until sentenceStart)
                begin = sentenceStart
            }
        }
        // Windows drops a message consisting only of digits/punctuation. Books must not lose it.
        if (parts.isEmpty()) parts += (language ?: SpeechLanguage.RU) to (0 until text.length)
        val result = mutableListOf<SpeechFragment>()
        for ((lang, range) in parts) {
            var start = range.first
            val end = range.last + 1
            while (start < end) {
                var stop = minOf(end, start + maxFragmentChars)
                if (stop < end) {
                    if (Character.isLowSurrogate(text[stop])) stop--
                    val space = text.lastIndexOf(' ', stop - 1)
                    if (space > start + maxFragmentChars / 2) stop = space + 1
                }
                val maps = mappings.filter { it.output.start < stop && it.output.endExclusive > start }.map { m ->
                    val a = maxOf(start, m.output.start); val b = minOf(stop, m.output.endExclusive)
                    TextMapping(SourceRange(a - start, b - start), if (m.replacement) m.source else
                        SourceRange(m.source.start + a - m.output.start, m.source.start + b - m.output.start), m.replacement)
                }
                result += SpeechFragment(lang, text.substring(start, stop), maps)
                start = stop
            }
        }
        return result
    }
    private fun Char.isAsciiLetter() = this in 'A'..'Z' || this in 'a'..'z'
    private fun wordBefore(s: String, at: Int) = word(s.codePointBefore(at))
    private fun wordAfter(s: String, at: Int) = word(s.codePointAt(at))
    private fun word(cp: Int) = Character.isLetterOrDigit(cp) || Character.getType(cp) == Character.LETTER_NUMBER.toInt() || Character.getType(cp) == Character.OTHER_NUMBER.toInt() || cp == 95
}
