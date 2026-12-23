package ru.kost.ruvoice.text

/**
 * Converts standalone single Russian consonant letters to Silero-friendly letter names
 * ("С" -> "эс", "М" -> "эмм", "Н" -> "энн", "К" -> "ка", "Л" -> "эл", etc.)
 * without turning ordinary Russian prepositions ("в доме", "к столу", "с утра") into letters.
 */
object SingleRussianLetters {
    private val NON_WORD_CONSONANTS = setOf(
        'г', 'д', 'з', 'й', 'л', 'м', 'н', 'п', 'р', 'т', 'ф', 'х', 'ц', 'ч', 'ш', 'щ'
    )
    private val PREPOSITION_CONSONANTS = setOf('В', 'К', 'С')
    private val UPPER_PARTICLES = setOf('Б', 'Ж')
    private val LETTER_BEFORE_RE = Regex(
        """(?<![\p{L}])(?:букв[аыуе]|буквой|пункт[ауе]?|сектор[ауе]?|отсек[ауе]?|корпус[ауе]?|вариант[ауе]?|блок[ауе]?|ряд[ауе]?|уровн[яею]|тип[ауе]?|класс(?:а|у|ом|е|ы|ов)?|категори[яию]|категорией)\s+$""",
        RegexOption.IGNORE_CASE
    )
    private val STANDALONE_RE = Regex("""(?<![\p{L}\d])([БВГДЖЗЙКЛМНПРСТФХЦЧШЩбвгджзйклмнпрстфхцчшщ])(?![\p{L}\d])""")

    fun expand(text: String): String {
        val trimmed = text.trim()
        if (trimmed.length == 1 && (trimmed[0] in PREPOSITION_CONSONANTS || trimmed[0].lowercaseChar() in NON_WORD_CONSONANTS || trimmed[0] in UPPER_PARTICLES)) {
            return Abbrev.letterName(trimmed[0]) ?: text
        }
        return STANDALONE_RE.replace(text) { m ->
            val c = m.value[0]
            val lower = c.lowercaseChar()
            val after = text.getOrNull(m.range.last + 1)
            val before = text.substring(0, m.range.first)
            val shouldExpand = when {
                lower in NON_WORD_CONSONANTS -> after != '.'
                c in UPPER_PARTICLES -> true
                c in PREPOSITION_CONSONANTS -> {
                    LETTER_BEFORE_RE.containsMatchIn(before) ||
                        after == null || after in ",.;:!?—–-)»\"”"
                }
                else -> false
            }
            if (shouldExpand) Abbrev.letterName(c) ?: m.value else m.value
        }
    }
}
