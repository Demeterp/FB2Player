package org.fb2player.check.audio

import android.app.PendingIntent
import android.content.Intent
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.*
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.*
import org.fb2player.check.CheckApplication
import org.fb2player.check.MainActivity
import org.fb2player.check.settings.RuVoicePrefs
import org.fb2player.library.*
import ru.kost.ruvoice.RussianVoice
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.sqrt

@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    companion object {
        const val OPEN = "org.fb2player.OPEN"
        const val NAVIGATE = "org.fb2player.NAVIGATE"
        const val BOOKMARK = "org.fb2player.BOOKMARK"
        const val TIMER = "org.fb2player.TIMER"
        const val VOICE = "org.fb2player.VOICE"
        const val RELOAD_SETTINGS = "org.fb2player.RELOAD_SETTINGS"
        const val DELETE_BOOK = "org.fb2player.DELETE_BOOK"
        const val PREVIEW = "org.fb2player.PREVIEW"
        const val PREVIEW_STOP = "org.fb2player.PREVIEW_STOP"
        const val STATUS = "org.fb2player.STATUS"
        const val ERROR = "org.fb2player.ERROR"
        const val SHAKE_WINDOW_MS = 4 * 60_000L
        const val SHAKE_COOLDOWN_MS = 2_500L
    }
    private val library get() = (application as CheckApplication).library
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val storage = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private lateinit var exo: ExoPlayer
    private lateinit var session: MediaSession
    private lateinit var ru: RussianSynthesizer
    private var systemRu: SystemRussianSynthesizer? = null
    private var russianSelection = RussianVoice.KSENIYA.key
    private lateinit var en: EnglishSynthesizer
    private lateinit var cache: AudioCache
    private lateinit var audioManager: AudioManager
    private lateinit var focus: AudioFocusRequest
    private var job: Job? = null
    @Volatile private var generation = 0L
    @Volatile private var bookId: String? = null
    private var document: BookDocument? = null
    private var paragraph = 0
    private var fragments: List<SpeechFragment> = emptyList()
    private var fragmentIndex = 0
    private var pausedAt: Long? = null
    private var initialSource = 0
    private var initialSeek = true
    private var opening = false
    private var pruning = false
    private var previewing = false
    private var previewReturnBook: String? = null
    private var previewReturnOffset = 0
    private val previewDir by lazy { File(cacheDir, "preview").apply { mkdirs() } }
    private var error: String? = null
    private val queue = mutableListOf<Clip>()
    private val prefs by lazy { getSharedPreferences("playback", MODE_PRIVATE) }
    private lateinit var ruVoicePrefs: RuVoicePrefs
    private var lastSettingsStamp = ""
    private val ruVoiceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key.startsWith("dict_cur_") || key.startsWith("dict_scope_") ||
            key == "audit_sort_alpha" || key == "audit_replace" ||
            key == "replace_stress_open" || key == "replace_sample_open" ||
            key == "preview_text" || key == "dict_preview_text" ||
            key == "system_dicts_at" || key == "names_dict_made"
        ) return@OnSharedPreferenceChangeListener
        handler.post {
            if (key == "shake_keep_awake" || key == "shake_threshold") {
                updateShakeSensor()
                return@post
            }
            if (key == "pitch") {
                val speed = exo.playbackParameters.speed
                exo.setPlaybackParameters(PlaybackParameters(speed, ruVoicePrefs.pitch))
                return@post
            }
            val newStamp = ruVoicePrefs.settingsStamp()
            if (newStamp != lastSettingsStamp) {
                lastSettingsStamp = newStamp
                invalidateForSettings()
            }
        }
    }
    private fun invalidateForSettings() {
        if (previewing) return
        val id = bookId ?: return
        val at = currentPosition()?.sourceOffset ?: initialSource
        val playing = exo.playWhenReady
        // Soft invalidation from current position without recording a history entry.
        openBook(id, at, true, playing, false)
    }
    private data class Clip(val fragment: SpeechFragment, val file: File, val duration: Long, val key: String)
    /** Step 5 can consume this monotonic counter; buffering and pauses never count. */
    var soundingTimeMs = 0L; private set
    private lateinit var sleepTimer: SleepTimer
    private var expiring = false
    private var ducked = false
    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null
    private var shakeRegistered = false
    private var lastShakeAt = 0L
    private val shakeListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!ruVoicePrefs.shakeKeepAwake || sleepTimer.expired || sleepTimer.remainingMs > SHAKE_WINDOW_MS) {
                updateShakeSensor()
                return
            }
            val x = event.values[0]
            val y = event.values[1]
            val z = event.values[2]
            val magnitude = sqrt(x * x + y * y + z * z)
            val deviation = abs(magnitude - SensorManager.GRAVITY_EARTH)
            if (deviation >= ruVoicePrefs.shakeThreshold) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastShakeAt >= SHAKE_COOLDOWN_MS) {
                    lastShakeAt = now
                    BellChime.play()
                    sleepTimer.reset()
                    updateVolume()
                    updateShakeSensor()
                }
            }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }
    private fun updateShakeSensor() {
        val shouldListen = ruVoicePrefs.shakeKeepAwake &&
            !previewing &&
            !sleepTimer.expired &&
            sleepTimer.remainingMs in 1..SHAKE_WINDOW_MS &&
            ::exo.isInitialized && exo.isPlaying
        val sm = sensorManager ?: return
        val accel = accelerometer ?: return
        if (shouldListen && !shakeRegistered) {
            shakeRegistered = sm.registerListener(shakeListener, accel, SensorManager.SENSOR_DELAY_NORMAL)
        } else if (!shouldListen && shakeRegistered) {
            sm.unregisterListener(shakeListener)
            shakeRegistered = false
        }
    }
    private fun updateVolume() { exo.volume = sleepTimer.gain * if (ducked) .5f else 1f }
    private var lastTick = 0L
    private var wasSounding = false
    private var sinceSave = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            accountSound(now, exo.isPlaying)
            if (now - sinceSave >= 2000) { persist(); sinceSave = now }
            handler.postDelayed(this, 250)
        }
    }
    override fun onCreate() {
        super.onCreate()
        sleepTimer = SleepTimer(prefs.getInt("timerMinutes", 15).takeIf { it in SleepTimer.choices } ?: 15)
        ruVoicePrefs = RuVoicePrefs(this)
        scope.launch(dispatcher) { ruVoicePrefs.ensureSystemDicts() }
        lastSettingsStamp = ruVoicePrefs.settingsStamp()
        ruVoicePrefs.prefs.registerOnSharedPreferenceChangeListener(ruVoiceListener)
        val savedRussian = prefs.getString("voice.ru", null)
        russianSelection = savedRussian?.takeIf { RussianVoice.find(it) != null || SystemRussianVoice.parse(it) != null } ?: RussianVoice.KSENIYA.key
        ru = RussianSynthesizer(this, RussianVoice.saved(russianSelection), ruVoicePrefs)
        systemRu = SystemRussianVoice.parse(russianSelection)?.let { SystemRussianSynthesizer(this, it, ruVoicePrefs) { ru.russianEngine } }
        en = EnglishSynthesizer(this, selectedName = prefs.getString("voice.en", null), ruVoicePrefs = ruVoicePrefs)
        cache = AudioCache(File(cacheDir, "speech"))
        sensorManager = getSystemService(SensorManager::class.java)
        accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        audioManager = getSystemService(AudioManager::class.java)
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener({ change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> { ducked = true; updateVolume() }
                    AudioManager.AUDIOFOCUS_GAIN -> { ducked = false; updateVolume() }
                    AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pauseReading()
                }
            }, handler)
            .setWillPauseWhenDucked(true).build()
        exo = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), false)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_LOCAL)
            setPlaybackParameters(PlaybackParameters(PlaybackRules.speed(prefs.getInt("speed", 10).coerceIn(5, 20)), ruVoicePrefs.pitch))
            addListener(object : Player.Listener {
                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    if (!playWhenReady && !opening) {
                        // Includes noisy-route pauses made directly by ExoPlayer.
                        if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                            ducked = false; updateVolume(); audioManager.abandonAudioFocusRequest(focus)
                        }
                        if (pausedAt == null) pausedAt = SystemClock.elapsedRealtime(); persist() }
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    val now = SystemClock.elapsedRealtime()
                    accountSound(now, isPlaying)
                }
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { if (!opening && !pruning) { persist(); fill() } }
                override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                    prefs.edit().putInt("speed", (playbackParameters.speed * 10).toInt()).apply()
                }
                override fun onPlayerError(error: PlaybackException) { fail(error.message ?: "Ошибка аудио") }
            })
        }
        val controlled = object : ForwardingPlayer(exo) {
            override fun play() = resumeReading()
            override fun pause() = pauseReading()
            override fun setPlayWhenReady(playWhenReady: Boolean) { if (playWhenReady) resumeReading() else pauseReading() }
            override fun setPlaybackSpeed(speed: Float) { exo.setPlaybackParameters(PlaybackParameters(PlaybackRules.speed((speed * 10).toInt().coerceIn(5,20)), ruVoicePrefs.pitch)) }
            override fun setPlaybackParameters(playbackParameters: PlaybackParameters) = setPlaybackSpeed(playbackParameters.speed)
        }
        session = MediaSession.Builder(this, controlled)
            .setSessionActivity(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                    if (controller.uid != applicationInfo.uid) return MediaSession.ConnectionResult.reject()
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(SessionCommand(OPEN, Bundle.EMPTY)).add(SessionCommand(NAVIGATE, Bundle.EMPTY)).add(SessionCommand(BOOKMARK, Bundle.EMPTY)).add(SessionCommand(STATUS, Bundle.EMPTY)).add(SessionCommand(TIMER, Bundle.EMPTY)).add(SessionCommand(VOICE, Bundle.EMPTY)).add(SessionCommand(RELOAD_SETTINGS, Bundle.EMPTY)).add(SessionCommand(DELETE_BOOK, Bundle.EMPTY)).add(SessionCommand(PREVIEW, Bundle.EMPTY)).add(SessionCommand(PREVIEW_STOP, Bundle.EMPTY)).build()).build()
                }
                override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, command: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                    when (command.customAction) {
                        PREVIEW -> {
                            val text = args.getString("text").orEmpty()
                            if (text.isNotBlank()) startPreview(text)
                            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                        }
                        PREVIEW_STOP -> {
                            exitPreview(restoreBook = true)
                            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                        }
                        DELETE_BOOK -> {
                            val id = args.getString("book") ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                            if (previewReturnBook == id) previewReturnBook = null
                            if (bookId == id) {
                                generation++
                                job?.cancel(); ru.cancel(); systemRu?.cancel(); en.cancel()
                                opening = true; exo.pause(); exo.clearMediaItems(); opening = false
                                queue.clear(); document = null; bookId = null; error = null
                                fragments = emptyList(); fragmentIndex = 0
                                initialSeek = true; initialSource = 0; pausedAt = null
                                audioManager.abandonAudioFocusRequest(focus)
                            }
                            if (prefs.getString("book", null) == id) {
                                prefs.edit().remove("book").remove("fragmentStart").remove("audioMs").remove("key").apply()
                            }
                            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                        }
                        RELOAD_SETTINGS -> {
                            if (previewing) exitPreview(restoreBook = true)
                            lastSettingsStamp = ruVoicePrefs.settingsStamp()
                            exo.setPlaybackParameters(PlaybackParameters(exo.playbackParameters.speed, ruVoicePrefs.pitch))
                            invalidateForSettings()
                            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                        }
                        VOICE -> {
                            if (previewing) exitPreview(restoreBook = true)
                            val language = args.getString("language")
                            if (language == "ru") {
                                val key = args.getString("name") ?: RussianVoice.KSENIYA.key
                                val embedded = RussianVoice.find(key)
                                val external = SystemRussianVoice.parse(key)
                                if (embedded == null && external == null) return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                                if (russianSelection != key) {
                                    val id = bookId
                                    val at = currentPosition()?.sourceOffset ?: initialSource
                                    val playing = exo.playWhenReady
                                    prefs.edit().putString("voice.ru", key).apply()
                                    if (id != null) openBook(id, at, true, playing, false)
                                    systemRu?.close()
                                    russianSelection = key
                                    systemRu = external?.let { SystemRussianSynthesizer(this@PlaybackService, it, ruVoicePrefs) { ru.russianEngine } }
                                    if (embedded != null) ru.selectVoice(embedded)
                                }
                                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                            }
                            if (language !in listOf("en", "de")) return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                            val name = args.getString("name")
                            if (name != null && name.isBlank()) return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                            if (prefs.getString("voice.$language", null) != name) {
                                prefs.edit().putString("voice.$language", name).apply()
                                if (language == "en") {
                                    val id = bookId
                                    val at = currentPosition()?.sourceOffset ?: initialSource
                                    val playing = exo.playWhenReady
                                    // Invalidate queued WAVs using the service's current cursor.
                                    // Voice selection is not a navigation/history entry.
                                    if (id != null) openBook(id, at, true, playing, false)
                                    en.close()
                                    en = EnglishSynthesizer(this@PlaybackService, selectedName = name, ruVoicePrefs = ruVoicePrefs)
                                }
                            }
                            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                        }
                        TIMER -> {
                            val minutes = args.getInt("minutes", 15)
                            if (minutes !in SleepTimer.choices) return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                            accountSound(SystemClock.elapsedRealtime(), exo.isPlaying)
                            sleepTimer.select(minutes)
                            updateVolume()
                            prefs.edit().putInt("timerMinutes", minutes).apply()
                            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                        }
                        STATUS -> return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, Bundle().apply {
                            putBoolean("prepared", !previewing && document != null && !initialSeek && queue.isNotEmpty()); putInt("timerMinutes", sleepTimer.minutes); putLong("remainingMs", sleepTimer.remainingMs); putBoolean("expired", sleepTimer.expired)
                            putString("book", if (previewing) previewReturnBook else bookId)
                            putInt("offset", if (previewing) previewReturnOffset else (currentPosition()?.sourceOffset ?: initialSource))
                            putFloat("gain", exo.volume)
                            putString("voice.ru", russianSelection)
                            putString("voice.en", prefs.getString("voice.en", null)); putString("voice.de", prefs.getString("voice.de", null))
                        }))
                        BOOKMARK -> {
                            if (previewing) return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                            currentPosition()?.let { position -> scope.launch {
                                try { withContext(storage) { library.addPlace(position, args.getString("label", "Закладка")) } }
                                catch (e: Exception) { fail(e.message ?: "Ошибка закладки") }
                            } }
                            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                        }
                        NAVIGATE -> {
                            if (previewing) exitPreview(restoreBook = false)
                            val doc = document ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_INVALID_STATE))
                            val source = currentPosition()?.sourceOffset ?: initialSource
                            val target = when (args.getString("kind")) {
                                "minute" -> BookNavigation.minute(doc, source, args.getInt("direction"), exo.playbackParameters.speed)
                                "chapter" -> BookNavigation.chapter(doc, source, args.getInt("direction"))
                                else -> BookNavigation.offset(doc, args.getInt("offset"))
                            }
                            if (target != source) openBook(bookId!!, target, true, exo.playWhenReady)
                            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                        }
                    }
                    if (command.customAction != OPEN) return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
                    if (previewing) exitPreview(restoreBook = false)
                    val id = args.getString("book") ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                    openBook(id, args.getInt("offset", 0), args.getBoolean("force", false))
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            }).build()
        lastTick = SystemClock.elapsedRealtime(); handler.post(ticker)
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    private fun openBook(id: String, offset: Int, force: Boolean, continuePlaying: Boolean = false, recordHistory: Boolean = true) {
        if (id == bookId && !force && error == null) return
        val origin = currentPosition()
        persist()
        val record = if (recordHistory && origin != null && (force || id != bookId)) CoroutineScope(storage).async {
            library.savePosition(origin)
            library.addPlace(origin, "Перед переходом", history = true)
        } else null
        generation++; val current = generation
        if (force) prefs.edit().remove("key").apply()
        job?.cancel(); ru.cancel(); systemRu?.cancel(); en.cancel()
        // A TTS object initialized when no engines existed cannot reconnect after installation.
        // Retrying the book after an error must create a fresh connection, not reuse failed ready.
        if (error != null) {
            en.close(); en = EnglishSynthesizer(this, selectedName = prefs.getString("voice.en", null), ruVoicePrefs = ruVoicePrefs)
            systemRu?.close()
            systemRu = SystemRussianVoice.parse(russianSelection)?.let { SystemRussianSynthesizer(this, it, ruVoicePrefs) { ru.russianEngine } }
        }
        opening = true; exo.pause(); exo.clearMediaItems(); opening = false
        if (id != bookId) sleepTimer.reset()
        updateVolume()
        // Keep playback intent through preparation. Focus loss or Pause cancels it
        // through the normal player path, including while the playlist is empty.
        exo.playWhenReady = continuePlaying && !sleepTimer.expired
        queue.clear(); document = null; bookId = id; error = null; initialSeek = true; initialSource = offset
        pausedAt = null
        job = scope.launch {
            try {
                record?.await()
                val doc = withContext(dispatcher) { library.load(id) }
                if (current != generation) return@launch
                document = doc
                initialSource = BookNavigation.offset(doc, offset)
                withContext(storage) { library.savePosition(ReadingPosition(id, doc.paragraphAt(initialSource).chapterId, initialSource)) }
                paragraph = doc.paragraphs.indexOf(doc.paragraphAt(initialSource))
                fragments = emptyList(); fragmentIndex = 0
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { fail(e.message ?: "Ошибка открытия книги") }
        }.also { it.invokeOnCompletion { scope.launch { fill() } } }
    }
    private fun nextFragment(): SpeechFragment? {
        val doc = document ?: return null
        while (true) {
            if (fragmentIndex < fragments.size) {
                val f = fragments[fragmentIndex++]
                if (initialSeek && f.mappings.last().source.endExclusive <= initialSource) continue
                return f
            }
            if (paragraph >= doc.paragraphs.size) return null
            fragments = library.fragments(doc, paragraph++); fragmentIndex = 0
        }
    }
    private fun startPreview(text: String) {
        if (!previewing) {
            previewReturnBook = bookId
            previewReturnOffset = currentPosition()?.sourceOffset ?: initialSource
            persist()
        }
        generation++; val current = generation
        job?.cancel(); ru.cancel(); systemRu?.cancel(); en.cancel()
        opening = true; exo.pause(); exo.clearMediaItems(); opening = false
        previewing = true; pausedAt = null; error = null
        exo.setPlaybackParameters(PlaybackParameters(exo.playbackParameters.speed, ruVoicePrefs.pitch))
        updateVolume()
        previewDir.listFiles().orEmpty().forEach { it.delete() }
        if (audioManager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        job = scope.launch {
            val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FB2Player:preview")
            wake.acquire(120000)
            try {
                val previewFragments = withContext(dispatcher) { TextPreparation().prepare(text, 0) }
                if (previewFragments.isEmpty()) return@launch
                for ((i, fragment) in previewFragments.withIndex()) {
                    val engine: AudioSynthesizer = if (fragment.language == SpeechLanguage.RU) systemRu ?: ru else en
                    val target = File(previewDir, "p-$current-$i.wav")
                    withContext(dispatcher) { engine.synthesize(fragment, target) }
                    ensureActive()
                    if (current != generation || !previewing) return@launch
                    exo.addMediaItem(
                        MediaItem.Builder()
                            .setMediaId("preview-$current-$i")
                            .setUri(target.toURI().toString())
                            .setMediaMetadata(MediaMetadata.Builder().setTitle("Прослушивание").setSubtitle(fragment.language.name).build())
                            .build()
                    )
                    if (i == 0) {
                        exo.prepare()
                        exo.play()
                    } else if (exo.playbackState == Player.STATE_ENDED) {
                        exo.prepare()
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (current == generation) fail(e.message ?: "Ошибка предпрослушивания") }
            finally { if (wake.isHeld) wake.release() }
        }
    }
    private fun exitPreview(restoreBook: Boolean) {
        if (!previewing) return
        generation++
        job?.cancel(); ru.cancel(); systemRu?.cancel(); en.cancel()
        opening = true; exo.pause(); exo.clearMediaItems(); opening = false
        audioManager.abandonAudioFocusRequest(focus)
        previewing = false
        previewDir.listFiles().orEmpty().forEach { it.delete() }
        val b = previewReturnBook; val o = previewReturnOffset
        previewReturnBook = null
        if (restoreBook && b != null) openBook(b, o, true, false, false)
    }
    private fun fill() {
        if (previewing || job?.isActive == true || document == null || error != null) return
        val current = generation
        job = scope.launch {
            val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FB2Player:synthesis")
            wake.acquire(120000)
            try {
                prune()
                while (queue.size - exo.currentMediaItemIndex.coerceAtLeast(0) < 3) {
                    val fragment = nextFragment() ?: break
                    val engine: AudioSynthesizer = if (fragment.language == SpeechLanguage.RU) systemRu ?: ru else en
                    val pins = queue.map { it.file }.toSet()
                    val clip = withContext(dispatcher) {
                        val engineId = engine.selectedIdentity()
                        val settingsStamp = ruVoicePrefs.settingsStamp()
                        val key = cache.key("$bookId|${fragment.preparationVersion}|${fragment.mappings.first().source.start}|${fragment.mappings.last().source.endExclusive}|$engineId|$settingsStamp|${fragment.text}")
                        val file = cache.get(key) ?: run {
                            val temp = File.createTempFile("synth-", ".tmp", cache.directory)
                            try { engine.synthesize(fragment, temp); ensureActive(); cache.commit(temp, key, pins) }
                            finally { temp.delete() }
                        }
                        val duration = MediaMetadataRetriever().let { retriever ->
                            try { retriever.setDataSource(file.path); retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() }
                            finally { retriever.release() }
                        }
                        Clip(fragment, file, duration, key)
                    }
                    ensureActive()
                    if (current != generation) return@launch
                    queue += clip
                    exo.addMediaItem(MediaItem.Builder().setMediaId(clip.key).setUri(clip.file.toURI().toString())
                        .setMediaMetadata(MediaMetadata.Builder().setTitle(document!!.metadata.title).setSubtitle(fragment.language.name).build()).build())
                    if (initialSeek) {
                        initialSeek = false
                        val start = fragment.mappings.first().source.start
                        val saved = if (prefs.getString("book", null) == bookId && prefs.getInt("fragmentStart", -1) == start && prefs.getString("key", null) == clip.key)
                            prefs.getLong("audioMs", 0) else {
                            val end = fragment.mappings.last().source.endExclusive
                            clip.duration * (initialSource - start).coerceAtLeast(0) / (end - start).coerceAtLeast(1)
                        }
                        exo.seekTo(0, saved.coerceIn(0, clip.duration))
                        exo.prepare()
                    } else if (exo.playbackState == Player.STATE_ENDED) { exo.prepare() }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (current == generation) fail(e.message ?: "Ошибка синтеза") }
            finally { if (wake.isHeld) wake.release() }
        }
    }
    private fun prune() {
        var index = exo.currentMediaItemIndex
        var retained = 0L; var keepFrom = index
        while (keepFrom > 0 && retained < 5000 && index - keepFrom < 16) { keepFrom--; retained += queue[keepFrom].duration }
        if (keepFrom > 0) { pruning = true; exo.removeMediaItems(0, keepFrom); repeat(keepFrom) { queue.removeAt(0) }; pruning = false }
    }
    private fun resumeReading() {
        if (error != null) { fail(error!!); return }
        if (exo.mediaItemCount == 0) return
        if (audioManager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        pausedAt?.let { at ->
            val (index, ms) = PlaybackRules.resume(exo.currentMediaItemIndex, exo.currentPosition, queue.map { it.duration }, SystemClock.elapsedRealtime() - at)
            exo.seekTo(index, ms)
        }
        if (sleepTimer.expired) sleepTimer.reset()
        updateVolume()
        pausedAt = null; exo.play(); fill()
    }
    private fun accountSound(now: Long, sounding: Boolean) {
        if (previewing) { lastTick = now; wasSounding = false; return }
        val elapsed = if (wasSounding) (now - lastTick).coerceAtLeast(0) else 0L
        soundingTimeMs += elapsed
        lastTick = now; wasSounding = sounding
        val expiredNow = sleepTimer.consume(elapsed)
        updateVolume()
        updateShakeSensor()
        if (expiredNow && !expiring) {
            expiring = true
            pauseReading()
            expiring = false
        }
    }
    private fun pauseReading() { ducked = false; updateVolume(); if (pausedAt == null) pausedAt = SystemClock.elapsedRealtime(); exo.pause(); persist(); audioManager.abandonAudioFocusRequest(focus) }
    private fun currentPosition(): ReadingPosition? {
        val id = bookId ?: return null
        val doc = document ?: return null
        val clip = queue.getOrNull(exo.currentMediaItemIndex)
        val source = if (clip == null || initialSeek) initialSource else {
            val ms = exo.currentPosition.coerceIn(0, clip.duration)
            val output = (clip.fragment.text.length * ms / clip.duration.coerceAtLeast(1)).toInt()
            BookNavigation.offset(doc, clip.fragment.sourceAt(output).start)
        }
        return ReadingPosition(id, doc.paragraphAt(source).chapterId, source)
    }
    private fun persist() {
        if (opening || pruning || previewing) return
        val position = currentPosition() ?: return
        val clip = queue.getOrNull(exo.currentMediaItemIndex)
        if (!initialSeek && clip != null) prefs.edit().putString("book", position.bookId)
            .putInt("fragmentStart", clip.fragment.mappings.first().source.start)
            .putLong("audioMs", exo.currentPosition.coerceIn(0, clip.duration)).putString("key", clip.key).apply()
        // A single FIFO storage worker preserves old checkpoints before transition targets.
        CoroutineScope(storage).launch { library.savePosition(position) }
    }
    private fun fail(message: String) {
        android.util.Log.e("FB2Playback", message)
        error = message; pauseReading()
        session.broadcastCustomCommand(SessionCommand(ERROR, Bundle.EMPTY), Bundle().apply { putString("message", message); putBoolean("english", message.contains("EN") || message.contains("английск")) })
    }
    override fun onDestroy() {
        generation++; persist(); ru.cancel(); systemRu?.cancel(); en.cancel(); job?.cancel()
        handler.removeCallbacks(ticker); audioManager.abandonAudioFocusRequest(focus)
        if (shakeRegistered) { sensorManager?.unregisterListener(shakeListener); shakeRegistered = false }
        ruVoicePrefs.prefs.unregisterOnSharedPreferenceChangeListener(ruVoiceListener)
        session.release(); exo.release()
        // Native forward is non-interruptible. Destroy models on the same worker after it returns.
        scope.cancel()
        CoroutineScope(dispatcher).launch { ru.close(); systemRu?.close(); en.close(); dispatcher.close() }
        CoroutineScope(storage).launch { storage.close() }
        super.onDestroy()
    }
}
