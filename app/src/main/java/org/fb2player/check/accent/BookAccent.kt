package org.fb2player.check.accent

import android.content.Context
import org.fb2player.check.settings.RuVoicePrefs
import ru.kost.ruvoice.RussianEngine
import ru.kost.ruvoice.text.Marks
import ru.kost.ruvoice.text.Rules
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class AccentOptions(
    val plusSign: Boolean = false,
    val hardE: Boolean = false,
    val expandAbbr: Boolean = true,
    val homographsOnly: Boolean = false
)

/**
 * «Книга с ударениями» (порт из ruvoice-tts BookAccent.kt).
 * Всегда сохраняется в fb2.zip с сохранением вёрстки, сносок и обложки исходного fb2.
 */
object BookAccent {
    enum class Mode { PLUS, ACUTE }
    const val ACUTE = '\u0301'

    data class Edit(val start: Int, val end: Int, val text: String)

    fun edits(
        src: String,
        accented: List<String>,
        hardE: Boolean = false,
        abbr: Boolean = true,
        homo: ((String) -> Boolean)? = null
    ): List<Edit> {
        val words = wordRe.findAll(src).filter { Marks.key(it.value).isNotEmpty() }.toList()
        val toks = accented.flatMap { a ->
            wordRe.findAll(a).map { it.value }.filter { Marks.key(it).isNotEmpty() }.toList()
        }
        val out = ArrayList<Edit>()
        var pt = -1
        var pw = -1
        for ((ti, wj) in anchors(toks.map { Marks.key(it) }, words.map { Marks.key(it.value) }) + (toks.size to words.size)) {
            if (wj > pw + 1 && ti > pt + 1) {
                val ws = words.subList(pw + 1, wj)
                val ts = toks.subList(pt + 1, ti)
                if (!transfer(src, ws, ts, out, hardE, homo) && (abbr || !ws.all { isAbbr(it.value) })) {
                    substitute(src, ws, ts, homo)?.let { out += it }
                }
            }
            if (ti < toks.size) transfer(src, listOf(words[wj]), listOf(toks[ti]), out, hardE, homo)
            pt = ti
            pw = wj
        }
        return out
    }

    fun anchors(tk: List<String>, wk: List<String>): List<Pair<Int, Int>> {
        val n = tk.size
        val m = wk.size
        if (n.toLong() * m > MAX_CELLS) {
            val g = Marks.Matcher(wk)
            return tk.indices.mapNotNull { i -> g.next(tk[i]).takeIf { it >= 0 }?.let { i to it } }
        }
        val w = m + 1
        val dp = IntArray((n + 1) * w)
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            dp[i * w + j] = if (tk[i] == wk[j]) dp[(i + 1) * w + j + 1] + 1
            else maxOf(dp[(i + 1) * w + j], dp[i * w + j + 1])
        }
        val out = ArrayList<Pair<Int, Int>>()
        var i = 0
        var j = 0
        fun completesGlue(): Boolean {
            val pt = out.lastOrNull()?.first ?: -1
            val pw = out.lastOrNull()?.second ?: -1
            return i > pt + 1 && dp[i * w + j + 1] == dp[i * w + j] &&
                (pt + 1 until i).joinToString("") { tk[it] } == (pw + 1..j).joinToString("") { wk[it] }
        }
        while (i < n && j < m) when {
            tk[i] == wk[j] && dp[i * w + j] == dp[(i + 1) * w + j + 1] + 1 && !completesGlue() -> {
                out += i to j; i++; j++
            }
            dp[(i + 1) * w + j] > dp[i * w + j + 1] -> i++
            dp[(i + 1) * w + j] == dp[i * w + j + 1] && tk[i] != wk[j] -> i++
            else -> j++
        }
        return out
    }

    private fun transfer(
        src: String,
        ws: List<MatchResult>,
        toks: List<String>,
        out: MutableList<Edit>,
        hardE: Boolean,
        homo: ((String) -> Boolean)?
    ): Boolean {
        val pos = ws.flatMap { w -> w.value.indices.filter { w.value[it].isLetterOrDigit() }.map { w.range.first + it } }
        val tc = StringBuilder()
        val mark = ArrayList<Boolean>()
        val many = ArrayList<Boolean>()
        for (t0 in toks) {
            val t = homoOnly(t0, homo)
            val syl = t.count { it.lowercaseChar() in VOWELS } > 1
            var plus = false
            for (c in t) {
                if (c == '+') { plus = true; continue }
                if (!c.isLetterOrDigit()) continue
                tc.append(c); mark += plus; many += syl; plus = false
            }
        }
        val n = pos.size
        val m = tc.length
        if (n.toLong() * m > MAX_ALIGN) return false
        fun norm(c: Char) = c.lowercaseChar().let { if (it == 'ё' || it == 'э') 'е' else it }
        val w = m + 1
        val d = IntArray((n + 1) * w)
        for (i in 0..n) d[i * w] = i
        for (j in 0..m) d[j] = j
        for (i in 1..n) for (j in 1..m) {
            d[i * w + j] = minOf(
                d[(i - 1) * w + j - 1] + if (norm(src[pos[i - 1]]) == norm(tc[j - 1])) 0 else 1,
                d[(i - 1) * w + j] + 1,
                d[i * w + j - 1] + 1
            )
        }
        if (d[n * w + m] > maxOf(1, maxOf(n, m) / 3)) return false
        if (ws.any { '+' in it.value || ACUTE in it.value }) return true
        val at = IntArray(m) { -1 }
        var i = n
        var j = m
        while (i > 0 && j > 0) {
            val sub = d[(i - 1) * w + j - 1] + if (norm(src[pos[i - 1]]) == norm(tc[j - 1])) 0 else 1
            when (d[i * w + j]) {
                sub -> { at[j - 1] = pos[i - 1]; i--; j-- }
                d[(i - 1) * w + j] + 1 -> i--
                else -> j--
            }
        }
        var pending = false
        for (k in 0 until m) {
            if (mark[k] && many[k]) pending = true
            val p = at[k]
            if (p < 0) continue
            val o = src[p]
            val c = tc[k].lowercaseChar()
            val lo = o.lowercaseChar()
            val letter = when {
                c == 'ё' && lo == 'е' -> if (o.isUpperCase()) 'Ё' else 'ё'
                c == 'э' && lo == 'е' && hardE -> if (o.isUpperCase()) 'Э' else 'э'
                else -> o
            }
            val plus = pending && c != 'ё' && lo != 'ё' && lo in VOWELS
            pending = false
            if (plus || letter != o) out += Edit(p, p + 1, (if (plus) "+" else "") + letter)
        }
        return true
    }

    private fun homoOnly(t: String, homo: ((String) -> Boolean)?): String =
        if (homo == null || '+' !in t) t
        else t.split('-').joinToString("-") { p ->
            if (homo(p.filter { it.isLetter() }.lowercase())) p else p.replace("+", "")
        }

    private fun isAbbr(w: String) = w.filter { it.isLetter() }.let { it.length >= 2 && it.all { c -> c.isUpperCase() } }

    private fun substitute(
        src: String,
        ws: List<MatchResult>,
        toks: List<String>,
        homo: ((String) -> Boolean)?
    ): Edit? {
        var start = ws.first().let { w -> w.range.first + w.value.indexOfFirst { it.isLetterOrDigit() } }
        while (start > ws.first().range.first && src[start - 1] !in KEEP) start--
        var end = ws.last().let { w -> w.range.first + w.value.indexOfLast { it.isLetterOrDigit() } + 1 }
        while (end <= ws.last().range.last && src[end] !in KEEP) end++
        if (src.getOrNull(end) == '.' && !toks.last().endsWith('.')) end++
        if ('+' in src.substring(start, end) || ACUTE in src.substring(start, end)) return null
        var text = toks.joinToString(" ") { t0 ->
            val t = homoOnly(t0, homo)
            if (t.count { it.lowercaseChar() in VOWELS } > 1) t.replace("+ё", "ё") else t.replace("+", "")
        }.dropWhile { !it.isLetterOrDigit() && it != '+' }.dropLastWhile { !it.isLetterOrDigit() }
        val before = src.substring(0, start).trimEnd { it.isWhitespace() || it in "«\"„“—–-(" }
        val upper = if (src[start].isLetter()) src[start].isUpperCase() else before.isEmpty() || before.last() in ".!?…"
        if (upper) text.indexOfFirst { it.isLetter() }.let { i ->
            if (i >= 0) text = text.substring(0, i) + text[i].uppercaseChar() + text.substring(i + 1)
        }
        text = sentenceRe.replace(text) { it.value.dropLast(1) + it.value.last().uppercaseChar() }
        return if (text.isEmpty()) null else Edit(start, end, text)
    }

    fun render(text: String, mode: Mode) =
        if (mode == Mode.PLUS) text else plusRe.replace(text) { it.groupValues[1] + ACUTE }

    fun apply(src: String, edits: List<Edit>, mode: Mode): String = buildString {
        var last = 0
        for (e in edits.sortedBy { it.start }) {
            if (e.start < last) continue
            append(src, last, e.start).append(render(e.text, mode))
            last = e.end
        }
        append(src, last, src.length)
    }

    fun source(bytes: ByteArray, title: String): String {
        if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            ZipInputStream(bytes.inputStream()).use { zip ->
                generateSequence { zip.nextEntry }.firstOrNull { it.name.lowercase().endsWith(".fb2") }?.let {
                    return BookSource.decode(zip.readBytes())
                }
            }
        } else {
            BookSource.decode(bytes).let { if ("<FictionBook" in it.take(2000)) return it }
        }
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<FictionBook xmlns=\"http://www.gribuser.ru/xml/fictionbook/2.0\">\n")
            append("<description><title-info><book-title>").append(esc(title)).append("</book-title><lang>ru</lang></title-info></description>\n<body><section>\n")
            for (line in BookSource.text(bytes).lines()) {
                if (line.isNotBlank()) append("<p>").append(esc(line.trim())).append("</p>\n")
            }
            append("</section></body>\n</FictionBook>\n")
        }
    }

    /**
     * Ударения во все абзацы fb2 после description.
     * Используется один Matcher + indexOf вместо regex по всему XML (защита от OOM в ICU).
     */
    fun fb2(
        xml: String,
        mode: Mode,
        hardE: Boolean,
        abbr: Boolean,
        progress: (Int, Int) -> Boolean,
        homo: ((String) -> Boolean)? = null,
        accent: (String) -> List<String>
    ): String? {
        val paras = ArrayList<IntRange>()
        val mt = openRe.toPattern().matcher(xml)
        var from = maxOf(0, xml.indexOf("</description>"))
        while (from < xml.length && mt.find(from)) {
            from = mt.end()
            if (mt.group().endsWith("/>")) continue
            val close = xml.indexOf("</${mt.group(1)}>", from)
            if (close < 0) break
            paras += from until close
            from = close
        }
        val out = StringBuilder(xml.length + xml.length / 8)
        var last = 0
        for ((i, p) in paras.withIndex()) {
            if (!progress(i, paras.size)) return null
            val inner = p
            val plain = StringBuilder()
            val starts = ArrayList<Int>()
            val ends = ArrayList<Int>()
            var x = inner.first
            while (x <= inner.last) {
                val c = xml[x]
                if (c == '<') { x = xml.indexOf('>', x).let { if (it < 0) inner.last else it } + 1; continue }
                val semi = if (c == '&') xml.indexOf(';', x).takeIf { it in x + 2..minOf(x + 12, inner.last) } else null
                val s = semi?.let { BookSource.entity(xml.substring(x + 1, it)) }
                val end = if (s != null) semi + 1 else x + 1
                for (ch in s ?: c.toString()) { plain.append(ch); starts += x; ends += end }
                x = end
            }
            if (plain.isBlank()) continue
            val paragraph = plain.toString()
            for (e in edits(paragraph, accent(paragraph), hardE, abbr, homo).sortedBy { it.start }) {
                val xs = starts[e.start]
                val xe = ends[e.end - 1]
                if (xs < last || (xs until xe).any { xml[it] == '<' }) continue
                out.append(xml, last, xs).append(esc(render(e.text, mode)))
                last = xe
            }
        }
        progress(paras.size, paras.size)
        out.append(xml, last, xml.length)
        return out.toString().replaceFirst(encRe, "encoding=\"utf-8\"")
    }

    fun make(
        ctx: Context,
        bytes: ByteArray,
        title: String,
        options: AccentOptions,
        progress: (Int, Int) -> Boolean
    ): String? {
        val prefs = RuVoicePrefs(ctx.applicationContext)
        prefs.ensureSystemDicts()
        val userDict = prefs.userDict()
        val replacements = prefs.replacements()
        val baseRules = prefs.rules()
        val engine = RussianEngine(ctx.applicationContext)
        try {
            val rules = baseRules
                .with("hard_e", options.hardE)
                .let { if (options.expandAbbr) it else it.with("spell_cyr", false).with("spell_lat", false) }
            engine.ensureStress()
            val homo: ((String) -> Boolean)? = if (!options.homographsOnly) null else { w -> engine.isHomograph(w) }
            val mode = if (options.plusSign) Mode.PLUS else Mode.ACUTE
            return fb2(source(bytes, title), mode, options.hardE, options.expandAbbr, progress, homo) { p ->
                engine.accentSegments(p, rules, userDict, replacements)
            }
        } finally {
            engine.close()
        }
    }

    /** Упаковывает FB2 XML (UTF-8) в zip-архив формата fb2.zip. */
    fun writeFb2Zip(fb2Xml: String, entryName: String, out: OutputStream) {
        val safeName = if (entryName.lowercase().endsWith(".fb2")) entryName else "$entryName.fb2"
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(safeName))
            zip.write(fb2Xml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private const val MAX_CELLS = 4_000_000L
    private const val MAX_ALIGN = 1_000_000L
    private const val VOWELS = "аеёиоуыэюяієї"
    private const val KEEP = ".,;:!?…–—-«»\"'„“”()[]{}*"
    private val wordRe = Regex("\\S+")
    private val plusRe = Regex("\\+(.)")
    private val sentenceRe = Regex("[.!?…] +\\+?\\p{Ll}")
    private val openRe = Regex("<(p|v|subtitle|text-author|td|th)(?:\\s[^>]*)?>")
    private val encRe = Regex("encoding=[\"'][^\"']+[\"']")
}
