package org.fb2player.library

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns

object AndroidBookImport {
    val pickerMimeTypes = arrayOf(
        "application/zip",
        "application/x-zip-compressed",
        "application/x-zip",
        "application/x-fictionbook+xml",
        "application/x-fictionbook",
        "application/x-fb2+xml",
        "application/fb2",
        "text/xml",
        "application/xml",
        "application/octet-stream"
    )

    /** Narrowed MIME filter for FB2/ZIP with XML and octet-stream fallbacks for SAF providers. */
    fun pickerIntent() = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "*/*"
        putExtra(Intent.EXTRA_MIME_TYPES, pickerMimeTypes)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    /** Copies content immediately; durable URI access is deliberately unnecessary. Worker thread. */
    fun stage(library: BookLibrary, resolver: ContentResolver, uri: Uri): PendingImport {
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "Книга"
        return library.stage(name, resolver.openInputStream(uri) ?: throw BookImportException("Файл недоступен"))
    }
}
