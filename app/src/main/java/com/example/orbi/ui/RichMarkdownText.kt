package com.example.orbi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.orbi.core.Lang
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens

private sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Bullet(val text: String) : MdBlock
    data class Numbered(val number: String, val text: String) : MdBlock
    data class Code(val header: String, val content: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
}

@Composable
fun RichMarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    lang: Lang = Lang.EN,
) {
    val blocks = remember(markdown) { parseBlocks(markdown) }
    val primary = MaterialTheme.colorScheme.primary
    val codeBg = OrbiThemeTokens.extended.codeBackground
    val inlineCodeBg = MaterialTheme.colorScheme.surfaceVariant
    val borderSubtle = MaterialTheme.colorScheme.outlineVariant
    val clipboard = LocalClipboardManager.current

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
                            text = formatInline(block.text, primary, inlineCodeBg),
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
                                text = formatInline(block.text, primary, inlineCodeBg),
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
                                text = formatInline(block.text, primary, inlineCodeBg),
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
                            text = formatInline(block.text, primary, inlineCodeBg),
                            style = MaterialTheme.typography.bodyLarge,
                            color = textColor,
                        )
                    }
                }
            }
        }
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
): AnnotatedString = buildAnnotatedString {
    val tokenRegex = Regex("(`[^`]+`|\\*\\*[^*]+\\*\\*|\\*[^*]+\\*)")
    var cursor = 0
    for (match in tokenRegex.findAll(text)) {
        if (match.range.first > cursor) {
            append(text.substring(cursor, match.range.first))
        }
        val token = match.value
        when {
            token.startsWith("`") && token.endsWith("`") -> {
                withStyle(
                    SpanStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        background = codeBg,
                        color = accent,
                        fontSize = 13.5.sp,
                    )
                ) {
                    append(" ${token.drop(1).dropLast(1)} ")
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

            else -> append(token)
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
}
