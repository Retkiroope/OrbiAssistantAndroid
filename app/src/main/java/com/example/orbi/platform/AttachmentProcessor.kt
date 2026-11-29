package com.example.orbi.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.orbi.core.Lang
import com.example.orbi.core.PromptAttachment
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Processes user-picked photos, camera captures, and files into local copies under
 * filesDir/attachments/ with automatic image resizing/EXIF rotation and on-demand
 * base64 / UTF-8 text loading for multimodal AI requests.
 */
object AttachmentProcessor {
    const val MAX_ATTACHMENTS = 5
    const val MAX_FILE_BYTES = 15L * 1024L * 1024L // 15 MB per file
    private const val MAX_IMAGE_DIM = 1600
    private const val MAX_TEXT_CHARS = 120_000

    private val TEXT_EXTENSIONS = setOf(
        "txt", "md", "markdown", "json", "csv", "tsv", "xml", "yaml", "yml",
        "kt", "kts", "java", "py", "js", "jsx", "ts", "tsx", "html", "htm",
        "css", "scss", "sql", "sh", "bat", "ps1", "c", "cpp", "h", "hpp",
        "cs", "go", "rs", "rb", "php", "swift", "toml", "ini", "cfg", "conf",
        "env", "log", "properties", "gradle", "dockerfile", "gitignore",
    )

    data class LoadResult(
        val attachment: PromptAttachment? = null,
        val error: String? = null,
    )

    fun createCameraCaptureUri(context: Context): Pair<Uri, File> {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return uri to file
    }

    fun importUri(context: Context, uri: Uri, lang: Lang): LoadResult {
        val resolver = context.contentResolver
        val (displayName, reportedSize) = queryMeta(context, uri)
        val rawMime = resolver.getType(uri)?.lowercase(Locale.US).orEmpty()
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.US)
        val mime = when {
            rawMime.isNotBlank() && rawMime != "application/octet-stream" -> rawMime
            ext.isNotEmpty() -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?: inferMimeFromExt(ext)
            else -> "application/octet-stream"
        }

        if (reportedSize > MAX_FILE_BYTES && !mime.startsWith("image/")) {
            return LoadResult(
                error = lang.t(
                    "\"$displayName\" is too large (max 15 MB).",
                    "\"$displayName\" on liian suuri (enintään 15 Mt).",
                )
            )
        }

        val attachDir = File(context.filesDir, "attachments").apply { mkdirs() }
        val id = UUID.randomUUID().toString()

        return if (mime.startsWith("image/")) {
            importImage(context, uri, displayName, id, attachDir, lang)
        } else {
            importGenericFile(context, uri, displayName, mime, ext, id, attachDir, lang)
        }
    }

    /**
     * Populates [PromptAttachment.base64Data] and/or [PromptAttachment.textContent]
     * from disk right before dispatching to an AI brain (must be called on IO dispatcher).
     */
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
        val isText = isTextLike(attachment.mimeType, ext)
        return if (isText) {
            val rawText = bytes.toString(Charsets.UTF_8)
            val trimmed = if (rawText.length > MAX_TEXT_CHARS) {
                rawText.take(MAX_TEXT_CHARS) + "\n\n[…truncated at $MAX_TEXT_CHARS characters]"
            } else {
                rawText
            }
            attachment.copy(textContent = trimmed)
        } else {
            val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
            attachment.copy(base64Data = encoded)
        }
    }

    fun formatSize(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${(bytes / 1024.0).roundToInt()} KB"
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    private fun importImage(
        context: Context,
        uri: Uri,
        displayName: String,
        id: String,
        attachDir: File,
        lang: Lang,
    ): LoadResult {
        return try {
            val resolver = context.contentResolver

            // 1. Read image dimensions without allocating full bitmap
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return LoadResult(
                    error = lang.t(
                        "Could not read image \"$displayName\".",
                        "Kuvaa \"$displayName\" ei voitu lukea.",
                    )
                )
            }

            // 2. Read EXIF orientation if present
            val rotationDegrees = runCatching {
                resolver.openInputStream(uri)?.use { stream ->
                    when (ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                } ?: 0f
            }.getOrDefault(0f)

            // 3. Downsample large camera photos cleanly
            var sampleSize = 1
            val longest = max(bounds.outWidth, bounds.outHeight)
            while (longest / (sampleSize * 2) >= MAX_IMAGE_DIM) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return LoadResult(
                error = lang.t("Could not decode image.", "Kuvaa ei voitu purkaa.")
            )

            // 4. Scale down to MAX_IMAGE_DIM and apply EXIF rotation
            val scale = if (max(decoded.width, decoded.height) > MAX_IMAGE_DIM) {
                MAX_IMAGE_DIM.toFloat() / max(decoded.width, decoded.height).toFloat()
            } else {
                1f
            }
            val finalBitmap = if (scale < 1f || rotationDegrees != 0f) {
                val matrix = Matrix().apply {
                    if (scale < 1f) postScale(scale, scale)
                    if (rotationDegrees != 0f) postRotate(rotationDegrees)
                }
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val baos = ByteArrayOutputStream()
            finalBitmap.compress(Bitmap.CompressFormat.JPEG, 85, baos)
            finalBitmap.recycle()
            val jpegBytes = baos.toByteArray()

            val outFile = File(attachDir, "$id.jpg")
            FileOutputStream(outFile).use { it.write(jpegBytes) }

            val cleanName = if (displayName.contains('.')) {
                displayName.substringBeforeLast('.') + ".jpg"
            } else {
                "$displayName.jpg"
            }

            LoadResult(
                attachment = PromptAttachment(
                    id = id,
                    name = cleanName,
                    mimeType = "image/jpeg",
                    sizeBytes = jpegBytes.size.toLong(),
                    localPath = outFile.absolutePath,
                )
            )
        } catch (e: Exception) {
            LoadResult(
                error = lang.t(
                    "Failed to attach image: ${e.message}",
                    "Kuvan liittäminen epäonnistui: ${e.message}",
                )
            )
        }
    }

    private fun importGenericFile(
        context: Context,
        uri: Uri,
        displayName: String,
        mime: String,
        ext: String,
        id: String,
        attachDir: File,
        lang: Lang,
    ): LoadResult {
        return try {
            val resolver = context.contentResolver
            val safeExt = ext.filter { it.isLetterOrDigit() }.take(8).ifEmpty { "bin" }
            val outFile = File(attachDir, "$id.$safeExt")
            var total = 0L
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_FILE_BYTES) {
                            output.close()
                            outFile.delete()
                            return LoadResult(
                                error = lang.t(
                                    "\"$displayName\" exceeds the 15 MB limit.",
                                    "\"$displayName\" ylittää 15 Mt rajan.",
                                )
                            )
                        }
                        output.write(buf, 0, read)
                    }
                }
            } ?: return LoadResult(
                error = lang.t(
                    "Could not open \"$displayName\".",
                    "Tiedostoa \"$displayName\" ei voitu avata.",
                )
            )

            if (total == 0L) {
                outFile.delete()
                return LoadResult(
                    error = lang.t("\"$displayName\" is empty.", "\"$displayName\" on tyhjä.")
                )
            }

            LoadResult(
                attachment = PromptAttachment(
                    id = id,
                    name = displayName,
                    mimeType = mime,
                    sizeBytes = total,
                    localPath = outFile.absolutePath,
                )
            )
        } catch (e: Exception) {
            LoadResult(
                error = lang.t(
                    "Failed to attach \"$displayName\": ${e.message}",
                    "Tiedoston \"$displayName\" liittäminen epäonnistui: ${e.message}",
                )
            )
        }
    }

    private fun queryMeta(context: Context, uri: Uri): Pair<String, Long> {
        var name = ""
        var size = 0L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx).orEmpty()
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        }
        if (name.isBlank()) {
            name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "attachment"
        }
        return name to size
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

    private fun inferMimeFromExt(ext: String): String = when (ext.lowercase(Locale.US)) {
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
}
