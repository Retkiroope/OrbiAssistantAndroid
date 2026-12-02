package com.example.orbi.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.orbi.DesktopPendingConfirm
import com.example.orbi.OrbState
import com.example.orbi.OrbiUiState
import com.example.orbi.core.Lang
import com.example.orbi.core.Models
import com.example.orbi.core.ThinkingLevel
import com.example.orbi.core.Turn
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    state: OrbiUiState,
    showNavIconsInHeader: Boolean,
    activeDesktopPanelTab: DesktopPanelTab? = null,
    withMic: (() -> Unit) -> Boolean,
    onUpdateDraft: (String) -> Unit,
    onAddAttachmentRefs: (List<String>) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onReplaceDraftWord: (Int, String) -> Unit,
    onUndoAutoFixedWord: (Int) -> Unit,
    onCancelTimer: (String) -> Unit,
    onRemoveQueuedPrompt: (String) -> Unit,
    onSendDraft: () -> Unit,
    onQuickCommand: (String) -> Unit,
    onAskAiInstead: (String) -> Unit,
    onNewChat: () -> Unit,
    onStop: () -> Unit,
    onTalkStart: () -> Unit,
    onTalkEnd: () -> Unit,
    onSpeakTurn: (String) -> Unit,
    onToggleLang: () -> Unit,
    onToggleVoice: () -> Unit,
    onDismissLearned: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenChats: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDesktopTab: (DesktopPanelTab, DesktopSettingsSubTab?) -> Unit = { _, _ -> },
    onOpenCompactPopup: () -> Unit = {},
    onOpenPcRemote: () -> Unit,
    onPcReconnect: () -> Unit,
    onPcDisconnect: () -> Unit,
    onPcRespondConfirm: (String, Boolean) -> Unit,
    onPcQuickSend: (String) -> Unit,
    onToggleDesktopAlwaysOnTop: () -> Unit = {},
    onRespondDesktopConfirm: (String, Boolean, Boolean) -> Unit = { _, _, _ -> },
    onSelectDesktopMode: (String) -> Unit = {},
    onSelectDesktopModel: (String, String) -> Unit = { _, _ -> },
) {
    val pc = state.pcRemote
    val isPcMode = pc.isActive
    val lang = if (isPcMode) pc.lang else state.lang
    val ext = OrbiThemeTokens.extended
    val listState = rememberLazyListState()

    val displayTurns = if (isPcMode) pc.messages else state.turns
    val displayOrb = when {
        state.orb == OrbState.LISTENING -> OrbState.LISTENING
        isPcMode -> pc.effectiveOrb
        else -> state.orb
    }
    val displayVoiceOn = if (isPcMode) !pc.muted else state.settings.voiceOn
    val displayTimers = remember(isPcMode, pc.timers, state.activeTimers) {
        if (isPcMode) pc.timers.map { it.toActiveTimer() } else state.activeTimers
    }
    val displaySteps = remember(isPcMode, pc.steps, state.liveSteps) {
        if (isPcMode) pc.steps.map { it.toLiveStep() } else state.liveSteps
    }
    val displayStatus = when {
        state.orb == OrbState.LISTENING -> state.status
        isPcMode -> pc.effectiveLiveStatus
        else -> state.status
    }
    val displayQueue = remember(isPcMode, pc.queue, state.queuedPrompts) {
        if (isPcMode) pc.queue.map { it.toQueuedPrompt() } else state.queuedPrompts
    }

    val showStreamingBubble = !isPcMode && state.orb == OrbState.THINKING && state.streamingText.isNotBlank()

    LaunchedEffect(displayTurns.size, showStreamingBubble) {
        val totalItems = displayTurns.size + if (showStreamingBubble) 1 else 0
        if (totalItems > 0) {
            listState.animateScrollToItem(totalItems - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .navigationBarsPadding(),
    ) {
        val modelLabel = when {
            isPcMode -> pc.effectiveModelBadge
            state.desktop.bridgeConnected && state.desktop.activeModelLabel.isNotBlank() -> state.desktop.activeModelLabel
            else -> Models.badgeLabel(state.settings.model)
        }
        val modelAccent = when {
            isPcMode -> MaterialTheme.colorScheme.primary
            state.desktop.bridgeConnected -> when {
                state.desktop.activeMode.contains("claude", ignoreCase = true) -> ext.claudeAccent
                state.desktop.activeMode.contains("openrouter", ignoreCase = true) -> ext.speaking
                state.desktop.activeMode.contains("local", ignoreCase = true) -> MaterialTheme.colorScheme.secondary
                else -> MaterialTheme.colorScheme.primary
            }
            else -> providerAccent(state.settings.provider)
        }
        val activeHeaderThinkingLevel: ThinkingLevel? = if (
            !isPcMode && !(state.desktop.isDesktopApp && state.desktop.bridgeConnected && state.desktop.modes.isNotEmpty())
        ) {
            Models.effectiveThinkingLevel(
                state.settings.provider,
                state.settings.model,
                state.settings.thinkingLevel,
            ).takeIf { it != ThinkingLevel.AUTO }
        } else {
            null
        }

        if (state.desktop.isDesktopApp) {
            // =========================================================================
            // WINDOWS MAIN APP SINGLE-ROW COCKPIT HEADER (with DEV badge & panel pills)
            // =========================================================================
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OrbiCoreCanvas(
                    state = displayOrb,
                    size = 28.dp,
                    rmsLevel = state.rmsLevel,
                )
                Text(
                    text = "ORBI",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (state.desktop.isDev) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(Color(0x22B8FF00))
                            .border(1.dp, Color(0x66B8FF00), RoundedCornerShape(7.dp))
                            .clickable { onOpenDesktopTab(DesktopPanelTab.SETTINGS, DesktopSettingsSubTab.AI) }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("desktop_dev_badge"),
                    ) {
                        Text(
                            text = "DEV",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                Spacer(Modifier.width(4.dp))

                // Compact Active Model Indicator at Top (also opens anchored dropdown if clicked)
                var showTopModelMenu by remember { mutableStateOf(false) }
                val shortTopModelLabel = remember(modelLabel) {
                    modelLabel
                        .replace(" (Antigravity)", "")
                        .replace(" (Claude Code)", "")
                        .trim()
                }
                Box {
                    Row(
                        modifier = Modifier
                            .widthIn(max = 240.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF191E2A))
                            .border(1.dp, modelAccent.copy(alpha = 0.40f), RoundedCornerShape(10.dp))
                            .clickable {
                                if (state.desktop.bridgeConnected && state.desktop.modes.isNotEmpty()) {
                                    showTopModelMenu = true
                                } else {
                                    onOpenModelPicker()
                                }
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                            .testTag("model_picker_pill"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(modelAccent))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = shortTopModelLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (activeHeaderThinkingLevel != null) {
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = activeHeaderThinkingLevel.shortLabel(lang),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = ext.thinking,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(ext.thinking.copy(alpha = 0.16f))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                    .testTag("header_thinking_level_chip"),
                            )
                        }
                        Spacer(Modifier.width(2.dp))
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    if (state.desktop.bridgeConnected && state.desktop.modes.isNotEmpty()) {
                        DesktopModelDropdownMenu(
                            expanded = showTopModelMenu,
                            state = state,
                            onSelectMode = { mode ->
                                onSelectDesktopMode(mode)
                                showTopModelMenu = false
                            },
                            onSelectModel = { mode, mod ->
                                onSelectDesktopModel(mode, mod)
                                showTopModelMenu = false
                            },
                            onDismiss = { showTopModelMenu = false },
                        )
                    }
                }

                DesktopHeaderChip(
                    label = lang.t("Usage", "Käyttö"),
                    active = activeDesktopPanelTab == DesktopPanelTab.USAGE,
                    onClick = onOpenUsage,
                    testTag = "nav_usage_button",
                )

                Spacer(Modifier.weight(1f))

                // Language Pill (EN / FI)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF191C24))
                        .border(1.dp, Color(0xFF2B3140), RoundedCornerShape(10.dp))
                        .clickable(onClick = onToggleLang)
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                        .testTag("language_toggle_button"),
                ) {
                    Text(
                        text = lang.code.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                // Phone Remote Pill (with live dot + client badge)
                val remRunning = state.desktop.remoteHost.running
                val remActive = activeDesktopPanelTab == DesktopPanelTab.REMOTE
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (remActive || remRunning) Color(0xFF1D2808) else Color(0xFF191C24))
                        .border(
                            width = 1.dp,
                            color = if (remActive || remRunning) Color(0x88B8FF00) else Color(0xFF2B3140),
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable { onOpenDesktopTab(DesktopPanelTab.REMOTE, null) }
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                        .testTag("desktop_remote_header_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (remRunning) MaterialTheme.colorScheme.primary else Color(0xFF646C7C))
                    )
                    Text(
                        text = lang.t("Remote", "Etä"),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (remActive || remRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (remRunning && state.desktop.remoteHost.clientCount > 0) {
                        Text(
                            text = "${state.desktop.remoteHost.clientCount}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.ExtraBold,
                            ),
                            color = Color(0xFF0A0B0E),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }

                // Live Watch Pill (with live dot + hit badge)
                val watchRunning = state.desktop.liveWatch.running
                val watchActive = activeDesktopPanelTab == DesktopPanelTab.WATCH
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (watchActive || watchRunning) Color(0xFF1D2808) else Color(0xFF191C24))
                        .border(
                            width = 1.dp,
                            color = if (watchActive || watchRunning) Color(0x88B8FF00) else Color(0xFF2B3140),
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable { onOpenDesktopTab(DesktopPanelTab.WATCH, null) }
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                        .testTag("desktop_watch_header_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (watchRunning) MaterialTheme.colorScheme.primary else Color(0xFF646C7C))
                    )
                    Text(
                        text = lang.t("Live", "Live"),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (watchActive || watchRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (watchRunning && state.desktop.liveWatch.hitsCount > 0) {
                        Text(
                            text = "${state.desktop.liveWatch.hitsCount}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.ExtraBold,
                            ),
                            color = Color(0xFF0A0B0E),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }

                if (state.desktop.isDev || !state.desktop.sharedEdition) {
                    DesktopHeaderChip(
                        label = lang.t("Home", "Koti"),
                        active = activeDesktopPanelTab == DesktopPanelTab.HOME,
                        onClick = { onOpenDesktopTab(DesktopPanelTab.HOME, null) },
                        testTag = "desktop_home_header_button",
                    )
                }

                DesktopHeaderChip(
                    label = lang.t("Chats", "Chatit"),
                    active = activeDesktopPanelTab == DesktopPanelTab.CHATS,
                    onClick = onOpenChats,
                    testTag = "nav_chats_button",
                )

                // Voice Mute Button
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (displayVoiceOn) Color(0xFF191C24) else Color(0xFF2C1218))
                        .border(
                            1.dp,
                            if (displayVoiceOn) Color(0xFF2B3140) else MaterialTheme.colorScheme.error.copy(alpha = 0.55f),
                            RoundedCornerShape(10.dp),
                        )
                        .clickable(onClick = onToggleVoice)
                        .testTag("voice_toggle_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (displayVoiceOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                        contentDescription = lang.t("Toggle voice output", "Ääni päälle/pois"),
                        tint = if (displayVoiceOn) ext.speaking else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                }

                DesktopHeaderChip(
                    label = lang.t("Pin", "Kiinnitä"),
                    active = state.desktop.alwaysOnTop,
                    onClick = onToggleDesktopAlwaysOnTop,
                    testTag = "desktop_pin_on_top_button",
                )

                if (state.desktop.isDev) {
                    DesktopHeaderChip(
                        label = lang.t("Popup", "Popup"),
                        active = false,
                        onClick = onOpenCompactPopup,
                        testTag = "desktop_open_popup_button",
                    )
                }

                // Settings Gear
                val settingsActive = activeDesktopPanelTab == DesktopPanelTab.SETTINGS
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (settingsActive) Color(0xFF1D2808) else Color(0xFF191C24))
                        .border(
                            1.dp,
                            if (settingsActive) MaterialTheme.colorScheme.primary else Color(0xFF2B3140),
                            RoundedCornerShape(10.dp),
                        )
                        .clickable(onClick = onOpenSettings)
                        .testTag("nav_settings_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = lang.t("Settings", "Asetukset"),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        } else {
            // =========================================================================
            // ANDROID COMPACT 2-ROW PHONE HEADER
            // =========================================================================
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OrbiCoreCanvas(
                    state = displayOrb,
                    size = 30.dp,
                    rmsLevel = state.rmsLevel,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "ORBI",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )

                Spacer(Modifier.weight(1f))

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isPcMode) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                        .border(
                            width = 1.dp,
                            color = if (isPcMode) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                            else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable(onClick = onOpenPcRemote)
                        .padding(horizontal = 9.dp, vertical = 7.dp)
                        .testTag("pc_remote_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (isPcMode) Icons.Filled.Computer else Icons.Outlined.Computer,
                        contentDescription = lang.t("Connect to PC", "Yhdistä PC:hen"),
                        tint = if (isPcMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "PC",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isPcMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.width(6.dp))

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(onClick = onToggleLang)
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("language_toggle_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = lang.code.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                IconButton(
                    onClick = onToggleVoice,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("voice_toggle_button"),
                ) {
                    Icon(
                        imageVector = if (displayVoiceOn) {
                            Icons.AutoMirrored.Filled.VolumeUp
                        } else {
                            Icons.AutoMirrored.Filled.VolumeOff
                        },
                        contentDescription = lang.t("Toggle voice output", "Ääni päälle/pois"),
                        tint = if (displayVoiceOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }

                if (showNavIconsInHeader) {
                    IconButton(
                        onClick = onOpenChats,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("nav_chats_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.History,
                            contentDescription = lang.t("Chats", "Keskustelut"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("nav_settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = lang.t("Settings", "Asetukset"),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, modelAccent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenModelPicker)
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                        .testTag("model_picker_pill"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(modelAccent))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = modelLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (activeHeaderThinkingLevel != null) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = activeHeaderThinkingLevel.shortLabel(lang),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = ext.thinking,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(ext.thinking.copy(alpha = 0.16f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("header_thinking_level_chip"),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = lang.t("Change model", "Vaihda malli"),
                        tint = modelAccent,
                        modifier = Modifier.size(18.dp),
                    )
                }

                if (showNavIconsInHeader) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenUsage)
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                            .testTag("nav_usage_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BarChart,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = lang.t("Usage", "Käyttö"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Windows Desktop Slim Quick Commands Bar (when chat has turns)
        if (state.desktop.isDesktopApp && displayTurns.isNotEmpty() && state.desktop.quickItems.isNotEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                FlowRow(
                    modifier = Modifier
                        .widthIn(max = 1380.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (q in state.desktop.quickItems) {
                        val (bg, bd, fg) = desktopQuickColors(q.accent)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(bg)
                                .border(1.dp, bd, RoundedCornerShape(999.dp))
                                .clickable { onQuickCommand(q.cmd) }
                                .padding(horizontal = 11.dp, vertical = 5.dp),
                        ) {
                            Text(q.label, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = fg)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFF12141A))
                            .border(1.dp, Color(0xFF1E222D), RoundedCornerShape(999.dp))
                            .clickable { onOpenDesktopTab(DesktopPanelTab.SETTINGS, DesktopSettingsSubTab.QUICK) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = lang.t("✎ Edit", "✎ Muokkaa"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Connected Windows PC Remote Banner
        if (isPcMode) {
            PcRemoteStatusBanner(
                pc = pc,
                lang = lang,
                onReconnect = onPcReconnect,
                onOpenConnectSheet = onOpenPcRemote,
                onDisconnect = onPcDisconnect,
            )
            if (pc.quick.isNotEmpty() && displayTurns.isNotEmpty()) {
                PcRemoteQuickBar(
                    items = pc.quick,
                    onRunQuick = onPcQuickSend,
                )
            }
        }

        // Compact floating countdown timers & delayed-action chips
        FloatingTimersRow(
            timers = displayTimers,
            onCancelTimer = onCancelTimer,
        )

        // Learned speech correction toast pill
        AnimatedVisibility(
            visible = state.lastLearnedBanner != null,
            enter = fadeIn() + slideInVertically(),
            exit = fadeOut() + slideOutVertically(),
        ) {
            state.lastLearnedBanner?.let { banner ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = banner,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismissLearned, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = lang.t("Dismiss", "Sulje"),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        val maxColWidth = if (state.desktop.isDesktopApp) 1380.dp else 740.dp

        // Main Chat / Empty Hero Area (responsive scaling up to fullscreen monitors!)
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            val effectiveColWidth = minOf(maxWidth, maxColWidth)
            val responsiveBubbleMax = if (state.desktop.isDesktopApp) {
                (effectiveColWidth * 0.88f).coerceIn(360.dp, 1180.dp)
            } else {
                (effectiveColWidth * 0.88f).coerceIn(280.dp, 620.dp)
            }

            if (displayTurns.isEmpty()) {
                if (isPcMode) {
                    PcRemoteEmptyHero(
                        pc = pc,
                        orb = displayOrb,
                        rmsLevel = state.rmsLevel,
                        lang = lang,
                        onQuickSend = onPcQuickSend,
                        modifier = Modifier
                            .widthIn(max = if (state.desktop.isDesktopApp) 960.dp else 680.dp)
                            .fillMaxSize(),
                    )
                } else {
                    EmptyHeroState(
                        state = state,
                        onQuickCommand = onQuickCommand,
                        onOpenSettings = onOpenSettings,
                        onEditDesktopQuick = {
                            onOpenDesktopTab(DesktopPanelTab.SETTINGS, DesktopSettingsSubTab.QUICK)
                        },
                        modifier = Modifier
                            .widthIn(max = if (state.desktop.isDesktopApp) 960.dp else 680.dp)
                            .fillMaxSize(),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = maxColWidth)
                        .fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(displayTurns, key = { _, t -> t.id }) { idx, turn ->
                        val precedingPrompt = if (!isPcMode && turn.role == "assistant" &&
                            (turn.model.orEmpty().contains("OrbiTools", ignoreCase = true) ||
                                turn.model.orEmpty().contains("Local", ignoreCase = true))
                        ) {
                            displayTurns.take(idx).lastOrNull { it.role == "user" }?.text?.takeIf { it.isNotBlank() }
                        } else null
                        MessageBubble(
                            turn = turn,
                            lang = lang,
                            maxBubbleWidth = responsiveBubbleMax,
                            onSpeak = { onSpeakTurn(turn.text) },
                            askAiPrompt = precedingPrompt,
                            onAskAiInstead = onAskAiInstead,
                            turnIndex = idx,
                            baseUrl = if (isPcMode) pc.baseUrl else null,
                        )
                    }
                    if (showStreamingBubble) {
                        item(key = "streaming_live_bubble") {
                            StreamingAssistantBubble(
                                text = state.streamingText,
                                modelLabel = Models.shortLabel(state.settings.model),
                                lang = lang,
                                maxBubbleWidth = responsiveBubbleMax,
                            )
                        }
                    }
                }
            }
        }

        // Allow / Deny Confirmation Banner from Windows PC or Desktop Host
        if (isPcMode) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                PcRemoteConfirmBanner(
                    confirm = pc.confirm,
                    lang = lang,
                    onRespond = onPcRespondConfirm,
                    modifier = Modifier
                        .widthIn(max = maxColWidth)
                        .fillMaxWidth(),
                )
            }
        } else if (state.desktop.pendingConfirm != null) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                DesktopHostConfirmBanner(
                    confirm = state.desktop.pendingConfirm,
                    lang = lang,
                    onRespond = onRespondDesktopConfirm,
                    modifier = Modifier
                        .widthIn(max = maxColWidth)
                        .fillMaxWidth(),
                )
            }
        }

        // Expandable Live Steps / Busy-Wait Status Pill
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            LiveStepsPill(
                orb = displayOrb,
                status = displayStatus,
                steps = displaySteps,
                streamingThinking = if (isPcMode) "" else state.streamingThinking,
                onOpenStepsPanel = if (state.desktop.isDesktopApp) {
                    { onOpenDesktopTab(DesktopPanelTab.STEPS, null) }
                } else null,
                modifier = Modifier
                    .widthIn(max = maxColWidth)
                    .fillMaxWidth(),
            )
        }

        // Queued follow-up prompts bar
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            QueuedPromptsBar(
                queued = displayQueue,
                lang = lang,
                onRemove = onRemoveQueuedPrompt,
                modifier = Modifier
                    .widthIn(max = maxColWidth)
                    .fillMaxWidth(),
            )
        }

        // Composer Dock
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            ComposerDock(
                state = state,
                isPcMode = isPcMode,
                effectiveBusy = if (isPcMode) pc.busy else (state.orb == OrbState.THINKING || state.orb == OrbState.SPEAKING),
                effectiveLang = lang,
                modelLabel = modelLabel,
                modelAccent = modelAccent,
                withMic = withMic,
                onUpdateDraft = onUpdateDraft,
                onAddAttachmentRefs = onAddAttachmentRefs,
                onRemoveAttachment = onRemoveAttachment,
                onReplaceDraftWord = onReplaceDraftWord,
                onUndoAutoFixedWord = onUndoAutoFixedWord,
                onSendDraft = onSendDraft,
                onNewChat = onNewChat,
                onStop = onStop,
                onTalkStart = onTalkStart,
                onTalkEnd = onTalkEnd,
                onOpenModelPicker = onOpenModelPicker,
                onSelectDesktopMode = onSelectDesktopMode,
                onSelectDesktopModel = onSelectDesktopModel,
                modifier = Modifier
                    .widthIn(max = maxColWidth)
                    .fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PcRemoteEmptyHero(
    pc: com.example.orbi.remote.PcRemoteUiState,
    orb: OrbState,
    rmsLevel: Float,
    lang: Lang,
    onQuickSend: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .size(144.dp)
                .background(
                    Brush.radialGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            Color.Transparent,
                        )
                    ),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            OrbiCoreCanvas(
                state = orb,
                size = 100.dp,
                rmsLevel = rmsLevel,
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = pc.host.ifBlank { lang.t("Connected to PC", "Yhdistetty PC:hen") },
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = lang.t(
                "Type a prompt or use your phone mic to control Orbi on your Windows PC.",
                "Kirjoita viesti tai käytä puhelimen mikrofonia ohjataksesi Windowsin Orbia.",
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp),
        )
        if (pc.quick.isNotEmpty()) {
            Spacer(Modifier.height(22.dp))
            Text(
                text = lang.t("PC QUICK ACTIONS", "PC-PIKAKOMENNOT"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pc.quick.forEachIndexed { idx, item ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                            .clickable { onQuickSend(item.prompt) }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("pc_hero_quick_chip_$idx"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyHeroState(
    state: OrbiUiState,
    onQuickCommand: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onEditDesktopQuick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val lang = state.lang
    val ext = OrbiThemeTokens.extended
    val quickChips = state.rankedQuickCommands
    val hasUsageHistory = quickChips.any { it.useCount > 0 }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(Modifier.height(16.dp))

        Box(
            modifier = Modifier
                .size(164.dp)
                .background(
                    Brush.radialGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            Color.Transparent,
                        )
                    ),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            OrbiCoreCanvas(
                state = state.orb,
                size = 112.dp,
                rmsLevel = state.rmsLevel,
            )
        }

        Spacer(Modifier.height(14.dp))
        Text(
            text = lang.t("Ready when you are.", "Valmiina auttamaan."),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = lang.t(
                "Type a message, tap or hold the mic to talk, or tap an instant command below.",
                "Kirjoita viesti, napauta tai pidä mikrofonia puhuaksesi tai kokeile pikakomentoa.",
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp),
        )

        if (!state.hasActiveProviderKey && !state.desktop.isDesktopApp) {
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, ext.thinking.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ext.thinkingContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Key,
                        contentDescription = null,
                        tint = ext.thinking,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = lang.t("Add an AI key for full chat", "Lisää AI-avain keskusteluun"),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = lang.t(
                            "Instant phone commands work offline. Add a free Gemini or OpenRouter key in Settings for AI answers.",
                            "Pikakomennot toimivat jo ilman avainta. Lisää ilmainen Gemini- tai OpenRouter-avain Asetuksissa.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(
                    onClick = onOpenSettings,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("empty_add_key_button"),
                ) {
                    Text(lang.t("Keys", "Avaimet"), style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        Text(
            text = if (hasUsageHistory) {
                lang.t("MOST USED INSTANT COMMANDS", "SUOSITUIMMAT PIKAKOMENNOT")
            } else {
                lang.t("INSTANT COMMANDS (NO KEY NEEDED)", "PIKAKOMENNOT (EI VAADI AVAINTA)")
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.desktop.isDesktopApp && state.desktop.quickItems.isNotEmpty()) {
                for (q in state.desktop.quickItems) {
                    val (bg, bd, fg) = desktopQuickColors(q.accent)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(bg)
                            .border(1.dp, bd, RoundedCornerShape(999.dp))
                            .clickable { onQuickCommand(q.cmd) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = q.label,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = fg,
                        )
                    }
                }
                if (onEditDesktopQuick != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFF12141A))
                            .border(1.dp, Color(0xFF1E222D), RoundedCornerShape(999.dp))
                            .clickable(onClick = onEditDesktopQuick)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = lang.t("✎ Edit", "✎ Muokkaa"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                quickChips.forEachIndexed { idx, cmd ->
                    val borderCol = when {
                        cmd.isCustom -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        cmd.useCount > 0 && idx < 3 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)
                        else -> MaterialTheme.colorScheme.outline
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, borderCol, RoundedCornerShape(14.dp))
                            .clickable { onQuickCommand(cmd.prompt) }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("quick_chip_$idx"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (cmd.isCustom) {
                            Icon(
                                imageVector = Icons.Filled.Bolt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = cmd.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun MessageBubble(
    turn: Turn,
    lang: Lang,
    maxBubbleWidth: Dp = 340.dp,
    onSpeak: () -> Unit,
    askAiPrompt: String? = null,
    onAskAiInstead: ((String) -> Unit)? = null,
    turnIndex: Int = 0,
    baseUrl: String? = null,
) {
    val ext = OrbiThemeTokens.extended
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    if (turn.role == "note") {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = turn.text,
                style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        return
    }

    val isUser = turn.role == "user"
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = maxBubbleWidth)
                .clip(
                    RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = if (isUser) 20.dp else 6.dp,
                        bottomEnd = if (isUser) 6.dp else 20.dp,
                    )
                )
                .background(
                    if (isUser) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surface
                )
                .border(
                    width = 1.dp,
                    color = if (isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)
                    else MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = if (isUser) 20.dp else 6.dp,
                        bottomEnd = if (isUser) 6.dp else 20.dp,
                    ),
                )
                .padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            if (isUser) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (turn.attachments.isNotEmpty()) {
                        BubbleAttachmentsSection(
                            attachments = turn.attachments,
                            lang = lang,
                        )
                    }
                    if (turn.text.isNotBlank()) {
                        Text(
                            text = turn.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!turn.thinking.isNullOrBlank() || turn.steps.isNotEmpty()) {
                        CollapsibleThinkingBlock(
                            thinking = turn.thinking.orEmpty(),
                            steps = turn.steps,
                            lang = lang,
                        )
                    }
                    RichMarkdownText(
                        markdown = turn.text,
                        textColor = MaterialTheme.colorScheme.onSurface,
                        lang = lang,
                        baseUrl = baseUrl,
                    )
                }
            }
        }

        if (!isUser) {
            Row(
                modifier = Modifier.padding(top = 3.dp, start = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val modelText = turn.model.orEmpty()
                val badgeColor = when {
                    modelText.contains("Local", ignoreCase = true) -> ext.thinking
                    modelText.contains("Claude", ignoreCase = true) -> ext.claudeAccent
                    modelText.contains("DeepSeek", ignoreCase = true) ||
                        modelText.contains("Mistral", ignoreCase = true) ||
                        modelText.contains("Llama", ignoreCase = true) ||
                        modelText.contains("Qwen", ignoreCase = true) ||
                        modelText.contains("OpenRouter", ignoreCase = true) -> ext.speaking
                    modelText.contains("Instant", ignoreCase = true) ||
                        modelText.contains("OrbiTools", ignoreCase = true) -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.primary
                }
                if (modelText.isNotBlank()) {
                    Text(
                        text = modelText,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                }
                IconButton(
                    onClick = { clipboard.setText(AnnotatedString(turn.text)) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = "Copy reply",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                }
                IconButton(
                    onClick = onSpeak,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.VolumeUp,
                        contentDescription = "Read aloud",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                }
                if (!askAiPrompt.isNullOrBlank() && onAskAiInstead != null) {
                    Spacer(Modifier.width(4.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f))
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                                RoundedCornerShape(10.dp),
                            )
                            .clickable { onAskAiInstead(askAiPrompt) }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                            .testTag("ask_ai_instead_button_$turnIndex"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = lang.t("Ask AI", "Kysy AI:lta"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingAssistantBubble(
    text: String,
    modelLabel: String,
    lang: Lang,
    maxBubbleWidth: Dp = 340.dp,
) {
    val ext = OrbiThemeTokens.extended
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("streaming_assistant_bubble"),
        horizontalAlignment = Alignment.Start,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = maxBubbleWidth)
                .clip(
                    RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = 6.dp,
                        bottomEnd = 20.dp,
                    )
                )
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    width = 1.dp,
                    color = ext.thinking.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = 6.dp,
                        bottomEnd = 20.dp,
                    ),
                )
                .padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            // Show readable live preview; trim very long streaming code fences to last ~28 lines so scroll stays smooth
            val preview = remember(text) {
                val fenceCount = Regex("(?m)^```").findAll(text).count()
                if (fenceCount % 2 == 1) {
                    val lastFence = text.lastIndexOf("```")
                    val before = text.substring(0, lastFence).trimEnd()
                    val codePart = text.substring(lastFence)
                    val codeLines = codePart.lines()
                    val clippedCode = if (codeLines.size > 24) {
                        val header = codeLines.first()
                        val tail = codeLines.takeLast(18).joinToString("\n")
                        "$header\n// … (${codeLines.size - 1} ${lang.t("lines so far", "riviä kirjoitettu")})\n$tail\n```"
                    } else {
                        "$codePart\n```"
                    }
                    if (before.isNotBlank()) "$before\n\n$clippedCode" else clippedCode
                } else {
                    text
                }
            }
            Text(
                text = preview,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Row(
            modifier = Modifier.padding(top = 4.dp, start = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(ext.thinking)
            )
            Text(
                text = "$modelLabel · ${lang.t("Live", "Suora")}",
                style = MaterialTheme.typography.labelSmall,
                color = ext.thinking,
            )
        }
    }
}

@Composable
private fun ComposerDock(
    state: OrbiUiState,
    isPcMode: Boolean,
    effectiveBusy: Boolean,
    effectiveLang: Lang,
    modelLabel: String,
    modelAccent: Color,
    withMic: (() -> Unit) -> Boolean,
    onUpdateDraft: (String) -> Unit,
    onAddAttachmentRefs: (List<String>) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onReplaceDraftWord: (Int, String) -> Unit,
    onUndoAutoFixedWord: (Int) -> Unit,
    onSendDraft: () -> Unit,
    onNewChat: () -> Unit,
    onStop: () -> Unit,
    onTalkStart: () -> Unit,
    onTalkEnd: () -> Unit,
    onOpenModelPicker: () -> Unit = {},
    onSelectDesktopMode: (String) -> Unit = {},
    onSelectDesktopModel: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val lang = effectiveLang
    val haptic = LocalHapticFeedback.current
    val listening = state.orb == OrbState.LISTENING
    val busy = effectiveBusy

    var showAttachMenu by remember { mutableStateOf(false) }
    var showComposerModelMenu by remember { mutableStateOf(false) }
    val attachmentPicker = rememberAttachmentPicker(onPicked = onAddAttachmentRefs)

    val currentListening by rememberUpdatedState(listening)
    val currentWithMic by rememberUpdatedState(withMic)
    val currentOnTalkStart by rememberUpdatedState(onTalkStart)
    val currentOnTalkEnd by rememberUpdatedState(onTalkEnd)

    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AnimatedVisibility(visible = state.pendingAttachments.isNotEmpty()) {
            PendingAttachmentsStrip(
                attachments = state.pendingAttachments,
                lang = lang,
                onRemove = onRemoveAttachment,
            )
        }

        AnimatedVisibility(visible = state.draftFromSpeech && state.draft.isNotBlank() && !listening) {
            TapWordReviewBox(
                tokens = state.draftTokens,
                fallbackText = state.draft,
                confirmListening = state.confirmListening,
                lang = lang,
                onReplaceWord = onReplaceDraftWord,
                onUndoLearnedWord = onUndoAutoFixedWord,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        var inputFocused by remember { mutableStateOf(false) }
        val boxBorderColor by animateColorAsState(
            targetValue = when {
                listening -> MaterialTheme.colorScheme.primary
                inputFocused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                else -> MaterialTheme.colorScheme.outline
            },
            label = "composer_border",
        )
        val micBg by animateColorAsState(
            targetValue = if (listening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            label = "mic_bg",
        )
        val canQueueOrSend = (state.draft.isNotBlank() || state.pendingAttachments.isNotEmpty()) && !listening
        val showStopPrimary = !canQueueOrSend && (busy || listening)
        val showSecondaryStop = canQueueOrSend && busy

        // Unified 2-row chat composer box: full-width text input on top, integrated controls below
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    width = if (inputFocused || listening) 1.5.dp else 1.dp,
                    color = boxBorderColor,
                    shape = RoundedCornerShape(24.dp),
                ),
        ) {
            // Full-width text input area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 4.dp),
            ) {
                BasicTextField(
                    value = state.draft,
                    onValueChange = onUpdateDraft,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { inputFocused = it.isFocused }
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown &&
                                (keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter) &&
                                !keyEvent.isShiftPressed
                            ) {
                                if (state.draft.isNotBlank() || state.pendingAttachments.isNotEmpty()) {
                                    onSendDraft()
                                }
                                true
                            } else {
                                false
                            }
                        }
                        .testTag("chat_draft_input"),
                    maxLines = 6,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (state.draft.isNotBlank() || state.pendingAttachments.isNotEmpty()) {
                                onSendDraft()
                            }
                        }
                    ),
                    decorationBox = { innerTextField ->
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (state.draft.isEmpty()) {
                                Text(
                                    text = if (busy) {
                                        lang.t("Queue next message…", "Lisää seuraava jonoon…")
                                    } else if (isPcMode) {
                                        lang.t("Message Windows Orbi…", "Viesti Windowsin Orbille…")
                                    } else if (state.pendingAttachments.isNotEmpty()) {
                                        lang.t("Ask about attachment…", "Kysy liitteestä…")
                                    } else {
                                        lang.t("Message Orbi…", "Viesti Orbille…")
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
            }

            // Integrated action bar inside the chat box: [+ New] [Attach]  ···  [Stop?] [Mic] [Send/Stop]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 6.dp, bottom = 6.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                IconButton(
                    onClick = onNewChat,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("new_chat_button"),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = lang.t("New chat", "Uusi keskustelu"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                if (!isPcMode) {
                    Box {
                        IconButton(
                            onClick = { showAttachMenu = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("attach_button"),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (state.pendingAttachments.isNotEmpty()) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            Color.Transparent
                                        }
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AttachFile,
                                    contentDescription = lang.t("Attach photo or file", "Liitä kuva tai tiedosto"),
                                    tint = if (state.pendingAttachments.isNotEmpty()) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showAttachMenu,
                            onDismissRequest = { showAttachMenu = false },
                            containerColor = MaterialTheme.colorScheme.surface,
                        ) {
                            DropdownMenuItem(
                                text = { Text(lang.t("Choose image", "Valitse kuva")) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.PhotoLibrary,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                },
                                onClick = {
                                    showAttachMenu = false
                                    attachmentPicker.pickPhotos()
                                },
                                modifier = Modifier.testTag("attach_photo_option"),
                            )
                            if (attachmentPicker.supportsCamera) {
                                DropdownMenuItem(
                                    text = { Text(lang.t("Take photo", "Ota kuva")) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.PhotoCamera,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    },
                                    onClick = {
                                        showAttachMenu = false
                                        attachmentPicker.takePhoto()
                                    },
                                    modifier = Modifier.testTag("attach_camera_option"),
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(lang.t("Attach file", "Liitä tiedosto")) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Description,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                },
                                onClick = {
                                    showAttachMenu = false
                                    attachmentPicker.pickFiles()
                                },
                                modifier = Modifier.testTag("attach_file_option"),
                            )
                        }
                    }
                }

                // Antigravity-style inline Model Dropdown right inside the Windows chat composer bar!
                if (state.desktop.isDesktopApp) {
                    Spacer(Modifier.width(4.dp))
                    Box {
                        Row(
                            modifier = Modifier
                                .widthIn(max = 280.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xFF1D2230))
                                .border(1.dp, modelAccent.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                                .clickable {
                                    if (state.desktop.bridgeConnected && state.desktop.modes.isNotEmpty()) {
                                        showComposerModelMenu = true
                                    } else {
                                        onOpenModelPicker()
                                    }
                                }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                                .testTag("composer_model_dropdown_button"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(modelAccent))
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = modelLabel,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(3.dp))
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = null,
                                tint = modelAccent,
                                modifier = Modifier.size(15.dp),
                            )
                        }

                        if (state.desktop.bridgeConnected && state.desktop.modes.isNotEmpty()) {
                            DesktopModelDropdownMenu(
                                expanded = showComposerModelMenu,
                                state = state,
                                onSelectMode = { mode ->
                                    onSelectDesktopMode(mode)
                                    showComposerModelMenu = false
                                },
                                onSelectModel = { mode, mod ->
                                    onSelectDesktopModel(mode, mod)
                                    showComposerModelMenu = false
                                },
                                onDismiss = { showComposerModelMenu = false },
                            )
                        }
                    }
                }

                Spacer(Modifier.weight(1f))

                // Optional inline Stop button when user is typing a follow-up while Orbi is busy
                if (showSecondaryStop) {
                    IconButton(
                        onClick = onStop,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("composer_secondary_stop_button"),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.errorContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Stop,
                                contentDescription = lang.t("Stop", "Pysäytä"),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                // Hybrid Tap-or-Hold mic integrated into composer bar:
                // - Short tap (< 500ms) starts hands-free listening until silence or a second tap.
                // - Long hold (>= 500ms) stops listening when released (walkie-talkie style).
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    if (currentListening) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        tryAwaitRelease()
                                        currentOnTalkEnd()
                                        return@detectTapGestures
                                    }
                                    val downAt = monotonicMillis()
                                    if (currentWithMic {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            currentOnTalkStart()
                                        }
                                    ) {
                                        tryAwaitRelease()
                                        if (monotonicMillis() - downAt >= 500L) {
                                            currentOnTalkEnd()
                                        }
                                    }
                                }
                            )
                        }
                        .testTag("mic_hold_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(micBg)
                            .border(
                                width = if (listening) 1.5.dp else 1.dp,
                                color = if (listening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Mic,
                            contentDescription = lang.t("Tap or hold to talk", "Napauta tai pidä pohjassa puhuaksesi"),
                            tint = if (listening) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                // Send / Stop primary action integrated into composer bar
                IconButton(
                    onClick = {
                        if (showStopPrimary) onStop() else onSendDraft()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("send_or_stop_button"),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    showStopPrimary -> MaterialTheme.colorScheme.primary
                                    canQueueOrSend -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                }
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (showStopPrimary) Icons.Filled.Stop else Icons.AutoMirrored.Filled.Send,
                            contentDescription = when {
                                showStopPrimary -> lang.t("Stop", "Pysäytä")
                                busy -> lang.t("Queue message", "Lisää jonoon")
                                else -> lang.t("Send", "Lähetä")
                            },
                            tint = if (showStopPrimary || canQueueOrSend) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopHostConfirmBanner(
    confirm: DesktopPendingConfirm,
    lang: Lang,
    onRespond: (id: String, allow: Boolean, addTrusted: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ext = OrbiThemeTokens.extended
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.5.dp, ext.thinking.copy(alpha = 0.75f), RoundedCornerShape(18.dp))
            .padding(14.dp)
            .testTag("desktop_confirm_banner"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Security,
                contentDescription = null,
                tint = ext.thinking,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = lang.t("Confirmation required", "Vahvistus vaaditaan"),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = confirm.question,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (confirm.folder.isNotBlank()) {
            Text(
                text = confirm.folder,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { onRespond(confirm.id, false, false) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(lang.t("Deny", "Estä"))
            }
            if (confirm.canAlways || confirm.folder.isNotBlank()) {
                OutlinedButton(
                    onClick = { onRespond(confirm.id, true, true) },
                    modifier = Modifier.weight(1.2f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        if (confirm.folder.isNotBlank()) lang.t("Trust Folder", "Luota kansioon")
                        else lang.t("Always Allow", "Salli aina")
                    )
                }
            }
            Button(
                onClick = { onRespond(confirm.id, true, false) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(lang.t("Allow", "Salli"))
            }
        }
    }
}

@Composable
private fun DesktopHeaderChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) Color(0xFF1D2808) else Color(0xFF191C24))
            .border(
                width = 1.dp,
                color = if (active) Color(0x8CB8FF00) else Color(0xFF2B3140),
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

private fun desktopQuickColors(accent: String): Triple<Color, Color, Color> = when (accent.lowercase()) {
    "lime" -> Triple(Color(0xFF1D2808), Color(0x80B8FF00), Color(0xFFB8FF00))
    "amber" -> Triple(Color(0xFF2B2009), Color(0x80FFB020), Color(0xFFFFB020))
    "cyan" -> Triple(Color(0xFF0B2230), Color(0x8038BDF8), Color(0xFF38BDF8))
    else -> Triple(Color(0xFF1A202D), Color(0xFF3E475B), Color(0xFFF3F5F9))
}

@Composable
fun DesktopModelDropdownMenu(
    expanded: Boolean,
    state: OrbiUiState,
    onSelectMode: (String) -> Unit,
    onSelectModel: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val d = state.desktop
    val visibleModes = remember(d.modes, d.activeMode) {
        d.modes.filter { it.id != "opencode" || d.activeMode == "opencode" }
    }
    var viewedModeId by remember(expanded, d.activeMode, visibleModes) {
        mutableStateOf(
            visibleModes.firstOrNull { it.id == d.activeMode }?.id
                ?: visibleModes.firstOrNull()?.id.orEmpty()
        )
    }

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF171C26),
        modifier = Modifier
            .width(336.dp)
            .border(1.dp, Color(0xFF3E475B), RoundedCornerShape(14.dp)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Compact horizontal provider pills across the top of the dropdown
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (mode in visibleModes) {
                    val activeTab = mode.id == viewedModeId
                    val isCurrentEngine = mode.id == d.activeMode
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (activeTab) Color(0xFF1D2808) else Color(0xFF222838))
                            .border(
                                width = 1.dp,
                                color = if (activeTab) Color(0x99B8FF00) else Color(0xFF3E475B),
                                shape = RoundedCornerShape(8.dp),
                            )
                            .clickable {
                                viewedModeId = mode.id
                                if (mode.models.isEmpty()) {
                                    onSelectMode(mode.id)
                                }
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (isCurrentEngine) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                            }
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (activeTab) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = Color(0xFF2B3244))

            val selectedMode = visibleModes.firstOrNull { it.id == viewedModeId }
            val models = selectedMode?.models.orEmpty()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (selectedMode != null && models.isEmpty()) {
                    val isSelected = d.activeMode == selectedMode.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (isSelected) Color(0xFF1D2808) else Color.Transparent)
                            .clickable { onSelectMode(selectedMode.id) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = selectedMode.label,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                } else if (selectedMode != null) {
                    for (m in models) {
                        val isSelected = d.activeMode == selectedMode.id &&
                            (d.activeModelId == m.id || (d.activeModelId.isBlank() && m == models.first()))
                        val cleanLabel = m.label
                            .replace(" (Antigravity)", "")
                            .replace(" (Claude Code)", "")
                            .trim()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (isSelected) Color(0xFF1D2808) else Color.Transparent)
                                .clickable { onSelectModel(selectedMode.id, m.id) }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = cleanLabel,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (isSelected) {
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
