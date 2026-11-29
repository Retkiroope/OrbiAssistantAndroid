package com.example.orbi.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.FileProvider
import com.example.orbi.core.Lang
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class AiCodeFile(
    val fileName: String,
    val language: String,
    val mimeType: String,
    val content: String,
    val explicitName: Boolean,
    val isWebPreviewable: Boolean,
    val isSvg: Boolean,
) {
    val lineCount: Int get() = if (content.isEmpty()) 0 else content.count { it == '\n' } + 1
    val byteSize: Int get() = content.toByteArray(Charsets.UTF_8).size
    val shouldShowAsFileCard: Boolean
        get() = explicitName || isWebPreviewable || lineCount >= 6 || language.lowercase() in FILE_LANGUAGES

    fun formattedSize(): String = when {
        byteSize >= 1024 * 1024 -> String.format("%.1f MB", byteSize / (1024f * 1024f))
        byteSize >= 1024 -> String.format("%.1f KB", byteSize / 1024f)
        else -> "$byteSize B"
    }

    companion object {
        private val FILE_LANGUAGES = setOf(
            "html", "htm", "svg", "css", "js", "javascript", "ts", "typescript", "jsx", "tsx",
            "py", "python", "kt", "kotlin", "java", "json", "csv", "xml", "yaml", "yml",
            "md", "markdown", "sql", "sh", "bash", "txt", "text", "c", "cpp", "rs", "go",
        )
        private val ATTR_NAME_REGEX = Regex(
            "(?:file(?:name)?|name|title)\\s*=\\s*[\"']?([A-Za-z0-9._-]+\\.[A-Za-z0-9]{1,8})[\"']?",
            RegexOption.IGNORE_CASE,
        )
        private val FILE_TOKEN_REGEX = Regex("^([A-Za-z0-9._-]+\\.[A-Za-z0-9]{1,8})$")
        private val COMMENT_NAME_REGEX = Regex(
            "^(?:<!--|//|#|/\\*)\\s*(?:file(?:name)?:?\\s*)?([A-Za-z0-9._-]+\\.[A-Za-z0-9]{1,8})\\s*(?:-->|\\*/)?$",
            RegexOption.IGNORE_CASE,
        )
        private val HTML_TITLE_REGEX = Regex("<title>([^<]{1,48})</title>", RegexOption.IGNORE_CASE)

        fun fromFence(fenceHeader: String, content: String): AiCodeFile {
            val header = fenceHeader.trim()
            var lang = ""
            var parsedName: String? = null

            // 1) filename="snake.html" or title="snake.html"
            ATTR_NAME_REGEX.find(header)?.let { m ->
                parsedName = m.groupValues[1]
                lang = header.substring(0, m.range.first).trim().substringBefore(':').trim()
            }

            // 2) html:snake.html or html snake.html or bare snake.html
            if (parsedName == null && header.isNotEmpty()) {
                val colonIdx = header.indexOf(':')
                if (colonIdx > 0 && colonIdx < header.lastIndex) {
                    val left = header.substring(0, colonIdx).trim()
                    val right = header.substring(colonIdx + 1).trim().trim('"', '\'')
                    if (FILE_TOKEN_REGEX.matches(right)) {
                        lang = left
                        parsedName = right
                    }
                }
            }
            if (parsedName == null && header.isNotEmpty()) {
                val parts = header.split(Regex("\\s+")).filter { it.isNotBlank() }
                if (parts.size >= 2 && FILE_TOKEN_REGEX.matches(parts[1].trim('"', '\''))) {
                    lang = parts[0]
                    parsedName = parts[1].trim('"', '\'')
                } else if (parts.size == 1 && FILE_TOKEN_REGEX.matches(parts[0])) {
                    parsedName = parts[0]
                    lang = parts[0].substringAfterLast('.', "")
                } else if (parts.isNotEmpty()) {
                    lang = parts[0]
                }
            }

            // 3) First-line comment like <!-- snake.html --> or // snake.js
            val explicitName = parsedName != null
            if (parsedName == null) {
                val firstLine = content.lineSequence().firstOrNull()?.trim().orEmpty()
                COMMENT_NAME_REGEX.matchEntire(firstLine)?.let { m ->
                    parsedName = m.groupValues[1]
                }
            }

            val trimmedStart = content.trimStart().lowercase()
            val looksHtml = lang.equals("html", ignoreCase = true) ||
                lang.equals("htm", ignoreCase = true) ||
                parsedName?.endsWith(".html", ignoreCase = true) == true ||
                parsedName?.endsWith(".htm", ignoreCase = true) == true ||
                trimmedStart.startsWith("<!doctype html") ||
                trimmedStart.startsWith("<html")
            val looksSvg = lang.equals("svg", ignoreCase = true) ||
                parsedName?.endsWith(".svg", ignoreCase = true) == true ||
                trimmedStart.startsWith("<svg")

            if (lang.isBlank()) {
                lang = when {
                    looksHtml -> "html"
                    looksSvg -> "svg"
                    parsedName != null -> parsedName!!.substringAfterLast('.', "txt")
                    else -> "txt"
                }
            }

            // 4) Derive readable filename from <title> for HTML if unnamed
            if (parsedName == null && looksHtml) {
                val title = HTML_TITLE_REGEX.find(content)?.groupValues?.get(1)?.trim()
                val slug = title
                    ?.lowercase()
                    ?.replace(Regex("[^a-z0-9]+"), "_")
                    ?.trim('_')
                    ?.take(32)
                if (!slug.isNullOrBlank()) {
                    parsedName = "$slug.html"
                }
            }

            val safeName = sanitizeFileName(parsedName ?: defaultFileNameForLang(lang))
            val mime = mimeTypeFor(safeName, lang, looksHtml, looksSvg)
            return AiCodeFile(
                fileName = safeName,
                language = lang.lowercase().ifBlank { "code" },
                mimeType = mime,
                content = content,
                explicitName = explicitName,
                isWebPreviewable = looksHtml || looksSvg,
                isSvg = looksSvg && !looksHtml,
            )
        }

        private fun sanitizeFileName(raw: String): String {
            val base = raw.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .trimStart('.')
                .take(64)
            return if (base.isBlank() || !base.contains('.')) {
                (base.ifBlank { "orbi_file" }) + ".txt"
            } else base
        }

        private fun defaultFileNameForLang(lang: String): String = when (lang.lowercase()) {
            "html", "htm" -> "index.html"
            "svg" -> "graphic.svg"
            "css" -> "styles.css"
            "js", "javascript" -> "script.js"
            "ts", "typescript" -> "script.ts"
            "jsx" -> "App.jsx"
            "tsx" -> "App.tsx"
            "py", "python" -> "script.py"
            "kt", "kotlin" -> "Main.kt"
            "java" -> "Main.java"
            "json" -> "data.json"
            "csv" -> "table.csv"
            "xml" -> "data.xml"
            "yaml", "yml" -> "config.yaml"
            "md", "markdown" -> "document.md"
            "sql" -> "query.sql"
            "sh", "bash" -> "script.sh"
            else -> "orbi_output.txt"
        }

        private fun mimeTypeFor(fileName: String, lang: String, looksHtml: Boolean, looksSvg: Boolean): String {
            if (looksHtml) return "text/html"
            if (looksSvg) return "image/svg+xml"
            val ext = fileName.substringAfterLast('.', lang).lowercase()
            return when (ext) {
                "html", "htm" -> "text/html"
                "svg" -> "image/svg+xml"
                "json" -> "application/json"
                "csv" -> "text/csv"
                "css" -> "text/css"
                "js", "javascript" -> "text/javascript"
                "xml" -> "application/xml"
                "md", "markdown" -> "text/markdown"
                else -> "text/plain"
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiFileArtifactCard(
    file: AiCodeFile,
    lang: Lang,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val codeBg = OrbiThemeTokens.extended.codeBackground
    val borderSubtle = MaterialTheme.colorScheme.outlineVariant

    var codeExpanded by remember(file.fileName, file.lineCount) { mutableStateOf(file.lineCount <= 14) }
    var copiedFeedback by remember { mutableStateOf(false) }
    var statusFeedback by remember { mutableStateOf<String?>(null) }
    var showPreview by remember { mutableStateOf(false) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1800L)
            copiedFeedback = false
        }
    }
    LaunchedEffect(statusFeedback) {
        if (statusFeedback != null) {
            delay(2600L)
            statusFeedback = null
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(file.mimeType),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(file.content.toByteArray(Charsets.UTF_8))
                            out.flush()
                        } ?: error("Cannot write destination")
                    }.isSuccess
                }
                statusFeedback = if (ok) {
                    lang.t("Saved ${file.fileName} ✓", "Tallennettu ${file.fileName} ✓")
                } else {
                    lang.t("Could not save file.", "Tiedoston tallennus epäonnistui.")
                }
            }
        }
    }

    val shareFileAction: () -> Unit = {
        scope.launch {
            val shared = withContext(Dispatchers.IO) { shareGeneratedFile(ctx, file, lang) }
            if (!shared) {
                statusFeedback = lang.t("Could not share file.", "Tiedoston jakaminen epäonnistui.")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(codeBg)
            .border(
                width = 1.dp,
                color = if (file.isWebPreviewable) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                } else {
                    borderSubtle
                },
                shape = RoundedCornerShape(14.dp),
            )
            .testTag("ai_file_card_${file.fileName}"),
    ) {
        // File card header: icon + filename + metadata + copy button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (file.isWebPreviewable) Icons.Filled.PlayArrow else Icons.Outlined.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = file.fileName,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = JetBrainsMonoFontFamily,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${file.language.uppercase()} · ${file.formattedSize()} · ${file.lineCount} ${lang.t("lines", "riviä")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = {
                    clipboard.setText(AnnotatedString(file.content))
                    copiedFeedback = true
                },
                modifier = Modifier
                    .size(40.dp)
                    .testTag("ai_file_copy_button"),
            ) {
                Icon(
                    imageVector = if (copiedFeedback) Icons.Filled.Check else Icons.Outlined.ContentCopy,
                    contentDescription = lang.t("Copy code", "Kopioi koodi"),
                    tint = if (copiedFeedback) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // Action pills: Play/Preview (HTML/SVG), Save, Share, Show/Hide Code
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (file.isWebPreviewable) {
                FileActionChip(
                    icon = Icons.Filled.PlayArrow,
                    label = lang.t("Play / Preview", "Avaa / Pelaa"),
                    emphasized = true,
                    testTag = "ai_file_preview_button",
                    onClick = { showPreview = true },
                )
            }
            FileActionChip(
                icon = Icons.Filled.Download,
                label = lang.t("Save", "Tallenna"),
                emphasized = !file.isWebPreviewable,
                testTag = "ai_file_save_button",
                onClick = { runCatching { saveLauncher.launch(file.fileName) } },
            )
            FileActionChip(
                icon = Icons.Filled.Share,
                label = lang.t("Share", "Jaa"),
                emphasized = false,
                testTag = "ai_file_share_button",
                onClick = shareFileAction,
            )
            FileActionChip(
                icon = Icons.Filled.Code,
                label = if (codeExpanded) lang.t("Hide code", "Piilota koodi") else lang.t("View code", "Näytä koodi"),
                emphasized = false,
                testTag = "ai_file_toggle_code_button",
                onClick = { codeExpanded = !codeExpanded },
            )
        }

        statusFeedback?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            )
        }

        AnimatedVisibility(visible = codeExpanded) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = borderSubtle.copy(alpha = 0.65f))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp),
                ) {
                    Text(
                        text = file.content,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 12.sp,
                            lineHeight = 17.5.sp,
                        ),
                        color = textColor,
                    )
                }
            }
        }
    }

    if (showPreview && file.isWebPreviewable) {
        HtmlPreviewDialog(
            file = file,
            lang = lang,
            onSave = { runCatching { saveLauncher.launch(file.fileName) } },
            onShare = shareFileAction,
            onDismiss = { showPreview = false },
        )
    }
}

@Composable
private fun FileActionChip(
    icon: ImageVector,
    label: String,
    emphasized: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val bg = if (emphasized) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
    }
    val fg = if (emphasized) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(
                width = 1.dp,
                color = if (emphasized) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = fg,
            maxLines = 1,
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HtmlPreviewDialog(
    file: AiCodeFile,
    lang: Lang,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    var reloadNonce by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val htmlPayload = remember(file.content, file.isSvg) {
        if (file.isSvg) {
            """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><style>html,body{margin:0;padding:16px;background:#0B0F17;display:flex;align-items:center;justify-content:center;width:100%;height:100%;min-height:100vh;box-sizing:border-box}svg{max-width:100%;max-height:100%;height:auto}</style></head><body>${file.content}</body></html>"""
        } else {
            ensureMobileViewportMeta(file.content)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
                webViewRef = null
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogView = LocalView.current
        SideEffect {
            (dialogView.parent as? DialogWindowProvider)?.window?.let { win ->
                win.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                win.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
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
                        text = lang.t("Sandboxed in-app preview", "Suojattu esikatselu sovelluksessa"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                IconButton(
                    onClick = { reloadNonce++ },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("html_preview_reload_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = lang.t("Reload", "Lataa uudelleen"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onSave,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("html_preview_save_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = lang.t("Save file", "Tallenna tiedosto"),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(
                    onClick = onShare,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("html_preview_share_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = lang.t("Share file", "Jaa tiedosto"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                val hasViewportSize = maxWidth > 0.dp && maxHeight > 0.dp
                if (hasViewportSize) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { viewCtx ->
                            WebView(viewCtx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                setBackgroundColor(AndroidColor.parseColor("#0B0F17"))
                                isFocusable = true
                                isFocusableInTouchMode = true
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                @Suppress("DEPRECATION")
                                settings.allowFileAccessFromFileURLs = false
                                @Suppress("DEPRECATION")
                                settings.allowUniversalAccessFromFileURLs = false
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = false
                                settings.builtInZoomControls = false
                                webChromeClient = WebChromeClient()
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                    ): Boolean {
                                        val url = request?.url?.toString().orEmpty()
                                        return !url.startsWith("https://orbi.local/")
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        // Nudge responsive games/canvases once layout metrics are settled
                                        view?.evaluateJavascript(
                                            "requestAnimationFrame(function(){window.dispatchEvent(new Event('resize'));});",
                                            null,
                                        )
                                    }
                                }
                                addOnLayoutChangeListener { v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                                    val newW = right - left
                                    val newH = bottom - top
                                    val oldW = oldRight - oldLeft
                                    val oldH = oldBottom - oldTop
                                    if (newW > 0 && newH > 0 && (newW != oldW || newH != oldH) && v.tag != null) {
                                        (v as? WebView)?.evaluateJavascript(
                                            "requestAnimationFrame(function(){window.dispatchEvent(new Event('resize'));});",
                                            null,
                                        )
                                    }
                                }
                                webViewRef = this
                            }
                        },
                        update = { wv ->
                            if (wv.tag != reloadNonce) {
                                val targetNonce = reloadNonce
                                fun loadNow() {
                                    if (wv.tag == targetNonce) return
                                    wv.tag = targetNonce
                                    wv.loadDataWithBaseURL(
                                        "https://orbi.local/",
                                        htmlPayload,
                                        "text/html",
                                        "UTF-8",
                                        null,
                                    )
                                    wv.requestFocus()
                                }
                                if (wv.width > 0 && wv.height > 0) {
                                    loadNow()
                                } else {
                                    wv.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                                        override fun onLayoutChange(
                                            v: View,
                                            left: Int,
                                            top: Int,
                                            right: Int,
                                            bottom: Int,
                                            oldLeft: Int,
                                            oldTop: Int,
                                            oldRight: Int,
                                            oldBottom: Int,
                                        ) {
                                            if (right - left > 0 && bottom - top > 0) {
                                                v.removeOnLayoutChangeListener(this)
                                                v.post { loadNow() }
                                            }
                                        }
                                    })
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

private fun ensureMobileViewportMeta(html: String): String {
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

private fun shareGeneratedFile(ctx: Context, file: AiCodeFile, lang: Lang): Boolean = runCatching {
    val dir = File(ctx.cacheDir, "generated_files").apply { mkdirs() }
    val outFile = File(dir, file.fileName)
    outFile.writeText(file.content, Charsets.UTF_8)
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outFile)
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = file.mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, file.fileName)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(
        sendIntent,
        lang.t("Share or open ${file.fileName}", "Jaa tai avaa ${file.fileName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    ctx.startActivity(chooser)
    true
}.getOrDefault(false)
