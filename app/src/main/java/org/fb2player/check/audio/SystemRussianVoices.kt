package org.fb2player.check.audio

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import kotlinx.coroutines.*
import java.util.concurrent.Executor

/** Engine and voice together identify a system voice; names alone can collide. */
data class SystemRussianVoice(val engine: String, val name: String) {
    val key: String get() = "tts|${Uri.encode(engine)}|${Uri.encode(name)}"
    companion object {
        fun parse(key: String?): SystemRussianVoice? {
            if (key == null || key.length > 4096) return null
            val parts = key.split('|')
            if (parts.size != 3 || parts[0] != "tts") return null
            val engine = Uri.decode(parts[1]); val name = Uri.decode(parts[2])
            if (!engine.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")) || name.isBlank()) return null
            return SystemRussianVoice(engine, name).takeIf { it.key == key }
        }
    }
}

/** Do not let TextToSpeech's automatic fallback bind to a different engine. */
private class EngineContext(context: Context, private val engine: String) : ContextWrapper(context.applicationContext) {
    override fun getApplicationContext(): Context = this
    private fun allowed(intent: Intent) = (intent.component?.packageName ?: intent.`package`) == engine
    override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean =
        allowed(service) && super.bindService(service, conn, flags)
    override fun bindService(service: Intent, flags: Int, executor: Executor, conn: ServiceConnection): Boolean =
        allowed(service) && super.bindService(service, flags, executor, conn)
}

internal class SystemTtsConnection(context: Context, val engine: String) : AutoCloseable {
    private val ready = CompletableDeferred<Boolean>()
    val tts = TextToSpeech(EngineContext(context, engine), { ready.complete(it == TextToSpeech.SUCCESS) }, engine)
    suspend fun awaitReady() {
        check(withTimeoutOrNull(15000) { ready.await() } == true) { "Русский TTS недоступен: $engine. Выберите другой голос или установите его данные." }
        check(tts.engines.any { it.name == engine }) { "Движок русского TTS больше не установлен: $engine" }
    }
    suspend fun voices(): List<Voice> {
        awaitReady()
        fun installed() = tts.voices.orEmpty().filter {
            it.locale.language in listOf("ru", "rus") && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
        }
        var result = installed()
        repeat(5) { if (result.isEmpty()) { delay(100); result = installed() } }
        return result
    }
    override fun close() { tts.shutdown() }
}

/** Catalog only, no speak(), playback or device-wide TTS setting changes. */
object SystemRussianVoices {
    data class Choice(val selection: SystemRussianVoice, val label: String, val needsNetwork: Boolean)
    data class Catalog(val choices: List<Choice>, val failures: List<String>)
    suspend fun installed(context: Context): Catalog {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val services = pm.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
            .distinctBy { it.serviceInfo.packageName }.sortedBy { it.serviceInfo.packageName }
        val choices = mutableListOf<Choice>(); val failures = mutableListOf<String>()
        for (service in services) {
            val engine = service.serviceInfo.packageName
            val label = service.serviceInfo.applicationInfo.loadLabel(pm).toString()
            try {
                SystemTtsConnection(context, engine).use { connection ->
                    for (voice in connection.voices().sortedWith(compareBy<Voice> { it.locale.toLanguageTag() }.thenBy { it.name })) {
                        choices += Choice(SystemRussianVoice(engine, voice.name),
                            "$label · ${voice.name} · ${voice.locale.getDisplayName()} · ${if (voice.isNetworkConnectionRequired) "нужен интернет" else "офлайн"}", voice.isNetworkConnectionRequired)
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { failures += "$label: ${e.message ?: "каталог недоступен"}" }
        }
        return Catalog(choices.distinctBy { it.selection.key }, failures)
    }
}
