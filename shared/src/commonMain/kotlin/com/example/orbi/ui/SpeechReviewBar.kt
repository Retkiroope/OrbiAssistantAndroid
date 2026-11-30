package com.example.orbi.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.orbi.ActiveTimer
import com.example.orbi.LiveStep
import com.example.orbi.OrbState
import com.example.orbi.QueuedPrompt
import com.example.orbi.core.Lang
import com.example.orbi.core.WordToken
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens
import kotlinx.coroutines.delay

/**
 * Interactive Tap-a-Word speech review bar:
 * - Blue-underlined words = uncertain speech alternatives (tap for 1-tap swap + auto-learn)
 * - Green-underlined words = auto-fixed by SpeechLearner (tap to undo & forget rule)
 * - Optional hands-free "Say 'Send' or 'Cancel'" indicator when confirmation listening is active
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TapWordReviewBox(
    tokens: List<WordToken>,
    fallbackText: String,
    confirmListening: Boolean,
    lang: Lang,
    onReplaceWord: (Int, String) -> Unit,
    onUndoLearnedWord: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ext = OrbiThemeTokens.extended
    val uncertainBlue = ext.speaking
    val autoFixedGreen = MaterialTheme.colorScheme.primary
    var activeMenuIndex by remember { mutableStateOf<Int?>(null) }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f))
            .border(
                width = 1.dp,
                color = if (confirmListening) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("tap_word_review_box"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (tokens.isEmpty()) {
            Text(
                text = fallbackText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                tokens.forEach { token ->
                    val interactive = token.isUncertain || token.isAutoFixed
                    val underlineColor: Color? = when {
                        token.isAutoFixed -> autoFixedGreen
                        token.isUncertain -> uncertainBlue
                        else -> null
                    }
                    Box {
                        Text(
                            text = token.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = when {
                                token.isAutoFixed -> autoFixedGreen
                                token.isUncertain -> uncertainBlue
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .then(
                                    if (interactive) {
                                        Modifier
                                            .background(underlineColor!!.copy(alpha = 0.12f))
                                            .clickable { activeMenuIndex = token.index }
                                            .drawBehind {
                                                val y = size.height - 1.dp.toPx()
                                                drawLine(
                                                    color = underlineColor,
                                                    start = Offset(2.dp.toPx(), y),
                                                    end = Offset(size.width - 2.dp.toPx(), y),
                                                    strokeWidth = 2.dp.toPx(),
                                                )
                                            }
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                            .testTag("speech_word_${token.index}")
                                    } else {
                                        Modifier.padding(vertical = 1.dp)
                                    }
                                ),
                        )

                        DropdownMenu(
                            expanded = activeMenuIndex == token.index && interactive,
                            onDismissRequest = { activeMenuIndex = null },
                        ) {
                            if (token.isAutoFixed && token.learnedFrom != null) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = lang.t(
                                                "Undo to \"${token.learnedFrom}\" & forget rule",
                                                "Palauta \"${token.learnedFrom}\" & unohda sääntö",
                                            ),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.Undo,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    },
                                    onClick = {
                                        activeMenuIndex = null
                                        onUndoLearnedWord(token.index)
                                    },
                                )
                            }
                            token.alternatives.forEach { alt ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = alt,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    },
                                    onClick = {
                                        activeMenuIndex = null
                                        onReplaceWord(token.index, alt)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Helper hint / Hands-free voice confirm pill
        val hasUncertain = tokens.any { it.isUncertain }
        val hasAutoFixed = tokens.any { it.isAutoFixed }
        if (confirmListening || hasUncertain || hasAutoFixed) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (confirmListening) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Mic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = lang.t("Say \"Send\" or \"Cancel\"", "Sano \"Lähetä\" tai \"Peru\""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (hasUncertain || hasAutoFixed) {
                    Text(
                        text = buildString {
                            if (hasUncertain) append(lang.t("Tap blue to swap", "Napauta sinistä"))
                            if (hasUncertain && hasAutoFixed) append(" · ")
                            if (hasAutoFixed) append(lang.t("Tap green to undo", "Napauta vihreää peruaksesi"))
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Compact floating countdown timer & delayed-action chips.
 */
@Composable
fun FloatingTimersRow(
    timers: List<ActiveTimer>,
    onCancelTimer: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = timers.isNotEmpty(),
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("floating_timers_row"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            timers.forEach { timer ->
                val accent = if (timer.isDelayedAction) OrbiThemeTokens.extended.thinking else MaterialTheme.colorScheme.primary
                val mm = timer.remainingSeconds / 60
                val ss = timer.remainingSeconds % 60
                val clockStr = if (mm >= 60) {
                    "%d:%02d:%02d".format(mm / 60, mm % 60, ss)
                } else {
                    "%02d:%02d".format(mm, ss)
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(100))
                        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                        .testTag("floating_timer_chip_${timer.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (timer.isDelayedAction) Icons.Filled.Schedule else Icons.Filled.Timer,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = clockStr,
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = accent,
                    )
                    Text(
                        text = timer.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(
                        onClick = { onCancelTimer(timer.id) },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Cancel timer",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Expandable Live Steps pill showing active tool/model progress, live step trail, and elapsed time.
 * Defaults to expanded while thinking so users immediately see real-time progress steps.
 */
@Composable
fun LiveStepsPill(
    orb: OrbState,
    status: String,
    steps: List<LiveStep>,
    modifier: Modifier = Modifier,
    streamingThinking: String = "",
    onOpenStepsPanel: (() -> Unit)? = null,
) {
    val ext = OrbiThemeTokens.extended
    var expanded by remember { mutableStateOf(true) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(status.isNotBlank()) {
        if (status.isBlank()) {
            expanded = true
            return@LaunchedEffect
        }
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(500L)
        }
    }

    AnimatedVisibility(
        visible = status.isNotBlank(),
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        val statusColor = when (orb) {
            OrbState.THINKING -> ext.thinking
            OrbState.SPEAKING -> ext.speaking
            else -> MaterialTheme.colorScheme.primary
        }
        val firstStart = steps.firstOrNull()?.startedAtMs ?: nowMs
        val elapsedSec = ((nowMs - firstStart) / 1000L).coerceAtLeast(0L)
        val hasDetails = steps.size > 1 || streamingThinking.isNotBlank()

        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(100))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(100))
                    .clickable(enabled = hasDetails) { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("live_steps_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (orb == OrbState.THINKING && elapsedSec > 0) {
                    Text(
                        text = "${elapsedSec}s",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = statusColor.copy(alpha = 0.78f),
                    )
                }
                if (hasDetails) {
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
                if (onOpenStepsPanel != null) {
                    Text(
                        text = "↗",
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onOpenStepsPanel)
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                            .testTag("open_steps_side_panel_button"),
                    )
                }
            }

            AnimatedVisibility(visible = expanded && hasDetails) {
                val visibleSteps = if (steps.size > 6) steps.takeLast(6) else steps
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("live_steps_trail"),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    visibleSteps.forEachIndexed { idx, step ->
                        val isCurrent = idx == visibleSteps.lastIndex && orb == OrbState.THINKING
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            if (isCurrent) {
                                Box(
                                    Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(statusColor)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                            Text(
                                text = step.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isCurrent) statusColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (streamingThinking.isNotBlank()) {
                        val thinkScrollState = rememberScrollState()
                        LaunchedEffect(streamingThinking.length, thinkScrollState.maxValue) {
                            if (thinkScrollState.maxValue > 0) {
                                thinkScrollState.scrollTo(thinkScrollState.maxValue)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .heightIn(max = 150.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .verticalScroll(thinkScrollState)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("live_streaming_thinking_box"),
                        ) {
                            FormattedThinkingBody(
                                thinking = streamingThinking,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Collapsible Thinking / Reasoning block displayed inside assistant message bubbles when present.
 */
@Composable
fun CollapsibleThinkingBlock(
    thinking: String,
    steps: List<String>,
    lang: Lang,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val ext = OrbiThemeTokens.extended

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 10.dp, vertical = 7.dp)
                .testTag("collapsible_thinking_toggle"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Psychology,
                contentDescription = null,
                tint = ext.thinking,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = buildString {
                    if (thinking.isNotBlank()) append(lang.t("Thought process", "Ajattelu"))
                    if (thinking.isNotBlank() && steps.isNotEmpty()) append(" · ")
                    if (steps.isNotEmpty()) append(lang.t("${steps.size} steps", "${steps.size} vaihetta"))
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = lang.t("Toggle details", "Näytä/piilota"),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (steps.isNotEmpty()) {
                    steps.forEachIndexed { i, step ->
                        Text(
                            text = "${i + 1}. $step",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (thinking.isNotBlank()) {
                    FormattedThinkingBody(
                        thinking = thinking,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("collapsible_thinking_body"),
                    )
                }
            }
        }
    }
}

private val THINKING_NUMBERED_STEP_REGEX = Regex("""^\s*(\d+[.)])\s+(.*)$""")
private val THINKING_BULLET_STEP_REGEX = Regex("""^\s*([-*•])\s+(.*)$""")

private fun cleanThinkingLineText(raw: String): String =
    raw.trim()
        .removePrefix("### ")
        .removePrefix("## ")
        .removePrefix("# ")
        .replace("**", "")

/**
 * Multi-line formatted thinking body that preserves newlines and renders numbered (1., 2.)
 * and bulleted (-, *, •) reasoning steps cleanly.
 */
@Composable
fun FormattedThinkingBody(
    thinking: String,
    modifier: Modifier = Modifier,
) {
    val ext = OrbiThemeTokens.extended
    val lines = remember(thinking) {
        thinking
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lines()
            .map { it.trimEnd() }
            .filter { it.isNotBlank() }
    }
    if (lines.isEmpty()) return

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        lines.forEach { line ->
            val numMatch = THINKING_NUMBERED_STEP_REGEX.matchEntire(line)
            val bulletMatch = if (numMatch == null) THINKING_BULLET_STEP_REGEX.matchEntire(line) else null
            when {
                numMatch != null -> {
                    val prefix = numMatch.groupValues[1]
                    val body = cleanThinkingLineText(numMatch.groupValues[2])
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = prefix,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = ext.thinking,
                        )
                        Text(
                            text = body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                bulletMatch != null -> {
                    val body = cleanThinkingLineText(bulletMatch.groupValues[2])
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.thinking,
                        )
                        Text(
                            text = body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                else -> {
                    Text(
                        text = cleanThinkingLineText(line),
                        style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * Queued follow-up prompts bar shown above the composer while Orbi is busy.
 */
@Composable
fun QueuedPromptsBar(
    queued: List<QueuedPrompt>,
    lang: Lang,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = queued.isNotEmpty(),
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp)
                .testTag("queued_prompts_bar"),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = lang.t("QUEUED (${queued.size})", "JONOSSA (${queued.size})"),
                style = MaterialTheme.typography.labelSmall,
                color = OrbiThemeTokens.extended.thinking,
                modifier = Modifier.padding(start = 4.dp),
            )
            queued.forEach { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, OrbiThemeTokens.extended.thinking.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = item.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(4.dp))
                    IconButton(
                        onClick = { onRemove(item.id) },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = lang.t("Remove from queue", "Poista jonosta"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
    }
}
