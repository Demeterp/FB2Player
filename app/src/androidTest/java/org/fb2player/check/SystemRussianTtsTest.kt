package org.fb2player.check

import android.content.ComponentName
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.session.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.fb2player.check.audio.*
import org.fb2player.library.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class SystemRussianTtsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)

    @Test fun installedEnginesSynthesizeRussianThroughPublicApi() = runBlocking {
        val catalog = withContext(Dispatchers.IO) { SystemRussianVoices.installed(context) }
        catalog.failures.forEach { android.util.Log.w("FB2SystemTtsTest", it) }
        val offline = catalog.choices.filter { !it.needsNetwork }.distinctBy { it.selection.engine }
        assertTrue("Install a Russian TTS voice on the test emulator", offline.isNotEmpty())
        for (choice in offline) {
            assertEquals(choice.selection, SystemRussianVoice.parse(choice.selection.key))
            val synth = SystemRussianSynthesizer(context, choice.selection)
            val file = File.createTempFile("ru-system-api-", ".wav", context.cacheDir)
            try {
                assertEquals("android-ru:${choice.selection.engine}:${choice.selection.name}", synth.selectedIdentity())
                val fragment = TextPreparation().prepare("Проверка русского системного голоса. Чтение через стандартный интерфейс Android.").first()
                withContext(Dispatchers.IO) { synth.synthesize(fragment, file) }
                assertTrue(file.length() > 1000)
                val retriever = MediaMetadataRetriever()
                val duration = try {
                    retriever.setDataSource(file.path)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
                } finally { retriever.release() }
                assertTrue(duration > 100)
                android.util.Log.i("FB2SystemTtsTest", "${choice.selection.engine} / ${choice.selection.name}: bytes=${file.length()}, ms=$duration")
                // Cancellation goes through stop(), never through a second player.
                val job = launch(Dispatchers.IO) { synth.synthesize(fragment, file) }
                job.cancelAndJoin()
            } finally { synth.close(); file.delete() }
        }
        val absent = SystemRussianSynthesizer(context, SystemRussianVoice("invalid.fb2.missing.engine", "same-name"))
        try {
            try { absent.selectedIdentity(); fail("Missing engine fell back to another engine") }
            catch (_: IllegalStateException) { }
        } finally { absent.close() }
        assertNull(SystemRussianVoice.parse("tts|broken|"))
    }

    @Test fun systemRussianSharesQueueAndCanReturnToSileroWithoutLosingState() {
        val selected = runBlocking { withContext(Dispatchers.IO) { SystemRussianVoices.installed(context).choices.first { !it.needsNetwork }.selection } }
        val library = (context.applicationContext as CheckApplication).library
        val xml = """<FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0"><description><title-info><book-title>System Russian TTS</book-title></title-info></description><body><section><p>Проверяем системный русский голос внутри общей очереди и сохранение текущего места.</p><p>The English voice works offline.</p><p>После английского снова звучит выбранный русский голос.</p></section></body></FictionBook>"""
        val entry = library.stage("system-ru-tts.fb2", xml.byteInputStream()).use { library.importBook(it, it.candidates.single().key) }
        lateinit var future: com.google.common.util.concurrent.ListenableFuture<MediaController>
        main { future = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync() }
        val controller = future.get(20, TimeUnit.SECONDS)
        fun command(action: String, args: Bundle = Bundle.EMPTY): Bundle {
            lateinit var result: com.google.common.util.concurrent.ListenableFuture<SessionResult>
            main { result = controller.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), args) }
            val response = result.get(20, TimeUnit.SECONDS)
            assertEquals(SessionResult.RESULT_SUCCESS, response.resultCode)
            return response.extras
        }
        fun status() = command(PlaybackService.STATUS)
        fun choose(key: String?) = command(PlaybackService.VOICE, Bundle().apply { putString("language", "ru"); putString("name", key) })
        fun await(condition: () -> Boolean) {
            val deadline = SystemClock.elapsedRealtime() + 90000
            while (SystemClock.elapsedRealtime() < deadline) {
                var ok = false
                main { ok = condition() }
                if (ok) return
                Thread.sleep(100)
            }
            fail("System Russian queue did not become ready")
        }
        fun prepared() = await { controller.mediaItemCount == 3 && controller.playbackState == Player.STATE_READY }
        val original = status().getString("voice.ru")
        try {
            choose("kseniya")
            command(PlaybackService.OPEN, Bundle().apply { putString("book", entry.id); putInt("offset", 15); putBoolean("force", true) })
            prepared()
            main { controller.pause() }
            val before = status()
            val history = library.places(entry.id, true).size
            var nativeKey: String? = null; var englishKey: String? = null
            main { nativeKey = controller.getMediaItemAt(0).mediaId; englishKey = controller.getMediaItemAt(1).mediaId }
            choose(selected.key)
            prepared()
            val after = status()
            assertEquals(selected.key, after.getString("voice.ru"))
            assertEquals(before.getLong("remainingMs"), after.getLong("remainingMs"))
            assertTrue(kotlin.math.abs(before.getInt("offset") - after.getInt("offset")) <= 3)
            assertEquals(history, library.places(entry.id, true).size)
            main {
                assertFalse(controller.playWhenReady)
                assertNotEquals(nativeKey, controller.getMediaItemAt(0).mediaId)
                assertEquals(englishKey, controller.getMediaItemAt(1).mediaId)
                assertEquals(listOf("RU", "EN", "RU"), (0..2).map { controller.getMediaItemAt(it).mediaMetadata.subtitle.toString() })
            }
            main { controller.play() }
            await { controller.isPlaying }
            choose("baya")
            prepared()
            await { controller.isPlaying }
            choose(selected.key)
            main { controller.pause() }
            prepared()
            main { assertFalse(controller.playWhenReady) }
            assertEquals(history, library.places(entry.id, true).size)
            assertEquals(selected.key, context.getSharedPreferences("playback", 0).getString("voice.ru", null))
        } finally { main { controller.pause() }; choose(original); main { MediaController.releaseFuture(future) } }
    }
}
