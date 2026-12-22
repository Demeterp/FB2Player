package org.fb2player.check.audio

import java.io.File
import java.security.MessageDigest

/** Single synthesis worker owns this cache; active player files are pinned during eviction. */
class AudioCache(val directory: File, private val limit: Long = 300_000_000L) {
    init { directory.mkdirs(); directory.listFiles().orEmpty().filter { it.extension == "tmp" }.forEach { it.delete() } }
    fun key(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    fun file(key: String) = File(directory, "$key.wav")
    fun get(key: String): File? = file(key).takeIf { it.isFile && it.length() > 44 }?.also { it.setLastModified(System.currentTimeMillis()) }
    fun commit(temp: File, key: String, pinned: Set<File>): File {
        require(temp.length() in 45..limit)
        val target = file(key)
        trim(pinned + target, temp.length())
        check(temp.renameTo(target)) { "Не удалось сохранить аудиокэш" }
        return target
    }
    fun trim(pinned: Set<File>, incoming: Long = 0) {
        val files = directory.listFiles().orEmpty().filter { it.extension == "wav" }
        var size = files.sumOf { it.length() } + incoming
        for (f in files.sortedBy { it.lastModified() }) {
            if (size <= limit) break
            if (f !in pinned) { val n = f.length(); if (f.delete()) size -= n }
        }
        check(size <= limit) { "Аудиокэш заполнен активными фрагментами" }
    }
}
