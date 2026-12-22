package org.fb2player.check

import android.content.ComponentName
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.session.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.fb2player.check.audio.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.kost.ruvoice.RussianEngine
import ru.kost.ruvoice.RussianVoice
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class RussianVoiceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)

    @Test fun bothSpeakersUseSharedModelsAndKeepPunctuationSafe() = runBlocking {
        val engine = RussianEngine(context)
        val phrase = "Добрый день! Это проверка русского голоса и сохранения места в книге."
        try {
            val outputs = mutableListOf<FloatArray>()
            for (voice in RussianVoice.entries) {
                val pcm = withContext(Dispatchers.IO) { engine.synthesize(phrase, voice) { false } }
                assertTrue("Silent ${voice.key}", pcm.any { kotlin.math.abs(it) > .001f })
                assertTrue("Invalid ${voice.key} samples", pcm.all { it.isFinite() })
                outputs += pcm
                for (text in listOf(",", "<<", "« »")) {
                    val pause = withContext(Dispatchers.IO) { engine.synthesize(text, voice) { false } }
                    assertEquals(2880, pause.size)
                    assertTrue(pause.all { it == 0f })
                }
                android.util.Log.i("FB2RussianVoiceTest", "${voice.key}: ${pcm.size} samples at 24000 Hz")
            }
            for (i in outputs.indices) for (j in 0 until i) {
                assertFalse("Speaker argument was frozen during export: $i/$j", outputs[i].contentEquals(outputs[j]))
            }
            try {
                withContext(Dispatchers.IO) { engine.synthesize(phrase, RussianVoice.EUGENE) { true } }
                fail("Cancellation ignored")
            } catch (_: java.util.concurrent.CancellationException) { }
        } finally { withContext(Dispatchers.IO) { engine.close() } }
    }

    @Test fun serviceSwitchUsesOwnCursorAndPreservesTimerHistoryAndPause() {
        val library = (context.applicationContext as CheckApplication).library
        val xml = """<FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0"><description><title-info><book-title>Russian voices</book-title></title-info></description><body><section><p>Проверка смены русского голоса. Текущее место сохраняется внутри текста. ${"Чтение продолжается без перехода к началу. ".repeat(12)}</p><p>English voice is unchanged.</p></section></body></FictionBook>"""
        val entry = library.stage("russian-voices.fb2", xml.byteInputStream()).use { library.importBook(it, it.candidates.single().key) }
        lateinit var future: com.google.common.util.concurrent.ListenableFuture<MediaController>
        main { future = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync() }
        val controller = future.get(20, TimeUnit.SECONDS)
        fun command(action: String, args: Bundle = Bundle.EMPTY): SessionResult {
            lateinit var result: com.google.common.util.concurrent.ListenableFuture<SessionResult>
            main { result = controller.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), args) }
            return result.get(20, TimeUnit.SECONDS)
        }
        fun status() = command(PlaybackService.STATUS).extras
        fun choose(name: String?) = command(PlaybackService.VOICE, Bundle().apply { putString("language", "ru"); putString("name", name) })
        fun await(condition: () -> Boolean) {
            val deadline = SystemClock.elapsedRealtime() + 60000
            while (SystemClock.elapsedRealtime() < deadline) {
                var ok = false
                main { ok = condition() }
                if (ok) return
                Thread.sleep(100)
            }
            fail("Voice transition timed out")
        }
        fun prepared() = await { controller.mediaItemCount == 3 && controller.playbackState == Player.STATE_READY }
        val original = status().getString("voice.ru")
        try {
            choose("kseniya")
            command(PlaybackService.OPEN, Bundle().apply { putString("book", entry.id); putInt("offset", 40); putBoolean("force", true) })
            prepared()
            main { controller.pause() }
            val before = status()
            val history = library.places(entry.id, true).size
            var kseniyaKey: String? = null
            main { kseniyaKey = controller.currentMediaItem!!.mediaId }
            assertEquals(SessionError.ERROR_BAD_VALUE, choose("not-a-russian-voice").resultCode)
            assertEquals("kseniya", status().getString("voice.ru"))
            assertEquals(SessionResult.RESULT_SUCCESS, choose("eugene").resultCode)
            prepared()
            val after = status()
            assertEquals("eugene", after.getString("voice.ru"))
            assertEquals(before.getLong("remainingMs"), after.getLong("remainingMs"))
            assertEquals(before.getString("voice.en"), after.getString("voice.en"))
            assertEquals(history, library.places(entry.id, true).size)
            assertTrue(kotlin.math.abs(before.getInt("offset") - after.getInt("offset")) <= 3)
            main { assertFalse(controller.playWhenReady); assertNotEquals(kseniyaKey, controller.currentMediaItem!!.mediaId) }
            // Same selection must not rebuild the queue or reset its exact audio cursor.
            var eugeneKey: String? = null
            main { eugeneKey = controller.currentMediaItem!!.mediaId }
            choose("eugene")
            main { assertEquals(eugeneKey, controller.currentMediaItem!!.mediaId) }
            main { controller.play() }
            await { controller.isPlaying && controller.currentPosition > 700 }
            val playing = status()
            choose("kseniya")
            prepared()
            await { controller.isPlaying }
            assertEquals("kseniya", status().getString("voice.ru"))
            assertTrue(status().getLong("remainingMs") <= playing.getLong("remainingMs"))
            assertTrue(kotlin.math.abs(status().getInt("offset") - playing.getInt("offset")) < 30)
            assertEquals(history, library.places(entry.id, true).size)
            // Explicit Pause during generation replacement cancels continued playback.
            choose("eugene")
            main { controller.pause() }
            prepared()
            main { assertFalse(controller.playWhenReady) }
            val paused = status().getLong("remainingMs")
            Thread.sleep(500)
            assertEquals(paused, status().getLong("remainingMs"))
            assertEquals("eugene", context.getSharedPreferences("playback", 0).getString("voice.ru", null))
            choose(null)
            prepared()
            assertEquals("kseniya", status().getString("voice.ru"))
        } finally {
            main { controller.pause() }
            choose(original)
            main { MediaController.releaseFuture(future) }
        }
    }
}
