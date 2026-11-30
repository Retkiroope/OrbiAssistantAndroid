package com.example.orbi.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.orbi.core.Lang
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens
import kotlinx.coroutines.delay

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

            ATTR_NAME_REGEX.find(header)?.let { m ->
                parsedName = m.groupValues[1]
                lang = header.substring(0, m.range.first).trim().substringBefore(':').trim()
            }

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
                val currentParsed = parsedName
                lang = when {
                    looksHtml -> "html"
                    looksSvg -> "svg"
                    currentParsed != null -> currentParsed.substringAfterLast('.', "txt")
                    else -> "txt"
                }
            }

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
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val actions = rememberPlatformArtifactActions(file, lang)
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

    val saveFileAction: () -> Unit = {
        actions.saveFile(file) { ok ->
            statusFeedback = if (ok) {
                lang.t("Saved ${file.fileName} ✓", "Tallennettu ${file.fileName} ✓")
            } else {
                lang.t("Could not save file.", "Tiedoston tallennus epäonnistui.")
            }
        }
    }

    val shareFileAction: () -> Unit = {
        actions.shareOrOpenFile(file) { ok ->
            if (!ok) {
                statusFeedback = lang.t("Could not open/share file.", "Tiedoston avaaminen epäonnistui.")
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
                onClick = saveFileAction,
            )
            FileActionChip(
                icon = Icons.Filled.Share,
                label = lang.t(actions.shareLabelEn, actions.shareLabelFi),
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
        PlatformHtmlPreviewDialog(
            file = file,
            lang = lang,
            onSave = saveFileAction,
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
