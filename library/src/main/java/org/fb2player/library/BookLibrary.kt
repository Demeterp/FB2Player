package org.fb2player.library

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties
import java.util.UUID
import java.util.zip.ZipFile

data class ImportCandidate(val key: String, val displayName: String)

/** A bounded private staging copy. Always close after selecting a candidate or cancelling. */
class PendingImport internal constructor(private val file: File, val sourceName: String, private val limits: ImportLimits) : Closeable {
    private var zip: ZipFile? = null
    val candidates: List<ImportCandidate>
    init {
        try {
            val magic = ByteArray(4)
            file.inputStream().use { it.read(magic) }
            val isZip = magic.size >= 2 && magic[0] == 80.toByte() && magic[1] == 75.toByte()
            val archive = if (isZip) ZipFile(file) else null
            zip = archive
            candidates = if (archive == null) listOf(ImportCandidate("fb2", sourceName)) else {
                val found = mutableListOf<ImportCandidate>(); val names = mutableSetOf<String>()
                var count = 0; var total = 0L
                for (e in archive.entries()) {
                    if (++count > limits.maxZipEntries) throw BookImportException("Слишком много файлов ZIP")
                    if (!names.add(e.name)) throw BookImportException("Повторяющиеся имена в ZIP")
                    if (e.size < 0 || e.size > limits.maxExpandedBytes - total) throw BookImportException("Превышен распакованный размер ZIP")
                    total += e.size
                    if (!e.isDirectory && e.name.endsWith(".fb2", ignoreCase = true)) found += ImportCandidate(e.name, e.name)
                }
                if (found.isEmpty()) throw BookImportException("В ZIP нет книг FB2")
                found
            }
        } catch (e: Exception) {
            // ZipFile may have opened successfully before validation failed.
            zip?.close()
            file.delete()
            throw if (e is BookImportException) e else BookImportException("Повреждённый ZIP", e)
        }
    }
    internal fun open(key: String): InputStream {
        require(candidates.any { it.key == key }) { "Неизвестная книга архива" }
        val archive = zip
        return LimitedInput(if (archive == null) file.inputStream() else archive.getInputStream(archive.getEntry(key)), limits.maxExpandedBytes)
    }
    override fun close() { try { zip?.close() } finally { file.delete() } }
}

/** Blocking API: call on a worker thread. One instance per storage directory/process. */
class BookLibrary(private val directory: File, private val limits: ImportLimits = ImportLimits()) {
    private val books = File(directory, "books").apply { mkdirs() }
    private val staging = File(directory, "staging").apply { mkdirs() }
    private val parser = Fb2Parser(limits)
    private val preparation = TextPreparation()
    // Audio position checkpoints must not reparse a multi-megabyte FB2 every two seconds.
    // Keep at most one immutable document, shared by UI and playback in this process.
    private var cached: Triple<String, Pair<Long, Long>, BookDocument>? = null

    /** Call once during cold startup, before creating any PendingImport. */
    @Synchronized fun clearAbandonedImports() {
        staging.listFiles().orEmpty().filter { it.isFile && it.extension == "tmp" }.forEach {
            if (!it.delete()) throw IOException("Не удалось удалить временный импорт")
        }
    }

    fun stage(sourceName: String, input: InputStream): PendingImport {
        val file = File.createTempFile("import-", ".tmp", staging)
        try {
            input.use { source -> file.outputStream().use { LimitedInput(source, limits.maxSourceBytes).copyTo(it) } }
            return PendingImport(file, sourceName, limits)
        } catch (e: Exception) { file.delete(); throw e }
    }

    @Synchronized fun importBook(pending: PendingImport, candidateKey: String): LibraryEntry {
        val temp = File.createTempFile("book-", ".tmp", staging)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            pending.open(candidateKey).use { source -> FileOutputStream(temp).use { output ->
                val buffer = ByteArray(16384)
                while (true) { val n = source.read(buffer); if (n < 0) break; output.write(buffer, 0, n); digest.update(buffer, 0, n) }
                output.fd.sync()
            } }
            val document = temp.inputStream().use { parser.parse(it) }
            val id = digest.digest().joinToString("") { "%02x".format(it) }
            val target = File(books, "$id.fb2")
            if (!target.exists()) atomicMove(temp, target)
            val old = state(id)
            val now = System.currentTimeMillis()
            val position = if (old.isEmpty) ReadingPosition(id, document.paragraphs.first().chapterId, 0) else position(id, old, document)
            saveState(id, position, now, pending.sourceName + if (pending.candidates.size > 1) " / $candidateKey" else "", document.metadata)
            return entry(id, document, state(id))
        } finally { temp.delete() }
    }

    @Synchronized fun list(): List<LibraryEntry> = books.listFiles().orEmpty().filter { it.extension == "fb2" }.map { file ->
        val id = file.nameWithoutExtension
        val props = state(id)
        if (props.getProperty("title") == null) {
            val doc = load(id)
            saveState(id, position(id, props, doc), props.getProperty("opened", "0").toLong(), props.getProperty("source", ""), doc.metadata)
        }
        val current = state(id)
        LibraryEntry(id, BookMetadata(current.getProperty("title"),
            (0 until current.getProperty("authorCount", "0").toInt()).map { current.getProperty("author.$it") }, current.getProperty("language", "")),
            current.getProperty("source", ""), current.getProperty("opened", "0").toLong(),
            ReadingPosition(id, current.getProperty("chapter")?.takeIf { it.isNotEmpty() }, current.getProperty("offset", "0").toInt()))
    }.sortedByDescending { it.lastOpenedMs }

    @Synchronized fun load(id: String): BookDocument {
        val file = bookFile(id)
        val fingerprint = file.length() to file.lastModified()
        cached?.let { if (it.first == id && it.second == fingerprint) return it.third }
        return file.inputStream().use { parser.parse(it) }.also { cached = Triple(id, fingerprint, it) }
    }

    @Synchronized fun open(id: String): Pair<BookDocument, ReadingPosition> {
        val document = load(id); val props = state(id); val pos = position(id, props, document)
        saveState(id, pos, System.currentTimeMillis(), props.getProperty("source", ""))
        return document to pos
    }

    @Synchronized fun removeBook(id: String) {
        valid(id)
        if (cached?.first == id) cached = null
        listOf("$id.fb2", "$id.properties", "$id.places").forEach { name ->
            File(books, name).takeIf { it.exists() }?.delete()
        }
        books.listFiles().orEmpty()
            .filter { it.isFile && it.name.startsWith("$id.") && it.extension == "tmp" }
            .forEach { it.delete() }
    }

    @Synchronized fun savePosition(position: ReadingPosition) {
        val document = load(position.bookId)
        require(position.sourceOffset in 0..document.textLength)
        val paragraph = document.paragraphAt(position.sourceOffset)
        require(position.chapterId == paragraph.chapterId) { "Раздел не соответствует исходной позиции" }
        val local = position.sourceOffset - paragraph.start
        require(local >= paragraph.text.length || !Character.isLowSurrogate(paragraph.text[local])) { "Позиция разрывает Unicode-символ" }
        val props = state(position.bookId)
        saveState(position.bookId, position, System.currentTimeMillis(), props.getProperty("source", ""))
    }

    /** Separate versioned sidecar: existing schema-1 book indexes remain unchanged. */
    @Synchronized fun places(id: String, history: Boolean = false): List<SavedPlace> {
        val props = placeState(id)
        val prefix = if (history) "history" else "bookmark"
        return (0 until props.getProperty("$prefix.count", "0").toInt()).map { n ->
            val key = "$prefix.$n"
            SavedPlace(props.getProperty("$key.id"), ReadingPosition(id,
                props.getProperty("$key.chapter")?.takeIf { it.isNotEmpty() }, props.getProperty("$key.offset").toInt()),
                props.getProperty("$key.time").toLong(), props.getProperty("$key.label", ""))
        }
    }
    @Synchronized fun addPlace(position: ReadingPosition, label: String = "", history: Boolean = false): SavedPlace {
        val doc = load(position.bookId)
        require(BookNavigation.offset(doc, position.sourceOffset) == position.sourceOffset)
        require(doc.paragraphAt(position.sourceOffset).chapterId == position.chapterId)
        val existing = places(position.bookId, history)
        if (history && existing.firstOrNull()?.position == position) return existing.first()
        val place = SavedPlace(UUID.randomUUID().toString(), position, System.currentTimeMillis(), label.take(500))
        writePlaces(position.bookId, history, (listOf(place) + existing).let { if (history) it.take(200) else it })
        return place
    }
    @Synchronized fun removePlace(bookId: String, placeId: String, history: Boolean = false) {
        writePlaces(bookId, history, places(bookId, history).filterNot { it.id == placeId })
    }
    private fun placeState(id: String): Properties {
        valid(id)
        return Properties().apply {
            File(books, "$id.places").takeIf { it.exists() }?.inputStream()?.use { load(it) }
            require(getProperty("version", "1") == "1") { "Неизвестная версия закладок/истории" }
        }
    }
    private fun writePlaces(id: String, history: Boolean, places: List<SavedPlace>) {
        val props = placeState(id)
        val prefix = if (history) "history" else "bookmark"
        props.stringPropertyNames().filter { it.startsWith("$prefix.") }.forEach { props.remove(it) }
        props.setProperty("version", "1"); props.setProperty("$prefix.count", places.size.toString())
        places.forEachIndexed { n, place ->
            val key = "$prefix.$n"
            props.setProperty("$key.id", place.id); props.setProperty("$key.offset", place.position.sourceOffset.toString())
            props.setProperty("$key.chapter", place.position.chapterId ?: "")
            props.setProperty("$key.time", place.createdMs.toString()); props.setProperty("$key.label", place.label)
        }
        val temp = File(books, "$id.${UUID.randomUUID()}.tmp")
        try {
            FileOutputStream(temp).use { props.store(it, "FB2Player places schema 1"); it.fd.sync() }
            atomicMove(temp, File(books, "$id.places"))
        } finally { temp.delete() }
    }

    /** Lazy preparation: keeps only the requested paragraph's fragments in memory. */
    fun fragments(document: BookDocument, paragraphIndex: Int, maxChars: Int = 400): List<SpeechFragment> {
        val paragraph = document.paragraphs[paragraphIndex]
        return preparation.prepare(paragraph.text, paragraph.start, maxChars)
    }
    private fun entry(id: String, doc: BookDocument, props: Properties) = LibraryEntry(id, doc.metadata,
        props.getProperty("source", ""), props.getProperty("opened", "0").toLong(), position(id, props, doc))
    private fun position(id: String, props: Properties, doc: BookDocument): ReadingPosition {
        val offset = (props.getProperty("offset")?.toIntOrNull() ?: 0).coerceIn(0, doc.textLength)
        return ReadingPosition(id, doc.paragraphAt(offset).chapterId, offset)
    }
    private fun valid(id: String) { require(Regex("[0-9a-f]{64}").matches(id)) }
    private fun bookFile(id: String): File { valid(id); return File(books, "$id.fb2") }
    private fun state(id: String): Properties { valid(id); return Properties().apply { File(books, "$id.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } } }
    private fun saveState(id: String, position: ReadingPosition, opened: Long, name: String, metadata: BookMetadata? = null) {
        valid(id)
        val target = File(books, "$id.properties")
        val temp = File(books, "$id.${UUID.randomUUID()}.tmp")
        try {
            FileOutputStream(temp).use { out ->
                state(id).apply {
                    setProperty("chapter", position.chapterId ?: "")
                    metadata?.let { m ->
                        setProperty("title", m.title); setProperty("language", m.language)
                        setProperty("authorCount", m.authors.size.toString())
                        m.authors.forEachIndexed { index, author -> setProperty("author.$index", author) }
                    }
                    setProperty("version", "1"); setProperty("offset", position.sourceOffset.toString())
                    setProperty("opened", opened.toString()); setProperty("source", name)
                }.store(out, "FB2Player library schema 1")
                out.fd.sync()
            }
            atomicMove(temp, target)
        } finally { temp.delete() }
    }
    private fun atomicMove(from: File, to: File) { Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
}
