package ru.kost.ruvoice

/** All speakers from the embedded Silero v5_6_ru pack share the same weights. */
enum class RussianVoice(val key: String, val speakerId: Long, val displayName: String) {
    KSENIYA("kseniya", 2L, "Kseniya"),
    EUGENE("eugene", 3L, "Eugene"),
    AIDAR("aidar", 0L, "Aidar"),
    BAYA("baya", 1L, "Baya"),
    XENIA("xenia", 4L, "Xenia");

    companion object {
        fun find(key: String?): RussianVoice? = entries.firstOrNull { it.key == key }
        fun saved(key: String?): RussianVoice = find(key) ?: KSENIYA
    }
}
