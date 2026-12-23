package org.fb2player.check.audio

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.*
import org.fb2player.check.settings.RuVoicePrefs
import org.fb2player.check.settings.RuVoiceRuntime
import org.fb2player.library.SpeechFragment
import org.fb2player.library.SpeechLanguage
import ru.kost.ruvoice.RussianEngine
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Synthesizes Russian through the selected installed engine, never speaks directly. */
class SystemRussianSynthesizer(
    context: Context,
    val selection: SystemRussianVoice,
    private val ruVoicePrefs: RuVoicePrefs? = null,
    private val accentEngine: (() -> RussianEngine)? = null
) : AudioSynthesizer {
    private val connection = SystemTtsConnection(context, selection.engine)
    private val tts get() = connection.tts
    override val identity get() = "android-ru:${selection.engine}:${selection.name}${ruVoicePrefs?.let { "-s${it.settingsStamp()}" }.orEmpty()}"
    private val requests = ConcurrentHashMap<String, CancellableContinuation<Unit>>()
    private var selected = false
    private var cachedVoice: android.speech.tts.Voice? = null
    @Volatile private var externallyCancelled = false
    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = Unit
            override fun onDone(id: String) { requests.remove(id)?.let { if (it.isActive) it.resume(Unit) } }
            private fun fail(id: String, code: Int?) {
                requests.remove(id)?.let { if (it.isActive) it.resumeWithException(IllegalStateException("Ошибка русского TTS ${selection.engine}${code?.let { ": $it" }.orEmpty()}")) }
            }
            @Deprecated("Platform callback") override fun onError(id: String) = fail(id, null)
            override fun onError(id: String, code: Int) = fail(id, code)
            override fun onStop(id: String, interrupted: Boolean) {
                requests.remove(id)?.let {
                    if (!it.isActive) return@let
                    if (externallyCancelled) it.cancel()
                    else it.resumeWithException(IllegalStateException("Русский TTS прервал синтез${if (interrupted) " (interrupted)" else ""}"))
                }
            }
        })
    }
    override suspend fun selectedIdentity(): String {
        if (!selected) {
            val voice = connection.voices().firstOrNull { it.name == selection.name }
                ?: error("Выбранный русский TTS голос недоступен: ${selection.engine} · ${selection.name}. Выберите другой голос или скачайте данные.")
            check(tts.setVoice(voice) == TextToSpeech.SUCCESS && tts.voice?.name == selection.name) { "Русский TTS отклонил голос ${selection.name}" }
            check(tts.setSpeechRate(1f) == TextToSpeech.SUCCESS && tts.setPitch(1f) == TextToSpeech.SUCCESS) { "Русский TTS отклонил параметры скорости/тона" }
            cachedVoice = voice
            selected = true
        }
        return identity
    }
    override suspend fun synthesize(fragment: SpeechFragment, target: File) {
        require(fragment.language == SpeechLanguage.RU)
        externallyCancelled = false
        selectedIdentity()
        currentCoroutineContext().ensureActive()
        val textToSpeak = if (ruVoicePrefs != null) {
            val full = ruVoicePrefs.externalTtsFullPipeline
            RuVoiceRuntime.prepareForExternal(
                fragment.text,
                ruVoicePrefs.rules(),
                ruVoicePrefs.replacements(),
                ruVoicePrefs.userDict(),
                convertStress = true,
                engine = if (full) accentEngine?.invoke() else null,
                fullPipeline = full
            )
        } else fragment.text
        var lastError: Exception? = null
        val maxAttempts = 3
        for (attempt in 1..maxAttempts) {
            currentCoroutineContext().ensureActive()
            if (externallyCancelled) throw CancellationException("Отменено")
            // Re-apply voice if the external engine silently drifted or restarted.
            cachedVoice?.let { voice ->
                if (tts.voice?.name != selection.name) {
                    runCatching { tts.setVoice(voice); tts.setSpeechRate(1f); tts.setPitch(1f) }
                }
            }
            try {
                synthesizeOnce(textToSpeak, target)
                return
            } catch (e: TimeoutCancellationException) {
                lastError = IllegalStateException("Таймаут русского TTS ${selection.engine} (попытка $attempt/$maxAttempts)")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
            if (attempt < maxAttempts && !externallyCancelled) {
                target.delete()
                delay(500L * attempt)
            }
        }
        throw lastError ?: IllegalStateException("Ошибка русского TTS ${selection.engine}")
    }
    private suspend fun synthesizeOnce(textToSpeak: String, target: File) {
        withTimeout(60000) {
            suspendCancellableCoroutine<Unit> { continuation ->
                val id = UUID.randomUUID().toString()
                requests[id] = continuation
                continuation.invokeOnCancellation { requests.remove(id); tts.stop() }
                if (continuation.isActive && tts.synthesizeToFile(textToSpeak.ifBlank { " " }, Bundle(), target, id) != TextToSpeech.SUCCESS) {
                    requests.remove(id)
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException("Русский TTS отклонил synthesizeToFile"))
                }
            }
        }
        check(target.length() > 44) { "Русский TTS вернул пустое аудио" }
    }
    override fun cancel() { externallyCancelled = true; tts.stop(); requests.values.forEach { it.cancel() }; requests.clear() }
    override fun close() { cancel(); connection.close() }
}
