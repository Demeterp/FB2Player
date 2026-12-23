package org.fb2player.check.audio

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.*
import org.fb2player.check.settings.Audit
import org.fb2player.check.settings.RuVoicePrefs
import org.fb2player.check.settings.RuVoiceRuntime
import org.fb2player.library.*
import ru.kost.ruvoice.RussianEngine
import ru.kost.ruvoice.RussianVoice
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Input is prepared exactly once by :library. Speed is exclusively a player concern. */
interface AudioSynthesizer {
    val identity: String
    suspend fun selectedIdentity(): String = identity
    suspend fun synthesize(fragment: SpeechFragment, target: File)
    fun cancel()
    fun close()
}
class MissingEnglishVoice : IllegalStateException("Нет установленного английского офлайн-голоса. Установите голос в настройках TTS.")

class EnglishSynthesizer(
    private val context: Context,
    private val language: String = "en",
    private val selectedName: String? = null,
    private val ruVoicePrefs: RuVoicePrefs? = null
) : AudioSynthesizer {
    override val identity get() = "android-en-offline${ruVoicePrefs?.let { "-s${it.settingsStamp()}" }.orEmpty()}"
    private val ready = CompletableDeferred<Unit>()
    private val requests = ConcurrentHashMap<String, CancellableContinuation<Unit>>()
    private var tts = TextToSpeech(context.applicationContext, { status ->
        if (status == TextToSpeech.SUCCESS) ready.complete(Unit)
        else ready.completeExceptionally(MissingEnglishVoice())
    }, if (selectedName != null) GoogleVoices.ENGINE else null)
    private var voiceIdentity: String? = null
    private fun listen(engine: TextToSpeech) {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = Unit
            override fun onDone(id: String) { requests.remove(id)?.let { if (it.isActive) it.resume(Unit) } }
            @Deprecated("Platform callback") override fun onError(id: String) { requests.remove(id)?.let { if (it.isActive) it.resumeWithException(IllegalStateException("Ошибка синтеза EN")) } }
            override fun onStop(id: String, interrupted: Boolean) { requests.remove(id)?.cancel() }
        })
    }
    init { listen(tts) }
    private fun offlineVoice(engine: TextToSpeech) = engine.voices.orEmpty().filter {
        it.locale.language == language && (selectedName == null || it.name == selectedName) && !it.isNetworkConnectionRequired && "notInstalled" !in it.features.orEmpty()
    }.sortedWith(compareByDescending<android.speech.tts.Voice> { it.quality }.thenBy { it.name }).firstOrNull()
    override suspend fun selectedIdentity(): String {
        withTimeout(20000) { ready.await() }
        voiceIdentity?.let { return it }
        var engineName = tts.defaultEngine
        var voice = offlineVoice(tts)
        // Some engines report init success before their installed voice index is ready.
        // Avoid a false installation prompt during a cold engine start.
        repeat(10) { if (voice == null) { delay(100); voice = offlineVoice(tts) } }
        if (voice == null && selectedName == null) {
            val candidates = tts.engines.map { it.name }.filter { it != engineName }.sorted()
            for (name in candidates) {
                val initialized = CompletableDeferred<Boolean>()
                val candidate = TextToSpeech(context.applicationContext, { initialized.complete(it == TextToSpeech.SUCCESS) }, name)
                try {
                    if (withTimeoutOrNull(10000) { initialized.await() } == true) {
                        val v = offlineVoice(candidate)
                        if (v != null) { tts.shutdown(); tts = candidate; engineName = name; voice = v; listen(tts); break }
                    }
                } finally { if (tts !== candidate) candidate.shutdown() }
            }
        }
        val selected = voice ?: throw IllegalStateException("Нет установленного офлайн-голоса ${language.uppercase()}${selectedName?.let { ": $it" }.orEmpty()}. Выберите голос или установите его в Google TTS.")
        if (selectedName != null) {
            check(tts.engines.any { it.name == GoogleVoices.ENGINE }) { "Google TTS не установлен" }
            engineName = GoogleVoices.ENGINE
        }
        check(tts.setVoice(selected) == TextToSpeech.SUCCESS)
        tts.setSpeechRate(1f); tts.setPitch(1f)
        return "$engineName:${selected.name}".also { voiceIdentity = it }
    }
    override suspend fun synthesize(fragment: SpeechFragment, target: File) {
        require(fragment.language == SpeechLanguage.EN)
        selectedIdentity()
        val textToSpeak = if (ruVoicePrefs != null) {
            val rules = ruVoicePrefs.rules()
            val replacements = ruVoicePrefs.replacements()
            RuVoiceRuntime.prepareForExternal(fragment.text, rules, replacements, userDict = null, convertStress = true)
        } else fragment.text
        withTimeout(30000) {
            suspendCancellableCoroutine<Unit> { continuation ->
                val id = UUID.randomUUID().toString()
                requests[id] = continuation
                continuation.invokeOnCancellation { requests.remove(id); tts.stop() }
                if (tts.synthesizeToFile(textToSpeak.ifBlank { " " }, Bundle(), target, id) != TextToSpeech.SUCCESS) {
                    requests.remove(id)
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException("EN synthesizeToFile отклонён"))
                }
            }
        }
        check(target.length() > 44) { "Пустое EN аудио" }
    }
    override fun cancel() { tts.stop(); requests.values.forEach { it.cancel() }; requests.clear() }
    override fun close() { cancel(); tts.shutdown() }
}

class RussianSynthesizer(
    context: Context,
    initialVoice: RussianVoice = RussianVoice.KSENIYA,
    private val ruVoicePrefs: RuVoicePrefs? = null
) : AudioSynthesizer {
    @Volatile var voice: RussianVoice = initialVoice
        private set
    override val identity get() = "${voice.key}-v5_6_ru-24000-prep2-empty1-letters1${ruVoicePrefs?.let { "-s${it.settingsStamp()}" }.orEmpty()}"
    private val engine = RussianEngine(context.applicationContext)
    internal val russianEngine: RussianEngine get() = engine
    @Volatile private var generation = 0
    override suspend fun synthesize(fragment: SpeechFragment, target: File) {
        require(fragment.language == SpeechLanguage.RU)
        val current = generation
        val job = currentCoroutineContext()[Job]!!
        val selected = voice
        val rules = ruVoicePrefs?.rules()
        val userDict = ruVoicePrefs?.userDict().orEmpty()
        val replacements = ruVoicePrefs?.replacements()
        val volume = ruVoicePrefs?.volume ?: 1f
        val audit = if (ruVoicePrefs?.auditNames == true) ruVoicePrefs.audit else null
        val pcm = engine.synthesize(
            fragment.text,
            selected,
            customRules = rules,
            userDict = userDict,
            replacements = replacements,
            volume = volume,
            auditCallback = if (audit != null) { raw, accented, known ->
                audit.names(raw, accented, known)
                audit.flush()
            } else null
        ) { generation != current || !job.isActive }
        job.ensureActive()
        val sentencePauseMs = ruVoicePrefs?.sentencePauseMs ?: 0
        val finalPcm = if (sentencePauseMs > 0) {
            val padSamples = (24000L * sentencePauseMs / 1000L).toInt().coerceAtMost(24000 * 5)
            FloatArray(pcm.size + padSamples).also { pcm.copyInto(it) }
        } else pcm
        writeWav(target, finalPcm, 24000)
    }
    override fun cancel() { generation++ }
    /** Called by the service after invalidating the old queue; no model copy/reload. */
    fun selectVoice(selected: RussianVoice) { voice = selected }
    override fun close() { engine.close() }
}

internal fun writeWav(file: File, pcm: FloatArray, rate: Int) {
    RandomAccessFile(file, "rw").use { out ->
        fun int(v: Int) { out.writeInt(Integer.reverseBytes(v)) }
        fun short(v: Int) { out.writeShort(java.lang.Short.reverseBytes(v.toShort()).toInt()) }
        out.setLength(0); out.writeBytes("RIFF"); int(36 + pcm.size * 2); out.writeBytes("WAVEfmt ")
        int(16); short(1); short(1); int(rate); int(rate * 2); short(2); short(16)
        out.writeBytes("data"); int(pcm.size * 2)
        val bytes = ByteArray(pcm.size * 2)
        pcm.forEachIndexed { i, sample -> val v = (sample.coerceIn(-1f, 1f) * 32767).toInt(); bytes[2*i] = v.toByte(); bytes[2*i+1] = (v shr 8).toByte() }
        out.write(bytes)
    }
}
