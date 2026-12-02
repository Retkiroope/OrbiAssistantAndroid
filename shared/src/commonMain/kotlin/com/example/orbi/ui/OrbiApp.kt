package com.example.orbi.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.example.orbi.OrbiController
import com.example.orbi.core.Provider
import com.example.orbi.remote.PcRemoteUiState

private enum class OrbiDestination { CHAT, CHATS, USAGE, SETTINGS }

@Composable
fun OrbiApp(
    vm: OrbiController,
    withMic: (() -> Unit) -> Boolean,
) {
    val state by vm.uiState.collectAsState()
    val pc = state.pcRemote
    val isPcMode = pc.isActive
    val isDesktopApp = state.desktop.isDesktopApp
    val isDesktopBridge = !isPcMode && state.desktop.bridgeConnected && state.desktop.modes.isNotEmpty()
    val lang = if (isPcMode) pc.lang else state.lang

    // Android phone navigation
    var destination by remember { mutableStateOf(OrbiDestination.CHAT) }

    // Windows Desktop right-side split panel state (chat always remains visible on the left!)
    var sideOpen by remember { mutableStateOf(false) }
    var sideTab by remember { mutableStateOf(DesktopPanelTab.SETTINGS) }
    var settingsSubTab by remember { mutableStateOf(DesktopSettingsSubTab.GENERAL) }

    var showModelSheet by remember { mutableStateOf(false) }
    var showDesktopModelSheet by remember { mutableStateOf(false) }
    var showPcConnectSheet by remember { mutableStateOf(false) }
    var showPcModelSheet by remember { mutableStateOf(false) }
    var showPcChatsSheet by remember { mutableStateOf(false) }

    fun toggleDesktopPanel(tab: DesktopPanelTab, sub: DesktopSettingsSubTab? = null) {
        if (sub != null) {
            settingsSubTab = sub
            sideTab = tab
            sideOpen = true
        } else if (sideOpen && sideTab == tab) {
            sideOpen = false
        } else {
            sideTab = tab
            sideOpen = true
        }
    }

    LaunchedEffect(state.openChatNonce) {
        if (state.openChatNonce > 0) {
            destination = OrbiDestination.CHAT
        }
    }

    LaunchedEffect(state.desktop.requestedDestinationNonce) {
        if (state.desktop.requestedDestinationNonce > 0) {
            val req = state.desktop.requestedDestination.orEmpty()
            if (isDesktopApp) {
                when (req) {
                    "settings" -> {
                        sideTab = DesktopPanelTab.SETTINGS
                        sideOpen = true
                    }
                    "settings_ai" -> {
                        settingsSubTab = DesktopSettingsSubTab.AI
                        sideTab = DesktopPanelTab.SETTINGS
                        sideOpen = true
                    }
                    "settings_voice" -> {
                        settingsSubTab = DesktopSettingsSubTab.VOICE
                        sideTab = DesktopPanelTab.SETTINGS
                        sideOpen = true
                    }
                    "settings_quick" -> {
                        settingsSubTab = DesktopSettingsSubTab.QUICK
                        sideTab = DesktopPanelTab.SETTINGS
                        sideOpen = true
                    }
                    "chats" -> {
                        sideTab = DesktopPanelTab.CHATS
                        sideOpen = true
                    }
                    "usage" -> {
                        sideTab = DesktopPanelTab.USAGE
                        sideOpen = true
                    }
                    "steps" -> {
                        sideTab = DesktopPanelTab.STEPS
                        sideOpen = true
                    }
                    "home" -> {
                        sideTab = DesktopPanelTab.HOME
                        sideOpen = true
                    }
                    "remote" -> {
                        sideTab = DesktopPanelTab.REMOTE
                        sideOpen = true
                    }
                    "watch" -> {
                        sideTab = DesktopPanelTab.WATCH
                        sideOpen = true
                    }
                    "close_panel", "chat" -> {
                        sideOpen = false
                    }
                }
            } else {
                when (req) {
                    "settings" -> destination = OrbiDestination.SETTINGS
                    "chats" -> destination = OrbiDestination.CHATS
                    "usage" -> destination = OrbiDestination.USAGE
                    "chat" -> destination = OrbiDestination.CHAT
                }
            }
        }
    }

    PlatformBackHandler(enabled = if (isDesktopApp) sideOpen else destination != OrbiDestination.CHAT) {
        if (isDesktopApp) sideOpen = false else destination = OrbiDestination.CHAT
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .onPreviewKeyEvent { ev ->
                if (isDesktopApp && sideOpen && ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                    sideOpen = false
                    true
                } else {
                    false
                }
            },
    ) {
        if (isDesktopApp) {
            // =========================================================================
            // WINDOWS MAIN APP SPLIT COCKPIT: Wide Responsive Chat + Right Side Panel
            // =========================================================================
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (sideOpen) 8.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    ChatScreen(
                        state = state,
                        showNavIconsInHeader = true,
                        activeDesktopPanelTab = if (sideOpen) sideTab else null,
                        withMic = withMic,
                        onUpdateDraft = vm::updateDraft,
                        onAddAttachmentRefs = vm::addAttachmentRefs,
                        onRemoveAttachment = vm::removePendingAttachment,
                        onReplaceDraftWord = vm::replaceDraftWord,
                        onUndoAutoFixedWord = vm::undoAutoFixedWord,
                        onCancelTimer = vm::cancelTimer,
                        onRemoveQueuedPrompt = vm::removeQueuedPrompt,
                        onSendDraft = vm::sendDraft,
                        onQuickCommand = { vm.send(it, spoken = false) },
                        onAskAiInstead = vm::askAiInstead,
                        onNewChat = vm::newChat,
                        onStop = vm::stop,
                        onTalkStart = vm::talkStart,
                        onTalkEnd = vm::talkEnd,
                        onSpeakTurn = vm::speakTurn,
                        onToggleLang = vm::toggleLang,
                        onToggleVoice = vm::toggleVoice,
                        onDismissLearned = vm::clearLearnedBanner,
                        onOpenModelPicker = {
                            if (!isDesktopBridge) showModelSheet = true
                        },
                        onOpenChats = { toggleDesktopPanel(DesktopPanelTab.CHATS) },
                        onOpenUsage = { toggleDesktopPanel(DesktopPanelTab.USAGE) },
                        onOpenSettings = { toggleDesktopPanel(DesktopPanelTab.SETTINGS) },
                        onOpenDesktopTab = { tab, sub -> toggleDesktopPanel(tab, sub) },
                        onOpenCompactPopup = vm::desktopOpenCompactPopup,
                        onOpenPcRemote = { toggleDesktopPanel(DesktopPanelTab.REMOTE) },
                        onPcReconnect = { vm.pcReconnectSaved() },
                        onPcDisconnect = vm::pcDisconnect,
                        onPcRespondConfirm = vm::pcRespondConfirm,
                        onPcQuickSend = vm::pcSendMessage,
                        onToggleDesktopAlwaysOnTop = vm::desktopToggleAlwaysOnTop,
                        onRespondDesktopConfirm = vm::desktopRespondConfirm,
                        onSelectDesktopMode = vm::desktopSelectHostMode,
                        onSelectDesktopModel = vm::desktopSelectHostModel,
                    )
                }

                AnimatedVisibility(
                    visible = sideOpen,
                    enter = slideInHorizontally(tween(180)) { it / 2 } + fadeIn(tween(140)),
                    exit = slideOutHorizontally(tween(150)) { it / 2 } + fadeOut(tween(100)),
                ) {
                    DesktopSidePanel(
                        state = state,
                        controller = vm,
                        activeTab = sideTab,
                        settingsSubTab = settingsSubTab,
                        onSelectTab = { sideTab = it },
                        onSelectSettingsSubTab = { settingsSubTab = it },
                        onOpenModelPicker = {
                            if (!isDesktopBridge) showModelSheet = true
                        },
                        onClose = { sideOpen = false },
                        modifier = Modifier
                            .width(480.dp)
                            .fillMaxHeight(),
                    )
                }
            }
        } else if (state.license.isLocked) {
            OrbiLicenseGateScreen(
                license = state.license,
                lang = state.lang,
                onActivate = vm::activateLicense,
                onRefresh = vm::refreshLicense,
            )
        } else {
            // =========================================================================
            // ANDROID PHONE NAVIGATION (Full-screen destinations)
            // =========================================================================
            AnimatedContent(
                targetState = destination,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "orbi_android_nav",
                modifier = Modifier.fillMaxSize(),
            ) { current ->
                when (current) {
                    OrbiDestination.CHAT -> ChatScreen(
                        state = state,
                        showNavIconsInHeader = true,
                        withMic = withMic,
                        onUpdateDraft = vm::updateDraft,
                        onAddAttachmentRefs = vm::addAttachmentRefs,
                        onRemoveAttachment = vm::removePendingAttachment,
                        onReplaceDraftWord = vm::replaceDraftWord,
                        onUndoAutoFixedWord = vm::undoAutoFixedWord,
                        onCancelTimer = { timerId ->
                            if (isPcMode) {
                                val label = pc.timers.firstOrNull { it.id == timerId }?.cancelLabel ?: timerId
                                vm.pcCancelTimer(label)
                            } else {
                                vm.cancelTimer(timerId)
                            }
                        },
                        onRemoveQueuedPrompt = { queueId ->
                            if (isPcMode) {
                                val idx = queueId.removePrefix("pc_q_").toIntOrNull()
                                if (idx != null) vm.pcRemoveQueueItem(idx)
                            } else {
                                vm.removeQueuedPrompt(queueId)
                            }
                        },
                        onSendDraft = vm::sendDraft,
                        onQuickCommand = { vm.send(it, spoken = false) },
                        onAskAiInstead = vm::askAiInstead,
                        onNewChat = { if (isPcMode) vm.pcNewChat() else vm.newChat() },
                        onStop = vm::stop,
                        onTalkStart = vm::talkStart,
                        onTalkEnd = vm::talkEnd,
                        onSpeakTurn = { text -> if (isPcMode) vm.pcSpeak(text) else vm.speakTurn(text) },
                        onToggleLang = { if (isPcMode) vm.pcToggleLanguage() else vm.toggleLang() },
                        onToggleVoice = { if (isPcMode) vm.pcToggleMute() else vm.toggleVoice() },
                        onDismissLearned = vm::clearLearnedBanner,
                        onOpenModelPicker = {
                            when {
                                isPcMode -> showPcModelSheet = true
                                else -> showModelSheet = true
                            }
                        },
                        onOpenChats = {
                            if (isPcMode) {
                                showPcChatsSheet = true
                            } else {
                                vm.refreshChats()
                                destination = OrbiDestination.CHATS
                            }
                        },
                        onOpenUsage = {
                            destination = OrbiDestination.USAGE
                        },
                        onOpenSettings = {
                            vm.refreshPlatformStatus()
                            destination = OrbiDestination.SETTINGS
                        },
                        onOpenPcRemote = {
                            vm.pcClearFeedback()
                            showPcConnectSheet = true
                        },
                        onPcReconnect = { vm.pcReconnectSaved() },
                        onPcDisconnect = vm::pcDisconnect,
                        onPcRespondConfirm = vm::pcRespondConfirm,
                        onPcQuickSend = vm::pcSendMessage,
                        onToggleDesktopAlwaysOnTop = vm::desktopToggleAlwaysOnTop,
                        onRespondDesktopConfirm = vm::desktopRespondConfirm,
                        onSelectDesktopMode = vm::desktopSelectHostMode,
                        onSelectDesktopModel = vm::desktopSelectHostModel,
                    )

                    OrbiDestination.CHATS -> ChatsScreen(
                        state = state,
                        showBack = true,
                        onOpenChat = vm::openChat,
                        onDeleteChat = vm::deleteChat,
                        onNewChat = vm::newChat,
                        onBack = { destination = OrbiDestination.CHAT },
                    )

                    OrbiDestination.USAGE -> UsageScreen(
                        state = state,
                        showBack = true,
                        onUpdateSettings = vm::updateSettings,
                        onResetMonthCounter = vm::resetMonthlyCreditCounter,
                        onNewChat = vm::newChat,
                        onBack = { destination = OrbiDestination.CHAT },
                    )

                    OrbiDestination.SETTINGS -> SettingsScreen(
                        state = state,
                        controller = vm,
                        showBack = true,
                        onUpdateSettings = vm::updateSettings,
                        onSaveKey = vm::saveKey,
                        onTestGeminiKey = { vm.testGeminiKeyAndFetchModels() },
                        onOpenModelPicker = { showModelSheet = true },
                        onTestVoice = vm::testVoice,
                        onAddNote = vm::addManualNote,
                        onRemoveNote = vm::removeNote,
                        onAddSpeechRule = vm::addSpeechRule,
                        onRemoveSpeechRule = vm::removeSpeechRule,
                        onSaveCustomCommand = vm::saveCustomCommand,
                        onRemoveCustomCommand = vm::removeCustomCommand,
                        onRunCustomCommand = { trigger ->
                            destination = OrbiDestination.CHAT
                            vm.send(trigger, spoken = false)
                        },
                        onSetLocalAiEnabled = vm::setLocalAiEnabled,
                        onSelectLocalModel = { modelId ->
                            vm.pickModel(Provider.LOCAL, modelId)
                        },
                        onDownloadLocalModel = vm::downloadLocalModel,
                        onCancelLocalDownload = vm::cancelLocalDownload,
                        onImportLocalModelRef = vm::importLocalModelRef,
                        onDeleteLocalModel = vm::deleteLocalModel,
                        onUnloadLocalModel = vm::unloadLocalModel,
                        onOpenAccessibilitySettings = vm::openAccessibilitySettings,
                        onTestOrRequestOverlay = vm::testOrRequestOverlay,
                        onBack = { destination = OrbiDestination.CHAT },
                    )
                }
            }
        }
    }

    if (showModelSheet) {
        ModelPickerSheet(
            state = state,
            onSelectModel = vm::pickModel,
            onToggleFreeOnly = vm::setFreeOnly,
            onFetchLiveModels = vm::fetchLiveProviderModels,
            onSelectThinkingLevel = vm::setThinkingLevel,
            onOpenSettings = {
                vm.refreshPlatformStatus()
                if (isDesktopApp) {
                    settingsSubTab = DesktopSettingsSubTab.AI
                    sideTab = DesktopPanelTab.SETTINGS
                    sideOpen = true
                } else {
                    destination = OrbiDestination.SETTINGS
                }
            },
            onDismiss = { showModelSheet = false },
        )
    }

    if (showPcConnectSheet) {
        PcRemoteConnectSheet(
            pc = pc,
            lang = lang,
            onPing = vm::pcPing,
            onPairAndConnect = { url, pin ->
                vm.pcPairAndConnect(url, pin) {
                    showPcConnectSheet = false
                    destination = OrbiDestination.CHAT
                }
            },
            onReconnectSaved = {
                vm.pcReconnectSaved {
                    showPcConnectSheet = false
                    destination = OrbiDestination.CHAT
                }
            },
            onDisconnect = vm::pcDisconnect,
            onClearFeedback = vm::pcClearFeedback,
            onDismiss = { showPcConnectSheet = false },
        )
    }

    if (showPcModelSheet && isPcMode) {
        PcRemoteModelSheet(
            pc = pc,
            lang = lang,
            onSelectMode = vm::pcSetMode,
            onSelectModel = vm::pcSetModel,
            onDismiss = { showPcModelSheet = false },
        )
    }

    if (showPcChatsSheet && isPcMode) {
        PcRemoteChatsSheet(
            pc = pc,
            lang = lang,
            onRefresh = vm::pcRefreshSavedChats,
            onOpenChat = { id ->
                vm.pcOpenSavedChat(id)
                showPcChatsSheet = false
            },
            onDeleteChat = vm::pcDeleteSavedChat,
            onNewChat = {
                vm.pcNewChat()
                showPcChatsSheet = false
            },
            onDismiss = { showPcChatsSheet = false },
        )
    }

    if (!state.settings.onboardingCompleted && !state.license.isLocked) {
        OrbiWelcomeWizardDialog(
            state = state,
            onUpdateSettings = vm::updateSettings,
            onOpenAccessibilitySettings = vm::openAccessibilitySettings,
            onTestOrRequestOverlay = vm::testOrRequestOverlay,
            onRunStarterCommand = { cmd -> vm.send(cmd, spoken = false) },
            onFinish = {
                vm.updateSettings(state.settings.copy(onboardingCompleted = true))
            },
        )
    }
}
