package org.fb2player.check.settings

import ru.kost.ruvoice.SileroData
import ru.kost.ruvoice.text.Normalizer
import java.io.File

/**
 * Слова на проверку (вкладка «Имена»): слова с заглавной не в начале предложения,
 * которых нет ни в словарях модели, ни в морфологии, ни в пользовательских списках.
 * Формат audit_names.txt: `слово\tвариант_с_+\tкол-во\tконтекст[\th]`
 */
class Audit(private val dir: File) {
    enum class Kind(val file: String) { NAMES("audit_names.txt") }
    class Entry(
        val word: String,
        var variant: String,
        var count: Int,
        var context: String,
        var hidden: Boolean = false
    )

    private val lists = HashMap<Kind, LinkedHashMap<String, Entry>>()
    private val dirty = HashSet<Kind>()

    private fun list(kind: Kind): LinkedHashMap<String, Entry> = lists.getOrPut(kind) {
        val map = LinkedHashMap<String, Entry>()
        val f = File(dir, kind.file)
        if (f.exists()) for (line in f.readLines(Charsets.UTF_8)) {
            val p = line.split('\t')
            if (p.size >= 4) {
                map[p[0]] = Entry(
                    p[0],
                    p[1],
                    p[2].toIntOrNull() ?: 1,
                    snippet(p[0], p[3]),
                    p.getOrNull(4) == "h"
                )
            }
        }
        map
    }

    @Synchronized fun add(kind: Kind, word: String, variant: String, context: String, count: Int = 1) {
        val map = list(kind)
        val e = map[word]
        if (e != null) e.count += count
        else {
            map[word] = Entry(word, variant, count, snippet(word, context))
            while (map.count { !it.value.hidden } > MAX) {
                val oldest = map.entries.firstOrNull { !it.value.hidden }?.key ?: break
                map.remove(oldest)
            }
        }
        dirty += kind
    }

    @Synchronized fun entries(kind: Kind, hidden: Boolean = false): List<Entry> =
        list(kind).values.filter { it.hidden == hidden }

    @Synchronized fun remove(kind: Kind, word: String) {
        if (list(kind).remove(word) != null) {
            dirty += kind
            flush()
        }
    }

    @Synchronized fun hide(kind: Kind, word: String, hidden: Boolean) {
        list(kind)[word]?.let {
            it.hidden = hidden
            dirty += kind
            flush()
        }
    }

    @Synchronized fun clear(kind: Kind, hidden: Boolean = false) {
        list(kind).values.removeAll { it.hidden == hidden }
        dirty += kind
        flush()
    }

    @Synchronized fun text(kind: Kind): String {
        flush()
        return File(dir, kind.file).takeIf { it.exists() }?.readText(Charsets.UTF_8).orEmpty()
    }

    @Synchronized fun load(kind: Kind, text: String) {
        flush()
        dir.mkdirs()
        File(dir, kind.file).writeText(text, Charsets.UTF_8)
        lists.remove(kind)
    }

    @Synchronized fun flush() {
        if (dirty.isEmpty()) return
        dir.mkdirs()
        for (kind in dirty) {
            val content = list(kind).values.joinToString("") {
                "${it.word}\t${it.variant}\t${it.count}\t${it.context}${if (it.hidden) "\th" else ""}\n"
            }
            File(dir, kind.file).writeText(content, Charsets.UTF_8)
        }
        dirty.clear()
    }

    /** Имена: слово с заглавной не первое в предложении и не из словарей. */
    fun names(raw: String, accented: String, known: (String) -> Boolean) {
        val stressed = HashMap<String, String>()
        for (m in wordRe.findAll(accented)) {
            val w = m.value
            if ('+' in w) stressed.getOrPut(w.replace("+", "").lowercase()) { w.lowercase() }
        }
        for ((low, _) in candidates(raw, known)) {
            val variant = stressed[low] ?: low
            add(Kind.NAMES, low, variant, raw)
        }
    }

    companion object {
        fun candidates(raw: String, known: (String) -> Boolean): Sequence<Pair<String, IntRange>> = sequence {
            var first = true
            for (m in tokenRe.findAll(raw)) {
                val t = m.value
                val letters = t.trim { !it.isLetter() }
                if (letters.isEmpty()) continue
                val isName = !first && letters.length >= 3 &&
                    letters[0].isUpperCase() &&
                    letters.drop(1).all { it in 'а'..'я' || it == 'ё' }
                first = t.trimEnd { it in "\"»)" }.lastOrNull()?.let { it in ".!?…" } == true
                if (!isName) continue
                val low = letters.lowercase()
                if (known(low) || low.count { it in VOWELS } < 2) continue
                yield(low to m.range)
            }
        }

        fun known(d: SileroData, userDict: Map<String, String>): (String) -> Boolean = { w ->
            w in d.exceptions || w in d.homodict || w in d.gram || w in userDict || (Normalizer.morph?.tags(w) ?: 0) != 0
        }

        const val MAX = 2000
        private const val BEFORE = 24
        private const val AFTER = 36

        fun snippet(word: String, text: String): String {
            val t = text.replace('\t', ' ').replace('\n', ' ')
            val i = t.indexOf(word, ignoreCase = true).coerceAtLeast(0)
            val a = maxOf(0, i - BEFORE)
            val b = minOf(t.length, i + word.length + AFTER)
            return t.substring(a, b)
                .let { if (a > 0) it.substringAfter(' ') else it }
                .let { if (b < t.length) it.substringBeforeLast(' ') else it }
        }

        private const val VOWELS = "аеёиоуыэюя"
        private val wordRe = Regex("[а-яё+]+", RegexOption.IGNORE_CASE)
        private val tokenRe = Regex("\\S+")
    }
}
