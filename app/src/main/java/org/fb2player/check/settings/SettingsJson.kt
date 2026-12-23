package org.fb2player.check.settings

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Сборка и разбор JSON-файла экспорта настроек RuVoice для FB2Player.
 * Совместим с форматом v2 из ruvoice-tts (app: "ruvoice", version: 2).
 */
object SettingsJson {
    private const val APP = "ruvoice"
    private const val VERSION = 2

    data class Parsed(
        val prefs: Map<String, Any>,
        val stress: Map<String, String>?,
        val replace: Map<String, String>?,
        val stressOff: Set<String>?,
        val replaceOff: Set<String>?,
        val audit: Map<String, String>? = null,
        val profiles: List<ProfileEntry>? = null,
        val activeProfile: String? = null
    )

    class ProfileEntry(
        val name: String,
        val main: Boolean,
        val prefs: Map<String, Any>,
        val voice: String? = null
    )

    fun build(
        prefsMap: Map<String, Any>,
        stress: Map<String, String>,
        replace: Map<String, String>,
        stressOff: Set<String>,
        replaceOff: Set<String>,
        audit: Map<String, String> = emptyMap(),
        profiles: List<ProfileEntry> = emptyList(),
        activeProfile: String? = null
    ): String {
        val prefsJson = JSONObject()
        for ((key, value) in prefsMap) prefsJson.put(key, value)
        val root = JSONObject()
        root.put("app", APP)
        root.put("version", VERSION)
        root.put("prefs", prefsJson)
        root.put("stress", JSONObject(stress))
        root.put("replace", JSONObject(replace))
        root.put("stress_off", JSONArray(stressOff))
        root.put("replace_off", JSONArray(replaceOff))
        if (audit.isNotEmpty()) root.put("audit", JSONObject(audit))
        if (profiles.isNotEmpty()) {
            root.put(
                "profiles",
                JSONObject()
                    .put("active", activeProfile)
                    .put(
                        "list",
                        JSONArray().also { arr ->
                            profiles.forEach {
                                arr.put(
                                    JSONObject()
                                        .put("name", it.name)
                                        .put("main", it.main)
                                        .put("prefs", ProfileData.encode(it.prefs))
                                        .apply { it.voice?.let { v -> put("voice_bind", v) } }
                                )
                            }
                        }
                    )
            )
        }
        return root.toString(2)
    }

    fun parse(text: String): Parsed {
        val root = try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw IllegalArgumentException("Файл повреждён или это не JSON: ${e.message}")
        }
        if (root.optString("app") != APP) {
            throw IllegalArgumentException("Это не файл настроек RuVoice")
        }
        val prefsJson = root.optJSONObject("prefs")
        val prefs = mutableMapOf<String, Any>()
        if (prefsJson != null) {
            for (key in prefsJson.keys()) prefs[key] = prefsJson.get(key)
        }
        val prof = root.optJSONObject("profiles")
        val list = prof?.optJSONArray("list")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .filter { it.optString("name").isNotBlank() }
                .map {
                    ProfileEntry(
                        it.optString("name"),
                        it.optBoolean("main"),
                        ProfileData.decode(it.optJSONObject("prefs") ?: JSONObject()),
                        it.optString("voice_bind").takeIf { v -> v.isNotEmpty() }
                    )
                }
        }?.takeIf { it.isNotEmpty() }
        return Parsed(
            prefs,
            dicts(root, "stress"),
            dicts(root, "replace"),
            names(root, "stress_off"),
            names(root, "replace_off"),
            dicts(root, "audit"),
            list,
            prof?.optString("active")?.takeIf { list != null && it.isNotEmpty() }
        )
    }

    private fun dicts(root: JSONObject, key: String): Map<String, String>? {
        if (!root.has(key)) return null
        val obj = root.optJSONObject(key) ?: return mapOf(Dicts.MAIN to root.optString(key))
        return obj.keys().asSequence().associateWith { obj.optString(it) }
    }

    private fun names(root: JSONObject, key: String): Set<String>? {
        val arr = root.optJSONArray(key) ?: return null
        return (0 until arr.length()).map { arr.optString(it) }.toSet()
    }
}
