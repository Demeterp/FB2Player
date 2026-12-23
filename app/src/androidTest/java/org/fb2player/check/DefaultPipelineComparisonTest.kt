package org.fb2player.check

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.fb2player.check.settings.RuVoicePrefs
import org.fb2player.check.settings.RuVoiceRuntime
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.kost.ruvoice.RussianEngine

@RunWith(AndroidJUnit4::class)
class DefaultPipelineComparisonTest {
    @Test
    fun compareAccentedAndExternalTtsTextsWithDefaultSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = "Где моя душа? Моя душа ушла в пятки? сколько км до города? до города 5 км?"

        val prefs = RuVoicePrefs(context)
        prefs.prefs.edit().clear().commit()
        prefs.ensureSystemDicts()
        assertTrue("externalTtsFullPipeline must default to true", prefs.externalTtsFullPipeline)

        val rules = prefs.rules()
        val userDict = prefs.userDict()
        val replacements = prefs.replacements()

        val accentedText: String
        val externalTtsText: String
        val analyzeTrace: String
        val engine = RussianEngine(context)
        try {
            engine.ensureStress()
            accentedText = engine.accentSegments(input, rules, userDict, replacements).joinToString(" ")
            externalTtsText = RuVoiceRuntime.prepareForExternal(
                input,
                rules,
                replacements,
                userDict,
                convertStress = true,
                engine = engine,
                fullPipeline = prefs.externalTtsFullPipeline
            )
            analyzeTrace = engine.analyze(input, rules, userDict, replacements)
        } finally {
            engine.close()
        }

        assertTrue("Expected stress on душá", externalTtsText.contains("душа\u0301"))
        assertTrue("Expected normalized 5 км", externalTtsText.contains("киломе\u0301тров"))

        Log.i("PipelineCompare", "INPUT: $input")
        Log.i("PipelineCompare", "ACCENTED_TEXT: $accentedText")
        Log.i("PipelineCompare", "EXTERNAL_TTS_TEXT: $externalTtsText")
        Log.i("PipelineCompare", "ANALYZE_TRACE:\n$analyzeTrace")
    }
}
