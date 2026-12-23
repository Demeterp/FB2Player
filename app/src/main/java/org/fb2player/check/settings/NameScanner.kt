package org.fb2player.check.settings

import android.content.Context
import org.fb2player.check.accent.BookSource
import ru.kost.ruvoice.RussianEngine

/**
 * Фоновое сканирование книги на незнакомые имена (порт логики AuditFragment.scan()).
 * Поддерживает txt, fb2, fb2.zip и epub через существующий BookSource.
 */
object NameScanner {
    /**
     * Сканирует содержимое книги и добавляет найденные имена в [prefs.audit].
     * Возвращает количество новых имён.
     */
    fun scan(
        context: Context,
        prefs: RuVoicePrefs,
        bytes: ByteArray,
        progress: (done: Int, total: Int, loading: Boolean) -> Boolean
    ): Int {
        if (!progress(0, 1, true)) return 0
        prefs.ensureSystemDicts()
        val audit = prefs.audit
        val before = audit.entries(Audit.Kind.NAMES, hidden = false).size
        val userDict = prefs.userDict()
        val replacements = prefs.replacements()
        val rules = prefs.rules()
        val text = BookSource.text(bytes)
        val paras = text.split(Regex("\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (paras.isEmpty()) {
            progress(1, 1, false)
            return 0
        }
        val engine = RussianEngine(context.applicationContext)
        try {
            engine.ensureStress()
            val known = engine.knownWordPredicate(userDict)
            for ((i, p) in paras.withIndex()) {
                if (!progress(i, paras.size, false)) break
                val candidates = Audit.candidates(p, known).toList()
                if (candidates.isEmpty()) continue
                val accented = engine.accentSegments(p, rules, userDict, replacements).joinToString(" ")
                audit.names(p, accented, known)
            }
            audit.flush()
            progress(paras.size, paras.size, false)
        } finally {
            engine.close()
        }
        val after = audit.entries(Audit.Kind.NAMES, hidden = false).size
        return (after - before).coerceAtLeast(0)
    }
}
