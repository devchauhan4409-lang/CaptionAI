package com.captionai.app.ui.components

import java.util.Locale

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "Unknown size"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        else -> String.format(Locale.US, "%.0f KB", kb)
    }
}

fun languageDisplayName(code: String?): String = when (code?.lowercase(Locale.US)) {
    "hi" -> "Hindi"
    "en" -> "English"
    "ur" -> "Urdu"
    "mr" -> "Marathi"
    "bn" -> "Bengali"
    "ta" -> "Tamil"
    "te" -> "Telugu"
    "gu" -> "Gujarati"
    "pa" -> "Punjabi"
    "auto", null, "" -> "Auto"
    else -> code.uppercase(Locale.US)
}
