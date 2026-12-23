package org.fb2player.check.settings

import ru.kost.ruvoice.bin.StressBin
import ru.kost.ruvoice.text.Layers
import ru.kost.ruvoice.text.Replacements
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel

/**
 * Кэш разобранных словарей ударений (в памяти + userdict.bin на диске) и замен на процесс.
 * Снимок привязан к сигнатуре набора файлов (путь, mtime, размер).
 */
object DictCache {
    private class Snap<T>(val sig: List<String>, val value: T)

    private val stressSnaps = HashMap<String, Snap<Map<String, String>>>()
    private val replaceSnaps = HashMap<String, Snap<Replacements>>()
    private val stressLock = Any()
    private val replaceLock = Any()

    private fun sig(files: List<File>) = files.map { "${it.path}|${it.lastModified()}|${it.length()}" }

    fun diskName(lang: String = "ru") = if (lang == "ru") "userdict.bin" else "userdict-$lang.bin"

    /** Слияние включённых списков ударений: при одинаковом слове побеждает более поздний файл. */
    fun stress(
        files: List<File>,
        onProgress: ((Int) -> Unit)? = null,
        disk: File? = null,
        lang: String = "ru"
    ): Map<String, String> = synchronized(stressLock) {
        val s = sig(files)
        stressSnaps[lang]?.takeIf { it.sig == s }?.let {
            onProgress?.invoke(100)
            return it.value
        }
        val tag = (if (lang == "ru") "" else "$lang dictWord\n") + s.joinToString("\n")
        disk?.takeIf { it.exists() }?.let { f ->
            runCatching {
                val (fileTag, map) = StressBin.strings(
                    RandomAccessFile(f, "r").use { raf ->
                        raf.channel.use { it.map(FileChannel.MapMode.READ_ONLY, 0, it.size()) }
                    }
                )
                if (fileTag == tag) {
                    onProgress?.invoke(100)
                    return map.also { stressSnaps[lang] = Snap(s, it) }
                }
            }
        }
        val lines = files.flatMap { it.readLines(Charsets.UTF_8) }
        val map = HashMap<String, String>(lines.size * 2)
        val layer = Layers.of(lang)
        for ((i, line) in lines.withIndex()) {
            if (onProgress != null && i % 2000 == 0 && lines.isNotEmpty()) {
                onProgress(i * 100 / lines.size)
            }
            val (w, v) = DictLines.parseStress(line) ?: continue
            map[layer.dictWord(w.lowercase())] = layer.dictWord(v.lowercase())
        }
        onProgress?.invoke(100)
        disk?.let { f ->
            runCatching {
                val tmp = File(f.path + ".tmp")
                tmp.writeBytes(StressBin.writeStrings(tag, map))
                tmp.renameTo(f)
            }
        }
        return map.also { stressSnaps[lang] = Snap(s, it) }
    }

    private val wordRe = Regex("[\\p{L}\\d]+")
    private val compoundRe = Regex("[\\p{L}\\d]+(?:-[\\p{L}\\d]+)+")

    private fun userWords(replace: List<File>, stress: List<File>): Set<String> {
        val out = HashSet<String>()
        for (f in stress) if (!Dicts.isSystem(Dicts.name(f))) {
            f.forEachLine(Charsets.UTF_8) { l -> DictLines.parseStress(l)?.let { out += it.first.lowercase() } }
        }
        for (f in replace) if (!Dicts.isSystem(Dicts.name(f))) {
            f.forEachLine(Charsets.UTF_8) { l ->
                val k = Replacements.split(l)?.first?.removePrefix("$")?.lowercase() ?: return@forEachLine
                if (!k.startsWith("~") && (wordRe.matches(k) || compoundRe.matches(k))) out += k
            }
        }
        return out
    }

    /** Слияние включённых списков замен. Свои слова ударений/замен перебивают системные замены. */
    fun replacements(
        files: List<File>,
        onProgress: ((Int) -> Unit)? = null,
        stress: List<File> = emptyList(),
        lang: String = "ru"
    ): Replacements = synchronized(replaceLock) {
        val s = sig(files) + sig(stress)
        replaceSnaps[lang]?.takeIf { it.sig == s }?.let {
            onProgress?.invoke(100)
            return it.value
        }
        val user = userWords(files, stress)
        val lines = files.flatMap { f ->
            val raw = f.readLines(Charsets.UTF_8)
            if (user.isEmpty() || Dicts.name(f) != Dicts.SYSTEM) raw
            else raw.filter { l ->
                val k = Replacements.split(l)?.first?.lowercase() ?: return@filter true
                k.startsWith("~") || (
                    wordRe.findAll(k).none { it.value in user } &&
                        ('-' !in k || compoundRe.findAll(k).none { it.value in user })
                    )
            }
        }
        val r = Replacements.parse(
            lines,
            onProgress?.let { cb -> { done -> cb(if (lines.isEmpty()) 100 else done * 100 / lines.size) } }
        )
        onProgress?.invoke(100)
        return r.also { replaceSnaps[lang] = Snap(s, it) }
    }

    fun warm(
        files: List<File>,
        kind: Dicts.Kind,
        onProgress: (Int) -> Unit,
        onDone: () -> Unit,
        stressFiles: List<File> = emptyList(),
        disk: File? = null,
        lang: String = "ru"
    ): Thread = Thread {
        try {
            if (kind == Dicts.Kind.STRESS) stress(files, onProgress, disk = disk, lang = lang)
            else replacements(files, onProgress, stressFiles, lang)
        } catch (_: Exception) {
        }
        onDone()
    }.apply { start() }
}
