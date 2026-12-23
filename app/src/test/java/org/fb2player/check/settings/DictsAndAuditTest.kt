package org.fb2player.check.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import ru.kost.ruvoice.text.Replacements

class DictsAndAuditTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun dictLinesStressAndReplaceRoundTrip() {
        assertEquals("замок" to "зам+ок", DictLines.parseStress("замок зам+ок"))
        assertNull(DictLines.parseStress("# комментарий"))
        assertNull(DictLines.parseStress("однослово"))
        assertEquals("замок з+амок", DictLines.formatStress("Замок", 1))
        assertEquals("творо\u0301г", DictLines.accentDisplay("твор+ог"))
        assertEquals(listOf(1, 3), DictLines.vowelPositions("замок"))

        assertEquals(Triple("малек", "малёк", false), DictLines.parseReplace("малек = малёк"))
        assertEquals(Triple("(\\d+)", "$1 шт", true), DictLines.parseReplace("~(\\d+) = $1 шт"))
        assertEquals("~(\\d+) = $1", DictLines.formatReplace("(\\d+)", "$1", true))
    }

    @Test
    fun dictsSystemRemoveAndRestore() {
        val root = tmp.newFolder("dicts-test")
        Dicts.installSystem(root) { path ->
            if (path == "dicts/stress/Системный.txt") "замок з+амок\nворота вор+ота\n" else null
        }
        val sys = Dicts.file(root, Dicts.Kind.STRESS, Dicts.SYSTEM)
        assertTrue(sys.readText(Charsets.UTF_8).contains("замок"))
        assertTrue(sys.readText(Charsets.UTF_8).contains("ворота"))

        Dicts.addRemoved(root, Dicts.Kind.STRESS, "замок з+амок")
        Dicts.rebuildSystem(root, Dicts.Kind.STRESS)
        assertFalse(sys.readText(Charsets.UTF_8).contains("замок"))
        assertTrue(sys.readText(Charsets.UTF_8).contains("ворота"))

        Dicts.dropRemoved(root, Dicts.Kind.STRESS, "замок з+амок")
        Dicts.rebuildSystem(root, Dicts.Kind.STRESS)
        assertTrue(sys.readText(Charsets.UTF_8).contains("замок"))
    }

    @Test
    fun dictsUtf8BomDecodeAndImportNormalization() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val text = Dicts.decode(bom + "замок=зам+ок\r\n".toByteArray(Charsets.UTF_8))
        val imported = Dicts.importText(text, Dicts.Kind.STRESS)
        assertEquals("замок зам+ок\n", imported)
    }

    @Test
    fun replacementsApplyAndUserOverridesSystem() {
        val root = tmp.newFolder("cache-test")
        val sys = Dicts.file(root, Dicts.Kind.REPLACE, Dicts.SYSTEM).also {
            it.parentFile?.mkdirs()
            it.writeText("замок = зам+ок\n", Charsets.UTF_8)
        }
        val user = Dicts.file(root, Dicts.Kind.REPLACE, Dicts.MAIN).also {
            it.writeText("замок = з+амок\n", Charsets.UTF_8)
        }
        val r = DictCache.replacements(listOf(sys, user))
        assertEquals("старый з+амок", r.apply("старый замок"))
        assertEquals("привет", Replacements.parse(listOf("лишнее = {skip}")).apply("привет лишнее"))
    }

    @Test
    fun auditCandidatesAndHiddenPersistence() {
        val known = setOf("россия", "москва", "москву")
        val raw = "Начало фразы. Подошёл Авдеев и спросил про Москву и Грегория."
        val found = Audit.candidates(raw) { it in known }.map { it.first }.toList()
        assertEquals(listOf("авдеев", "грегория"), found)

        val dir = tmp.newFolder("audit-test")
        val audit = Audit(dir)
        audit.names(raw, "Подошёл авд+еев и спросил про грег+ория.") { it in known }
        audit.flush()
        assertEquals(2, audit.entries(Audit.Kind.NAMES, hidden = false).size)
        audit.hide(Audit.Kind.NAMES, "авдеев", true)
        assertEquals(1, audit.entries(Audit.Kind.NAMES, hidden = false).size)
        assertEquals(1, audit.entries(Audit.Kind.NAMES, hidden = true).size)

        val reloaded = Audit(dir)
        assertEquals(1, reloaded.entries(Audit.Kind.NAMES, hidden = false).size)
        assertEquals("авдеев", reloaded.entries(Audit.Kind.NAMES, hidden = true).first().word)
    }
}
