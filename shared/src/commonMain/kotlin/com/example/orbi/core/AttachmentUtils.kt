package com.example.orbi.core

import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.roundToInt

object AttachmentUtils {
    const val MAX_ATTACHMENTS = 5
    const val MAX_FILE_BYTES = 15L * 1024L * 1024L
    const val MAX_TEXT_CHARS = 120_000

    val TEXT_EXTENSIONS = setOf(
        "txt", "md", "markdown", "json", "csv", "tsv", "xml", "yaml", "yml",
        "kt", "kts", "java", "py", "js", "jsx", "ts", "tsx", "html", "htm",
        "css", "scss", "sql", "sh", "bat", "ps1", "c", "cpp", "h", "hpp",
        "cs", "go", "rs", "rb", "php", "swift", "toml", "ini", "cfg", "conf",
        "env", "log", "properties", "gradle", "dockerfile", "gitignore",
    )

    fun formatSize(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${(bytes / 1024.0).roundToInt()} KB"
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    fun isTextLike(mimeType: String, ext: String): Boolean {
        val low = mimeType.lowercase(Locale.US)
        if (low.startsWith("text/")) return true
        if (low == "application/json" || low == "application/xml" ||
            low == "application/javascript" || low == "application/x-yaml" ||
            low == "application/csv"
        ) return true
        return ext.lowercase(Locale.US) in TEXT_EXTENSIONS
    }

    fun inferMimeFromExt(ext: String): String = when (ext.lowercase(Locale.US)) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "pdf" -> "application/pdf"
        "json" -> "application/json"
        "csv" -> "text/csv"
        "md", "markdown", "txt", "log" -> "text/plain"
        else -> if (ext.lowercase(Locale.US) in TEXT_EXTENSIONS) "text/plain" else "application/octet-stream"
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun hydrateForSend(attachment: PromptAttachment): PromptAttachment {
        if (!attachment.base64Data.isNullOrEmpty() || !attachment.textContent.isNullOrEmpty()) {
            return attachment
        }
        val path = attachment.localPath ?: return attachment
        val file = File(path)
        if (!file.isFile) return attachment

        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return attachment
        if (bytes.isEmpty()) return attachment

        val ext = attachment.name.substringAfterLast('.', "").lowercase(Locale.US)
        return if (isTextLike(attachment.mimeType, ext)) {
            val rawText = bytes.toString(Charsets.UTF_8)
            val trimmed = if (rawText.length > MAX_TEXT_CHARS) {
                rawText.take(MAX_TEXT_CHARS) + "\n\n[…truncated at $MAX_TEXT_CHARS characters]"
            } else {
                rawText
            }
            attachment.copy(textContent = trimmed)
        } else {
            attachment.copy(base64Data = Base64.Default.encode(bytes))
        }
    }

    fun importLocalFile(sourceFile: File, targetDir: File): PromptAttachment? {
        if (!sourceFile.isFile) return null
        val len = sourceFile.length()
        if (len <= 0L || len > MAX_FILE_BYTES) return null
        targetDir.mkdirs()
        val id = UUID.randomUUID().toString()
        val ext = sourceFile.extension.lowercase(Locale.US)
        val safeExt = ext.filter { it.isLetterOrDigit() }.take(8).ifEmpty { "bin" }
        val copied = File(targetDir, "$id.$safeExt")
        runCatching { sourceFile.copyTo(copied, overwrite = true) }.getOrNull() ?: return null
        val mime = inferMimeFromExt(ext)
        return PromptAttachment(
            id = id,
            name = sourceFile.name,
            mimeType = mime,
            sizeBytes = copied.length(),
            localPath = copied.absolutePath,
        )
    }
}
