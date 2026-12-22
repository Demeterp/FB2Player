package org.fb2player.check

import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.media3.common.Player
import androidx.media3.session.*
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.fb2player.check.audio.PlaybackService
import org.fb2player.library.*
import java.util.concurrent.Executors

/** UI is a controller of the service; it never writes a reading position. */
class MainActivity : ComponentActivity() {
    private val library get() = (application as CheckApplication).library
    private val worker = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private var pending: PendingImport? = null
    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val preferences by lazy { getSharedPreferences("reader", MODE_PRIVATE) }
    private var selectedId by mutableStateOf<String?>(null)
    private var document by mutableStateOf<BookDocument?>(null)
    private var entries by mutableStateOf<List<LibraryEntry>>(emptyList())
    private var lengths by mutableStateOf<Map<String, Int>>(emptyMap())
    private var places by mutableStateOf<List<SavedPlace>>(emptyList())
    private var offset by mutableIntStateOf(0)
    private var minutes by mutableIntStateOf(15)
    private var remaining by mutableLongStateOf(900000L)
    private var playing by mutableStateOf(false)
    private var prepared by mutableStateOf(false)
    private var speed by mutableFloatStateOf(1f)
    private var connected by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var message by mutableStateOf<String?>(null)
    private var english by mutableStateOf(false)
    private var sheet by mutableStateOf<String?>(null)
    private var voices by mutableStateOf<List<org.fb2player.check.audio.GoogleVoices.Choice>>(emptyList())
    private var voiceLoading by mutableStateOf(false)
    private var russianVoices by mutableStateOf<List<org.fb2player.check.audio.SystemRussianVoices.Choice>>(emptyList())
    private var russianCatalogMessage by mutableStateOf<String?>(null)
    private var selectedVoices by mutableStateOf<Map<String, String?>>(emptyMap())
    private var fontOffset by mutableIntStateOf(0)
    private var loadGeneration = 0
    private val statusTick = object : Runnable {
        override fun run() { refreshStatus(); handler.postDelayed(this, 500) }
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        fontOffset = preferences.getInt("fontOffset", 0).coerceIn(-9, 19)
        window.statusBarColor = android.graphics.Color.rgb(14, 12, 11)
        window.navigationBarColor = android.graphics.Color.rgb(14, 12, 11)
        setContent {
            ReaderUi(entries, lengths, selectedId, document, offset, minutes, remaining, playing, prepared,
                connected, busy, speed, sheet, places, message, english,
                onOpen = { openPicker(it) }, onBook = { showBook(it) },
                onLibrary = { selectedId = null; document = null; loadGeneration++; refreshLibrary() },
                onPlay = { controller?.let { if (it.playWhenReady) it.pause() else it.play() } },
                onNavigate = { kind, direction, at -> navigate(kind, direction, at) },
                onSheet = { showSheet(it) }, onDismiss = { sheet = null },
                onTimer = { command(PlaybackService.TIMER, Bundle().apply { putInt("minutes", it) }); refreshStatus() },
                onSpeed = { controller?.setPlaybackSpeed(it) },
                onBookmark = { label -> command(PlaybackService.BOOKMARK, Bundle().apply { putString("label", label) }) },
                onPlace = { navigate("offset", 0, it.position.sourceOffset); sheet = null },
                onDelete = { place -> val id = selectedId; val history = sheet == "history"; if (id != null) task { library.removePlace(id, place.id, history); runOnUiThread { showSheet(if (history) "history" else "places") } } },
                onInstall = { installEnglish() }, onClearMessage = { message = null },
                fontOffset = fontOffset,
                voices = voices, voiceLoading = voiceLoading, selectedVoices = selectedVoices,
                russianVoices = russianVoices, russianCatalogMessage = russianCatalogMessage,
                onVoice = { language, name -> command(PlaybackService.VOICE, Bundle().apply { putString("language", language); putString("name", name) }); sheet = null; refreshStatus() },
                onFontChange = { delta ->
                    fontOffset = (fontOffset + delta).coerceIn(-9, 19)
                    preferences.edit().putInt("fontOffset", fontOffset).apply()
                },
                onRetry = { selectedId?.let { command(PlaybackService.OPEN, Bundle().apply { putString("book", it); putInt("offset", offset); putBoolean("force", true) }) } })
        }
        refreshLibrary()
        selectedId = state?.getString("book") ?: preferences.getString("lastBook", null)
        selectedId?.let { showBook(it) }
        if (selectedId == null && state == null) task {
            val last = library.list().firstOrNull()
            runOnUiThread { if (!isDestroyed && selectedId == null && last != null) showBook(last.id) }
        }
        connectPlayer()
    }
    override fun onStart() { super.onStart(); handler.post(statusTick) }
    override fun onStop() { handler.removeCallbacks(statusTick); super.onStop() }
    private fun connectPlayer() {
        val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java)))
            .setListener(object : MediaController.Listener {
                override fun onCustomCommand(controller: MediaController, command: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                    if (command.customAction == PlaybackService.ERROR && !isDestroyed) {
                        message = args.getString("message"); english = args.getBoolean("english")
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            }).buildAsync()
        controllerFuture = future
        future.addListener({ if (!isDestroyed) runCatching {
            controller = future.get(); connected = true
            controller!!.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) { syncPlayer() }
            })
            selectedId?.let { id -> task { val saved = library.open(id).second; runOnUiThread { if (selectedId == id) sendBook(id, saved.sourceOffset) } } }
            syncPlayer(); refreshStatus()
        }.onFailure { message = it.message } }, mainExecutor)
    }
    private fun syncPlayer() { controller?.let { playing = it.playWhenReady; speed = it.playbackParameters.speed } }
    private fun refreshStatus() {
        val c = controller ?: return
        val future = c.sendCustomCommand(SessionCommand(PlaybackService.STATUS, Bundle.EMPTY), Bundle.EMPTY)
        future.addListener({ if (!isDestroyed) runCatching {
            val b = future.get().extras
            selectedVoices = mapOf("ru" to b.getString("voice.ru", "kseniya"), "en" to b.getString("voice.en"), "de" to b.getString("voice.de"))
            minutes = b.getInt("timerMinutes", 15); remaining = b.getLong("remainingMs")
            if (selectedId == b.getString("book")) { offset = b.getInt("offset"); prepared = b.getBoolean("prepared") }
            syncPlayer()
        } }, mainExecutor)
    }
    private fun command(action: String, args: Bundle) { controller?.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), args) }
    private fun sendBook(id: String, at: Int) { prepared = false; command(PlaybackService.OPEN, Bundle().apply { putString("book", id); putInt("offset", at) }) }
    private fun navigate(kind: String, direction: Int, at: Int) {
        prepared = false
        command(PlaybackService.NAVIGATE, Bundle().apply { putString("kind", kind); putInt("direction", direction); putInt("offset", at) })
    }
    private fun task(action: () -> Unit) {
        if (worker.isShutdown) return
        worker.execute { try { action() } catch (e: Exception) { runOnUiThread { if (!isDestroyed) { busy = false; english = false; message = e.message ?: "Ошибка" } } } }
    }
    private fun refreshLibrary() { task {
        val list = library.list()
        val knownLengths = list.associate { it.id to preferences.getInt("length.${it.id}", 0) }
        runOnUiThread { entries = list; lengths = knownLengths }
    } }
    private fun showBook(id: String) {
        selectedId = id; document = null; prepared = false; sheet = null
        preferences.edit().putString("lastBook", id).apply()
        val generation = ++loadGeneration
        task {
            val (doc, saved) = library.open(id)
            preferences.edit().putInt("length.$id", doc.textLength).apply()
            runOnUiThread { if (!isDestroyed && generation == loadGeneration) { document = doc; offset = saved.sourceOffset; sendBook(id, offset) } }
        }
    }
    private fun showSheet(value: String) {
        sheet = value
        if (value == "voice.ru") {
            russianVoices = emptyList(); russianCatalogMessage = null; voiceLoading = true
            task {
                try {
                    val catalog = kotlinx.coroutines.runBlocking { org.fb2player.check.audio.SystemRussianVoices.installed(this@MainActivity) }
                    runOnUiThread { if (!isDestroyed && sheet == value) {
                        russianVoices = catalog.choices; russianCatalogMessage = catalog.failures.takeIf { it.isNotEmpty() }?.joinToString("\n")
                        voiceLoading = false
                    } }
                } catch (e: Exception) { runOnUiThread { if (!isDestroyed && sheet == value) { voiceLoading = false; russianCatalogMessage = e.message ?: "Каталог TTS недоступен" } } }
            }
        }
        if (value == "voice.en" || value == "voice.de") {
            voices = emptyList(); voiceLoading = true
            task {
                try {
                    val available = kotlinx.coroutines.runBlocking { org.fb2player.check.audio.GoogleVoices.installed(this@MainActivity, value.substringAfter('.')) }
                    runOnUiThread { if (!isDestroyed && sheet == value) { voices = available; voiceLoading = false } }
                } catch (e: Exception) { runOnUiThread { if (!isDestroyed && sheet == value) { voiceLoading = false; english = false; message = e.message } } }
            }
        }
        if (value == "places" || value == "history") {
            places = emptyList()
            val id = selectedId ?: return
            task { val list = library.places(id, value == "history"); runOnUiThread { if (selectedId == id && sheet == value) places = list } }
        }
        if (value == "licenses") task { val notice = assets.open("licenses/NOTICE.md").bufferedReader().use { it.readText() }; runOnUiThread { english = false; message = notice; sheet = null } }
    }
    private fun installEnglish() {
        try { startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).setPackage(org.fb2player.check.audio.GoogleVoices.ENGINE)) }
        catch (_: android.content.ActivityNotFoundException) { runCatching { startActivity(Intent("com.android.settings.TTS_SETTINGS")) }.onFailure { message = "Откройте настройки синтеза речи Android" } }
    }
    private fun openPicker(folder: String?) {
        val intent = AndroidBookImport.pickerIntent()
        if (folder != null) intent.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI,
            android.net.Uri.parse(if (folder == "Telegram") "content://com.android.externalstorage.documents/document/primary%3ADownload%2FTelegram"
                else "content://com.android.providers.downloads.documents/root/downloads"))
        startActivityForResult(intent, 1)
    }
    @Deprecated("SAF platform callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 1 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        busy = true
        task {
            val staged = AndroidBookImport.stage(library, contentResolver, uri)
            pending?.close(); pending = staged
            runOnUiThread {
                if (isDestroyed) { staged.close(); return@runOnUiThread }
                if (staged.candidates.size == 1) select(staged, staged.candidates.first().key)
                else AlertDialog.Builder(this).setTitle("Выберите книгу из ZIP")
                    .setItems(staged.candidates.map { it.displayName }.toTypedArray()) { _, which -> select(staged, staged.candidates[which].key) }
                    .setOnCancelListener { task { staged.close(); pending = null }; busy = false }.show()
            }
        }
    }
    private fun select(staged: PendingImport, key: String) { task {
        val entry = try { library.importBook(staged, key) } finally { staged.close(); pending = null }
        runOnUiThread { if (!isDestroyed) { busy = false; refreshLibrary(); showBook(entry.id) } }
    } }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("book", selectedId); super.onSaveInstanceState(outState) }
    override fun onDestroy() { handler.removeCallbacks(statusTick); controllerFuture?.let { MediaController.releaseFuture(it) }; worker.execute { pending?.close() }; worker.shutdown(); super.onDestroy() }
}
