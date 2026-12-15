package com.adong.adchat

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File
import java.io.OutputStream

/** Only test fixtures use this destination. Older devices need no public storage grant. */
internal fun Context.writeAuditFile(
    name: String, mime: String, folder: String = "aster-ui-preview", write: (OutputStream) -> Unit
): Uri {
    require(name.isNotBlank() && '/' !in name && name !in listOf(".", ".."))
    require(folder.split('/').all { it.isNotBlank() && it != "." && it != ".." })
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        val directory = File(getExternalFilesDir(null) ?: filesDir, folder)
        check(directory.isDirectory || directory.mkdirs())
        val file = File(directory, name)
        file.outputStream().use(write)
        return Uri.fromFile(file)
    }
    val metadata = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/$folder")
    }
    val uri = requireNotNull(contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, metadata))
    requireNotNull(contentResolver.openOutputStream(uri)).use(write)
    return uri
}

/** Keep existing private UI previews and a Downloads copy for UTP on API 29 and up. */
internal fun Context.saveAuditPng(bitmap: Bitmap, name: String, group: String? = null) {
    try {
        fun encode(stream: OutputStream) = check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
        if (group == null) {
            val directory = File(getExternalFilesDir(null) ?: filesDir, "ui-preview")
            check(directory.isDirectory || directory.mkdirs())
            File(directory, name).outputStream().use(::encode)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        }
        val folder = if (group != null) "chat-audit/$group" else "aster-ui-preview"
        writeAuditFile(name, "image/png", folder, ::encode)
    } finally {
        bitmap.recycle()
    }
}
