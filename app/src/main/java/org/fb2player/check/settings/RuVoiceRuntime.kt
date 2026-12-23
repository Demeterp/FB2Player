package org.fb2player.check.settings

import ru.kost.ruvoice.RussianEngine
import ru.kost.ruvoice.text.Layers
import ru.kost.ruvoice.text.Replacements
import ru.kost.ruvoice.text.Rules
import ru.kost.ruvoice.text.Splitter

/**
 * Общая подготовка текста перед отправкой во встроенный или внешний TTS,
 * не изменяющая исходные UTF-16 координаты фрагментов книги.
 */
object RuVoiceRuntime {
    private val cyrWordRe = Regex("[а-яё]+", RegexOption.IGNORE_CASE)
    private val plusVowelRe = Regex("\\+([аеёиоуыэюяієї])", RegexOption.IGNORE_CASE)
    private val pauseTagRe = Regex("\\{pause:(\\d+)\\}")
    private val skipTag = "{skip}"

    /** Применяет dehyphen и soft_break (Splitter.paragraphs) при включённых правилах. */
    fun applyBreaks(text: String, rules: Rules): String {
        if (!rules.on("dehyphen") && !rules.on("soft_break")) return text
        val paras = Splitter.paragraphs(text, rules, Layers.RU)
        return if (paras.isEmpty()) "" else paras.joinToString("\n")
    }

    /**
     * Подготовка текста для встроенного движка Silero (оставляет `+` перед ударной гласной).
     */
    fun prepareForEmbedded(text: String, rules: Rules, replacements: Replacements?): String {
        var s = applyBreaks(text, rules)
        if (replacements != null) s = replacements.apply(s)
        return s.replace(skipTag, "").replace(pauseTagRe, ", ").trim()
    }

    /**
     * Подготовка текста для внешнего системного TTS (Android TextToSpeech):
     * при `fullPipeline = true` и переданном `engine` прогоняет весь конвейер
     * (`dehyphen`/`soft_break`, замены, нормализацию чисел/единиц, словарь и модели ударений),
     * иначе — облегчённый путь (переносы, замены, userDict).
     * При `convertStress = true` конвертирует `+а` в комбинируемый акут `а\u0301`.
     */
    fun prepareForExternal(
        text: String,
        rules: Rules,
        replacements: Replacements?,
        userDict: Map<String, String>? = null,
        convertStress: Boolean = true,
        engine: RussianEngine? = null,
        fullPipeline: Boolean = true
    ): String {
        val s = if (fullPipeline && engine != null) {
            engine.ensureStress()
            val segments = engine.accentSegments(text, rules, userDict.orEmpty(), replacements)
            segments.joinToString(" ").replace(skipTag, "").replace(pauseTagRe, ", ")
        } else {
            var cur = applyBreaks(text, rules)
            if (replacements != null) cur = replacements.apply(cur)
            cur = cur.replace(skipTag, "").replace(pauseTagRe, ", ")
            if (!userDict.isNullOrEmpty()) {
                cur = cyrWordRe.replace(cur) { m ->
                    val raw = m.value
                    val v = userDict[raw.lowercase()] ?: return@replace raw
                    applyCase(v, raw)
                }
            }
            cur
        }
        return (if (convertStress) plusToAcute(s) else s).trim()
    }

    /** `+а` → `а\u0301` для внешних TTS, которые не понимают `+`. */
    fun plusToAcute(text: String): String =
        plusVowelRe.replace(text) { it.groupValues[1] + "\u0301" }

    private fun applyCase(replacement: String, original: String): String {
        if (original.isEmpty() || replacement.isEmpty()) return replacement
        val letters = original.filter { it.isLetter() }
        if (letters.length > 1 && letters.all { it.isUpperCase() }) return replacement.uppercase()
        if (original[0].isUpperCase()) {
            val idx = replacement.indexOfFirst { it.isLetter() }
            if (idx >= 0) {
                return replacement.substring(0, idx) +
                    replacement[idx].uppercaseChar() +
                    replacement.substring(idx + 1)
            }
        }
        return replacement
    }
}
