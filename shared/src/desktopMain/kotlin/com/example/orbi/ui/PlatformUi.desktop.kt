package com.example.orbi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.orbi.core.Lang
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.FilenameFilter
import javax.swing.JFileChooser
import javax.swing.UIManager

actual val isAndroidPlatform: Boolean = false

actual fun monotonicMillis(): Long = System.nanoTime() / 1_000_000L

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    // Desktop uses NavigationRail / Esc / window controls
}

@Composable
actual fun rememberAttachmentPicker(
    onPicked: (List<String>) -> Unit,
): PlatformAttachmentPicker {
    val scope = rememberCoroutineScope()
    val currentOnPicked by rememberUpdatedState(onPicked)

    return remember(scope) {
        object : PlatformAttachmentPicker {
            override val supportsCamera: Boolean = false

            override fun pickPhotos() {
                scope.launch(Dispatchers.IO) {
                    val files = openDesktopMultiFileDialog(
                        title = "Select Images",
                        extensions = setOf("png", "jpg", "jpeg", "webp", "gif"),
                    )
                    if (files.isNotEmpty()) {
                        withContext(Dispatchers.Main) { currentOnPicked(files) }
                    }
                }
            }

            override fun takePhoto() {}

            override fun pickFiles() {
                scope.launch(Dispatchers.IO) {
                    val files = openDesktopMultiFileDialog(title = "Attach Files", extensions = null)
                    if (files.isNotEmpty()) {
                        withContext(Dispatchers.Main) { currentOnPicked(files) }
                    }
                }
            }
        }
    }
}

private fun openDesktopMultiFileDialog(title: String, extensions: Set<String>?): List<String> = runCatching {
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD).apply {
        isMultipleMode = true
        if (extensions != null) {
            filenameFilter = FilenameFilter { _, name ->
                extensions.contains(name.substringAfterLast('.', "").lowercase())
            }
        }
        isVisible = true
    }
    dialog.files?.map { it.absolutePath }.orEmpty()
}.getOrDefault(emptyList())

@Composable
actual fun rememberFileImportLauncher(
    mimeTypes: List<String>,
    onPicked: (String) -> Unit,
): () -> Unit {
    val scope = rememberCoroutineScope()
    val currentOnPicked by rememberUpdatedState(onPicked)
    return remember(scope, mimeTypes) {
        {
            scope.launch(Dispatchers.IO) {
                val chosen = runCatching {
                    val dialog = FileDialog(null as Frame?, "Select File", FileDialog.LOAD).apply {
                        isMultipleMode = false
                        isVisible = true
                    }
                    val dir = dialog.directory
                    val name = dialog.file
                    if (dir != null && name != null) File(dir, name).absolutePath else null
                }.getOrNull()
                if (!chosen.isNullOrBlank()) {
                    withContext(Dispatchers.Main) { currentOnPicked(chosen) }
                }
            }
        }
    }
}

@Composable
actual fun rememberTextFileImportLauncher(
    onLoaded: (String) -> Unit,
    onError: (String) -> Unit,
): () -> Unit {
    val scope = rememberCoroutineScope()
    val currentOnLoaded by rememberUpdatedState(onLoaded)
    val currentOnError by rememberUpdatedState(onError)
    return remember(scope) {
        {
            scope.launch(Dispatchers.IO) {
                val result = runCatching {
                    val dialog = FileDialog(null as Frame?, "Import Instructions (.txt / .md)", FileDialog.LOAD).apply {
                        isMultipleMode = false
                        filenameFilter = FilenameFilter { _, name ->
                            val ext = name.substringAfterLast('.', "").lowercase()
                            ext in setOf("txt", "md", "prompt")
                        }
                        isVisible = true
                    }
                    val dir = dialog.directory
                    val name = dialog.file
                    if (dir != null && name != null) {
                        val file = File(dir, name)
                        val bytes = file.inputStream().use { s ->
                            val buf = ByteArray(65536)
                            val read = s.read(buf)
                            if (read <= 0) ByteArray(0) else buf.copyOf(read)
                        }
                        String(bytes, Charsets.UTF_8)
                    } else null
                }
                withContext(Dispatchers.Main) {
                    result.onSuccess { text ->
                        if (text != null) {
                            if (text.isBlank()) currentOnError("File is empty.")
                            else currentOnLoaded(text)
                        }
                    }.onFailure { err ->
                        currentOnError(err.message ?: "Failed to read file.")
                    }
                }
            }
        }
    }
}

@Composable
actual fun rememberFolderPickerLauncher(
    onPicked: (String) -> Unit,
): () -> Unit {
    val scope = rememberCoroutineScope()
    val currentOnPicked by rememberUpdatedState(onPicked)
    return remember(scope) {
        {
            scope.launch(Dispatchers.IO) {
                val folder = runCatching {
                    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
                    val chooser = JFileChooser().apply {
                        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                        dialogTitle = "Select Trusted Folder for Orbi"
                    }
                    val res = chooser.showOpenDialog(null)
                    if (res == JFileChooser.APPROVE_OPTION) chooser.selectedFile?.absolutePath else null
                }.getOrNull()
                if (!folder.isNullOrBlank()) {
                    withContext(Dispatchers.Main) { currentOnPicked(folder) }
                }
            }
        }
    }
}

actual suspend fun loadThumbnailBitmap(path: String, maxDim: Int): ImageBitmap? =
    withContext(Dispatchers.IO) {
        runCatching {
            val file = File(path)
            if (!file.isFile) return@runCatching null
            Image.makeFromEncoded(file.readBytes()).toComposeImageBitmap()
        }.getOrNull()
    }

@Composable
actual fun rememberPlatformArtifactActions(
    file: AiCodeFile,
    lang: Lang,
): PlatformArtifactActions {
    val scope = rememberCoroutineScope()
    return remember(scope) {
        object : PlatformArtifactActions {
            override val shareLabelEn: String = "Open"
            override val shareLabelFi: String = "Avaa"

            override fun saveFile(file: AiCodeFile, onStatus: (Boolean) -> Unit) {
                scope.launch(Dispatchers.IO) {
                    val dest = runCatching {
                        val dialog = FileDialog(null as Frame?, "Save ${file.fileName}", FileDialog.SAVE).apply {
                            this.file = file.fileName
                            isVisible = true
                        }
                        val dir = dialog.directory
                        val name = dialog.file
                        if (dir != null && name != null) File(dir, name) else null
                    }.getOrNull()
                    if (dest != null) {
                        val ok = runCatching {
                            dest.writeText(file.content, Charsets.UTF_8)
                        }.isSuccess
                        withContext(Dispatchers.Main) { onStatus(ok) }
                    }
                }
            }

            override fun shareOrOpenFile(file: AiCodeFile, onStatus: (Boolean) -> Unit) {
                scope.launch(Dispatchers.IO) {
                    val ok = openArtifactInDesktopBrowser(file)
                    withContext(Dispatchers.Main) { onStatus(ok) }
                }
            }
        }
    }
}

private fun openArtifactInDesktopBrowser(file: AiCodeFile): Boolean = runCatching {
    val previewDir = File(System.getProperty("java.io.tmpdir"), "orbi_artifacts").apply { mkdirs() }
    val outFile = File(previewDir, file.fileName)
    val payload = if (file.isSvg) {
        """<!doctype html><html><head><meta charset="utf-8"><title>${file.fileName}</title><style>html,body{margin:0;padding:24px;background:#0A0B0E;display:flex;align-items:center;justify-content:center;min-height:100vh;box-sizing:border-box}svg{max-width:95vw;max-height:92vh;height:auto}</style></head><body>${file.content}</body></html>"""
    } else {
        file.content
    }
    val finalFile = if (file.isSvg && !outFile.name.endsWith(".html", true)) {
        File(previewDir, "${file.fileName}.html")
    } else {
        outFile
    }
    finalFile.writeText(payload, Charsets.UTF_8)
    if (Desktop.isDesktopSupported()) {
        Desktop.getDesktop().browse(finalFile.toURI())
        true
    } else {
        ProcessBuilder("cmd", "/c", "start", "", finalFile.absolutePath).start()
        true
    }
}.getOrDefault(false)

@Composable
actual fun PlatformHtmlPreviewDialog(
    file: AiCodeFile,
    lang: Lang,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val codeBg = OrbiThemeTokens.extended.codeBackground

    // Launch live interactive HTML/SVG directly in Windows default browser on preview open
    LaunchedEffect(file.fileName, file.content) {
        withContext(Dispatchers.IO) {
            openArtifactInDesktopBrowser(file)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("html_preview_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = lang.t("Close preview", "Sulje esikatselu"),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.fileName,
                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = lang.t(
                            "Opened interactive preview in your browser · Source view below",
                            "Interaktiivinen esikatselu avattu selaimeen · Lähdekoodi alla",
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                }
                Button(
                    onClick = {
                        scope.launch(Dispatchers.IO) { openArtifactInDesktopBrowser(file) }
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(lang.t("Re-open in Browser", "Avaa selaimeen"), style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                }
                IconButton(
                    onClick = onSave,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("html_preview_save_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = lang.t("Save file", "Tallenna tiedosto"),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(codeBg)
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = file.content,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
