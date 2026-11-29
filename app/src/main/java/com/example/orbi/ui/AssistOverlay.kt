package com.example.orbi.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orbi.LiveStep
import com.example.orbi.OrbState
import com.example.orbi.OrbiEngine
import com.example.ui.theme.OrbiThemeTokens
import kotlinx.coroutines.delay

/**
 * Moveable floating assistant overlay:
 * - Drag anywhere via the top handle / header bar.
 * - When Review Speech is ON, displays what you said WITHOUT opening the keyboard automatically.
 * - Tapping the Pencil icon explicitly enters edit mode, raises the popup above the keyboard,
 *   and lets you fix misheard words so Orbi's SpeechLearner learns them when you press Send.
 */
@Composable
fun AssistChipOverlay(
    engine: OrbiEngine,
    onRequestFocusable: (Boolean) -> Unit,
    onDrag: (Float, Float) -> Unit,
    onClose: () -> Unit,
    onOpenApp: () -> Unit,
) {
    val state by engine.uiState.collectAsStateWithLifecycle()
    val lang = state.lang
    val ext = OrbiThemeTokens.extended
    val keyboard = LocalSoftwareKeyboardController.current

    val isReviewing = state.settings.reviewSpeech &&
        state.orb == OrbState.READY &&
        state.draft.isNotBlank() &&
        state.currentAssistAnswer.isNullOrEmpty()

    // Never auto-open editor! Only open when user explicitly taps the Pencil icon.
    var isEditing by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    // Exit edit mode if voice listening or thinking starts
    LaunchedEffect(state.orb) {
        if (state.orb != OrbState.READY && isEditing) {
            isEditing = false
        }
    }

    LaunchedEffect(isEditing) {
        onRequestFocusable(isEditing)
        if (isEditing) {
            delay(80)
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
        } else {
            keyboard?.hide()
        }
    }

    DisposableEffect(Unit) {
        onDispose { onRequestFocusable(false) }
    }

    val borderColor = when {
        state.isScreenControlling -> MaterialTheme.colorScheme.primary
        state.orb == OrbState.THINKING -> ext.thinking
        state.orb == OrbState.SPEAKING -> ext.speaking
        else -> MaterialTheme.colorScheme.primary
    }

    val pulseTransition = rememberInfiniteTransition(label = "control_pulse")
    val liveDotAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "live_dot_alpha",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.97f))
                .border(
                    width = if (state.isScreenControlling) 2.dp else 1.5.dp,
                    color = borderColor.copy(alpha = if (state.isScreenControlling) 0.95f else 0.85f),
                    shape = RoundedCornerShape(24.dp),
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Subtle centered drag pill + draggable header bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            onDrag(dragAmount.x, dragAmount.y)
                        }
                    }
                    .testTag("overlay_drag_header"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.outline)
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.DragIndicator,
                        contentDescription = lang.t("Drag to move popup", "Vedä siirtääksesi ikkunaa"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    OrbiCoreCanvas(
                        state = state.orb,
                        size = 26.dp,
                        rmsLevel = state.rmsLevel,
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                isEditing -> lang.t("Edit speech", "Muokkaa puhetta")
                                isReviewing -> lang.t("Check before sending", "Tarkista ennen lähetystä")
                                state.isScreenControlling -> lang.t("Controlling screen", "Ohjaa näyttöä")
                                state.orb == OrbState.LISTENING -> lang.t("Listening…", "Kuunnellaan…")
                                state.orb == OrbState.THINKING -> state.status.ifBlank { lang.t("Thinking…", "Mietitään…") }
                                state.orb == OrbState.SPEAKING -> lang.t("Speaking…", "Puhutaan…")
                                else -> "ORBI"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = borderColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isEditing && state.draftFromSpeech) {
                            Text(
                                text = lang.t("Your edit teaches Orbi automatically", "Muokkauksesi opettaa Orbia automaattisesti"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else if (state.isScreenControlling) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.testTag("overlay_screen_control_badge"),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .alpha(liveDotAlpha)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                                Text(
                                    text = state.status.ifBlank {
                                        state.screenControlAction
                                            ?: lang.t("Live automation active", "Näytönohjaus käynnissä")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // Dedicated Open App icon button
                    IconButton(
                        onClick = {
                            isEditing = false
                            onOpenApp()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("overlay_open_app_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = lang.t("Open Orbi app", "Avaa Orbi-sovellus"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    IconButton(
                        onClick = {
                            isEditing = false
                            onClose()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("overlay_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = lang.t("Close overlay", "Sulje ikkuna"),
                            tint = borderColor,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // Active countdown timers & delayed actions chip row
            if (state.activeTimers.isNotEmpty()) {
                FloatingTimersRow(
                    timers = state.activeTimers,
                    onCancelTimer = engine::cancelTimer,
                )
            }

            // Indicator when continuing a previously saved assistant chat
            if (state.assistChatSaved && !state.assistChatTitle.isNullOrBlank() && state.currentAssistAnswer.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f))
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.BookmarkAdded,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "${lang.t("Continuing", "Jatketaan")}: ${state.assistChatTitle}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { engine.detachAssistChat() }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("overlay_detach_chat_button"),
                    ) {
                        Text(
                            text = lang.t("New", "Uusi"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // Learned speech feedback badge
            state.lastLearnedBanner?.let { learned ->
                Text(
                    text = "✦ $learned",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }

            // Content section:
            // 1. Explicit Edit Mode (only after user taps Pencil icon)
            // 2. Review Mode (shows spoken text + Pencil Edit + Send + Mic, NO auto-keyboard!)
            // 3. Listening / Thinking / Answer view (with Pencil button to type/edit + Mic/Stop)
            if (isEditing) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = state.draft,
                        onValueChange = { engine.updateDraft(it) },
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester)
                            .testTag("overlay_draft_input"),
                        maxLines = 4,
                        placeholder = {
                            Text(
                                text = lang.t("Edit or type command…", "Muokkaa tai kirjoita komento…"),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (state.draft.isNotBlank()) {
                                    isEditing = false
                                    engine.sendDraft()
                                }
                            }
                        ),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            cursorColor = MaterialTheme.colorScheme.primary,
                        ),
                    )

                    IconButton(
                        onClick = { isEditing = false },
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .testTag("overlay_cancel_edit_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = lang.t("Cancel edit", "Peruuta muokkaus"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    IconButton(
                        onClick = {
                            if (state.draft.isNotBlank()) {
                                isEditing = false
                                engine.sendDraft()
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .testTag("overlay_send_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = lang.t("Send", "Lähetä"),
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            } else if (isReviewing) {
                // Tap-a-Word review box (blue uncertain words, green auto-fixed words, optional hands-free Send/Cancel)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TapWordReviewBox(
                        tokens = state.draftTokens,
                        fallbackText = state.draft,
                        confirmListening = state.confirmListening,
                        lang = lang,
                        onReplaceWord = engine::replaceDraftWord,
                        onUndoLearnedWord = engine::undoAutoFixedWord,
                        modifier = Modifier.weight(1f),
                    )

                    // Pencil icon -> stops hands-free confirm, opens keyboard & raises popup above keyboard
                    IconButton(
                        onClick = {
                            engine.stopConfirmListening()
                            isEditing = true
                        },
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), CircleShape)
                            .testTag("overlay_pencil_edit_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = lang.t("Edit text", "Muokkaa tekstiä"),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    // Send immediately
                    IconButton(
                        onClick = { engine.sendDraft() },
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .testTag("overlay_review_send_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = lang.t("Send", "Lähetä"),
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            } else {
                val showLiveSteps = state.orb == OrbState.THINKING && state.liveSteps.isNotEmpty()
                val bodyText = when {
                    state.orb == OrbState.LISTENING && state.draft.isNotBlank() -> state.draft
                    !state.currentAssistAnswer.isNullOrBlank() -> state.currentAssistAnswer!!
                    state.status.isNotBlank() -> state.status
                    else -> lang.t("Tap mic to speak, or tap pencil to type.", "Puhu mikrofonilla tai kirjoita kynäkuvakkeesta.")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (showLiveSteps) {
                        OverlayLiveStepsFeed(
                            steps = state.liveSteps,
                            isScreenControlling = state.isScreenControlling,
                            liveDotAlpha = liveDotAlpha,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(max = 150.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Text(
                                text = bodyText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    if (state.orb == OrbState.READY) {
                        IconButton(
                            onClick = {
                                engine.stopConfirmListening()
                                isEditing = true
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .testTag("overlay_pencil_edit_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = lang.t("Type or edit", "Kirjoita tai muokkaa"),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }

                    val busy = state.orb == OrbState.LISTENING || state.orb == OrbState.THINKING || state.orb == OrbState.SPEAKING
                    val stopBg = if (state.isScreenControlling) {
                        MaterialTheme.colorScheme.error
                    } else {
                        borderColor
                    }
                    val stopFg = if (state.isScreenControlling) {
                        MaterialTheme.colorScheme.onError
                    } else {
                        MaterialTheme.colorScheme.onPrimary
                    }
                    IconButton(
                        onClick = {
                            if (busy) engine.stop() else engine.talkStart()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (busy) stopBg else MaterialTheme.colorScheme.primaryContainer)
                            .testTag("overlay_mic_toggle_button"),
                    ) {
                        Icon(
                            imageVector = if (busy) Icons.Filled.Stop else Icons.Filled.Mic,
                            contentDescription = if (busy) lang.t("Stop", "Pysäytä") else lang.t("Speak", "Puhu"),
                            tint = if (busy) stopFg else MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                // Compact row of most-used instant commands on Home button / popup start
                if (state.currentAssistAnswer.isNullOrBlank() &&
                    state.orb != OrbState.THINKING &&
                    state.rankedQuickCommands.isNotEmpty()
                ) {
                    val topPopupCommands = state.rankedQuickCommands.take(5)
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                    ) {
                        itemsIndexed(topPopupCommands, key = { _, item -> item.key }) { idx, cmd ->
                            Row(
                                modifier = Modifier
                                    .widthIn(max = 152.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f))
                                    .border(
                                        width = 1.dp,
                                        color = if (cmd.isCustom) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                        } else {
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    .clickable { engine.runQuickCommandFromAssist(cmd.prompt) }
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                                    .testTag("overlay_quick_chip_$idx"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (cmd.isCustom) {
                                    Icon(
                                        imageVector = Icons.Filled.Bolt,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                                Text(
                                    text = cmd.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Redirect to real AI button whenever OrbiTools handled the prompt
                val orbiToolsPrompt = state.lastOrbiToolsPrompt
                if (!state.currentAssistAnswer.isNullOrBlank() &&
                    state.orb != OrbState.THINKING &&
                    state.lastAnswerWasOrbiTools &&
                    !orbiToolsPrompt.isNullOrBlank()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                    RoundedCornerShape(12.dp),
                                )
                                .clickable { engine.askAiInstead(orbiToolsPrompt) }
                                .padding(horizontal = 11.dp, vertical = 7.dp)
                                .testTag("overlay_ask_ai_instead_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = lang.t("Ask AI instead", "Kysy tekoälyltä"),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = lang.t("Ask AI instead", "Kysy AI:lta"),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            text = lang.t("Handled locally by OrbiTools", "Suoritettu paikallisesti (OrbiTools)"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Save option after Orbi answers (ephemeral by default; X closes without saving)
                if (!state.currentAssistAnswer.isNullOrBlank() &&
                    state.orb != OrbState.THINKING &&
                    state.assistHasTurns
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!state.assistChatSaved) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                                        RoundedCornerShape(12.dp),
                                    )
                                    .clickable { engine.saveAssistChat() }
                                    .padding(horizontal = 11.dp, vertical = 7.dp)
                                    .testTag("overlay_save_chat_button"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.BookmarkAdd,
                                    contentDescription = lang.t("Save chat", "Tallenna keskustelu"),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = lang.t("Save chat", "Tallenna"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Text(
                                text = lang.t("Close (×) to discard", "Sulje (×) hylätäksesi"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.BookmarkAdded,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = lang.t(
                                    "Saved · next voice continues here",
                                    "Tallennettu · seuraava puhe jatkaa",
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { engine.detachAssistChat() }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                                    .testTag("overlay_new_assist_chat_button"),
                            ) {
                                Text(
                                    text = lang.t("New", "Uusi"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverlayLiveStepsFeed(
    steps: List<LiveStep>,
    isScreenControlling: Boolean,
    liveDotAlpha: Float,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    LaunchedEffect(steps.size) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    val visibleSteps = steps.takeLast(5)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            .border(
                width = 1.dp,
                color = if (isScreenControlling) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                },
                shape = RoundedCornerShape(14.dp),
            )
            .heightIn(max = 124.dp)
            .verticalScroll(scrollState)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("overlay_live_steps_feed"),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        visibleSteps.forEachIndexed { idx, step ->
            val isCurrent = idx == visibleSteps.lastIndex
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (isCurrent) {
                    if (isScreenControlling) {
                        Icon(
                            imageVector = Icons.Filled.TouchApp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(14.dp)
                                .alpha(liveDotAlpha),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .alpha(liveDotAlpha)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                } else {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                        modifier = Modifier.size(13.dp),
                    )
                }
                Text(
                    text = step.label,
                    style = if (isCurrent) {
                        MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                    } else {
                        MaterialTheme.typography.bodySmall
                    },
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

