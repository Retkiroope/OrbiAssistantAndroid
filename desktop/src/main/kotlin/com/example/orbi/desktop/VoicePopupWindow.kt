package com.example.orbi.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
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
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.example.orbi.OrbState
import com.example.orbi.OrbiUiState
import com.example.orbi.ui.OrbiCoreCanvas
import com.example.orbi.ui.TapWordReviewBox
import com.example.ui.theme.OrbiTheme
import com.example.ui.theme.OrbiThemeTokens
import java.awt.GraphicsEnvironment

/**
 * Secondary frameless, always-on-top, focus-safe (`focusable = false` until clicked)
 * floating voice popup (460 × 160 dp near bottom-center of the screen).
 */
@Composable
fun VoicePopupWindow(
    state: OrbiUiState,
    controller: DesktopOrbiController,
    icon: Painter?,
    onOpenAndSaveMain: () -> Unit,
    onDismissPopup: () -> Unit,
) {
    var focusable by remember { mutableStateOf(false) }

    val initialPosition = remember {
        runCatching {
            val bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
            val x = bounds.x + (bounds.width - 460) / 2
            val y = bounds.y + bounds.height - 196
            WindowPosition(x.dp, y.dp)
        }.getOrElse { WindowPosition(Alignment.BottomCenter) }
    }

    val popupWindowState = rememberWindowState(
        size = DpSize(460.dp, 160.dp),
        position = initialPosition,
    )

    val borderBgr = when (state.orb) {
        OrbState.THINKING -> 0x0020B0FF // #FFB020 in BGR
        OrbState.SPEAKING -> 0x00F8BD38 // #38BDF8 in BGR
        else -> 0x0000FFB8              // #B8FF00 in BGR
    }

    Window(
        onCloseRequest = onDismissPopup,
        state = popupWindowState,
        title = "Orbi Voice",
        icon = icon,
        undecorated = true,
        transparent = true,
        resizable = false,
        alwaysOnTop = true,
        focusable = focusable,
    ) {
        LaunchedEffect(window, focusable, borderBgr) {
            Win32Interop.styleFramelessPopup(window, focusable = focusable, borderBgrColorRef = borderBgr)
        }

        OrbiTheme {
            val ext = OrbiThemeTokens.extended
            val lang = state.lang
            val borderColor by animateColorAsState(
                targetValue = when (state.orb) {
                    OrbState.THINKING -> ext.thinking
                    OrbState.SPEAKING -> ext.speaking
                    else -> MaterialTheme.colorScheme.primary
                },
                animationSpec = tween(220),
                label = "popup_border",
            )

            WindowDraggableArea {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(22.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.97f))
                        .border(1.5.dp, borderColor.copy(alpha = 0.85f), RoundedCornerShape(22.dp))
                        .clickable { focusable = true }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    // Header row: Orb + status + Open-to-Save + Close (discard)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OrbiCoreCanvas(
                            state = state.orb,
                            size = 28.dp,
                            rmsLevel = state.rmsLevel,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                state.orb == OrbState.LISTENING -> lang.t("Listening…", "Kuunnellaan…")
                                state.orb == OrbState.THINKING -> state.status.ifBlank { lang.t("Thinking…", "Mietitään…") }
                                state.orb == OrbState.SPEAKING -> lang.t("Speaking…", "Puhutaan…")
                                state.draft.isNotBlank() -> lang.t("Review speech", "Tarkista puhe")
                                else -> "ORBI"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = borderColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )

                        // Open main window (saves ephemeral popup chat!)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .clickable { onOpenAndSaveMain() }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = lang.t("Open & Save", "Avaa & tallenna"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp),
                            )
                        }

                        Spacer(Modifier.width(4.dp))

                        IconButton(
                            onClick = onDismissPopup,
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = lang.t("Close & discard", "Sulje"),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    // Body row: Draft review / live steps / answer + Mic/Send/Stop
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (state.draft.isNotBlank() && state.orb == OrbState.READY) {
                            TapWordReviewBox(
                                tokens = state.draftTokens,
                                fallbackText = state.draft,
                                confirmListening = false,
                                lang = lang,
                                onReplaceWord = controller::replaceDraftWord,
                                onUndoLearnedWord = controller::undoAutoFixedWord,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = controller::sendDraft,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = lang.t("Send", "Lähetä"),
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            val body = when {
                                state.streamingText.isNotBlank() -> state.streamingText
                                !state.currentAssistAnswer.isNullOrBlank() -> state.currentAssistAnswer.orEmpty()
                                state.status.isNotBlank() -> state.status
                                else -> lang.t(
                                    "Hold ${state.desktop.talkKey} or tap mic to speak.",
                                    "Pidä ${state.desktop.talkKey} pohjassa tai napauta mikrofonia.",
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                Text(
                                    text = body,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            val listening = state.orb == OrbState.LISTENING
                            val busy = state.orb == OrbState.THINKING || state.orb == OrbState.SPEAKING
                            IconButton(
                                onClick = {
                                    when {
                                        listening -> controller.talkEnd()
                                        busy -> controller.stop()
                                        else -> controller.talkStart()
                                    }
                                },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(if (listening || busy) borderColor else MaterialTheme.colorScheme.primaryContainer),
                            ) {
                                Icon(
                                    imageVector = if (busy) Icons.Filled.Stop else Icons.Filled.Mic,
                                    contentDescription = when {
                                        listening -> "Finish speaking"
                                        busy -> "Stop"
                                        else -> "Speak"
                                    },
                                    tint = if (listening || busy) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
