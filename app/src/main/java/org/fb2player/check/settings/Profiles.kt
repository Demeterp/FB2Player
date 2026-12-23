package org.fb2player.check.settings

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Профили настроек FB2Player (порт из ruvoice-tts Profiles.kt, без плитки QS).
 * Рабочие настройки лежат в SharedPreferences("ruvoice_settings").
 * Профиль — снимок этих prefs: словари (файлы) общие, в профиле — какие выключены,
 * правила, паузы, высота и громкость голоса.
 */
class Profiles(private val context: Context) {
    class Profile(val id: String, val name: String, val data: Map<String, Any>) {
        val main get() = id == MAIN
    }

    private val live = context.getSharedPreferences(RuVoicePrefs.PREFS_NAME, Context.MODE_PRIVATE)
    private val store = context.getSharedPreferences("ruvoice_profiles", Context.MODE_PRIVATE)

    fun list(): List<Profile> = synchronized(LOCK) { read() }
    fun active(): Profile = synchronized(LOCK) { read().let { l -> l.firstOrNull { it.id == activeId() } ?: l.first() } }
    val gen: Int get() = store.getInt("gen", 0)

    fun nameFree(name: String, except: String? = null) =
        list().none { it.id != except && it.name.equals(name.trim(), ignoreCase = true) }

    fun add(name: String): Profile = synchronized(LOCK) {
        val p = Profile("p" + System.currentTimeMillis().toString(36), name.trim(), capture())
        write(read().map { if (it.id == activeId()) Profile(it.id, it.name, p.data) else it } + p, p.id)
        p
    }

    fun binds(): Map<String, String> = synchronized(LOCK) { readBinds() }
    fun boundVoice(id: String): String? = binds().entries.firstOrNull { it.value == id }?.key

    fun boundOther(voice: String): Profile? = synchronized(LOCK) {
        val id = readBinds()[voice]?.takeIf { it != activeId() } ?: return@synchronized null
        read().firstOrNull { it.id == id }
    }

    fun bind(id: String, voice: String?) = synchronized(LOCK) {
        writeBinds(readBinds().filter { it.value != id && it.key != voice } + listOfNotNull(voice?.let { it to id }))
    }

    fun rename(id: String, name: String) = synchronized(LOCK) {
        write(read().map { if (it.id == id) Profile(it.id, name.trim(), it.data) else it }, activeId())
    }

    fun delete(id: String) = synchronized(LOCK) {
        if (id == MAIN) return@synchronized
        if (id == activeId()) switchTo(MAIN)
        write(read().filter { it.id != id }, activeId())
        bind(id, null)
    }

    fun switchTo(id: String) = synchronized(LOCK) {
        val list = read()
        val target = list.firstOrNull { it.id == id } ?: return@synchronized
        if (id == activeId()) return@synchronized
        val cur = activeId()
        val saved = list.map { if (it.id == cur) Profile(it.id, it.name, capture()) else it }
        write(saved, id)
        load(target.data)
    }

    fun snapshot(): List<Profile> = synchronized(LOCK) {
        read().map { if (it.id == activeId()) Profile(it.id, it.name, capture()) else it }
    }

    fun import(entries: List<SettingsJson.ProfileEntry>, activeName: String?, exact: Boolean) = synchronized(LOCK) {
        val cur = activeId()
        var list = read().map { if (it.id == cur) Profile(it.id, it.name, capture()) else it }
        if (exact) list = list.filter { p -> p.main || entries.any { !it.main && it.name.equals(p.name, ignoreCase = true) } }
        var n = 0
        var binds = readBinds().filterValues { id -> list.any { it.id == id } }
        for (e in entries) {
            val name = e.name.trim()
            if (name.isEmpty()) continue
            val i = list.indexOfFirst { if (e.main) it.main else !it.main && it.name.equals(name, ignoreCase = true) }
            val id = if (i >= 0) list[i].id else "p" + System.currentTimeMillis().toString(36) + (n++)
            list = if (i >= 0) list.toMutableList().also { it[i] = Profile(id, name, e.prefs) }
            else list + Profile(id, name, e.prefs)
            binds = binds.filterValues { it != id }
            e.voice?.takeIf { it.isNotEmpty() }?.let { v -> binds = binds - v + (v to id) }
        }
        writeBinds(binds)
        val seen = HashSet<String>()
        list = list.map { p ->
            var nm = p.name
            var k = 2
            while (!seen.add(nm.lowercase())) nm = "${p.name} ${k++}"
            Profile(p.id, nm, p.data)
        }
        val target = entries.firstOrNull { it.name.trim() == activeName?.trim() }
            ?.let { e -> list.firstOrNull { if (e.main) it.main else it.name.equals(e.name.trim(), ignoreCase = true) } }
            ?: list.firstOrNull { it.id == cur } ?: list.first()
        write(list, target.id)
        load(target.data)
    }

    private fun activeId(): String = store.getString("active", MAIN) ?: MAIN

    private fun read(): List<Profile> {
        val raw = store.getString("list", null)
        if (raw != null) runCatching {
            val arr = JSONArray(raw)
            val l = (0 until arr.length()).map { arr.getJSONObject(it) }.map {
                Profile(
                    it.getString("id"),
                    it.getString("name"),
                    ProfileData.decode(it.optJSONObject("prefs") ?: JSONObject())
                )
            }
            if (l.any { it.main }) return l
        }
        val l = listOf(Profile(MAIN, MAIN_NAME, capture()))
        write(l, MAIN)
        return l
    }

    private fun write(list: List<Profile>, active: String) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("name", it.name).put("prefs", ProfileData.encode(it.data)))
        }
        val gen = if (active != activeId()) store.getInt("gen", 0) + 1 else store.getInt("gen", 0)
        store.edit().putString("list", arr.toString()).putString("active", active).putInt("gen", gen).commit()
    }

    private fun readBinds(): Map<String, String> = runCatching {
        val o = JSONObject(store.getString("binds", null) ?: return emptyMap())
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

    private fun writeBinds(binds: Map<String, String>) {
        store.edit().putString("binds", JSONObject(binds).toString()).commit()
    }

    private fun capture(): Map<String, Any> =
        live.all.filterKeys(ProfileData::isProfileKey).mapNotNull { (k, v) -> v?.let { k to it } }.toMap()

    private fun load(data: Map<String, Any>) {
        val cur = live.all
        val e = live.edit()
        cur.keys.filter { ProfileData.isProfileKey(it) && it !in data }.forEach { e.remove(it) }
        for ((k, v) in data) {
            if (!ProfileData.isProfileKey(k)) continue
            val old = cur[k]
            if (old != null && old::class != v::class && !(old is Set<*> && v is Set<*>)) continue
            when (v) {
                is String -> e.putString(k, v)
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putLong(k, v)
                is Float -> e.putFloat(k, v)
                is Set<*> -> e.putStringSet(k, v.map { it.toString() }.toSet())
            }
        }
        e.commit()
    }

    companion object {
        const val MAIN = "main"
        const val MAIN_NAME = "Основной"
        private val LOCK = Any()
    }
}

object ProfileData {
    private val NOT_PROFILE = setOf(
        "system_dicts_at", "names_dict_made",
        "preview_text", "dict_preview_text",
        "audit_sort_alpha", "audit_replace",
        "replace_stress_open", "replace_sample_open"
    )
    private val NOT_PROFILE_PREFIX = listOf("dict_cur_", "dict_scope_")

    fun isProfileKey(key: String) = key !in NOT_PROFILE && NOT_PROFILE_PREFIX.none { key.startsWith(it) }

    fun encode(data: Map<String, Any>): JSONObject = JSONObject().also { o ->
        for ((k, v) in data) o.put(
            k,
            when (v) {
                is String, is Boolean -> v
                is Int -> JSONObject().put("i", v)
                is Long -> JSONObject().put("l", v)
                is Float -> JSONObject().put("f", v.toDouble())
                is Set<*> -> JSONArray(v.map { it.toString() }.sorted())
                else -> continue
            }
        )
    }

    fun decode(o: JSONObject): Map<String, Any> = o.keys().asSequence().mapNotNull { k ->
        val v: Any? = when (val raw = o.get(k)) {
            is String, is Boolean -> raw
            is JSONArray -> (0 until raw.length()).map { raw.optString(it) }.toSet()
            is JSONObject -> when {
                raw.has("i") -> raw.optInt("i")
                raw.has("l") -> raw.optLong("l")
                raw.has("f") -> raw.optDouble("f").toFloat()
                else -> null
            }
            else -> null
        }
        v?.let { k to it }
    }.toMap()
}
