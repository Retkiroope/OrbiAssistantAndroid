package com.example.orbi.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orbi.OrbiViewModel

private enum class OrbiDestination { CHAT, CHATS, USAGE, SETTINGS }

@Composable
fun OrbiApp(
    vm: OrbiViewModel,
    withMic: (() -> Unit) -> Boolean,
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val pc = state.pcRemote
    val isPcMode = pc.isActive
    val lang = if (isPcMode) pc.lang else state.lang
    var destination by remember { mutableStateOf(OrbiDestination.CHAT) }
    var showModelSheet by remember { mutableStateOf(false) }
    var showPcConnectSheet by remember { mutableStateOf(false) }
    var showPcModelSheet by remember { mutableStateOf(false) }
    var showPcChatsSheet by remember { mutableStateOf(false) }

    LaunchedEffect(state.openChatNonce) {
        if (state.openChatNonce > 0) {
            destination = OrbiDestination.CHAT
        }
    }

    BackHandler(enabled = destination != OrbiDestination.CHAT) {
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
                            onAddAttachments = vm::addAttachments,
                            onRemoveAttachment = vm::removePendingAttachment,
                            onReplaceDraftWord = vm::replaceDraftWord,
                            onUndoAutoFixedWord = vm::undoAutoFixedWord,
                            onCancelTimer = { timerId ->
                                if (isPcMode) {
                                    val label = pc.timers.firstOrNull { it.id == timerId }?.label ?: timerId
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
                                if (isPcMode) showPcModelSheet = true else showModelSheet = true
                            },
                            onOpenChats = {
                                if (isPcMode) {
                                    showPcChatsSheet = true
                                } else {
                                    vm.refreshChats()
                                    destination = OrbiDestination.CHATS
                                }
                            },
                            onOpenUsage = { destination = OrbiDestination.USAGE },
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
                            engine = vm.engine,
                            showBack = !useRail,
                            onUpdateSettings = vm::updateSettings,
                            onSaveKey = vm::saveKey,
                            onSaveVertexJson = vm::saveVertexServiceAccountJson,
                            onImportVertexUri = vm::importVertexServiceAccountUri,
                            onTestVertex = vm::testVertexCredentials,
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
                                vm.pickModel(com.example.orbi.core.Provider.LOCAL, modelId)
                            },
                            onDownloadLocalModel = vm::downloadLocalModel,
                            onCancelLocalDownload = vm::cancelLocalDownload,
                            onImportLocalModelUri = vm::importLocalModelUri,
                            onDeleteLocalModel = vm::deleteLocalModel,
                            onUnloadLocalModel = vm::unloadLocalModel,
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
