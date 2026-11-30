package com.example.orbi.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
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
import kotlinx.coroutines.delay
import java.awt.Cursor
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.MouseInfo
import kotlin.math.abs

private const val MIN_POPUP_WIDTH = 340
private const val MIN_POPUP_HEIGHT = 156

private enum class PopupResizeEdge(val awtCursor: Int) {
    N(Cursor.N_RESIZE_CURSOR),
    S(Cursor.S_RESIZE_CURSOR),
    W(Cursor.W_RESIZE_CURSOR),
    E(Cursor.E_RESIZE_CURSOR),
    NW(Cursor.NW_RESIZE_CURSOR),
    NE(Cursor.NE_RESIZE_CURSOR),
    SW(Cursor.SW_RESIZE_CURSOR),
    SE(Cursor.SE_RESIZE_CURSOR),
}

@Composable
private fun Modifier.silentClickable(
    enabled: Boolean = true,
    showHandCursor: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    val base = if (showHandCursor && enabled) {
        this.pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)))
    } else {
        this
    }
    return base.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        enabled = enabled,
        onClick = onClick,
    )
}

private fun Modifier.popupDragMove(
    window: java.awt.Window,
    windowState: WindowState,
    onMoved: (x: Int, y: Int, w: Int, h: Int) -> Unit,
): Modifier = this.pointerInput(window) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true)
        val startScreen = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull()
            ?: return@awaitEachGesture
        val startX = window.x
        val startY = window.y
        var dragging = false
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!dragging && change.isConsumed) {
                break
            }
            if (!change.pressed) {
                if (dragging) {
                    change.consume()
                    onMoved(window.x, window.y, window.width, window.height)
                }
                break
            }
            val curScreen = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull() ?: continue
            val dx = curScreen.x - startScreen.x
            val dy = curScreen.y - startScreen.y
            if (!dragging && (abs(dx) > 2 || abs(dy) > 2)) {
                dragging = true
            }
            if (dragging) {
                change.consume()
                val nx = startX + dx
                val ny = startY + dy
                window.setLocation(nx, ny)
                windowState.position = WindowPosition(nx.dp, ny.dp)
            }
        }
    }
}

private fun Modifier.popupEdgeResize(
    window: java.awt.Window,
    windowState: WindowState,
    edge: PopupResizeEdge,
    onResizing: () -> Unit,
    onResized: (x: Int, y: Int, w: Int, h: Int) -> Unit,
): Modifier = this
    .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(edge.awtCursor)))
    .pointerInput(window, edge) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            val startScreen = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull()
                ?: return@awaitEachGesture
            val startBounds = window.bounds
            var resizedAny = false

            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    change.consume()
                    if (resizedAny) {
                        onResized(window.x, window.y, window.width, window.height)
                    }
                    break
                }
                change.consume()
                val curScreen = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull() ?: continue
                val dx = curScreen.x - startScreen.x
                val dy = curScreen.y - startScreen.y

                var nx = startBounds.x
                var ny = startBounds.y
                var nw = startBounds.width
                var nh = startBounds.height

                if (edge == PopupResizeEdge.E || edge == PopupResizeEdge.NE || edge == PopupResizeEdge.SE) {
                    nw = (startBounds.width + dx).coerceAtLeast(MIN_POPUP_WIDTH)
                }
                if (edge == PopupResizeEdge.W || edge == PopupResizeEdge.NW || edge == PopupResizeEdge.SW) {
                    val maxX = startBounds.x + startBounds.width - MIN_POPUP_WIDTH
                    nx = (startBounds.x + dx).coerceAtMost(maxX)
                    nw = startBounds.x + startBounds.width - nx
                }
                if (edge == PopupResizeEdge.S || edge == PopupResizeEdge.SW || edge == PopupResizeEdge.SE) {
                    nh = (startBounds.height + dy).coerceAtLeast(MIN_POPUP_HEIGHT)
                }
                if (edge == PopupResizeEdge.N || edge == PopupResizeEdge.NW || edge == PopupResizeEdge.NE) {
                    val maxY = startBounds.y + startBounds.height - MIN_POPUP_HEIGHT
                    ny = (startBounds.y + dy).coerceAtMost(maxY)
                    nh = startBounds.y + startBounds.height - ny
                }

                if (nx != window.x || ny != window.y || nw != window.width || nh != window.height) {
                    resizedAny = true
                    onResizing()
                    window.setBounds(nx, ny, nw, nh)
                    windowState.position = WindowPosition(nx.dp, ny.dp)
                    windowState.size = DpSize(nw.dp, nh.dp)
                }
            }
        }
    }

/**
 * Secondary frameless, always-on-top, focus-safe (`focusable = false` / `WS_EX_NOACTIVATE` until input is clicked)
 * floating mini window:
 * - Freely draggable from the entire visible top header bar (with centered grip pill) or any empty background area.
 * - Freely resizable from all 4 edges and 4 corners (with subtle bottom-right resize grip and persisted size/position).
 * - Zero unwanted container hover/click highlight wash.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoicePopupWindow(
    state: OrbiUiState,
    controller: DesktopOrbiController,
    icon: Painter?,
    startFocusable: Boolean = false,
    savedBounds: DesktopPrefsStore.PopupSavedBounds? = null,
    onSaveBounds: (DesktopPrefsStore.PopupSavedBounds) -> Unit = {},
    onOpenAndSaveMain: () -> Unit,
    onDismissPopup: () -> Unit,
) {
    var focusable by remember(startFocusable) { mutableStateOf(startFocusable) }
    var copiedAnswer by remember { mutableStateOf(false) }
    var userResized by remember { mutableStateOf(savedBounds?.customSize == true) }
    val draftFocusRequester = remember { FocusRequester() }
    var requestDraftFocus by remember { mutableStateOf(false) }

    LaunchedEffect(requestDraftFocus, focusable) {
        if (requestDraftFocus && focusable) {
            delay(40L)
            runCatching { draftFocusRequester.requestFocus() }
            requestDraftFocus = false
        }
    }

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

    val autoHeightDp = when {
        !latestAnswer.isNullOrBlank() && latestAnswer.length > 220 -> 410
        hasContent -> 320
        else -> 176
    }

    val screenBounds = remember {
        runCatching {
            GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        }.getOrNull()
    }

    val initialWidth = savedBounds?.width?.coerceAtLeast(MIN_POPUP_WIDTH) ?: 480
    val initialHeight = if (savedBounds?.customSize == true) {
        savedBounds.height.coerceAtLeast(MIN_POPUP_HEIGHT)
    } else {
        autoHeightDp
    }

    val initialPosition = remember {
        val sx = savedBounds?.x
        val sy = savedBounds?.y
        if (sx != null && sy != null && sx != Int.MIN_VALUE && sy != Int.MIN_VALUE) {
            WindowPosition(sx.dp, sy.dp)
        } else if (screenBounds != null) {
            val x = screenBounds.x + (screenBounds.width - initialWidth) / 2
            val y = screenBounds.y + screenBounds.height - initialHeight - 24
            WindowPosition(x.dp, y.dp)
        } else {
            WindowPosition(Alignment.BottomCenter)
        }
    }

    val popupWindowState = rememberWindowState(
        size = DpSize(initialWidth.dp, initialHeight.dp),
        position = initialPosition,
    )

    // Auto-grow / shrink anchored to the bottom edge ONLY when the user has not set a custom size
    LaunchedEffect(autoHeightDp, userResized) {
        if (!userResized) {
            val oldH = popupWindowState.size.height.value.toInt()
            if (oldH != autoHeightDp) {
                val curPos = popupWindowState.position
                popupWindowState.size = DpSize(popupWindowState.size.width, autoHeightDp.dp)
                if (curPos is WindowPosition.Absolute) {
                    val bottomY = curPos.y.value + oldH
                    popupWindowState.position = WindowPosition(
                        curPos.x.value.dp,
                        (bottomY - autoHeightDp).coerceAtLeast(24f).dp,
                    )
                }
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
            window.minimumSize = Dimension(MIN_POPUP_WIDTH, MIN_POPUP_HEIGHT)
            window.background = java.awt.Color(0x0E, 0x11, 0x17)
            Win32Interop.styleFramelessPopup(window, focusable = focusable, borderBgrColorRef = borderBgr)
        }

        val persistMovedBounds: (Int, Int, Int, Int) -> Unit = { x, y, w, h ->
            onSaveBounds(
                DesktopPrefsStore.PopupSavedBounds(
                    x = x,
                    y = y,
                    width = w,
                    height = h,
                    customSize = userResized,
                )
            )
        }
        val persistResizedBounds: (Int, Int, Int, Int) -> Unit = { x, y, w, h ->
            onSaveBounds(
                DesktopPrefsStore.PopupSavedBounds(
                    x = x,
                    y = y,
                    width = w,
                    height = h,
                    customSize = true,
                )
            )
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

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF0B0D12))
                    .border(1.5.dp, borderColor.copy(alpha = 0.85f), RoundedCornerShape(18.dp))
                    .testTag("voice_popup_root"),
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    // 1. Visible Full-Width Drag Header Bar (centered drag grip pill + status + actions)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF121620))
                            .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR)))
                            .popupDragMove(window, popupWindowState, persistMovedBounds)
                            .padding(start = 12.dp, end = 10.dp, top = 5.dp, bottom = 6.dp)
                            .testTag("voice_popup_drag_header"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // Visible centered pill handle so the drag zone is unmistakably clear
                        Box(
                            modifier = Modifier
                                .width(38.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xFF394256))
                                .testTag("voice_popup_drag_pill"),
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            OrbiCoreCanvas(
                                state = state.orb,
                                size = 22.dp,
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
                                        .silentClickable { controller.desktopSavePopupChat() }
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
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF1A1F2C))
                                    .border(1.dp, Color(0xFF2E3648), RoundedCornerShape(8.dp))
                                    .silentClickable { onOpenAndSaveMain() }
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

                            // Close popup (×)
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF1A1F2C))
                                    .border(1.dp, Color(0xFF2E3648), RoundedCornerShape(8.dp))
                                    .silentClickable(onClick = onDismissPopup)
                                    .testTag("voice_popup_close_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = lang.t("Close popup", "Sulje popup"),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = Color(0xFF1E2433), thickness = 1.dp)

                    // 2. Body + Composer area
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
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
                                            maxLines = 4,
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
                                            .background(Color(0xFF131720))
                                            .border(1.dp, Color(0xFF232A3A), RoundedCornerShape(14.dp))
                                            .padding(horizontal = 11.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        RichMarkdownText(
                                            markdown = latestAnswer,
                                            textColor = MaterialTheme.colorScheme.onSurface,
                                            lang = lang,
                                        )
                                        HorizontalDivider(color = Color(0xFF232A3A))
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
                                                    modifier = Modifier.silentClickable { controller.speakTurn(latestAnswer) },
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                ) {
                                                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = ext.speaking, modifier = Modifier.size(13.dp))
                                                    Text(lang.t("Speak", "Puhu"), style = MaterialTheme.typography.labelSmall, color = ext.speaking)
                                                }
                                                Row(
                                                    modifier = Modifier.silentClickable {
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
                            Spacer(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .popupDragMove(window, popupWindowState, persistMovedBounds),
                            )
                        }

                        // 3. Bottom Unified Mini Composer Card (zero container ripple/hover highlight)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(15.dp))
                                .background(Color(0xFF141822))
                                .border(1.dp, Color(0xFF2D3548), RoundedCornerShape(15.dp))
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
                                    .focusRequester(draftFocusRequester)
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
                                maxLines = 4,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                decorationBox = { inner ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR)))
                                            .silentClickable(showHandCursor = false) {
                                                focusable = true
                                                requestDraftFocus = true
                                            },
                                    ) {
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
                                                color = Color(0xFF7B8599),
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
                                            .background(Color(0xFF1D2332))
                                            .border(1.dp, Color(0xFF3E475B), RoundedCornerShape(999.dp))
                                            .silentClickable {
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
                                        .background(if (listening) MaterialTheme.colorScheme.primary else Color(0xFF1B202E))
                                        .border(1.dp, if (listening) MaterialTheme.colorScheme.primary else Color(0xFF323B4E), CircleShape)
                                        .silentClickable {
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
                                                else -> Color(0xFF1B202E)
                                            }
                                        )
                                        .border(
                                            1.dp,
                                            when {
                                                busy && !canSend -> MaterialTheme.colorScheme.error
                                                canSend -> MaterialTheme.colorScheme.primary
                                                else -> Color(0xFF323B4E)
                                            },
                                            CircleShape,
                                        )
                                        .silentClickable(enabled = busy || canSend) {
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

                // 4. Perimeter 8-Direction Resize Hit Zones (4 Edges + 4 Corners + Subtle SE Grip)
                val onUserResizing = { userResized = true }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .height(5.dp)
                        .popupEdgeResize(window, popupWindowState, PopupResizeEdge.N, onUserResizing, persistResizedBounds),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .height(6.dp)
                        .popupEdgeResize(window, popupWindowState, PopupResizeEdge.S, onUserResizing, persistResizedBounds),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .padding(vertical = 14.dp)
                        .width(6.dp)
                        .popupEdgeResize(window, popupWindowState, PopupResizeEdge.W, onUserResizing, persistResizedBounds),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .padding(vertical = 14.dp)
                        .width(6.dp)
                        .popupEdgeResize(window, popupWindowState, PopupResizeEdge.E, onUserResizing, persistResizedBounds),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .size(12.dp)
                        .popupEdgeResize(window, popupWindowState, PopupResizeEdge.NW, onUserResizing, persistResizedBounds),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(10.dp)
                        .popupEdgeResize(window, popupWindowState, PopupResizeEdge.NE, onUserResizing, persistResizedBounds),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .size(14.dp)
                        .popupEdgeResize(window, popupWindowState, PopupResizeEdge.SW, onUserResizing, persistResizedBounds),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(15.dp)
                        .popupEdgeResize(window, popupWindowState, PopupResizeEdge.SE, onUserResizing, persistResizedBounds)
                        .testTag("voice_popup_resize_corner"),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val gripColor = Color(0xFF525E78)
                        val w = size.width
                        val h = size.height
                        drawLine(
                            color = gripColor,
                            start = Offset(w - 9.dp.toPx(), h - 3.dp.toPx()),
                            end = Offset(w - 3.dp.toPx(), h - 9.dp.toPx()),
                            strokeWidth = 1.4.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = gripColor,
                            start = Offset(w - 5.5.dp.toPx(), h - 3.dp.toPx()),
                            end = Offset(w - 3.dp.toPx(), h - 5.5.dp.toPx()),
                            strokeWidth = 1.4.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
        }
    }
}
