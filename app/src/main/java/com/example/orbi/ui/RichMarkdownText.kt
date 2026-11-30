package com.example.orbi.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.ContentCopy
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.orbi.core.Lang
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens
import kotlinx.coroutines.delay

private sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Bullet(val text: String) : MdBlock
    data class Numbered(val number: String, val text: String) : MdBlock
    data class Code(val header: String, val content: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
}

private data class DetectedLink(
    val url: String,
    val label: String?,
    val isDownload: Boolean,
)

private val DOWNLOAD_EXTS = setOf(
    "apk", "aab", "zip", "rar", "7z", "tar", "gz", "pdf", "exe", "msi", "dmg",
    "mp3", "wav", "mp4", "mkv", "png", "jpg", "jpeg", "webp", "svg", "html", "csv", "json", "txt",
)

private val INLINE_TOKEN_REGEX = Regex(
    """(\[[^\]\n]+\]\((?:https?://[^\s)]+|/[^\s)]+)\)|`[^`]+`|\*\*[^*]+\*\*|\*[^*]+\*|https?://[^\s<>\]"'`]+)"""
)

@Composable
fun RichMarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    lang: Lang = Lang.EN,
    baseUrl: String? = null,
) {
    val ctx = LocalContext.current
    val blocks = remember(markdown) { parseBlocks(markdown) }
    val detectedLinks = remember(markdown, baseUrl) { extractDetectedLinks(blocks, baseUrl) }
    val primary = MaterialTheme.colorScheme.primary
    val codeBg = OrbiThemeTokens.extended.codeBackground
    val inlineCodeBg = MaterialTheme.colorScheme.surfaceVariant
    val borderSubtle = MaterialTheme.colorScheme.outlineVariant
    val clipboard = LocalClipboardManager.current

    val onOpenUrl: (String) -> Unit = remember(ctx) {
        { targetUrl -> openExternalUrl(ctx, targetUrl) }
    }

    SelectionContainer(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (block in blocks) {
                when (block) {
                    is MdBlock.Heading -> {
                        val style = when (block.level) {
                            1 -> MaterialTheme.typography.titleLarge
                            2 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleSmall
                        }
                        Text(
                            text = formatInline(block.text, primary, inlineCodeBg, baseUrl, onOpenUrl),
                            style = style,
                            color = textColor,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    is MdBlock.Bullet -> {
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.padding(start = 2.dp),
                        ) {
                            Box(
                                Modifier
                                    .padding(top = 8.dp)
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(primary)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = formatInline(block.text, primary, inlineCodeBg, baseUrl, onOpenUrl),
                                style = MaterialTheme.typography.bodyLarge,
                                color = textColor,
                            )
                        }
                    }

                    is MdBlock.Numbered -> {
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.padding(start = 2.dp),
                        ) {
                            Text(
                                text = "${block.number}.",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = primary,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = formatInline(block.text, primary, inlineCodeBg, baseUrl, onOpenUrl),
                                style = MaterialTheme.typography.bodyLarge,
                                color = textColor,
                            )
                        }
                    }

                    is MdBlock.Code -> {
                        val codeFile = remember(block.header, block.content) {
                            AiCodeFile.fromFence(block.header, block.content)
                        }
                        if (codeFile.shouldShowAsFileCard) {
                            DisableSelection {
                                AiFileArtifactCard(
                                    file = codeFile,
                                    lang = lang,
                                    textColor = textColor,
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(codeBg)
                                    .border(1.dp, borderSubtle, RoundedCornerShape(12.dp))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                        .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = codeFile.language.ifBlank { "code" }.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    IconButton(
                                        onClick = { clipboard.setText(AnnotatedString(block.content)) },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = lang.t("Copy code", "Kopioi koodi"),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = block.content,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 12.5.sp,
                                        lineHeight = 18.sp,
                                    ),
                                    color = textColor,
                                    modifier = Modifier
                                        .horizontalScroll(rememberScrollState())
                                        .padding(12.dp),
                                )
                            }
                        }
                    }

                    is MdBlock.Paragraph -> {
                        Text(
                            text = formatInline(block.text, primary, inlineCodeBg, baseUrl, onOpenUrl),
                            style = MaterialTheme.typography.bodyLarge,
                            color = textColor,
                        )
                    }
                }
            }

            if (detectedLinks.isNotEmpty()) {
                DisableSelection {
                    Column(
                        modifier = Modifier.padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        detectedLinks.forEachIndexed { idx, link ->
                            LinkActionCard(
                                link = link,
                                lang = lang,
                                index = idx,
                                onOpen = { onOpenUrl(link.url) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkActionCard(
    link: DetectedLink,
    lang: Lang,
    index: Int,
    onOpen: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1600L)
            copied = false
        }
    }

    val fileName = remember(link.url) { extractFileNameFromUrl(link.url) }
    val title = remember(link, fileName, lang) {
        when {
            !link.label.isNullOrBlank() && link.label != link.url -> link.label
            link.isDownload && !fileName.isNullOrBlank() -> lang.t("Download $fileName", "Lataa $fileName")
            link.isDownload -> lang.t("Download file", "Lataa tiedosto")
            else -> lang.t("Open link", "Avaa linkki")
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (link.isDownload) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
            )
            .border(
                width = 1.dp,
                color = if (link.isDownload) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onOpen)
            .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 7.dp)
            .testTag("message_link_card_$index"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (link.isDownload) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surface
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (link.isDownload) Icons.Filled.Download else Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = null,
                tint = if (link.isDownload) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = link.url,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(
            onClick = {
                clipboard.setText(AnnotatedString(link.url))
                copied = true
            },
            modifier = Modifier
                .size(40.dp)
                .testTag("message_link_copy_$index"),
        ) {
            Icon(
                imageVector = if (copied) Icons.Filled.Check else Icons.Outlined.ContentCopy,
                contentDescription = lang.t("Copy URL", "Kopioi linkki"),
                tint = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

private fun openExternalUrl(ctx: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
    }
}

private fun parseBlocks(raw: String): List<MdBlock> {
    val lines = raw.replace("\r\n", "\n").split("\n")
    val out = mutableListOf<MdBlock>()
    val para = mutableListOf<String>()

    fun flushParagraph() {
        if (para.isNotEmpty()) {
            out += MdBlock.Paragraph(para.joinToString("\n"))
            para.clear()
        }
    }

    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        if (trimmed.startsWith("```")) {
            flushParagraph()
            val lang = trimmed.removePrefix("```").trim()
            val codeLines = mutableListOf<String>()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                codeLines += lines[i]
                i++
            }
            out += MdBlock.Code(lang, codeLines.joinToString("\n"))
            i++
            continue
        }

        if (trimmed.isEmpty()) {
            flushParagraph()
            i++
            continue
        }

        val headingMatch = Regex("^(#{1,3})\\s+(.+)$").matchEntire(trimmed)
        if (headingMatch != null) {
            flushParagraph()
            out += MdBlock.Heading(headingMatch.groupValues[1].length, headingMatch.groupValues[2])
            i++
            continue
        }

        val bulletMatch = Regex("^[-*+]\\s+(.+)$").matchEntire(trimmed)
        if (bulletMatch != null) {
            flushParagraph()
            out += MdBlock.Bullet(bulletMatch.groupValues[1])
            i++
            continue
        }

        val numMatch = Regex("^(\\d+)\\.\\s+(.+)$").matchEntire(trimmed)
        if (numMatch != null) {
            flushParagraph()
            out += MdBlock.Numbered(numMatch.groupValues[1], numMatch.groupValues[2])
            i++
            continue
        }

        para += line
        i++
    }
    flushParagraph()
    return out
}

private fun formatInline(
    text: String,
    accent: Color,
    codeBg: Color,
    baseUrl: String?,
    onOpenUrl: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = accent,
            textDecoration = TextDecoration.Underline,
            fontWeight = FontWeight.Medium,
        ),
    )
    var cursor = 0
    for (match in INLINE_TOKEN_REGEX.findAll(text)) {
        if (match.range.first > cursor) {
            append(text.substring(cursor, match.range.first))
        }
        val token = match.value
        when {
            token.startsWith("[") && token.contains("](") && token.endsWith(")") -> {
                val sep = token.indexOf("](")
                val label = token.substring(1, sep)
                val rawUrl = token.substring(sep + 2, token.length - 1).trim()
                val resolved = resolveUrl(rawUrl, baseUrl)
                if (resolved != null) {
                    withLink(
                        LinkAnnotation.Url(
                            url = resolved,
                            styles = linkStyles,
                            linkInteractionListener = { onOpenUrl(resolved) },
                        )
                    ) {
                        append(label)
                    }
                } else {
                    append(token)
                }
            }

            token.startsWith("`") && token.endsWith("`") -> {
                val inner = token.drop(1).dropLast(1)
                val trimmedInner = inner.trim()
                val resolved = if (trimmedInner.startsWith("http://", true) || trimmedInner.startsWith("https://", true)) {
                    cleanRawUrl(trimmedInner)
                } else null
                if (resolved != null) {
                    withLink(
                        LinkAnnotation.Url(
                            url = resolved,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    background = codeBg,
                                    color = accent,
                                    fontSize = 13.5.sp,
                                    textDecoration = TextDecoration.Underline,
                                )
                            ),
                            linkInteractionListener = { onOpenUrl(resolved) },
                        )
                    ) {
                        append(" $resolved ")
                    }
                } else {
                    withStyle(
                        SpanStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            background = codeBg,
                            color = accent,
                            fontSize = 13.5.sp,
                        )
                    ) {
                        append(" $inner ")
                    }
                }
            }

            token.startsWith("**") && token.endsWith("**") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(token.drop(2).dropLast(2))
                }
            }

            token.startsWith("*") && token.endsWith("*") -> {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(token.drop(1).dropLast(1))
                }
            }

            token.startsWith("http://", ignoreCase = true) || token.startsWith("https://", ignoreCase = true) -> {
                val cleanUrl = cleanRawUrl(token)
                val trailing = token.removePrefix(cleanUrl)
                withLink(
                    LinkAnnotation.Url(
                        url = cleanUrl,
                        styles = linkStyles,
                        linkInteractionListener = { onOpenUrl(cleanUrl) },
                    )
                ) {
                    append(cleanUrl)
                }
                if (trailing.isNotEmpty()) append(trailing)
            }

            else -> append(token)
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
}

private fun extractDetectedLinks(blocks: List<MdBlock>, baseUrl: String?): List<DetectedLink> {
    val seen = LinkedHashSet<String>()
    val out = mutableListOf<DetectedLink>()

    fun addLink(rawUrl: String, label: String?) {
        val resolved = resolveUrl(rawUrl, baseUrl) ?: return
        if (!seen.add(resolved)) return
        out += DetectedLink(
            url = resolved,
            label = label?.trim()?.takeIf { it.isNotBlank() },
            isDownload = isLikelyDownloadUrl(resolved, label),
        )
    }

    for (block in blocks) {
        val text = when (block) {
            is MdBlock.Heading -> block.text
            is MdBlock.Bullet -> block.text
            is MdBlock.Numbered -> block.text
            is MdBlock.Paragraph -> block.text
            is MdBlock.Code -> {
                // Also detect single-line download URLs pasted inside short plain/code fences
                if (block.content.lines().size <= 3) block.content else ""
            }
        }
        if (text.isBlank()) continue
        for (match in INLINE_TOKEN_REGEX.findAll(text)) {
            val token = match.value
            when {
                token.startsWith("[") && token.contains("](") && token.endsWith(")") -> {
                    val sep = token.indexOf("](")
                    val label = token.substring(1, sep)
                    val url = token.substring(sep + 2, token.length - 1).trim()
                    addLink(url, label)
                }
                token.startsWith("`") && token.endsWith("`") -> {
                    val inner = token.drop(1).dropLast(1).trim()
                    if (inner.startsWith("http://", true) || inner.startsWith("https://", true)) {
                        addLink(cleanRawUrl(inner), null)
                    }
                }
                token.startsWith("http://", true) || token.startsWith("https://", true) -> {
                    addLink(cleanRawUrl(token), null)
                }
            }
        }
    }
    // Show action cards for downloadable links or LAN/IP links (and up to 3 links total so bubbles stay clean)
    return out.filter { it.isDownload || isLanOrIpUrl(it.url) }.take(3)
}

private fun cleanRawUrl(raw: String): String {
    var s = raw.trim()
    while (s.isNotEmpty() && s.last() in setOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '\'', '"')) {
        if (s.last() == ')' && s.count { it == '(' } >= s.count { it == ')' }) break
        s = s.dropLast(1)
    }
    return s
}

private fun resolveUrl(rawUrl: String, baseUrl: String?): String? {
    val clean = cleanRawUrl(rawUrl)
    return when {
        clean.startsWith("http://", true) || clean.startsWith("https://", true) -> clean
        clean.startsWith("/") && !baseUrl.isNullOrBlank() -> baseUrl.trimEnd('/') + clean
        else -> null
    }
}

private fun extractFileNameFromUrl(url: String): String? {
    val path = url.substringBefore('#').substringBefore('?')
    val seg = path.substringAfterLast('/', "").trim()
    return seg.takeIf { it.contains('.') && it.length in 3..80 }
}

private fun isLikelyDownloadUrl(url: String, label: String?): Boolean {
    val lower = url.lowercase()
    val path = lower.substringBefore('#').substringBefore('?')
    val ext = path.substringAfterLast('.', "")
    if (ext in DOWNLOAD_EXTS) return true
    if (path.contains("/download") || path.contains("/dl/") || path.contains("/files/") || path.contains("/apk")) {
        return true
    }
    val lbl = label.orEmpty().lowercase()
    return lbl.contains("download") || lbl.contains("lataa") || lbl.contains(".apk") || lbl.contains("apk")
}

private fun isLanOrIpUrl(url: String): Boolean {
    val host = url.substringAfter("://", "").substringBefore('/').substringBefore(':')
    return Regex("^\\d{1,3}(?:\\.\\d{1,3}){3}$").matches(host) ||
        host.endsWith(".local", ignoreCase = true) ||
        host.endsWith(".ts.net", ignoreCase = true)
}
