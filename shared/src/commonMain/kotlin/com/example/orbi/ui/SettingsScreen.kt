package com.example.orbi.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.orbi.OrbiController
import com.example.orbi.OrbiUiState
import com.example.orbi.core.Lang
import com.example.orbi.core.Models
import com.example.orbi.core.Provider
import com.example.orbi.core.SystemPrompt
import com.example.orbi.data.Settings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    state: OrbiUiState,
    controller: OrbiController,
    showBack: Boolean,
    onUpdateSettings: (Settings) -> Unit,
    onSaveKey: (Provider, String, Int) -> Unit,
    onTestGeminiKey: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onTestVoice: () -> Unit,
    onAddNote: (String) -> Unit,
    onRemoveNote: (Int) -> Unit,
    onAddSpeechRule: (String, String) -> Boolean,
    onRemoveSpeechRule: (String) -> Unit,
    onSaveCustomCommand: (String, String, String?) -> Boolean,
    onRemoveCustomCommand: (String) -> Unit,
    onRunCustomCommand: (String) -> Unit,
    onSetLocalAiEnabled: (Boolean) -> Unit,
    onSelectLocalModel: (String) -> Unit,
    onDownloadLocalModel: (String) -> Unit,
    onCancelLocalDownload: () -> Unit,
    onImportLocalModelRef: (String) -> Unit,
    onDeleteLocalModel: (String) -> Unit,
    onUnloadLocalModel: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onTestOrRequestOverlay: () -> Unit,
    onBack: () -> Unit,
) {
    val s = state.settings
    val l = state.lang
    val ext = OrbiThemeTokens.extended
    var activeTab by rememberSaveable { mutableStateOf(SettingsTab.GENERAL) }
    val missingAnyCloudKey = !state.hasGeminiKey1 &&
        !state.hasGeminiKey2 &&
        !state.hasOpenRouterKey &&
        !state.hasClaudeKey

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        ScreenHeader(
            title = l.t("Settings", "Asetukset"),
            showBack = showBack,
            onBack = onBack,
        )

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 700.dp),
            ) {
                // Pinned desktop-style segmented tab strip: General | Voice | AI & Phone | Keys
                SettingsTabStrip(
                    selected = activeTab,
                    lang = l,
                    showKeysDot = missingAnyCloudKey,
                    onSelect = { activeTab = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )

                AnimatedContent(
                    targetState = activeTab,
                    transitionSpec = {
                        fadeIn(tween(150)) togetherWith fadeOut(tween(110))
                    },
                    label = "settings_tab_content",
                    modifier = Modifier.weight(1f),
                ) { tab ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        when (tab) {
                            SettingsTab.GENERAL -> GeneralSettingsTab(
                                state = state,
                                settings = s,
                                lang = l,
                                onUpdateSettings = onUpdateSettings,
                                onAddNote = onAddNote,
                                onRemoveNote = onRemoveNote,
                                onSaveCustomCommand = onSaveCustomCommand,
                                onRemoveCustomCommand = onRemoveCustomCommand,
                                onRunCustomCommand = onRunCustomCommand,
                            )

                            SettingsTab.VOICE -> VoiceSettingsTab(
                                state = state,
                                settings = s,
                                lang = l,
                                onUpdateSettings = onUpdateSettings,
                                onTestVoice = onTestVoice,
                                onAddSpeechRule = onAddSpeechRule,
                                onRemoveSpeechRule = onRemoveSpeechRule,
                            )

                            SettingsTab.AI_PHONE -> AiAndPhoneSettingsTab(
                                state = state,
                                settings = s,
                                lang = l,
                                controller = controller,
                                onUpdateSettings = onUpdateSettings,
                                onOpenModelPicker = onOpenModelPicker,
                                onOpenKeysTab = { activeTab = SettingsTab.KEYS },
                                onSetLocalAiEnabled = onSetLocalAiEnabled,
                                onSelectLocalModel = onSelectLocalModel,
                                onDownloadLocalModel = onDownloadLocalModel,
                                onCancelLocalDownload = onCancelLocalDownload,
                                onImportLocalModelRef = onImportLocalModelRef,
                                onDeleteLocalModel = onDeleteLocalModel,
                                onUnloadLocalModel = onUnloadLocalModel,
                                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                                onTestOrRequestOverlay = onTestOrRequestOverlay,
                            )

                            SettingsTab.KEYS -> ApiKeysSettingsTab(
                                state = state,
                                controller = controller,
                                lang = l,
                                onSaveKey = onSaveKey,
                                onTestGeminiKey = onTestGeminiKey,
                            )
                        }

                        Text(
                            text = "Orbi v${state.appVersionLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.textTertiary,
                            modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GeneralSettingsTab(
    state: OrbiUiState,
    settings: Settings,
    lang: Lang,
    onUpdateSettings: (Settings) -> Unit,
    onAddNote: (String) -> Unit,
    onRemoveNote: (Int) -> Unit,
    onSaveCustomCommand: (String, String, String?) -> Boolean,
    onRemoveCustomCommand: (String) -> Unit,
    onRunCustomCommand: (String) -> Unit,
) {
    DesktopSettingsSection(title = lang.t("General", "Yleiset")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = lang.t("Language", "Kieli"),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = lang.t(
                        "Used for menus, speech recognition, and voice replies.",
                        "Käytetään valikoissa, puheentunnistuksessa ja äänivastauksissa.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (langOption in Lang.entries) {
                    val selected = settings.lang == langOption
                    val shape = RoundedCornerShape(12.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(shape)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape = shape,
                            )
                            .clickable { onUpdateSettings(settings.copy(lang = langOption)) }
                            .padding(vertical = 10.dp)
                            .testTag("settings_lang_${langOption.code}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (langOption == Lang.FI) "Suomi (FI)" else "English (EN)",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        SettingsRowDivider()

        SettingsToggleRow(
            label = lang.t("Reopen last chat", "Avaa viimeisin keskustelu"),
            hint = lang.t(
                "Continue your previous conversation when opening Orbi.",
                "Jatka edellistä keskustelua kun avaat Orbin.",
            ),
            checked = settings.reopenLastChat,
            testTag = "reopen_last_chat_switch",
            onCheckedChange = { onUpdateSettings(settings.copy(reopenLastChat = it)) },
        )
    }

    CustomCommandsCard(
        commands = state.customCommands,
        lang = lang,
        onSaveCommand = onSaveCustomCommand,
        onRemoveCommand = onRemoveCustomCommand,
        onRunCommand = onRunCustomCommand,
    )

    DesktopSettingsSection(title = lang.t("Memory & Notes", "Muisti & muistiinpanot")) {
        var newNote by remember { mutableStateOf("") }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = newNote,
                onValueChange = { newNote = it },
                modifier = Modifier
                    .weight(1f)
                    .testTag("add_note_input"),
                singleLine = true,
                placeholder = {
                    Text(
                        lang.t("Something for Orbi to remember…", "Jotain minkä Orbi muistaa…"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
                shape = RoundedCornerShape(12.dp),
            )
            Button(
                onClick = {
                    if (newNote.isNotBlank()) {
                        onAddNote(newNote.trim())
                        newNote = ""
                    }
                },
                enabled = newNote.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier.testTag("add_note_button"),
            ) {
                Text(lang.t("Add", "Lisää"))
            }
        }

        if (state.notes.isEmpty()) {
            Text(
                text = lang.t(
                    "Nothing saved yet. Add a note above or say \"remember that…\".",
                    "Ei vielä muistiinpanoja. Lisää yllä tai sano \"muista että…\".",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.notes.forEachIndexed { idx, note ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { onRemoveNote(idx) },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = lang.t("Delete note", "Poista muistiinpano"),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceSettingsTab(
    state: OrbiUiState,
    settings: Settings,
    lang: Lang,
    onUpdateSettings: (Settings) -> Unit,
    onTestVoice: () -> Unit,
    onAddSpeechRule: (String, String) -> Boolean,
    onRemoveSpeechRule: (String) -> Unit,
) {
    var wordFixesExpanded by rememberSaveable { mutableStateOf(false) }

    DesktopSettingsSection(title = lang.t("Voice", "Puhe")) {
        val pctDelta = ((settings.speechRate - 1f) * 100f).roundToInt()
        val speedBadge = if (pctDelta >= 0) "+$pctDelta%" else "$pctDelta%"
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = lang.t("Speed", "Nopeus"),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = lang.t("How fast Orbi talks.", "Kuinka nopeasti Orbi puhuu."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = speedBadge,
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    DesktopPillActionButton(
                        label = lang.t("Test", "Testaa"),
                        onClick = onTestVoice,
                        modifier = Modifier.testTag("test_voice_button"),
                    )
                }
            }
            Slider(
                value = settings.speechRate,
                onValueChange = { raw ->
                    val snapped = (raw * 10f).roundToInt() / 10f
                    onUpdateSettings(settings.copy(speechRate = snapped))
                },
                valueRange = 0.6f..1.8f,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.onSurface,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            )
        }

        SettingsRowDivider()

        SettingsToggleRow(
            label = lang.t("Read replies aloud", "Lue vastaukset ääneen"),
            hint = lang.t(
                "Speak Orbi's answers automatically.",
                "Lue Orbin vastaukset ääneen automaattisesti.",
            ),
            checked = settings.voiceOn,
            testTag = "voice_on_switch",
            onCheckedChange = { onUpdateSettings(settings.copy(voiceOn = it)) },
        )

        SettingsToggleRow(
            label = lang.t("Summarize spoken replies", "Tiivistä puhutut vastaukset"),
            hint = lang.t(
                "Reads a short summary aloud while keeping the full answer in chat.",
                "Puhuu lyhyen tiivistelmän, koko vastaus säilyy chatissa.",
            ),
            checked = settings.voiceSummaryOnly,
            testTag = "voice_summary_only_switch",
            onCheckedChange = { onUpdateSettings(settings.copy(voiceSummaryOnly = it)) },
        )

        SettingsToggleRow(
            label = lang.t("Read typed replies", "Lue myös kirjoitetut vastaukset"),
            hint = lang.t(
                "Also speak answers when you type instead of talking.",
                "Lue vastaukset ääneen myös kirjoittamiisi viesteihin.",
            ),
            checked = settings.readTypedReplies,
            testTag = "read_typed_switch",
            onCheckedChange = { onUpdateSettings(settings.copy(readTypedReplies = it)) },
        )

        SettingsRowDivider()

        SettingsToggleRow(
            label = lang.t("Review speech before sending", "Tarkista puhe ennen lähetystä"),
            hint = lang.t(
                "On: edit spoken words first. Off: sends immediately when you stop talking.",
                "Päällä: muokkaa sanoja ennen lähetystä. Pois: lähettää heti puheen jälkeen.",
            ),
            checked = settings.reviewSpeech,
            testTag = "review_speech_switch",
            onCheckedChange = { onUpdateSettings(settings.copy(reviewSpeech = it)) },
        )

        AnimatedVisibility(
            visible = settings.reviewSpeech,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            SettingsToggleRow(
                label = lang.t("Voice confirm (\"Send\" / \"Cancel\")", "Äänivahvistus (\"Lähetä\" / \"Peru\")"),
                hint = lang.t(
                    "Say \"Send\" or \"Cancel\" to confirm without touching the screen.",
                    "Sano \"Lähetä\" tai \"Peru\" vahvistaaksesi koskematta ruutuun.",
                ),
                checked = settings.handsFreeConfirm,
                testTag = "hands_free_confirm_switch",
                onCheckedChange = { onUpdateSettings(settings.copy(handsFreeConfirm = it)) },
            )
        }

        SettingsRowDivider()

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = lang.t("Word fixes", "Sanakorjaukset"),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (state.learnedCorrections.isNotEmpty()) {
                        Text(
                            text = "${state.learnedCorrections.size}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = lang.t(
                        "Words Orbi learned to fix in your speech.",
                        "Sanat, jotka Orbi on oppinut korjaamaan puheestasi.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DesktopPillActionButton(
                label = if (wordFixesExpanded) lang.t("Close", "Sulje") else lang.t("Open", "Avaa"),
                onClick = { wordFixesExpanded = !wordFixesExpanded },
                modifier = Modifier.testTag("toggle_word_fixes_button"),
            )
        }

        AnimatedVisibility(
            visible = wordFixesExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Spacer(Modifier.height(2.dp))
                var heardInput by remember { mutableStateOf("") }
                var fixedInput by remember { mutableStateOf("") }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = heardInput,
                        onValueChange = { heardInput = it },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("speech_rule_heard_input"),
                        singleLine = true,
                        placeholder = { Text(lang.t("Heard", "Kuultu"), style = MaterialTheme.typography.bodySmall) },
                        shape = RoundedCornerShape(12.dp),
                    )
                    Text("→", color = MaterialTheme.colorScheme.primary)
                    OutlinedTextField(
                        value = fixedInput,
                        onValueChange = { fixedInput = it },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("speech_rule_fixed_input"),
                        singleLine = true,
                        placeholder = { Text(lang.t("Correct", "Oikein"), style = MaterialTheme.typography.bodySmall) },
                        shape = RoundedCornerShape(12.dp),
                    )
                    IconButton(
                        onClick = {
                            if (onAddSpeechRule(heardInput, fixedInput)) {
                                heardInput = ""
                                fixedInput = ""
                            }
                        },
                        enabled = heardInput.trim().length >= 2 && fixedInput.isNotBlank(),
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .testTag("add_speech_rule_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = lang.t("Add speech rule", "Lisää puhesääntö"),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                if (state.learnedCorrections.isEmpty()) {
                    Text(
                        text = lang.t(
                            "No learned fixes yet. Edit any spoken word before sending to teach Orbi.",
                            "Ei vielä opittuja korjauksia. Muokkaa puhuttua sanaa ennen lähetystä opettaaksesi Orbia.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    state.learnedCorrections.entries.sortedBy { it.key }.forEach { (heard, replacement) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "\"$heard\"  →  \"$replacement\"",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { onRemoveSpeechRule(heard) },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = lang.t("Delete rule", "Poista sääntö"),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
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

@Composable
private fun AiAndPhoneSettingsTab(
    state: OrbiUiState,
    settings: Settings,
    lang: Lang,
    controller: OrbiController,
    onUpdateSettings: (Settings) -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenKeysTab: () -> Unit,
    onSetLocalAiEnabled: (Boolean) -> Unit,
    onSelectLocalModel: (String) -> Unit,
    onDownloadLocalModel: (String) -> Unit,
    onCancelLocalDownload: () -> Unit,
    onImportLocalModelRef: (String) -> Unit,
    onDeleteLocalModel: (String) -> Unit,
    onUnloadLocalModel: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onTestOrRequestOverlay: () -> Unit,
) {
    DesktopSettingsSection(title = lang.t("AI & Models", "AI & mallit")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = lang.t("Active model", "Aktiivinen malli"),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (state.desktop.bridgeConnected && state.desktop.activeModelLabel.isNotBlank()) {
                        state.desktop.activeModelLabel
                    } else {
                        Models.badgeLabel(settings.model)
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            DesktopPillActionButton(
                label = lang.t("Change", "Vaihda"),
                onClick = onOpenModelPicker,
                modifier = Modifier.testTag("settings_change_model_row"),
            )
        }

        SettingsRowDivider()

        SettingsToggleRow(
            label = lang.t("Free models only", "Vain ilmaiset mallit"),
            hint = lang.t(
                "Only use free models and hide paid ones.",
                "Käytä vain ilmaisia malleja ja piilota maksulliset.",
            ),
            checked = settings.freeOnly,
            testTag = "free_only_switch",
            onCheckedChange = { freeOnly ->
                var updated = settings.copy(freeOnly = freeOnly)
                if (freeOnly) {
                    if (updated.provider == Provider.CLAUDE) {
                        updated = updated.copy(provider = Provider.GEMINI)
                    }
                    if (updated.provider == Provider.GEMINI) {
                        val isFree = Models.GEMINI.firstOrNull { it.id == updated.geminiModel }?.isFree == true
                        if (!isFree) {
                            updated = updated.copy(geminiModel = Models.default(Provider.GEMINI))
                        }
                    }
                }
                onUpdateSettings(updated)
            },
        )

        SettingsRowDivider()

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = lang.t("API keys", "API-avaimet"),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val keySummary = buildList {
                    if (state.hasGeminiKey1) add("Gemini K1")
                    if (state.hasGeminiKey2) add("Gemini K2")
                    if (state.hasOpenRouterKey) add("OpenRouter")
                    if (state.hasClaudeKey) add("Claude")
                }.joinToString(" · ").ifEmpty {
                    lang.t("No keys saved yet", "Ei tallennettuja avaimia")
                }
                Text(
                    text = keySummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DesktopPillActionButton(
                label = lang.t("Manage", "Hallitse"),
                onClick = onOpenKeysTab,
                modifier = Modifier.testTag("manage_api_keys_shortcut"),
            )
        }
    }

    if (state.desktop.isDesktopApp) {
        DesktopHostControlCards(
            state = state,
            controller = controller,
            lang = lang,
        )
    } else {
        LocalAiSettingsSection(
            state = state,
            settings = settings,
            lang = lang,
            onSetLocalAiEnabled = onSetLocalAiEnabled,
            onUpdateSettings = onUpdateSettings,
            onSelectLocalModel = onSelectLocalModel,
            onDownloadLocalModel = onDownloadLocalModel,
            onCancelLocalDownload = onCancelLocalDownload,
            onImportLocalModelRef = onImportLocalModelRef,
            onDeleteLocalModel = onDeleteLocalModel,
            onUnloadLocalModel = onUnloadLocalModel,
        )

        DesktopSettingsSection(title = lang.t("Phone Control & Popup", "Puhelimen ohjaus & ikkuna")) {
            PermissionStatusRow(
                title = lang.t("Accessibility Service", "Esteettömyyspalvelu"),
                subtitle = lang.t(
                    "Lets Orbi read the screen, tap buttons, and scroll.",
                    "Antaa Orbin lukea näyttöä, painaa painikkeita ja vierittää.",
                ),
                enabled = state.accessibilityEnabled,
                enabledLabel = lang.t("Enabled", "Käytössä"),
                disabledLabel = lang.t("Disabled", "Pois"),
                actionLabel = lang.t("Open", "Avaa"),
                testTag = "open_accessibility_settings_button",
                onAction = onOpenAccessibilitySettings,
            )

            SettingsRowDivider()

            PermissionStatusRow(
                title = lang.t("Floating Assist Popup", "Kelluva avustajaikkuna"),
                subtitle = lang.t(
                    "Shows Orbi's quick voice bar over other apps.",
                    "Näyttää Orbin nopean puheikkunan muiden sovellusten päällä.",
                ),
                enabled = state.overlayGranted,
                enabledLabel = lang.t("Allowed", "Sallittu"),
                disabledLabel = lang.t("Needed", "Vaaditaan"),
                actionLabel = if (state.overlayGranted) lang.t("Test", "Testaa") else lang.t("Allow", "Salli"),
                testTag = "overlay_permission_or_test_button",
                onAction = onTestOrRequestOverlay,
            )

            SettingsRowDivider()

            SettingsToggleRow(
                label = lang.t("Auto-open minimized orb in background", "Avaa pienennetty pallo taustalla"),
                hint = lang.t(
                    "When leaving Orbi while it stays in the background, automatically show the compact floating Orb bubble over other apps.",
                    "Kun poistut Orbista ja se jää taustalle, näytä kompakti kelluva Orbi-pallo automaattisesti muiden sovellusten päällä.",
                ),
                checked = settings.autoMinimizePopupOnBackground,
                testTag = "auto_minimize_popup_on_bg_switch",
                onCheckedChange = { onUpdateSettings(settings.copy(autoMinimizePopupOnBackground = it)) },
            )
        }
    }

    if (!state.desktop.isDesktopApp) {
        AndroidLicenseSettingsCard(
            license = state.license,
            lang = lang,
            onActivate = controller::activateLicense,
            onRefresh = controller::refreshLicense,
        )
    }

    SystemInstructionsSettingsSection(
        settings = settings,
        accessibilityEnabled = state.accessibilityEnabled,
        lang = lang,
        onUpdateSettings = onUpdateSettings,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SystemInstructionsSettingsSection(
    settings: Settings,
    accessibilityEnabled: Boolean,
    lang: Lang,
    onUpdateSettings: (Settings) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableStateOf("local") } // "local" or "cloud"
    val isLocal = selectedTab == "local"

    val defaultText = remember(isLocal, accessibilityEnabled) {
        if (isLocal) {
            SystemPrompt.defaultLocalTemplate(accessibilityEnabled = true)
        } else {
            SystemPrompt.defaultCloudTemplate()
        }
    }
    val savedCustom = if (isLocal) settings.customLocalPrompt else settings.customCloudPrompt
    val isCustomActive = savedCustom.isNotBlank()
    val activeText = if (isCustomActive) savedCustom else defaultText

    var draft by remember(selectedTab, savedCustom) { mutableStateOf(activeText) }
    var feedback by remember(selectedTab) { mutableStateOf<String?>(null) }

    val exportFileName = if (isLocal) "orbi-local-instructions.txt" else "orbi-cloud-instructions.txt"
    val exportFile = remember(exportFileName, draft) {
        AiCodeFile(
            fileName = exportFileName,
            language = "text",
            mimeType = "text/plain",
            content = draft,
            explicitName = true,
            isWebPreviewable = false,
            isSvg = false,
        )
    }
    val artifactActions = rememberPlatformArtifactActions(file = exportFile, lang = lang)
    val launchImport = rememberTextFileImportLauncher(
        onLoaded = { imported ->
            val trimmed = imported.trim()
            draft = trimmed
            val updated = if (isLocal) {
                settings.copy(customLocalPrompt = trimmed)
            } else {
                settings.copy(customCloudPrompt = trimmed)
            }
            onUpdateSettings(updated)
            feedback = lang.t("Imported & saved ✓", "Tuotu ja tallennettu ✓")
        },
        onError = { err ->
            feedback = err
        },
    )

    val hasUnsavedChanges = draft.trim() != activeText.trim()

    DesktopSettingsSection(
        title = lang.t("System Instructions & Prompts", "Järjestelmäohjeet & kehotteet"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = lang.t(
                        "View, edit, download, or import AI prompts",
                        "Katso, muokkaa, lataa tai tuo AI-ohjeita",
                    ),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val summary = buildList {
                    if (settings.customLocalPrompt.isNotBlank()) add(lang.t("Local: Custom", "Paikallinen: Mukautettu"))
                    if (settings.customCloudPrompt.isNotBlank()) add(lang.t("Cloud: Custom", "Pilvi: Mukautettu"))
                }.joinToString(" · ").ifEmpty {
                    lang.t("Using built-in defaults", "Käytössä oletusohjeet")
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DesktopPillActionButton(
                label = if (expanded) lang.t("Hide", "Piilota") else lang.t("View", "Avaa"),
                onClick = { expanded = !expanded },
                modifier = Modifier.testTag("toggle_system_instructions_button"),
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(
                        "local" to lang.t("Local AI / OrbiTools", "Paikallinen AI / OrbiTools"),
                        "cloud" to lang.t("Cloud AI", "Pilvi-AI"),
                    ).forEach { (id, label) ->
                        val active = selectedTab == id
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (active) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .clickable { selectedTab = id }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                                .testTag("prompt_tab_$id"),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (active) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    Text(
                        text = if (isCustomActive) lang.t("Custom", "Mukautettu") else lang.t("Default", "Oletus"),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isCustomActive) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Text(
                    text = if (isLocal) {
                        lang.t(
                            "Placeholders: {lang}, {notes}, {modeRules}. Keep [[TOOL:name|{json}]] format so OrbiTools keeps working.",
                            "Muuttujat: {lang}, {notes}, {modeRules}. Säilytä [[TOOL:name|{json}]]-muoto, jotta OrbiTools toimii.",
                        )
                    } else {
                        lang.t(
                            "Placeholders: {model}, {maker}, {voiceRule}, {accessibility}, {language}, {memory}.",
                            "Muuttujat: {model}, {maker}, {voiceRule}, {accessibility}, {language}, {memory}.",
                        )
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = draft,
                    onValueChange = {
                        draft = it
                        feedback = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 170.dp, max = 280.dp)
                        .testTag("system_instructions_editor"),
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                    ),
                    shape = RoundedCornerShape(12.dp),
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DesktopPillActionButton(
                        label = lang.t("Save", "Tallenna"),
                        onClick = {
                            val trimmed = draft.trim()
                            val toStore = if (trimmed == defaultText.trim()) "" else trimmed
                            onUpdateSettings(
                                if (isLocal) settings.copy(customLocalPrompt = toStore)
                                else settings.copy(customCloudPrompt = toStore),
                            )
                            feedback = lang.t("Saved ✓", "Tallennettu ✓")
                        },
                        enabled = hasUnsavedChanges,
                        modifier = Modifier.testTag("save_system_instructions_button"),
                    )

                    DesktopPillActionButton(
                        label = lang.t("Download .txt", "Lataa .txt"),
                        onClick = {
                            artifactActions.saveFile(exportFile) { ok ->
                                feedback = if (ok) {
                                    lang.t("Saved $exportFileName ✓", "Tallennettu $exportFileName ✓")
                                } else {
                                    lang.t("Download failed", "Tallennus epäonnistui")
                                }
                            }
                        },
                        modifier = Modifier.testTag("download_system_instructions_button"),
                    )

                    DesktopPillActionButton(
                        label = lang.t("Import .txt", "Tuo .txt"),
                        onClick = launchImport,
                        modifier = Modifier.testTag("import_system_instructions_button"),
                    )

                    if (isCustomActive || hasUnsavedChanges) {
                        DesktopPillActionButton(
                            label = lang.t("Reset default", "Palauta oletus"),
                            onClick = {
                                draft = defaultText
                                onUpdateSettings(
                                    if (isLocal) settings.copy(customLocalPrompt = "")
                                    else settings.copy(customCloudPrompt = ""),
                                )
                                feedback = lang.t("Reset to default ✓", "Palautettu oletus ✓")
                            },
                            modifier = Modifier.testTag("reset_system_instructions_button"),
                        )
                    }
                }

                feedback?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun ApiKeysSettingsTab(
    state: OrbiUiState,
    controller: OrbiController,
    lang: Lang,
    onSaveKey: (Provider, String, Int) -> Unit,
    onTestGeminiKey: () -> Unit,
) {
    if (state.desktop.isDesktopApp && state.desktop.bridgeConnected) {
        DesktopWindowsCredentialKeysCard(
            state = state,
            controller = controller,
            lang = lang,
        )
    }

    DesktopSettingsSection(title = lang.t("API Keys (Encrypted)", "API-avaimet (salattu)")) {
        KeyInputRow(
            label = lang.t("Gemini Key 1 (Free)", "Gemini-avain 1 (Ilmainen)"),
            hint = lang.t(
                "Used in Free models mode.",
                "Käytössä ilmaismallitilassa.",
            ),
            configured = state.hasGeminiKey1,
            maskedPreview = state.geminiKey1Preview,
            lang = lang,
            testTagPrefix = "gemini_key_1",
            keyUrlLabel = "aistudio.google.com/apikey",
            keyUrl = "https://aistudio.google.com/apikey",
            onSave = { onSaveKey(Provider.GEMINI, it, 1) },
        )

        SettingsRowDivider()

        KeyInputRow(
            label = lang.t("Gemini Key 2 (Paid)", "Gemini-avain 2 (Maksullinen)"),
            hint = lang.t(
                "Used in All models mode. Never used in Free mode.",
                "Käytössä kaikki mallit -tilassa. Ei käytetä ilmaistilassa.",
            ),
            configured = state.hasGeminiKey2,
            maskedPreview = state.geminiKey2Preview,
            lang = lang,
            testTagPrefix = "gemini_key_2",
            keyUrlLabel = "aistudio.google.com/apikey",
            keyUrl = "https://aistudio.google.com/apikey",
            onSave = { onSaveKey(Provider.GEMINI, it, 2) },
        )

        SettingsRowDivider()

        KeyInputRow(
            label = lang.t("OpenRouter Key", "OpenRouter-avain"),
            hint = lang.t(
                "Free models via OpenRouter.",
                "Ilmaiset mallit OpenRouterin kautta.",
            ),
            configured = state.hasOpenRouterKey,
            maskedPreview = state.openRouterKeyPreview,
            lang = lang,
            testTagPrefix = "openrouter_key_1",
            keyUrlLabel = "openrouter.ai/keys",
            keyUrl = "https://openrouter.ai/keys",
            onSave = { onSaveKey(Provider.OPENROUTER, it, 1) },
        )

        SettingsRowDivider()

        KeyInputRow(
            label = lang.t("Claude Key", "Claude-avain"),
            hint = lang.t(
                "Paid Anthropic models.",
                "Maksulliset Anthropic-mallit.",
            ),
            configured = state.hasClaudeKey,
            maskedPreview = state.claudeKeyPreview,
            lang = lang,
            testTagPrefix = "claude_key_1",
            keyUrlLabel = "console.anthropic.com",
            keyUrl = "https://console.anthropic.com/settings/keys",
            onSave = { onSaveKey(Provider.CLAUDE, it, 1) },
        )

        SettingsRowDivider()

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DesktopPillActionButton(
                label = if (state.keyTestBusy) {
                    lang.t("Testing…", "Testataan…")
                } else {
                    lang.t("Test Gemini Key", "Testaa Gemini-avain")
                },
                onClick = onTestGeminiKey,
                enabled = !state.keyTestBusy && (state.hasGeminiKey1 || state.hasGeminiKey2),
                modifier = Modifier.testTag("test_gemini_key_button"),
            )
        }

        state.keyTestMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = when (state.keyTestOk) {
                    true -> MaterialTheme.colorScheme.primary
                    false -> MaterialTheme.colorScheme.error
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        Text(
            text = lang.t(
                "Encrypted on this phone only (Android Keystore). Never backed up.",
                "Salattu vain tähän puhelimeen (Android Keystore). Ei varmuuskopioida.",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
