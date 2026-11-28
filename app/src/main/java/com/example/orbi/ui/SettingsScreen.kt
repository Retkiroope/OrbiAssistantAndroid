package com.example.orbi.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.orbi.OrbiEngine
import com.example.orbi.OrbiUiState
import com.example.orbi.core.Lang
import com.example.orbi.core.Models
import com.example.orbi.core.Provider
import com.example.orbi.data.Settings
import com.example.orbi.platform.OrbiFloatingOverlay
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    state: OrbiUiState,
    engine: OrbiEngine,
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
    onBack: () -> Unit,
) {
    val s = state.settings
    val l = state.lang
    val ext = OrbiThemeTokens.extended
    val ctx = LocalContext.current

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

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 700.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // 1. Encrypted AI Keys
                SettingsCard(
                    title = l.t("AI Keys (Encrypted)", "AI-avaimet (salattu)"),
                    icon = Icons.Outlined.Key,
                ) {
                    KeyInputRow(
                        label = l.t("Gemini Key 1 · Primary Free", "Gemini-avain 1 · Ensisijainen ilmainen"),
                        hint = l.t("aistudio.google.com → Get API key", "aistudio.google.com → Get API key"),
                        configured = state.hasGeminiKey1,
                        maskedPreview = state.geminiKey1Preview,
                        lang = l,
                        testTagPrefix = "gemini_key_1",
                        onSave = { onSaveKey(Provider.GEMINI, it, 1) },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    KeyInputRow(
                        label = l.t("Gemini Key 2 · Automatic Backup", "Gemini-avain 2 · Automaattinen vara-avain"),
                        hint = l.t("Use a 2nd Google Cloud project for double free quota.", "Käytä 2. Google Cloud -projektia tuplakiintiölle."),
                        configured = state.hasGeminiKey2,
                        maskedPreview = state.geminiKey2Preview,
                        lang = l,
                        testTagPrefix = "gemini_key_2",
                        onSave = { onSaveKey(Provider.GEMINI, it, 2) },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    KeyInputRow(
                        label = l.t("Groq API Key · Free Ultra-Fast (High Limits)", "Groq API -avain · Ilmainen & huippunopea"),
                        hint = l.t("console.groq.com → API Keys (up to 14K req/day free!)", "console.groq.com → API Keys (jopa 14 000 pyyntöä/vrk!)"),
                        configured = state.hasGroqKey,
                        maskedPreview = state.groqKeyPreview,
                        lang = l,
                        testTagPrefix = "groq_key_1",
                        onSave = { onSaveKey(Provider.GROQ, it, 1) },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    KeyInputRow(
                        label = l.t("OpenRouter Key · Free Multi-Model Router", "OpenRouter-avain · Ilmaiset mallit"),
                        hint = l.t("openrouter.ai → Keys (Llama, DeepSeek R1, Mistral :free)", "openrouter.ai → Keys (Llama, DeepSeek R1, Mistral :free)"),
                        configured = state.hasOpenRouterKey,
                        maskedPreview = state.openRouterKeyPreview,
                        lang = l,
                        testTagPrefix = "openrouter_key_1",
                        onSave = { onSaveKey(Provider.OPENROUTER, it, 1) },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    KeyInputRow(
                        label = l.t("Claude API Key · Anthropic Credits", "Claude API -avain · Anthropic-krediitit"),
                        hint = l.t("console.anthropic.com → API keys", "console.anthropic.com → API keys"),
                        configured = state.hasClaudeKey,
                        maskedPreview = state.claudeKeyPreview,
                        lang = l,
                        testTagPrefix = "claude_key_1",
                        onSave = { onSaveKey(Provider.CLAUDE, it, 1) },
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onTestGeminiKey,
                            enabled = !state.keyTestBusy && (state.hasGeminiKey1 || state.hasGeminiKey2),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("test_gemini_key_button"),
                        ) {
                            Text(
                                text = if (state.keyTestBusy) {
                                    l.t("Testing…", "Testataan…")
                                } else {
                                    l.t("Test Gemini Key & Fetch Models", "Testaa Gemini-avain & hae mallit")
                                },
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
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
                        text = l.t(
                            "Stored exclusively on this phone using Android Keystore AES-256-GCM encryption (backup disabled).",
                            "Tallennetaan vain tähän puhelimeen Android Keystore AES-256-GCM -salauksella (varmuuskopiointi estetty).",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // 2. Models & Cost Guardrails
                SettingsCard(
                    title = l.t("Models & Cost Guard", "Mallit & kustannusraja"),
                    icon = Icons.Outlined.Tune,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                            .clickable(onClick = onOpenModelPicker)
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag("settings_change_model_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = l.t("Active model", "Aktiivinen malli"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = Models.badgeLabel(s.model),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            text = l.t("Change", "Vaihda"),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    SettingsToggleRow(
                        label = l.t("Free models only", "Vain ilmaiset mallit"),
                        hint = l.t(
                            "Hides paid models (Claude API, Gemini Pro/4 Neon/Carbon) and keeps OrbiTools, free Gemini, Groq & OpenRouter.",
                            "Piilottaa maksulliset mallit ja pitää näkyvissä OrbiTools-, ilmaiset Gemini-, Groq- & OpenRouter-mallit.",
                        ),
                        checked = s.freeOnly,
                        testTag = "free_only_switch",
                        onCheckedChange = { freeOnly ->
                            var updated = s.copy(freeOnly = freeOnly)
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
                }

                // 3. Language & Voice
                SettingsCard(
                    title = l.t("Language & Voice", "Kieli & puhe"),
                    icon = Icons.Outlined.RecordVoiceOver,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (langOption in Lang.entries) {
                            val selected = s.lang == langOption
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .clickable { onUpdateSettings(s.copy(lang = langOption)) }
                                    .padding(vertical = 11.dp)
                                    .testTag("settings_lang_${langOption.code}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (langOption == Lang.FI) "Suomi (FI)" else "English (EN)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    SettingsToggleRow(
                        label = l.t("Read answers aloud", "Lue vastaukset ääneen"),
                        hint = null,
                        checked = s.voiceOn,
                        testTag = "voice_on_switch",
                        onCheckedChange = { onUpdateSettings(s.copy(voiceOn = it)) },
                    )
                    SettingsToggleRow(
                        label = l.t("Speak concise summary (VOICE:)", "Lue lyhyt tiivistelmä (VOICE:)"),
                        hint = l.t(
                            "On: speaks short 1–3 sentence summary while full markdown stays in chat. Off: reads the full reply aloud.",
                            "Päällä: lukee lyhyen 1–3 lauseen tiivistelmän, koko vastaus chatissa. Pois: lukee koko vastauksen.",
                        ),
                        checked = s.voiceSummaryOnly,
                        testTag = "voice_summary_only_switch",
                        onCheckedChange = { onUpdateSettings(s.copy(voiceSummaryOnly = it)) },
                    )
                    SettingsToggleRow(
                        label = l.t("Read typed replies too", "Lue myös kirjoitettujen viestien vastaukset"),
                        hint = l.t("Off: only spoken questions are read aloud.", "Pois: vain puhuttujen viestien vastaukset luetaan."),
                        checked = s.readTypedReplies,
                        testTag = "read_typed_switch",
                        onCheckedChange = { onUpdateSettings(s.copy(readTypedReplies = it)) },
                    )
                    SettingsToggleRow(
                        label = l.t("Review & edit speech before sending", "Tarkista & muokkaa puhe ennen lähetystä"),
                        hint = l.t(
                            "Shows Tap-a-Word speech alternatives (blue) and auto-learned fixes (green) before sending.",
                            "Näyttää napautettavat sanavaihtoehdot (sininen) ja opitut korjaukset (vihreä) ennen lähetystä.",
                        ),
                        checked = s.reviewSpeech,
                        testTag = "review_speech_switch",
                        onCheckedChange = { onUpdateSettings(s.copy(reviewSpeech = it)) },
                    )
                    if (s.reviewSpeech) {
                        SettingsToggleRow(
                            label = l.t("Hands-free \"Send / Cancel\" confirm", "Hands-free \"Lähetä / Peru\" -vahvistus"),
                            hint = l.t(
                                "After speech review appears, say \"Send\" or \"Cancel\" without touching the screen.",
                                "Kun puhe tulee tarkistukseen, sano \"Lähetä\" tai \"Peru\" koskematta ruutuun.",
                            ),
                            checked = s.handsFreeConfirm,
                            testTag = "hands_free_confirm_switch",
                            onCheckedChange = { onUpdateSettings(s.copy(handsFreeConfirm = it)) },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = l.t("Speech speed", "Puhenopeus"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "${"%.1f".format(s.speechRate)}×",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            OutlinedButton(
                                onClick = onTestVoice,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("test_voice_button"),
                            ) {
                                Text(l.t("Test", "Testaa"), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    Slider(
                        value = s.speechRate,
                        onValueChange = { raw ->
                            val snapped = (raw * 10f).roundToInt() / 10f
                            onUpdateSettings(s.copy(speechRate = snapped))
                        },
                        valueRange = 0.6f..1.8f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                }

                // 4. Custom Instant Commands Builder (click-click + editable sentence)
                CustomCommandsCard(
                    commands = state.customCommands,
                    lang = l,
                    onSaveCommand = onSaveCustomCommand,
                    onRemoveCommand = onRemoveCustomCommand,
                    onRunCommand = onRunCustomCommand,
                )

                // 5. Automatic Speech Learning Dictionary
                SettingsCard(
                    title = l.t("Speech Learning", "Puheen oppiminen"),
                    icon = Icons.Outlined.AutoAwesome,
                ) {
                    Text(
                        text = l.t(
                            "Whenever you edit a spoken word in the popup or chat before sending, Orbi remembers the fix automatically. You can also add custom rules below.",
                            "Kun korjaat puhutun sanan kelluvassa ikkunassa tai chatissa ennen lähetystä, Orbi muistaa korjauksen automaattisesti. Voit myös lisätä sääntöjä käsin.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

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
                            placeholder = { Text(l.t("Heard", "Kuultu"), style = MaterialTheme.typography.bodySmall) },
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
                            placeholder = { Text(l.t("Correct", "Oikein"), style = MaterialTheme.typography.bodySmall) },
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
                                contentDescription = l.t("Add speech rule", "Lisää puhesääntö"),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    if (state.learnedCorrections.isEmpty()) {
                        Text(
                            text = l.t(
                                "No learned corrections yet. Edit any spoken text before sending to train Orbi.",
                                "Ei vielä opittuja korjauksia. Muokkaa puhuttua tekstiä ennen lähetystä opettaaksesi Orbia.",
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
                                        contentDescription = l.t("Delete rule", "Poista sääntö"),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Accessibility & Floating Popup Controls
                SettingsCard(
                    title = l.t("Screen Control & Popup", "Näytön ohjaus & kelluva ikkuna"),
                    icon = Icons.Outlined.AccessibilityNew,
                ) {
                    PermissionStatusRow(
                        title = l.t("Accessibility Service", "Esteettömyyspalvelu"),
                        subtitle = l.t(
                            "Lets Orbi read screen text, tap buttons, scroll, and press Home/Back.",
                            "Antaa Orbin lukea näyttöä, painaa painikkeita, vierittää ja painaa Koti/Takaisin.",
                        ),
                        enabled = state.accessibilityEnabled,
                        enabledLabel = l.t("Enabled", "Käytössä"),
                        disabledLabel = l.t("Disabled", "Pois"),
                        actionLabel = l.t("Open", "Avaa"),
                        testTag = "open_accessibility_settings_button",
                        onAction = {
                            runCatching {
                                ctx.startActivity(
                                    Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PermissionStatusRow(
                        title = l.t("Floating Assist Popup", "Kelluva avustajaikkuna"),
                        subtitle = l.t(
                            "Displays the editable speech popup over other apps without leaving your screen.",
                            "Näyttää muokattavan puheikkunan muiden sovellusten päällä avaamatta pääsovellusta.",
                        ),
                        enabled = state.overlayGranted,
                        enabledLabel = l.t("Allowed", "Sallittu"),
                        disabledLabel = l.t("Needed", "Vaaditaan"),
                        actionLabel = if (state.overlayGranted) l.t("Test Popup", "Testaa") else l.t("Allow", "Salli"),
                        testTag = "overlay_permission_or_test_button",
                        onAction = {
                            if (state.overlayGranted) {
                                engine.setAssistMode(true)
                                OrbiFloatingOverlay.show(ctx, engine)
                            } else {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(
                                            AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${ctx.packageName}"),
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            }
                        },
                    )
                }

                // 6. Saved Notes (Memory)
                SettingsCard(
                    title = l.t("Saved Notes (Memory)", "Tallennetut muistiinpanot"),
                    icon = Icons.Outlined.Memory,
                ) {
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
                                    l.t("Add something for Orbi to remember…", "Lisää muistettava asia…"),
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
                            Text(l.t("Add", "Lisää"))
                        }
                    }

                    if (state.notes.isEmpty()) {
                        Text(
                            text = l.t(
                                "Nothing saved yet. Add one above or say \"remember that…\".",
                                "Ei vielä muistiinpanoja. Lisää yllä tai sano \"muista että…\".",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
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
                                        contentDescription = l.t("Delete note", "Poista muistiinpano"),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // 7. Startup
                SettingsCard(
                    title = l.t("Startup", "Käynnistys"),
                    icon = Icons.Outlined.Layers,
                ) {
                    SettingsToggleRow(
                        label = l.t("Reopen last chat on launch", "Avaa viimeisin keskustelu käynnistyessä"),
                        hint = null,
                        checked = s.reopenLastChat,
                        testTag = "reopen_last_chat_switch",
                        onCheckedChange = { onUpdateSettings(s.copy(reopenLastChat = it)) },
                    )
                }

                Text(
                    text = "Orbi for Android · v2.0",
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.textTertiary,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
internal fun ScreenHeader(
    title: String,
    showBack: Boolean,
    onBack: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showBack) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("screen_back_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
        } else {
            Spacer(Modifier.width(12.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun SettingsCard(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        content()
    }
}

@Composable
private fun SettingsToggleRow(
    label: String,
    hint: String?,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            if (!hint.isNullOrBlank()) {
                Text(text = hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

@Composable
private fun KeyInputRow(
    label: String,
    hint: String,
    configured: Boolean,
    maskedPreview: String?,
    lang: Lang,
    testTagPrefix: String,
    onSave: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (configured) {
                    maskedPreview ?: lang.t("SAVED ✓", "TALLENNETTU ✓")
                } else {
                    lang.t("NOT SET", "PUUTTUU")
                },
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = if (configured) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (configured) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Text(text = hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier
                    .weight(1f)
                    .testTag("${testTagPrefix}_input"),
                singleLine = true,
                placeholder = {
                    Text(
                        text = if (configured) lang.t("Paste new key to replace", "Liitä uusi avain korvataksesi")
                        else lang.t("Paste API key…", "Liitä API-avain…"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { visible = !visible }) {
                        Icon(
                            imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = "Toggle key visibility",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                ),
            )

            Button(
                onClick = {
                    onSave(text.trim())
                    text = ""
                },
                enabled = text.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                modifier = Modifier.testTag("${testTagPrefix}_save_button"),
            ) {
                Text(lang.t("Save", "Tallenna"))
            }

            if (configured) {
                IconButton(
                    onClick = { onSave("") },
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("${testTagPrefix}_remove_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = lang.t("Remove key", "Poista avain"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    enabledLabel: String,
    disabledLabel: String,
    actionLabel: String,
    testTag: String,
    onAction: () -> Unit,
) {
    val ext = OrbiThemeTokens.extended
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    text = if (enabled) enabledLabel else disabledLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (enabled) MaterialTheme.colorScheme.primary else ext.thinking,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (enabled) MaterialTheme.colorScheme.primaryContainer else ext.thinkingContainer)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Button(
            onClick = onAction,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (enabled) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primary,
                contentColor = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary,
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier.testTag(testTag),
        ) {
            Text(actionLabel, style = MaterialTheme.typography.labelLarge)
        }
    }
}
