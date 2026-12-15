package com.adong.adchat.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

/** Safely copies plain text to the system clipboard without crashing when the service is unavailable. */
fun safeCopyText(context: Context, label: String, text: String, sensitive: Boolean = false): Boolean {
    val clipboard = runCatching {
        context.getSystemService(ClipboardManager::class.java)
    }.getOrNull() ?: return false
    return runCatching {
        val data = ClipData.newPlainText(label, text)
        if (sensitive) {
            data.description.extras = android.os.PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
        }
        clipboard.setPrimaryClip(data)
        true
    }.getOrDefault(false)
}

/** Safely reads plain text from the first clipboard item, returning null when unavailable or blank. */
fun safePasteText(context: Context): String? {
    val clipboard = runCatching {
        context.getSystemService(ClipboardManager::class.java)
    }.getOrNull() ?: return null
    return runCatching {
        val clip = clipboard.primaryClip?.takeIf { it.itemCount > 0 } ?: return null
        clip.getItemAt(0)?.coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
    }.getOrNull()
}
