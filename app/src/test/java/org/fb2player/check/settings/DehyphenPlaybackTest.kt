package org.fb2player.check.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.kost.ruvoice.text.Replacements
import ru.kost.ruvoice.text.Rules

class DehyphenPlaybackTest {
    @Test
    fun dehyphenJoinsBrokenWordAndPreservesCompound() {
        val rules = Rules()
        val input = "Большая со-\nбака и Санкт-\nПетербург гуляли по-\nрусски."
        val out = RuVoiceRuntime.applyBreaks(input, rules)
        assertTrue(out.contains("собака"))
        assertTrue(out.contains("Санкт-Петербург"))
        assertTrue(out.contains("по-русски"))
    }

    @Test
    fun dehyphenHandlesCrlf() {
        val out = RuVoiceRuntime.applyBreaks("со-\r\nбака", Rules())
        assertEquals("собака", out)
    }

    @Test
    fun dehyphenDisabledLeavesHyphenBreak() {
        val rules = Rules().with("dehyphen", false).with("soft_break", false)
        val input = "со-\nбака"
        assertEquals(input, RuVoiceRuntime.applyBreaks(input, rules))
    }

    @Test
    fun softBreakJoinsLowercaseLineAndKeepsParagraph() {
        val rules = Rules()
        val input = "Он пошёл\nдомой.\n\nНовая глава"
        val out = RuVoiceRuntime.applyBreaks(input, rules)
        assertTrue(out.contains("Он пошёл домой."))
        assertTrue(out.contains("Новая глава"))
    }

    @Test
    fun prepareForExternalAppliesReplacementsUserDictAndAcute() {
        val rules = Rules()
        val reps = Replacements.parse(listOf("малек = малёк", "со-\nбака = пёс"))
        val userDict = mapOf("замок" to "зам+ок", "авдеев" to "авд+еев")
        val out = RuVoiceRuntime.prepareForExternal(
            "Там сидел малек и смотрел на замок, Авдеев подошёл.",
            rules,
            reps,
            userDict,
            convertStress = true
        )
        assertTrue(out.contains("малёк"))
        assertTrue(out.contains("замо\u0301к"))
        assertTrue(out.contains("Авде\u0301ев"))
        assertFalse(out.contains("+"))
    }

    @Test
    fun prepareForEmbeddedKeepsPlusStress() {
        val reps = Replacements.parse(listOf("ворота = вор+ота"))
        val out = RuVoiceRuntime.prepareForEmbedded("Открылись ворота.", Rules(), reps)
        assertEquals("Открылись вор+ота.", out)
    }
}
