package org.fb2player.check.settings

import android.content.Context
import android.content.SharedPreferences
import ru.kost.ruvoice.text.Replacements
import ru.kost.ruvoice.text.Rules
import java.io.File

/**
 * Настройки RuVoice внутри FB2Player (отдельный файл SharedPreferences("ruvoice_settings"),
 * не ломает существующие ключи "reader" и "playback").
 */
class RuVoicePrefs(private val context: Context) {
    val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // Паузы (мс) — по согласованию включены. Выгрузка моделей по простою НЕ портируется.
    var sentencePauseMs: Int
        get() = prefs.getInt("pause_sentence", 0)
        set(v) = prefs.edit().putInt("pause_sentence", v.coerceIn(0, 3000)).apply()
    var paragraphPauseMs: Int
        get() = prefs.getInt("pause_paragraph", 300)
        set(v) = prefs.edit().putInt("pause_paragraph", v.coerceIn(0, 5000)).apply()
    var commaPauseMs: Int
        get() = prefs.getInt("pause_comma", 100)
        set(v) = prefs.edit().putInt("pause_comma", v.coerceIn(0, 1500)).apply()
    var dashPauseMs: Int
        get() = prefs.getInt("pause_dash", 150)
        set(v) = prefs.edit().putInt("pause_dash", v.coerceIn(0, 1500)).apply()

    // Потряхивание не дает спать (акселерометр за 4 минуты до истечения таймера сна)
    var shakeKeepAwake: Boolean
        get() = prefs.getBoolean("shake_keep_awake", false)
        set(v) = prefs.edit().putBoolean("shake_keep_awake", v).apply()
    var shakeThreshold: Float
        get() = prefs.getFloat("shake_threshold", 2.5f).coerceIn(1.0f, 6.0f)
        set(v) = prefs.edit().putFloat("shake_threshold", v.coerceIn(1.0f, 6.0f)).apply()

    // Высота и громкость голоса (по согласованию включены).
    var pitch: Float
        get() = prefs.getFloat("pitch", 1f)
        set(v) = prefs.edit().putFloat("pitch", v.coerceIn(0.5f, 2f)).apply()
    var volume: Float
        get() = prefs.getFloat("volume", 1f)
        set(v) = prefs.edit().putFloat("volume", v.coerceIn(0.5f, 3f)).apply()

    // Текст поля «Проверка» / «Разбор»
    var previewText: String
        get() = prefs.getString("preview_text", DEFAULT_PREVIEW) ?: DEFAULT_PREVIEW
        set(v) = prefs.edit().putString("preview_text", v).apply()

    // Правила обработки текста (без talkback и en_proxy_*)
    var rulesOff: Set<String>
        get() = (prefs.getString("rules_off", "") ?: "")
            .split(',').filter { it in Rules.KEYS }.toSet()
        set(v) = prefs.edit().putString("rules_off", v.filter { it in Rules.KEYS }.joinToString(",")).apply()

    var maxLen: Int
        get() = prefs.getInt("max_len", Rules.MAX_LEN_DEFAULT)
        set(v) = prefs.edit().putInt("max_len", v.coerceIn(Rules.MAX_LEN_MIN, Rules.MAX_LEN_MAX)).apply()

    var focusLevel: Int
        get() = prefs.getInt("focus_level", Rules.FOCUS_DEFAULT)
        set(v) = prefs.edit().putInt("focus_level", v.coerceIn(Rules.FOCUS_MIN, Rules.FOCUS_MAX)).apply()

    fun setRule(key: String, on: Boolean) {
        rulesOff = Rules(rulesOff).with(key, on).off
    }

    fun rules(): Rules = Rules(
        rulesOff,
        maxLen.coerceIn(Rules.MAX_LEN_MIN, Rules.MAX_LEN_MAX),
        focusLevel.coerceIn(Rules.FOCUS_MIN, Rules.FOCUS_MAX)
    )

    // Аудит имён
    var externalTtsFullPipeline: Boolean
        get() = prefs.getBoolean("external_tts_full_pipeline", true)
        set(v) = prefs.edit().putBoolean("external_tts_full_pipeline", v).apply()
    var auditNames: Boolean
        get() = prefs.getBoolean("audit_names", false)
        set(v) = prefs.edit().putBoolean("audit_names", v).apply()
    var auditSortAlpha: Boolean
        get() = prefs.getBoolean("audit_sort_alpha", false)
        set(v) = prefs.edit().putBoolean("audit_sort_alpha", v).apply()
    var auditReplace: Boolean
        get() = prefs.getBoolean("audit_replace", false)
        set(v) = prefs.edit().putBoolean("audit_replace", v).apply()
    var auditReplaceDict: String
        get() = prefs.getString("audit_dict_replace", Dicts.MAIN) ?: Dicts.MAIN
        set(v) = prefs.edit().putString("audit_dict_replace", v).apply()

    fun auditDict(kind: Audit.Kind): String =
        prefs.getString("audit_dict_${kind.name}", Dicts.NAMES) ?: Dicts.NAMES

    fun setAuditDict(kind: Audit.Kind, name: String) =
        prefs.edit().putString("audit_dict_${kind.name}", name).apply()

    val audit: Audit
        get() = AUDIT ?: synchronized(RuVoicePrefs::class.java) {
            AUDIT ?: Audit(context.filesDir).also { AUDIT = it }
        }

    // UI состояния диалогов словарей
    var replaceStressOpen: Boolean
        get() = prefs.getBoolean("replace_stress_open", false)
        set(v) = prefs.edit().putBoolean("replace_stress_open", v).apply()
    var replaceSampleOpen: Boolean
        get() = prefs.getBoolean("replace_sample_open", false)
        set(v) = prefs.edit().putBoolean("replace_sample_open", v).apply()
    var dictPreviewText: String
        get() = prefs.getString("dict_preview_text", "") ?: ""
        set(v) = prefs.edit().putString("dict_preview_text", v).apply()

    fun off(kind: Dicts.Kind): Set<String> =
        (prefs.getString("${kind.dir}_off", "") ?: "").split('\n').filter { it.isNotEmpty() }.toSet()

    fun setOff(kind: Dicts.Kind, names: Set<String>) =
        prefs.edit().putString("${kind.dir}_off", names.joinToString("\n")).apply()

    fun current(kind: Dicts.Kind): File {
        val files = dictFiles(kind)
        val name = prefs.getString("dict_cur_${kind.dir}", Dicts.MAIN) ?: Dicts.MAIN
        return files.firstOrNull { Dicts.name(it) == name }
            ?: files.firstOrNull { !Dicts.isSystem(Dicts.name(it)) }
            ?: Dicts.file(context.filesDir, kind, Dicts.MAIN).also {
                it.parentFile?.mkdirs()
                it.writeText("", Charsets.UTF_8)
            }
    }

    fun setCurrent(kind: Dicts.Kind, name: String) =
        prefs.edit().putString("dict_cur_${kind.dir}", name).apply()

    fun searchScope(kind: Dicts.Kind): Dicts.Scope =
        Dicts.Scope.entries.firstOrNull { it.name == prefs.getString("dict_scope_${kind.dir}", "") }
            ?: Dicts.Scope.ALL

    fun setSearchScope(kind: Dicts.Kind, s: Dicts.Scope) =
        prefs.edit().putString("dict_scope_${kind.dir}", s.name).apply()

    fun dictFiles(kind: Dicts.Kind): List<File> = Dicts.files(context.filesDir, kind)

    fun enabledDictFiles(kind: Dicts.Kind): List<File> = off(kind).let { disabled ->
        dictFiles(kind).filter {
            val n = Dicts.name(it)
            n !in disabled && n != Dicts.REMOVED
        }
    }

    /** Отпечаток включённых словарей (путь, время правки, размер). */
    fun dictStamp(): String = Dicts.Kind.entries.flatMap { enabledDictFiles(it) }
        .joinToString("|") { "${it.path}:${it.lastModified()}:${it.length()}" }

    /** Отпечаток настроек и словарей для ключа AudioCache. */
    fun settingsStamp(): String = buildString {
        append("r=").append(rulesOff.sorted().joinToString(","))
        append(";ml=").append(maxLen)
        append(";fl=").append(focusLevel)
        append(";ps=").append(sentencePauseMs)
        append(";pp=").append(paragraphPauseMs)
        append(";pc=").append(commaPauseMs)
        append(";pd=").append(dashPauseMs)
        append(";v=").append("%.2f".format(volume))
        append(";ext=").append(if (externalTtsFullPipeline) 1 else 0)
        append(";d=").append(dictStamp())
    }.hashCode().toUInt().toString(16)

    /** Однократная распаковка системных словарей и создание пустого Имена.txt (вызывать в фоне). */
    fun ensureSystemDicts() = synchronized(INIT_LOCK) {
        Dicts.migrate(context.filesDir, DEFAULT_REPLACE)
        val installedAt = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        }.getOrDefault(0L)
        if (prefs.getLong("system_dicts_at", -1) != installedAt) {
            Dicts.installSystem(context.filesDir) { path ->
                runCatching { context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() } }.getOrNull()
            }
            prefs.edit().putLong("system_dicts_at", installedAt).apply()
        }
        if (!prefs.getBoolean("names_dict_made", false)) {
            Dicts.file(context.filesDir, Dicts.Kind.STRESS, Dicts.NAMES)
                .takeIf { !it.exists() }
                ?.let {
                    it.parentFile?.mkdirs()
                    it.writeText("", Charsets.UTF_8)
                }
            prefs.edit().putBoolean("names_dict_made", true).apply()
        }
    }

    /** Уведомляет о правке файлов словарей (меняет stamp в prefs, чтобы PlaybackService обновил очередь). */
    fun bumpDictVersion() {
        prefs.edit().putLong("dict_version", System.currentTimeMillis()).apply()
    }

    fun userDict(): Map<String, String> = DictCache.stress(
        enabledDictFiles(Dicts.Kind.STRESS),
        disk = File(context.cacheDir, DictCache.diskName("ru")),
        lang = "ru"
    )

    fun replacements(): Replacements = DictCache.replacements(
        enabledDictFiles(Dicts.Kind.REPLACE),
        stress = enabledDictFiles(Dicts.Kind.STRESS),
        lang = "ru"
    )

    fun exportJson(): String {
        val prefsMap = mapOf(
            "pause_sentence" to sentencePauseMs,
            "pause_paragraph" to paragraphPauseMs,
            "pause_comma" to commaPauseMs,
            "pause_dash" to dashPauseMs,
            "pitch" to pitch.toDouble(),
            "volume" to volume.toDouble(),
            "rules_off" to rulesOff.joinToString(","),
            "max_len" to maxLen,
            "focus_level" to focusLevel,
            "audit_names" to auditNames,
            "external_tts_full_pipeline" to externalTtsFullPipeline,
            "audit_dict_names" to auditDict(Audit.Kind.NAMES),
            "audit_dict_replace" to auditReplaceDict
        )
        fun all(kind: Dicts.Kind) = dictFiles(kind).associate { Dicts.name(it) to it.readText(Charsets.UTF_8) }
        val auditLists = Audit.Kind.entries.associate { it.name.lowercase() to audit.text(it) }
            .filterValues { it.isNotEmpty() }
        val profiles = Profiles(context)
        val binds = profiles.binds().entries.associate { (v, id) -> id to v }
        val entries = profiles.snapshot().map { SettingsJson.ProfileEntry(it.name, it.main, it.data, binds[it.id]) }
        return SettingsJson.build(
            prefsMap,
            all(Dicts.Kind.STRESS),
            all(Dicts.Kind.REPLACE),
            off(Dicts.Kind.STRESS),
            off(Dicts.Kind.REPLACE),
            auditLists,
            entries,
            profiles.active().name
        )
    }

    fun importJson(text: String, exact: Boolean = false) {
        val parsed = SettingsJson.parse(text)
        parsed.profiles?.let { Profiles(context).import(it, parsed.activeProfile, exact) }
        val prefsMap = parsed.prefs
        (prefsMap["pause_sentence"] as? Number)?.let { sentencePauseMs = it.toInt().coerceIn(0, 3000) }
        (prefsMap["pause_paragraph"] as? Number)?.let { paragraphPauseMs = it.toInt().coerceIn(0, 5000) }
        (prefsMap["pause_comma"] as? Number)?.let { commaPauseMs = it.toInt().coerceIn(0, 1500) }
        (prefsMap["pause_dash"] as? Number)?.let { dashPauseMs = it.toInt().coerceIn(0, 1500) }
        (prefsMap["pitch"] as? Number)?.let { pitch = it.toFloat().coerceIn(0.5f, 2f) }
        (prefsMap["volume"] as? Number)?.let { volume = it.toFloat().coerceIn(0.5f, 3f) }
        (prefsMap["rules_off"] as? String)?.let { rulesOff = it.split(',').toSet() }
        (prefsMap["max_len"] as? Number)?.let { maxLen = it.toInt().coerceIn(Rules.MAX_LEN_MIN, Rules.MAX_LEN_MAX) }
        (prefsMap["focus_level"] as? Number)?.let { focusLevel = it.toInt().coerceIn(Rules.FOCUS_MIN, Rules.FOCUS_MAX) }
        (prefsMap["audit_names"] as? Boolean)?.let { auditNames = it }
        (prefsMap["external_tts_full_pipeline"] as? Boolean)?.let { externalTtsFullPipeline = it }
        (prefsMap["audit_dict_names"] as? String)?.let { setAuditDict(Audit.Kind.NAMES, it) }
        (prefsMap["audit_dict_replace"] as? String)?.let { auditReplaceDict = it }
        parsed.audit?.forEach { (k, body) ->
            Audit.Kind.entries.firstOrNull { it.name.equals(k, ignoreCase = true) }?.let { audit.load(it, body) }
        }
        fun write(kind: Dicts.Kind, dicts: Map<String, String>?) = dicts?.forEach { (name, body) ->
            if (Dicts.validName(name)) {
                Dicts.file(context.filesDir, kind, name.trim())
                    .also { it.parentFile?.mkdirs() }
                    .writeText(body, Charsets.UTF_8)
            }
        }
        write(Dicts.Kind.STRESS, parsed.stress)
        write(Dicts.Kind.REPLACE, parsed.replace)
        for (kind in Dicts.Kind.entries) Dicts.rebuildSystem(context.filesDir, kind)
        parsed.stressOff?.let { setOff(Dicts.Kind.STRESS, it) }
        parsed.replaceOff?.let { setOff(Dicts.Kind.REPLACE, it) }
        bumpDictVersion()
    }

    companion object {
        const val PREFS_NAME = "ruvoice_settings"
        const val DEFAULT_REPLACE = "малек = малёк\n"
        const val DEFAULT_PREVIEW = "Поезд отходил в 21:30, и до вокзала оставалось около 3 км.\n— Успеем, — сказала она тихо. Замок на воротах ещё не заперли."
        @Volatile private var AUDIT: Audit? = null
        private val INIT_LOCK = Any()

        /** Ключи Rules.KEYS, которые не отображаются в FB2Player (TalkBack и внешний EN-прокси). */
        val HIDDEN_RULES = setOf(
            "sr_fast_start", "sr_symbols", "sr_link_word", "sr_quote_off", "sr_lead_in_off",
            "sr_pauses_off", "sr_keep_loaded", "sr_phrase_disk",
            "en_proxy_books", "en_proxy_sr",
            "fast_cores", "verbose_log", "ssml", "focus", "prefetch", "lead_in", "fast_start",
            "letter_name", "letter_echo_all"
        )
    }
}
