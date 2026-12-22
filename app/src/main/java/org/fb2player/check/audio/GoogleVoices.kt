package org.fb2player.check.audio

import android.content.Context
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

/** Catalog only: never speaks or owns a player. */
object GoogleVoices {
    const val ENGINE = "com.google.android.tts"
    data class Choice(val name: String, val label: String)
    suspend fun installed(context: Context, language: String): List<Choice> {
        require(language in listOf("en", "de"))
        val initialized = CompletableDeferred<Boolean>()
        val tts = TextToSpeech(context.applicationContext, { initialized.complete(it == TextToSpeech.SUCCESS) }, ENGINE)
        try {
            check(withTimeout(20000) { initialized.await() }) { "Google TTS недоступен. Установите Speech Services by Google." }
            check(tts.engines.any { it.name == ENGINE }) { "Google TTS не установлен" }
            // Explicitly refuse Android's fallback to another default engine.
            fun choices() = tts.voices.orEmpty().filter {
                it.locale.language == language && !it.isNetworkConnectionRequired && "notInstalled" !in it.features.orEmpty()
            }.sortedWith(compareBy<android.speech.tts.Voice> { it.locale.toLanguageTag() }.thenBy { it.name })
                .map { Choice(it.name, "${it.locale.getDisplayName(java.util.Locale.getDefault())} · ${it.name}") }
            var voices = choices()
            repeat(10) { if (voices.isEmpty()) { delay(100); voices = choices() } }
            return voices
        } finally { tts.shutdown() }
    }
}
