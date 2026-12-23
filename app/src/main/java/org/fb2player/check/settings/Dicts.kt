package org.fb2player.check.settings

import ru.kost.ruvoice.text.Replacements
import java.io.File
import java.text.Collator
import java.util.Locale

/**
 * Раскладка именных списков на диске (без Context, удобно тестировать на temp-каталоге):
 * `<filesDir>/dicts/stress/<имя>.txt` и `<filesDir>/dicts/replace/<имя>.txt`.
 * Для импорта/экспорта достаточно UTF-8 (со срезанием BOM).
 */
object Dicts {
    enum class Kind(val dir: String) { STRESS("stress"), REPLACE("replace") }

    enum class Scope {
        CURRENT, USER, ALL, SYSTEM;

        fun covers(name: String) = when (this) {
            CURRENT -> false
            ALL -> true
            USER -> !isSystem(name)
            SYSTEM -> isSystem(name)
        }
    }

    const val MAIN = "Основной"
    const val SYSTEM = "Системный"
    const val REMOVED = "Системный удалённые"
    const val NAMES = "Имена"
    private const val MAX_NAME = 60
    val COLLATOR: Collator = Collator.getInstance(Locale("ru"))

    fun dir(root: File, kind: Kind): File = File(root, "dicts/${kind.dir}")
    fun file(root: File, kind: Kind, name: String): File = File(dir(root, kind), "$name.txt")
    fun name(file: File): String = file.name.removeSuffix(".txt")
    fun isSystem(name: String) = name == SYSTEM || name == REMOVED
    private fun fullFile(root: File, kind: Kind): File = File(dir(root, kind), "$SYSTEM.full")

    /** Ключ строки для сверки удалённых: слово у ударений, ключ правила у замен. */
    fun key(kind: Kind, line: String): String? =
        if (kind == Kind.STRESS) DictLines.parseStress(line)?.first?.lowercase()
        else Replacements.split(line)?.first

    /** Системный.txt = полный системный без строк, чьи ключи есть в «Системный удалённые». */
    @Synchronized fun rebuildSystem(root: File, kind: Kind) {
        val full = fullFile(root, kind).takeIf { it.exists() } ?: return
        val removed = file(root, kind, REMOVED).takeIf { it.exists() }
            ?.readLines()?.mapNotNullTo(HashSet()) { key(kind, it) }.orEmpty()
        val text = full.readText().let { t ->
            if (removed.isEmpty()) t
            else t.split('\n').filter { key(kind, it) !in removed }.joinToString("\n")
        }
        writeIfChanged(file(root, kind, SYSTEM), text)
    }

    /** Строка системного ушла в «Системный удалённые» (дописывается в конец). */
    fun addRemoved(root: File, kind: Kind, line: String) {
        val f = file(root, kind, REMOVED)
        val t = if (f.exists()) f.readText() else ""
        f.parentFile?.mkdirs()
        f.writeText(t + (if (t.isEmpty() || t.endsWith("\n")) "" else "\n") + line + "\n")
    }

    /** Убрать из «Системный удалённые» строки с тем же ключом, что у [line]. */
    fun dropRemoved(root: File, kind: Kind, line: String) {
        val f = file(root, kind, REMOVED).takeIf { it.exists() } ?: return
        val k = key(kind, line) ?: return
        f.writeText(f.readLines().filter { key(kind, it) != k }.joinToString("") { "$it\n" })
    }

    private fun writeIfChanged(f: File, text: String) {
        if (!f.exists() || f.length() != text.toByteArray(Charsets.UTF_8).size.toLong() || f.readText() != text) {
            f.parentFile?.mkdirs()
            f.writeText(text, Charsets.UTF_8)
        }
    }

    /** Все списки вида: системный первым, за ним его удалённые, остальные по алфавиту. */
    fun files(root: File, kind: Kind): List<File> =
        dir(root, kind).listFiles { f -> f.isFile && f.name.endsWith(".txt") }.orEmpty()
            .sortedWith(
                compareBy<File> { name(it) != SYSTEM }
                    .thenBy { name(it) != REMOVED }
                    .thenBy(COLLATOR) { name(it) }
            )

    /** Однократная инициализация каталогов и примера «Основной» для замен. */
    fun migrate(root: File, defaultReplace: String) {
        val dicts = File(root, "dicts")
        if (dicts.isDirectory) return
        for (kind in Kind.entries) {
            dir(root, kind).mkdirs()
        }
        if (files(root, Kind.REPLACE).isEmpty()) {
            file(root, Kind.REPLACE, MAIN).writeText(defaultReplace, Charsets.UTF_8)
        }
        if (files(root, Kind.STRESS).isEmpty()) {
            file(root, Kind.STRESS, MAIN).writeText("", Charsets.UTF_8)
        }
    }

    /** Кладёт (или обновляет после апдейта приложения) системные словари из assets. */
    fun installSystem(root: File, read: (String) -> String?) {
        for (kind in Kind.entries) {
            val text = read("dicts/${kind.dir}/$SYSTEM.txt") ?: continue
            writeIfChanged(fullFile(root, kind), text)
            rebuildSystem(root, kind)
        }
    }

    fun validName(name: String): Boolean {
        val t = name.trim()
        return t.isNotEmpty() && t.length <= MAX_NAME && '/' !in t && '\\' !in t
    }

    /** name, если свободно, иначе «name (2)», «name (3)»… Имена системных заняты всегда. */
    fun freeName(root: File, kind: Kind, name: String): String {
        if (!isSystem(name) && !file(root, kind, name).exists()) return name
        var n = 2
        while (file(root, kind, "$name ($n)").exists()) n++
        return "$name ($n)"
    }

    /** UTF-8 (BOM срезается). */
    fun decode(bytes: ByteArray): String {
        val body = if (
            bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) bytes.copyOfRange(3, bytes.size) else bytes
        return String(body, Charsets.UTF_8)
    }

    /** Нормализация переводов строк импортируемого UTF-8 файла. */
    fun importText(text: String, kind: Kind): String {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = if (kind == Kind.STRESS) lines.map { l ->
            val t = l.trim()
            if (t.startsWith("#") || '=' !in t || ' ' in t) l else t.replaceFirst('=', ' ')
        } else lines
        return out.joinToString("\n").let { if (it.endsWith("\n")) it else "$it\n" }
    }
}
