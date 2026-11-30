package com.example.orbi.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import com.example.orbi.core.Lang

expect val isAndroidPlatform: Boolean

expect fun monotonicMillis(): Long

@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)

interface PlatformAttachmentPicker {
    val supportsCamera: Boolean
    fun pickPhotos()
    fun takePhoto()
    fun pickFiles()
}

@Composable
expect fun rememberAttachmentPicker(
    onPicked: (List<String>) -> Unit,
): PlatformAttachmentPicker

@Composable
expect fun rememberFileImportLauncher(
    mimeTypes: List<String> = listOf("*/*"),
    onPicked: (String) -> Unit,
): () -> Unit

@Composable
expect fun rememberTextFileImportLauncher(
    onLoaded: (String) -> Unit,
    onError: (String) -> Unit = {},
): () -> Unit

@Composable
expect fun rememberFolderPickerLauncher(
    onPicked: (String) -> Unit,
): () -> Unit

expect suspend fun loadThumbnailBitmap(path: String, maxDim: Int): ImageBitmap?

interface PlatformArtifactActions {
    val shareLabelEn: String
    val shareLabelFi: String
    fun saveFile(file: AiCodeFile, onStatus: (Boolean) -> Unit)
    fun shareOrOpenFile(file: AiCodeFile, onStatus: (Boolean) -> Unit)
}

@Composable
expect fun rememberPlatformArtifactActions(
    file: AiCodeFile,
    lang: Lang,
): PlatformArtifactActions

@Composable
expect fun PlatformHtmlPreviewDialog(
    file: AiCodeFile,
    lang: Lang,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
)

internal fun ensureMobileViewportMeta(html: String): String {
    if (Regex("<meta[^>]+name\\s*=\\s*[\"']viewport[\"']", RegexOption.IGNORE_CASE).containsMatchIn(html)) {
        return html
    }
    val metaTag = """<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">"""
    val headRegex = Regex("<head(\\s[^>]*)?>", RegexOption.IGNORE_CASE)
    headRegex.find(html)?.let { match ->
        val insertPos = match.range.last + 1
        return html.substring(0, insertPos) + "\n" + metaTag + html.substring(insertPos)
    }
    return "$metaTag\n$html"
}
