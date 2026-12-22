package org.fb2player.check

import android.content.ComponentName
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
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
class AudioIntegrationTest {
    @Test fun screenshotTextAndShortRussianFragments() = runBlocking {
        val engine = ru.kost.ruvoice.RussianEngine(context)
        val inputs = listOf(".", ",", " ", "!", "?", "…", "—", "2.", "и", "а", "с",
            "<<", ">>", "«", "»", "<< >>", "« »", "<<слово>>", "«слово»",
            "До <<слово>> после.", "Текст <<Telegram>> продолжается.",
            "Telegram << >> бот", "Telegram « » бот",
            "Полупустая бутылка виски рядом. Тело в петле, с разрезанными венами.",
            "2. Telegram-бот, для которого нужно: 1) создать группу, 2) добавить в нее бота по ссылке и 3) сделать его админом с правом на «Анонимность».")
        try {
            for (input in listOf("", " ", ",")) {
                val pcm = withContext(Dispatchers.IO) { engine.synthesize(input) { false } }
                assertEquals(2880, pcm.size)
                assertTrue(pcm.all { it == 0f })
            }
            for (input in listOf("<<", ">>", "«", "»", "<< >>", "« »")) {
                val pcm = withContext(Dispatchers.IO) { engine.synthesize(input) { false } }
                assertTrue("Empty PCM for quotes [$input]", pcm.isNotEmpty())
                android.util.Log.i("FB2ShortTest", "quotes=[$input], samples=${pcm.size}, silent=${pcm.all { it == 0f }}")
            }
            for (input in inputs) {
                val fragments = TextPreparation().prepare(input)
                for (fragment in fragments.filter { it.language == SpeechLanguage.RU }) {
                    android.util.Log.i("FB2ShortTest", "input=[$input], fragment=[${fragment.text}]")
                    val pcm = withContext(Dispatchers.IO) { engine.synthesize(fragment.text) { false } }
                    assertTrue("Empty PCM for [$input]", pcm.isNotEmpty())
                }
            }
        } finally { withContext(Dispatchers.IO) { engine.close() } }
    }
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private fun await(timeout: Long = 60000, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < end) { var done = false; main { done = condition() }; if (done) return; Thread.sleep(100) }
        fail("Timeout waiting for player")
    }
    @Test fun realSynthesisAndCancellation() = runBlocking {
        val ru = RussianSynthesizer(context); val en = EnglishSynthesizer(context)
        val dir = File(context.cacheDir, "integration").apply { mkdirs() }
        try {
            val texts = listOf("Проверка русского голоса. Книга открывается с сохранённого места.", "The English voice works offline.")
            for ((i, text) in texts.withIndex()) {
                val f = SpeechFragment(if (i == 0) SpeechLanguage.RU else SpeechLanguage.EN, text, listOf(TextMapping(SourceRange(0,text.length),SourceRange(0,text.length),false)))
                val target = File(dir, "$i.wav"); val start = SystemClock.elapsedRealtime()
                withContext(Dispatchers.IO) { (if (i == 0) ru else en).synthesize(f, target) }
                assertTrue(target.length() > 1000)
                android.util.Log.i("FB2AudioTest", "${f.language}: synthMs=${SystemClock.elapsedRealtime()-start}, bytes=${target.length()}")
            }
            val f = TextPreparation().prepare("Длинный русский текст для проверки отмены синтеза. ".repeat(7)).first()
            val target = File(dir, "cancelled.wav")
            val job = launch(Dispatchers.IO) { ru.synthesize(f, target) }
            delay(20); ru.cancel(); job.cancelAndJoin()
            assertFalse(target.exists())
        } finally { withContext(Dispatchers.IO) { ru.close(); en.close() }; dir.listFiles()?.forEach { it.delete() }; dir.delete() }
    }
    @Test fun serviceTimerNavigationAndPlaces() {
        val library = (context.applicationContext as CheckApplication).library
        val paragraphs = (1..100).joinToString("") { "<p>Проверка таймера сна. Чтение продолжается только до конца выбранного времени звучания. Номер $it.</p>" }
        val xml = """<?xml version="1.0"?><FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0"><body><section><title><p>Первая</p></title>$paragraphs</section><section><title><p>Вторая</p></title>$paragraphs</section></body></FictionBook>"""
        val entry = library.stage("timer-test.fb2", xml.byteInputStream()).use { library.importBook(it, it.candidates.single().key) }
        lateinit var future: com.google.common.util.concurrent.ListenableFuture<MediaController>
        main { future = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync() }
        val controller = future.get(20, TimeUnit.SECONDS)
        fun command(action: String, args: Bundle = Bundle.EMPTY): Bundle {
            lateinit var result: com.google.common.util.concurrent.ListenableFuture<androidx.media3.session.SessionResult>
            main { result = controller.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), args) }
            return result.get(20, TimeUnit.SECONDS).extras
        }
        fun status() = command(PlaybackService.STATUS)
        fun remaining() = status().getLong("remainingMs")
        fun prepared(offset: Int? = null) {
            val deadline = SystemClock.elapsedRealtime() + 60000
            while (SystemClock.elapsedRealtime() < deadline) {
                val state = status()
                if (state.getBoolean("prepared") && (offset == null || kotlin.math.abs(state.getInt("offset") - offset) <= 3)) return
                Thread.sleep(100)
            }
            fail("Transition not prepared")
        }
        fun transition(offset: Int) = command(PlaybackService.NAVIGATE, Bundle().apply { putString("kind", "offset"); putInt("offset", offset) })
        val originalRussianVoice = status().getString("voice.ru", "kseniya")
        try {
            // Exercise the new speaker through the existing real timer/navigation/fade path.
            command(PlaybackService.VOICE, Bundle().apply { putString("language", "ru"); putString("name", "eugene") })
            command(PlaybackService.OPEN, Bundle().apply { putString("book", entry.id); putInt("offset", 0); putBoolean("force", true) })
            await { controller.mediaItemCount == 3 && controller.playbackState == Player.STATE_READY }
            command(PlaybackService.TIMER, Bundle().apply { putInt("minutes", 5) })
            assertEquals(300000L, remaining())
            main { controller.setPlaybackSpeed(1f); controller.play() }
            await { controller.isPlaying && controller.currentPosition > 1200 }
            main { controller.pause() }
            Thread.sleep(300)
            val paused = remaining()
            Thread.sleep(600)
            assertEquals(paused, remaining())
            assertTrue(paused < 300000)
            command(PlaybackService.BOOKMARK, Bundle().apply { putString("label", "Timer bookmark") })
            val saveDeadline = SystemClock.elapsedRealtime() + 5000
            while (library.places(entry.id).none { it.label == "Timer bookmark" } && SystemClock.elapsedRealtime() < saveDeadline) Thread.sleep(50)
            assertTrue(library.places(entry.id).any { it.label == "Timer bookmark" })
            val origin = status().getInt("offset")
            val doc = library.load(entry.id)
            val second = BookNavigation.chapters(doc)[1].start
            command(PlaybackService.NAVIGATE, Bundle().apply { putString("kind", "chapter"); putInt("direction", 1) })
            await { controller.mediaItemCount > 0 && controller.playbackState == Player.STATE_READY }
            prepared(second)
            assertEquals(second, status().getInt("offset"))
            main { assertFalse(controller.playWhenReady) }
            assertEquals(paused, remaining()) // same-book transitions preserve remaining time
            assertEquals(origin, library.places(entry.id, true).first().position.sourceOffset)
            command(PlaybackService.NAVIGATE, Bundle().apply { putString("kind", "minute"); putInt("direction", 1) })
            await { controller.mediaItemCount > 0 && controller.playbackState == Player.STATE_READY }
            prepared(BookNavigation.minute(doc, second, 1, 1f))
            assertTrue(status().getInt("offset") > second)
            // Navigation preserves active playback intent, but paused navigation above stays silent.
            main { controller.play() }
            await { controller.isPlaying }
            for (kind in listOf("minute", "chapter")) {
                command(PlaybackService.NAVIGATE, Bundle().apply { putString("kind", kind); putInt("direction", -1) })
                prepared()
                await { controller.isPlaying && controller.playbackState == Player.STATE_READY }
                main { assertTrue(controller.playWhenReady) }
            }
            main { controller.pause() }
            transition(0)
            prepared(0)
            await { controller.mediaItemCount > 0 && controller.playbackState == Player.STATE_READY }
            command(PlaybackService.TIMER, Bundle().apply { putInt("minutes", 5) })
            main { controller.setPlaybackSpeed(2f); controller.play() }
            await { controller.isPlaying }
            // Real five-minute timer: speed 2x must not halve the sounding wall-time.
            val started = SystemClock.elapsedRealtime()
            var expired = false
            var observedFade = false
            var observedDuckFade = false
            while (SystemClock.elapsedRealtime() - started < 420000) {
                val state = status()
                val left = state.getLong("remainingMs")
                if (left in 1000..8000) {
                    assertEquals(left / 10000f, state.getFloat("gain"), .03f)
                    observedFade = true
                    if (!observedDuckFade && left > 4000) {
                        val audio = context.getSystemService(android.media.AudioManager::class.java)
                        val notification = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).build())
                            .setOnAudioFocusChangeListener { }.build()
                        try {
                            assertEquals(android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED, audio.requestAudioFocus(notification))
                            Thread.sleep(400)
                            val duck = status()
                            assertEquals(duck.getLong("remainingMs") / 10000f * .5f, duck.getFloat("gain"), .03f)
                            main { assertTrue(controller.isPlaying) }
                            observedDuckFade = true
                        } finally { audio.abandonAudioFocusRequest(notification) }
                        Thread.sleep(300)
                        val restored = status()
                        assertEquals(restored.getLong("remainingMs") / 10000f, restored.getFloat("gain"), .03f)
                    }
                }
                if (state.getBoolean("expired")) { expired = true; break }
                Thread.sleep(500)
            }
            assertTrue("Timer did not expire", expired)
            assertTrue("Final ten-second fade was not observed", observedFade)
            assertTrue("Notification ducking during sleep fade was not observed", observedDuckFade)
            assertEquals(0f, status().getFloat("gain"), 0f)
            assertTrue(SystemClock.elapsedRealtime() - started >= 298000)
            await { !controller.playWhenReady }
            assertEquals(0L, remaining())
            val saved = library.open(entry.id).second
            assertTrue(saved.sourceOffset > 0)
            main { controller.play() }
            await { controller.isPlaying }
            assertTrue(remaining() > 295000)
            assertEquals(1f, status().getFloat("gain"), 0f)
            main { controller.pause() }
            android.util.Log.i("FB2AudioTest", "Real timer expired after ${SystemClock.elapsedRealtime() - started} ms at speed 2x; saved=${saved.sourceOffset}")
        } finally {
            command(PlaybackService.TIMER, Bundle().apply { putInt("minutes", 15) })
            main { controller.pause() }
            command(PlaybackService.VOICE, Bundle().apply { putString("language", "ru"); putString("name", originalRussianVoice) })
            main { MediaController.releaseFuture(future) }
        }
    }
    @Test fun serviceQueuePauseSpeedAndReplacement() {
        val library = (context.applicationContext as CheckApplication).library
        val xml = """<?xml version="1.0"?><FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0"><description><title-info><book-title>Audio integration</book-title><lang>ru</lang></title-info></description><body><section><p>Это достаточно длинная русская фраза, чтобы проверить точную паузу и воспроизведение общего плеера.</p><p>The English voice speaks the next fragment in the same queue.</p><p>Последняя русская фраза проверяет порядок чтения книги.</p></section></body></FictionBook>"""
        val entry = library.stage("audio-test.fb2", xml.byteInputStream()).use { library.importBook(it, it.candidates.single().key) }
        lateinit var future: com.google.common.util.concurrent.ListenableFuture<MediaController>
        main { future = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync() }
        val controller = future.get(20,TimeUnit.SECONDS)
        try {
            main { controller.sendCustomCommand(SessionCommand(PlaybackService.OPEN, Bundle.EMPTY), Bundle().apply { putString("book", entry.id); putInt("offset",0); putBoolean("force",true) }) }
            await { controller.mediaItemCount == 3 && controller.playbackState == Player.STATE_READY }
            main {
                assertEquals(listOf("RU", "EN", "RU"), (0..2).map { controller.getMediaItemAt(it).mediaMetadata.subtitle.toString() })
                for (i in 5..20) { controller.setPlaybackSpeed(i/10f) }
                controller.setPlaybackSpeed(1f); controller.play()
            }
            await { controller.isPlaying && controller.currentPosition > 1200 }
            var position = 0L
            main { controller.pause() }
            // Controller initially extrapolates position until the service acknowledges pause.
            Thread.sleep(300)
            main { position = controller.currentPosition }
            Thread.sleep(500)
            main { assertEquals(position, controller.currentPosition); controller.play() }
            await { controller.isPlaying && controller.currentPosition > position }
            // Exercise every supported speed on each real language clip, with pitch kept at 1.
            for (index in 0..1) for (speed in 5..20) {
                main { controller.pause(); controller.seekTo(index, 100); controller.setPlaybackSpeed(speed / 10f); controller.play() }
                await(10000) { controller.isPlaying && controller.currentMediaItemIndex == index }
                Thread.sleep(100)
                main { assertEquals(speed / 10f, controller.playbackParameters.speed); assertEquals(1f, controller.playbackParameters.pitch) }
            }
            // A real >30 second pause must rewind through the preceding clip.
            main { controller.pause(); controller.setPlaybackSpeed(1f); controller.seekTo(1, 1000) }
            Thread.sleep(300)
            var beforeRewind = 0L
            main { beforeRewind = controller.currentPosition; controller.play(); controller.pause() }
            Thread.sleep(31000)
            main { controller.play() }
            await { controller.isPlaying }
            main { assertEquals(0, controller.currentMediaItemIndex); assertTrue(beforeRewind < 5000); controller.pause() }
            // A notification ducks the same player and restores gain without restarting it.
            val notificationAudio = context.getSystemService(android.media.AudioManager::class.java)
            val notificationFocus = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).build())
                .setOnAudioFocusChangeListener { }.build()
            fun status(): Bundle {
                lateinit var result: com.google.common.util.concurrent.ListenableFuture<androidx.media3.session.SessionResult>
                main { result = controller.sendCustomCommand(SessionCommand(PlaybackService.STATUS, Bundle.EMPTY), Bundle.EMPTY) }
                return result.get(10, TimeUnit.SECONDS).extras
            }
            main { controller.seekTo(0, 0); controller.play() }
            await { controller.isPlaying }
            try {
                assertEquals(android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED, notificationAudio.requestAudioFocus(notificationFocus))
                val deadline = SystemClock.elapsedRealtime() + 5000
                while (status().getFloat("gain") != .5f && SystemClock.elapsedRealtime() < deadline) Thread.sleep(100)
                assertEquals(.5f, status().getFloat("gain"), .001f)
                main { assertTrue(controller.isPlaying) }
                Thread.sleep(600) // ticker must preserve ducking
                assertEquals(.5f, status().getFloat("gain"), .001f)
            } finally { notificationAudio.abandonAudioFocusRequest(notificationFocus) }
            val restored = SystemClock.elapsedRealtime() + 5000
            while (status().getFloat("gain") != 1f && SystemClock.elapsedRealtime() < restored) Thread.sleep(100)
            assertEquals(1f, status().getFloat("gain"), .001f)
            main { assertTrue(controller.isPlaying) }
            // Manual pause during ducking must stay paused on focus return.
            notificationAudio.requestAudioFocus(notificationFocus)
            Thread.sleep(200)
            main { controller.pause() }
            notificationAudio.abandonAudioFocusRequest(notificationFocus)
            Thread.sleep(300)
            main { assertFalse(controller.playWhenReady) }
            // Focus loss pauses and focus gain never restarts it.
            val audio = context.getSystemService(android.media.AudioManager::class.java)
            val otherFocus = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build())
                .setOnAudioFocusChangeListener { }.build()
            main { controller.play() }
            await { controller.isPlaying }
            audio.requestAudioFocus(otherFocus)
            await { !controller.playWhenReady }
            audio.abandonAudioFocusRequest(otherFocus)
            Thread.sleep(300)
            main { assertFalse(controller.playWhenReady) }
            // Locking the display must not stop foreground playback.
            main { controller.seekTo(0, 0); controller.play() }
            await { controller.isPlaying }
            instrumentation.uiAutomation.executeShellCommand("input keyevent 223").close()
            Thread.sleep(800)
            main { assertTrue(controller.isPlaying); controller.pause() }
            instrumentation.uiAutomation.executeShellCommand("input keyevent 224").close()
            // Changing an installed Google voice rebuilds the queue at the service cursor,
            // without a navigation entry or timer reset. No text positions come from the UI.
            val googleVoices = runBlocking { withContext(Dispatchers.IO) { GoogleVoices.installed(context, "en") } }
            assertTrue("Installed Google EN voice is required for this regression", googleVoices.isNotEmpty())
            val originalVoice = status().getString("voice.en")
            fun chooseVoice(name: String?) {
                lateinit var result: com.google.common.util.concurrent.ListenableFuture<androidx.media3.session.SessionResult>
                main { result = controller.sendCustomCommand(SessionCommand(PlaybackService.VOICE, Bundle.EMPTY), Bundle().apply { putString("language", "en"); putString("name", name) }) }
                assertEquals(0, result.get(10, TimeUnit.SECONDS).resultCode)
            }
            val historyBeforeVoice = library.places(entry.id, true).size
            val remainingBeforeVoice = status().getLong("remainingMs")
            val offsetBeforeVoice = status().getInt("offset")
            try {
                chooseVoice(googleVoices.first().name)
                await { controller.mediaItemCount == 3 && controller.playbackState == Player.STATE_READY }
                assertEquals(googleVoices.first().name, status().getString("voice.en"))
                assertEquals(remainingBeforeVoice, status().getLong("remainingMs"))
                assertEquals(historyBeforeVoice, library.places(entry.id, true).size)
                assertTrue(kotlin.math.abs(offsetBeforeVoice - status().getInt("offset")) <= 3)
                main { assertFalse(controller.playWhenReady) }
                // Selected identity is the actual Google package and installed voice name.
                runBlocking {
                    val selected = EnglishSynthesizer(context, selectedName = googleVoices.first().name)
                    try { assertEquals("${GoogleVoices.ENGINE}:${googleVoices.first().name}", selected.selectedIdentity()) }
                    finally { selected.close() }
                }
            } finally { chooseVoice(originalVoice) }
            // Cancel/rebuild a generation while retaining source position.
            main { controller.sendCustomCommand(SessionCommand(PlaybackService.OPEN, Bundle.EMPTY), Bundle().apply { putString("book", entry.id); putInt("offset",0); putBoolean("force",true) }) }
            await { controller.mediaItemCount == 3 && controller.currentMediaItemIndex == 0 }
            main { assertEquals("RU", controller.currentMediaItem!!.mediaMetadata.subtitle.toString()); controller.pause() }
        } finally { main { MediaController.releaseFuture(future) } }
    }
}
