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
    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = Unit
            override fun onDone(id: String) { requests.remove(id)?.let { if (it.isActive) it.resume(Unit) } }
            private fun fail(id: String, code: Int?) {
                requests.remove(id)?.let { if (it.isActive) it.resumeWithException(IllegalStateException("Ошибка русского TTS ${selection.engine}${code?.let { ": $it" }.orEmpty()}")) }
            }
            @Deprecated("Platform callback") override fun onError(id: String) = fail(id, null)
            override fun onError(id: String, code: Int) = fail(id, code)
            override fun onStop(id: String, interrupted: Boolean) { requests.remove(id)?.cancel() }
        })
    }
    override suspend fun selectedIdentity(): String {
        if (!selected) {
            val voice = connection.voices().firstOrNull { it.name == selection.name }
                ?: error("Выбранный русский TTS голос недоступен: ${selection.engine} · ${selection.name}. Выберите другой голос или скачайте данные.")
            check(tts.setVoice(voice) == TextToSpeech.SUCCESS && tts.voice?.name == selection.name) { "Русский TTS отклонил голос ${selection.name}" }
            check(tts.setSpeechRate(1f) == TextToSpeech.SUCCESS && tts.setPitch(1f) == TextToSpeech.SUCCESS) { "Русский TTS отклонил параметры скорости/тона" }
            selected = true
        }
        return identity
    }
    override suspend fun synthesize(fragment: SpeechFragment, target: File) {
        require(fragment.language == SpeechLanguage.RU)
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
    override fun cancel() { tts.stop(); requests.values.forEach { it.cancel() }; requests.clear() }
    override fun close() { cancel(); connection.close() }
}
