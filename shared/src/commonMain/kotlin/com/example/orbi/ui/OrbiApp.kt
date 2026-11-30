package com.example.orbi.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
    val isDesktopBridge = !isPcMode && state.desktop.bridgeConnected && state.desktop.modes.isNotEmpty()
    val lang = if (isPcMode) pc.lang else state.lang
    var destination by remember { mutableStateOf(OrbiDestination.CHAT) }
    var showModelSheet by remember { mutableStateOf(false) }
    var showDesktopModelSheet by remember { mutableStateOf(false) }
    var showPcConnectSheet by remember { mutableStateOf(false) }
    var showPcModelSheet by remember { mutableStateOf(false) }
    var showPcChatsSheet by remember { mutableStateOf(false) }

    LaunchedEffect(state.openChatNonce) {
        if (state.openChatNonce > 0) {
            destination = OrbiDestination.CHAT
        }
    }

    LaunchedEffect(state.desktop.requestedDestinationNonce) {
        if (state.desktop.requestedDestinationNonce > 0) {
            when (state.desktop.requestedDestination) {
                "settings" -> destination = OrbiDestination.SETTINGS
                "chats" -> destination = OrbiDestination.CHATS
                "usage" -> destination = OrbiDestination.USAGE
                "chat" -> destination = OrbiDestination.CHAT
            }
        }
    }

    PlatformBackHandler(enabled = destination != OrbiDestination.CHAT) {
        destination = OrbiDestination.CHAT
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        val useRail = maxWidth >= 640.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (useRail) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxHeight(),
                ) {
                    val items = listOf(
                        Triple(OrbiDestination.CHAT, lang.t("Chat", "Chat"), Icons.Filled.ChatBubble to Icons.Outlined.ChatBubbleOutline),
                        Triple(OrbiDestination.CHATS, lang.t("History", "Historia"), Icons.Filled.History to Icons.Outlined.History),
                        Triple(OrbiDestination.USAGE, lang.t("Usage", "Käyttö"), Icons.Filled.BarChart to Icons.Outlined.BarChart),
                        Triple(OrbiDestination.SETTINGS, lang.t("Settings", "Asetukset"), Icons.Filled.Settings to Icons.Outlined.Settings),
                    )
                    for ((dest, label, icons) in items) {
                        val selected = destination == dest
                        NavigationRailItem(
                            selected = selected,
                            onClick = {
                                if (dest == OrbiDestination.CHATS) {
                                    if (isPcMode) {
                                        showPcChatsSheet = true
                                        return@NavigationRailItem
                                    }
                                    vm.refreshChats()
                                }
                                if (dest == OrbiDestination.USAGE) vm.desktopRefreshUsage()
                                if (dest == OrbiDestination.SETTINGS) vm.refreshPlatformStatus()
                                destination = dest
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) icons.first else icons.second,
                                    contentDescription = label,
                                )
                            },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                AnimatedContent(
                    targetState = destination,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "orbi_nav",
                ) { current ->
                    when (current) {
                        OrbiDestination.CHAT -> ChatScreen(
                            state = state,
                            showNavIconsInHeader = !useRail,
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
                                    isDesktopBridge -> showDesktopModelSheet = true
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
                                vm.desktopRefreshUsage()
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
                        )

                        OrbiDestination.CHATS -> ChatsScreen(
                            state = state,
                            showBack = !useRail,
                            onOpenChat = vm::openChat,
                            onDeleteChat = vm::deleteChat,
                            onNewChat = vm::newChat,
                            onBack = { destination = OrbiDestination.CHAT },
                        )

                        OrbiDestination.USAGE -> UsageScreen(
                            state = state,
                            showBack = !useRail,
                            onUpdateSettings = vm::updateSettings,
                            onResetMonthCounter = vm::resetMonthlyCreditCounter,
                            onNewChat = vm::newChat,
                            onBack = { destination = OrbiDestination.CHAT },
                        )

                        OrbiDestination.SETTINGS -> SettingsScreen(
                            state = state,
                            controller = vm,
                            showBack = !useRail,
                            onUpdateSettings = vm::updateSettings,
                            onSaveKey = vm::saveKey,
                            onSaveVertexJson = vm::saveVertexServiceAccountJson,
                            onImportVertexRef = vm::importVertexServiceAccountRef,
                            onTestVertex = vm::testVertexCredentials,
                            onTestGeminiKey = { vm.testGeminiKeyAndFetchModels() },
                            onOpenModelPicker = {
                                if (isDesktopBridge) showDesktopModelSheet = true else showModelSheet = true
                            },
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
    }

    if (showModelSheet) {
        ModelPickerSheet(
            state = state,
            onSelectModel = vm::pickModel,
            onToggleFreeOnly = vm::setFreeOnly,
            onFetchLiveModels = vm::fetchLiveProviderModels,
            onOpenSettings = {
                vm.refreshPlatformStatus()
                destination = OrbiDestination.SETTINGS
            },
            onDismiss = { showModelSheet = false },
        )
    }

    if (showDesktopModelSheet && isDesktopBridge) {
        val syntheticPc = PcRemoteUiState(
            isActive = true,
            mode = state.desktop.activeMode,
            modes = state.desktop.modes,
            model = state.desktop.activeModelId,
            modelLabel = state.desktop.activeModelLabel,
            lang = lang,
        )
        PcRemoteModelSheet(
            pc = syntheticPc,
            lang = lang,
            onSelectMode = vm::desktopSelectHostMode,
            onSelectModel = vm::desktopSelectHostModel,
            onDismiss = { showDesktopModelSheet = false },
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
            onNewChat = vm::pcNewChat,
            onOpenChat = vm::pcOpenSavedChat,
            onDeleteChat = vm::pcDeleteSavedChat,
            onDismiss = { showPcChatsSheet = false },
        )
    }
}
