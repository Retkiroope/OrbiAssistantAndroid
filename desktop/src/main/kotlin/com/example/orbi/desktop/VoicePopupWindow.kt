package com.example.orbi.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.example.orbi.OrbState
import com.example.orbi.OrbiUiState
import com.example.orbi.ui.DesktopModelDropdownMenu
import com.example.orbi.ui.OrbiCoreCanvas
import com.example.orbi.ui.RichMarkdownText
import com.example.orbi.ui.TapWordReviewBox
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiTheme
import com.example.ui.theme.OrbiThemeTokens
import java.awt.GraphicsEnvironment

/**
 * Secondary frameless, always-on-top, focus-safe (`focusable = false` / `WS_EX_NOACTIVATE` until clicked)
 * floating mini window matching Orbi Windows' compact popup:
 * - Auto-grows upward anchored to the bottom of the screen so the composer never jumps.
 * - Shows active timers, latest user prompt, live steps, rich assistant answer (Speak + Copy),
 *   speech word-fix review, Save chat / Open main window / Close (×), and a full mini composer.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoicePopupWindow(
    state: OrbiUiState,
    controller: DesktopOrbiController,
    icon: Painter?,
    startFocusable: Boolean = false,
    onOpenAndSaveMain: () -> Unit,
    onDismissPopup: () -> Unit,
) {
    var focusable by remember(startFocusable) { mutableStateOf(startFocusable) }
    var copiedAnswer by remember { mutableStateOf(false) }

    val latestUser = state.turns.lastOrNull { it.role == "user" }
    val latestAnswer = when {
        state.streamingText.isNotBlank() -> state.streamingText
        state.currentAssistAnswer?.isNotBlank() == true -> state.currentAssistAnswer
        else -> state.turns.lastOrNull { it.role == "assistant" }?.text
    }
    val hasContent = state.activeTimers.isNotEmpty() ||
        state.liveSteps.isNotEmpty() ||
        !latestAnswer.isNullOrBlank() ||
        (state.draftFromSpeech && state.draft.isNotBlank())

    val targetHeightDp = when {
        !latestAnswer.isNullOrBlank() && latestAnswer.length > 220 -> 410
        hasContent -> 320
        else -> 168
    }

    val screenBounds = remember {
        runCatching {
            GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        }.getOrNull()
    }

    val initialPosition = remember {
        if (screenBounds != null) {
            val x = screenBounds.x + (screenBounds.width - 472) / 2
            val y = screenBounds.y + screenBounds.height - targetHeightDp - 24
            WindowPosition(x.dp, y.dp)
        } else {
            WindowPosition(Alignment.BottomCenter)
        }
    }

    val popupWindowState = rememberWindowState(
        size = DpSize(472.dp, targetHeightDp.dp),
        position = initialPosition,
    )

    // Auto-grow / shrink anchored to the bottom edge so the input box stays put
    LaunchedEffect(targetHeightDp) {
        val oldH = popupWindowState.size.height.value.toInt()
        if (oldH != targetHeightDp) {
            val curPos = popupWindowState.position
            popupWindowState.size = DpSize(popupWindowState.size.width, targetHeightDp.dp)
            if (curPos is WindowPosition.Absolute) {
                val bottomY = curPos.y.value + oldH
                popupWindowState.position = WindowPosition((curPos.x.value).dp, (bottomY - targetHeightDp).coerceAtLeast(24f).dp)
            }
        }
    }

    val borderBgr = when (state.orb) {
        OrbState.THINKING -> 0x0020B0FF // #FFB020 in BGR
        OrbState.SPEAKING -> 0x00F8BD38 // #38BDF8 in BGR
        else -> 0x0000FFB8              // #B8FF00 in BGR
    }

    Window(
        onCloseRequest = onDismissPopup,
        state = popupWindowState,
        title = "Orbi Popup",
        icon = icon,
        undecorated = true,
        transparent = false,
        resizable = false,
        alwaysOnTop = true,
        focusable = focusable,
    ) {
        LaunchedEffect(window, focusable, borderBgr) {
            window.background = java.awt.Color(0x0E, 0x11, 0x17)
            Win32Interop.styleFramelessPopup(window, focusable = focusable, borderBgrColorRef = borderBgr)
        }

        OrbiTheme {
            @Suppress("DEPRECATION")
            val clipboard = LocalClipboardManager.current
            val ext = OrbiThemeTokens.extended
            val lang = state.lang
            val listening = state.orb == OrbState.LISTENING
            val busy = state.orb == OrbState.THINKING || state.orb == OrbState.SPEAKING
            val borderColor by animateColorAsState(
                targetValue = when (state.orb) {
                    OrbState.THINKING -> ext.thinking
                    OrbState.SPEAKING -> ext.speaking
                    else -> MaterialTheme.colorScheme.primary
                },
                animationSpec = tween(220),
                label = "popup_border",
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xF70A0B0E))
                    .border(1.5.dp, borderColor.copy(alpha = 0.85f), RoundedCornerShape(20.dp))
                    .clickable { focusable = true }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 1. Draggable Header Bar: Orb + Live Status + Save / Open + Close (×)
                WindowDraggableArea {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OrbiCoreCanvas(
                            state = state.orb,
                            size = 24.dp,
                            rmsLevel = state.rmsLevel,
                        )
                        Text(
                            text = when {
                                listening -> lang.t("Listening…", "Kuunnellaan…")
                                state.orb == OrbState.THINKING -> state.status.ifBlank { lang.t("Thinking…", "Mietitään…") }
                                state.orb == OrbState.SPEAKING -> lang.t("Speaking…", "Puhutaan…")
                                state.draftFromSpeech && state.draft.isNotBlank() -> lang.t("Review speech", "Tarkista puhe")
                                else -> "ORBI"
                            },
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = borderColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )

                        if (state.desktop.ephemeralHasTurns && !state.desktop.ephemeralPopupSaved) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0xFF1D2808))
                                    .border(1.dp, Color(0x73B8FF00), RoundedCornerShape(999.dp))
                                    .clickable { controller.desktopSavePopupChat() }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    text = lang.t("Save chat", "Tallenna"),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else if (state.desktop.ephemeralPopupSaved) {
                            Text(
                                text = lang.t("Saved ✓", "Tallennettu ✓"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }

                        // Open full main window
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(Color(0xFF191C24))
                                .border(1.dp, Color(0xFF2B3140), RoundedCornerShape(9.dp))
                                .clickable { onOpenAndSaveMain() }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = lang.t("Open", "Avaa"),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp),
                            )
                        }

                        IconButton(
                            onClick = onDismissPopup,
                            modifier = Modifier.size(26.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = lang.t("Close popup", "Sulje popup"),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }

                // 2. Scrollable Middle Feed (Timers, Prompt, Steps, Answer, Speech Review)
                if (hasContent) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (state.activeTimers.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                for (t in state.activeTimers) {
                                    val mins = t.remainingSeconds / 60
                                    val secs = t.remainingSeconds % 60
                                    val mmss = "%02d:%02d".format(mins, secs)
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(Color(0xFF1D2808))
                                            .border(1.dp, Color(0x73B8FF00), RoundedCornerShape(999.dp))
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = "⏱ ${if (t.label.isNotBlank()) "${t.label} " else ""}$mmss",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }

                        if (latestUser != null && state.desktop.ephemeralHasTurns) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.End)
                                    .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 4.dp))
                                    .background(Color(0xFF1D2808))
                                    .border(1.dp, Color(0x66B8FF00), RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 4.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = latestUser.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        if (state.liveSteps.isNotEmpty() && state.orb == OrbState.THINKING) {
                            Text(
                                text = "● ${state.liveSteps.last().label}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = ext.thinking,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (!latestAnswer.isNullOrBlank()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF12141A))
                                    .border(1.dp, Color(0xFF1E222D), RoundedCornerShape(14.dp))
                                    .padding(horizontal = 11.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                RichMarkdownText(
                                    markdown = latestAnswer,
                                    textColor = MaterialTheme.colorScheme.onSurface,
                                    lang = lang,
                                )
                                HorizontalDivider(color = Color(0xFF1E222D))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = state.desktop.activeModelLabel.ifBlank { "Orbi" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Row(
                                            modifier = Modifier.clickable { controller.speakTurn(latestAnswer) },
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = ext.speaking, modifier = Modifier.size(13.dp))
                                            Text(lang.t("Speak", "Puhu"), style = MaterialTheme.typography.labelSmall, color = ext.speaking)
                                        }
                                        Row(
                                            modifier = Modifier.clickable {
                                                clipboard.setText(AnnotatedString(latestAnswer))
                                                copiedAnswer = true
                                            },
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (copiedAnswer) Icons.Filled.Check else Icons.Filled.ContentCopy,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(13.dp),
                                            )
                                            Text(
                                                text = if (copiedAnswer) lang.t("Copied", "Kopioitu") else lang.t("Copy", "Kopioi"),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (state.draftFromSpeech && state.draft.isNotBlank() && !listening) {
                            TapWordReviewBox(
                                tokens = state.draftTokens,
                                fallbackText = state.draft,
                                confirmListening = false,
                                lang = lang,
                                onReplaceWord = controller::replaceDraftWord,
                                onUndoLearnedWord = controller::undoAutoFixedWord,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }

                // 3. Bottom Unified Mini Composer Card (Type or Hold Talk Key / Click Mic)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF12141A))
                        .border(1.dp, Color(0xFF2B3140), RoundedCornerShape(16.dp))
                        .clickable { focusable = true }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BasicTextField(
                        value = state.draft,
                        onValueChange = {
                            focusable = true
                            controller.updateDraft(it)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { if (it.isFocused) focusable = true }
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown &&
                                    (ev.key == Key.Enter || ev.key == Key.NumPadEnter) &&
                                    !ev.isShiftPressed
                                ) {
                                    if (state.draft.isNotBlank()) controller.sendDraft()
                                    true
                                } else false
                            },
                        maxLines = 3,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        decorationBox = { inner ->
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (state.draft.isEmpty()) {
                                    Text(
                                        text = if (busy) {
                                            lang.t("Queue next message…", "Jonota seuraava…")
                                        } else {
                                            lang.t(
                                                "Message Orbi or hold ${state.desktop.talkKey}…",
                                                "Viesti Orbille tai pidä ${state.desktop.talkKey}…",
                                            )
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color(0xFF646C7C),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                inner()
                            }
                        },
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        var showPopupModelMenu by remember { mutableStateOf(false) }
                        Box {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0xFF1D2230))
                                    .border(1.dp, Color(0xFF3E475B), RoundedCornerShape(999.dp))
                                    .clickable {
                                        focusable = true
                                        if (state.desktop.modes.isNotEmpty()) {
                                            showPopupModelMenu = true
                                        }
                                    }
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Box(Modifier.size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                                Text(
                                    text = state.desktop.activeModelLabel
                                        .replace(" (Antigravity)", "")
                                        .replace(" (Claude Code)", "")
                                        .trim()
                                        .ifBlank { "Orbi" },
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Icon(
                                    imageVector = Icons.Filled.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                            if (state.desktop.modes.isNotEmpty()) {
                                DesktopModelDropdownMenu(
                                    expanded = showPopupModelMenu,
                                    state = state,
                                    onSelectMode = { mode ->
                                        controller.desktopSelectHostMode(mode)
                                        showPopupModelMenu = false
                                    },
                                    onSelectModel = { mode, mod ->
                                        controller.desktopSelectHostModel(mode, mod)
                                        showPopupModelMenu = false
                                    },
                                    onDismiss = { showPopupModelMenu = false },
                                )
                            }
                        }

                        Spacer(Modifier.weight(1f))

                        // Mic button
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(if (listening) MaterialTheme.colorScheme.primary else Color(0xFF191C24))
                                .border(1.dp, if (listening) MaterialTheme.colorScheme.primary else Color(0xFF2B3140), CircleShape)
                                .clickable {
                                    if (listening) controller.talkEnd() else controller.talkStart()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Mic,
                                contentDescription = lang.t("Talk", "Puhu"),
                                tint = if (listening) Color(0xFF0A0B0E) else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(15.dp),
                            )
                        }

                        // Send or Stop button
                        val canSend = state.draft.isNotBlank()
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        busy && !canSend -> Color(0xFF2C1218)
                                        canSend -> MaterialTheme.colorScheme.primary
                                        else -> Color(0xFF191C24)
                                    }
                                )
                                .border(
                                    1.dp,
                                    when {
                                        busy && !canSend -> MaterialTheme.colorScheme.error
                                        canSend -> MaterialTheme.colorScheme.primary
                                        else -> Color(0xFF2B3140)
                                    },
                                    CircleShape,
                                )
                                .clickable(enabled = busy || canSend) {
                                    if (busy && !canSend) controller.stop() else controller.sendDraft()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (busy && !canSend) Icons.Filled.Stop else Icons.AutoMirrored.Filled.Send,
                                contentDescription = if (busy && !canSend) lang.t("Stop", "Pysäytä") else lang.t("Send", "Lähetä"),
                                tint = when {
                                    busy && !canSend -> MaterialTheme.colorScheme.error
                                    canSend -> Color(0xFF0A0B0E)
                                    else -> Color(0xFF646C7C)
                                },
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
