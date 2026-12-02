package com.example.orbi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.orbi.OrbiUiState
import com.example.orbi.core.Models
import com.example.orbi.core.Provider
import com.example.orbi.core.ThinkingLevel
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ModelPickerSheet(
    state: OrbiUiState,
    onSelectModel: (Provider, String) -> Unit,
    onToggleFreeOnly: (Boolean) -> Unit,
    onFetchLiveModels: (Provider) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
    onSelectThinkingLevel: (String) -> Unit = {},
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lang = state.lang
    val ext = OrbiThemeTokens.extended
    val availableProviders = if (state.settings.freeOnly) {
        listOf(Provider.ORBI_TOOLS, Provider.LOCAL, Provider.GEMINI, Provider.OPENROUTER)
    } else {
        listOf(Provider.ORBI_TOOLS, Provider.LOCAL, Provider.GEMINI, Provider.OPENROUTER, Provider.CLAUDE)
    }
    var selectedTab by remember {
        mutableStateOf(
            if (state.settings.freeOnly && state.settings.provider == Provider.CLAUDE) Provider.GEMINI
            else state.settings.provider
        )
    }
    var customModelId by remember { mutableStateOf("") }

    // Keep selectedTab valid if user toggles Free mode ON while viewing Claude
    LaunchedEffect(state.settings.freeOnly) {
        if (state.settings.freeOnly && selectedTab == Provider.CLAUDE) {
            selectedTab = Provider.GEMINI
        }
    }

    // Auto-fetch live $0 free models when switching to OpenRouter if not loaded yet
    LaunchedEffect(selectedTab) {
        if (selectedTab == Provider.OPENROUTER && state.discoveredOpenRouterFreeModels.isEmpty() && !state.providerModelsBusy) {
            onFetchLiveModels(Provider.OPENROUTER)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = lang.t("Select Model", "Valitse malli"),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                // Quick Free (Key 1) vs All Models (Key 2) toggle
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val freeActive = state.settings.freeOnly
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (freeActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { onToggleFreeOnly(true) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("picker_mode_free"),
                    ) {
                        Text(
                            text = lang.t("Free · K1", "Ilmainen · A1"),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (freeActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (!freeActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { onToggleFreeOnly(false) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("picker_mode_all"),
                    ) {
                        Text(
                            text = lang.t("All · K2", "Kaikki · A2"),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (!freeActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Horizontally scrollable provider tabs: OrbiTools | Gemini | OpenRouter | Claude
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (provider in availableProviders) {
                    val active = selectedTab == provider
                    val accent = providerAccent(provider)
                    val ready = when (provider) {
                        Provider.ORBI_TOOLS -> true
                        Provider.LOCAL -> state.settings.localAiEnabled && state.localLlm.hasAnyModel
                        Provider.GEMINI -> if (state.settings.freeOnly) state.hasGeminiKey1 else (state.hasGeminiKey2 || state.hasGeminiKey1)
                        Provider.OPENROUTER -> state.hasOpenRouterKey
                        Provider.CLAUDE -> state.hasClaudeKey
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant)
                            .border(
                                width = 1.dp,
                                color = if (active) accent.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(10.dp),
                            )
                            .clickable { selectedTab = provider }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("provider_tab_${provider.id}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = provider.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (active) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (ready) {
                                Box(
                                    Modifier
                                        .size(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(accent)
                                )
                            }
                        }
                    }
                }
            }

            val providerHasKey = when (selectedTab) {
                Provider.ORBI_TOOLS -> true
                Provider.LOCAL -> state.settings.localAiEnabled && state.localLlm.hasAnyModel
                Provider.GEMINI -> if (state.settings.freeOnly) state.hasGeminiKey1 else (state.hasGeminiKey2 || state.hasGeminiKey1)
                Provider.OPENROUTER -> state.hasOpenRouterKey
                Provider.CLAUDE -> state.hasClaudeKey
            }

            if (!providerHasKey) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ext.thinkingContainer)
                        .border(1.dp, ext.thinking.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                        .clickable {
                            onDismiss()
                            onOpenSettings()
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Key,
                        contentDescription = null,
                        tint = ext.thinking,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = when (selectedTab) {
                            Provider.LOCAL -> if (!state.localLlm.hasAnyModel) {
                                lang.t(
                                    "No offline model downloaded yet — tap to download free Qwen3 0.6B in Settings → AI & Phone",
                                    "Offline-mallia ei ole vielä ladattu — napauta ladataksesi ilmainen Qwen3 0.6B Asetukset → AI & Puhelin -sivulla",
                                )
                            } else {
                                lang.t(
                                    "Local AI is switched OFF (0 MB RAM) — tap a model below to enable or manage in Settings",
                                    "Paikallinen AI on POIS päältä (0 Mt RAM) — valitse malli alta kytkeäksesi päälle tai hallitse Asetuksissa",
                                )
                            }
                            Provider.GEMINI -> if (state.settings.freeOnly) {
                                lang.t(
                                    "No Gemini Key 1 (Free) yet — tap to add in Settings (aistudio.google.com)",
                                    "Ei Gemini-avainta 1 (ilmainen) — lisää Asetuksissa (aistudio.google.com)",
                                )
                            } else {
                                lang.t(
                                    "No Gemini key yet — tap to add Key 2 (Paid) or Key 1 (Free) in Settings",
                                    "Ei Gemini-avainta — lisää Avain 2 (maksullinen) tai Avain 1 Asetuksissa",
                                )
                            }
                            Provider.OPENROUTER -> lang.t(
                                "No OpenRouter key yet — tap to add free key (openrouter.ai)",
                                "Ei OpenRouter-avainta — lisää ilmainen avain Asetuksissa (openrouter.ai)",
                            )
                            else -> lang.t(
                                "No Claude API key yet — tap to set up in Settings → Keys",
                                "Ei Claude API -avainta — lisää Asetukset → Avaimet",
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            } else if (selectedTab == Provider.ORBI_TOOLS && !state.localLlm.hasAnyModel) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ext.thinkingContainer)
                        .border(1.dp, ext.thinking.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .clickable {
                            onDismiss()
                            onOpenSettings()
                        }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = lang.t(
                            "OrbiTools Smart uses a free offline model — tap to download Qwen3 0.6B in Settings → AI & Phone.",
                            "OrbiTools Smart käyttää ilmaista offline-mallia — napauta ladataksesi Qwen3 0.6B Asetukset → AI & Puhelin -sivulla.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            } else if (selectedTab == Provider.LOCAL) {
                val ramStatus = if (state.localLlm.isLoaded) {
                    lang.t(
                        "On-device · Loaded in RAM (${state.localLlm.loadedBackend ?: "CPU"}) · Auto-unloads when idle",
                        "Laitteella · Muistissa (${state.localLlm.loadedBackend ?: "CPU"}) · Vapauttaa muistin automaattisesti",
                    )
                } else {
                    lang.t(
                        "On-device · Standby (0 MB RAM until you send a message)",
                        "Laitteella · Valmiustila (0 Mt RAM kunnes lähetät viestin)",
                    )
                }
                Text(
                    text = ramStatus,
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.thinking,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(ext.thinkingContainer)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            } else if (selectedTab == Provider.GEMINI) {
                val k1Prev = state.geminiKey1Preview?.takeIf { it.isNotBlank() }
                val k2Prev = state.geminiKey2Preview?.takeIf { it.isNotBlank() }
                val activeKeyBadge = if (state.settings.freeOnly) {
                    val suffix = k1Prev?.let { " · $it" }.orEmpty()
                    lang.t(
                        "Active: Gemini Key 1 (Free models$suffix)",
                        "Käytössä: Gemini-avain 1 (Ilmaiset mallit$suffix)",
                    )
                } else if (state.hasGeminiKey2) {
                    val suffix = k2Prev?.let { " · $it" }.orEmpty()
                    lang.t(
                        "Active: Gemini Key 2 (Paid / All models$suffix)",
                        "Käytössä: Gemini-avain 2 (Maksulliset / Kaikki$suffix)",
                    )
                } else {
                    val suffix = k1Prev?.let { " ($it)" }.orEmpty()
                    lang.t(
                        "Using Key 1$suffix — add Key 2 in Settings to separate paid billing",
                        "Käytössä Avain 1$suffix — lisää Avain 2 Asetuksissa maksullisille malleille",
                    )
                }
                Text(
                    text = activeKeyBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("gemini_active_key_badge"),
                )

                if (!state.settings.freeOnly && k1Prev != null && k2Prev != null && k1Prev == k2Prev) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.78f))
                            .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                            .clickable {
                                onDismiss()
                                onOpenSettings()
                            }
                            .padding(12.dp)
                            .testTag("gemini_identical_keys_warning"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Key,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = lang.t(
                                "Key 1 and Key 2 look identical ($k2Prev). Tap to check Settings so Key 2 uses your paid Gemini key.",
                                "Avain 1 ja Avain 2 näyttävät samalta ($k2Prev). Napauta tarkistaaksesi Asetuksissa, että Avain 2 on maksullinen avain.",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            } else if (selectedTab == Provider.CLAUDE) {
                Text(
                    text = lang.t(
                        "Active: Anthropic Direct API (separate from Claude Pro)",
                        "Käytössä: Anthropic suora API (erillinen Claude Pro -tilauksesta)",
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = OrbiThemeTokens.extended.claudeAccent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(OrbiThemeTokens.extended.claudeAccent.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }

            val models = Models.forProvider(selectedTab, state.settings.freeOnly)
            val accent = providerAccent(selectedTab)
            val activeModelForTab = when (selectedTab) {
                Provider.ORBI_TOOLS -> state.settings.orbiToolsModel
                Provider.LOCAL -> state.settings.localModel
                Provider.GEMINI -> state.settings.geminiModel
                Provider.OPENROUTER -> state.settings.openRouterModel
                Provider.CLAUDE -> state.settings.claudeModel
            }
            val supportedThinking = Models.supportedThinkingLevels(selectedTab, activeModelForTab)
            val activeThinking = Models.effectiveThinkingLevel(selectedTab, activeModelForTab, state.settings.thinkingLevel)

            if (supportedThinking.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("thinking_level_selector_card"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = lang.t("THINKING LEVEL", "AJATTELUTASO"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = Models.shortLabel(activeModelForTab),
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        supportedThinking.forEach { level ->
                            val isSelected = level == activeThinking
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isSelected) accent.copy(alpha = 0.20f)
                                        else MaterialTheme.colorScheme.surface
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (isSelected) accent else MaterialTheme.colorScheme.outlineVariant,
                                        shape = RoundedCornerShape(10.dp),
                                    )
                                    .clickable { onSelectThinkingLevel(level.id) }
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                                    .testTag("thinking_level_chip_${level.id}"),
                            ) {
                                Text(
                                    text = level.label(lang),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) accent else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }

            for (m in models) {
                val selected = state.settings.provider == selectedTab && state.settings.model == m.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (selected) accent.copy(alpha = 0.12f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                        )
                        .border(
                            width = 1.dp,
                            color = if (selected) accent.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(16.dp),
                        )
                        .clickable {
                            onSelectModel(selectedTab, m.id)
                            onDismiss()
                        }
                        .padding(14.dp)
                        .testTag("model_option_${m.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = m.label,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            val pillText = when {
                                selectedTab == Provider.LOCAL -> if (state.localLlm.isDownloaded(m.id)) {
                                    lang.t("READY", "VALMIS")
                                } else {
                                    m.tierTag
                                }
                                m.id == Models.ORBI_TOOLS_SMART_ID -> if (state.localLlm.hasAnyModel) {
                                    val engineName = Models.shortLabel(
                                        if (state.localLlm.isDownloaded(state.settings.localModel)) state.settings.localModel
                                        else state.localLlm.downloadedSizes.keys.firstOrNull().orEmpty()
                                    )
                                    lang.t("READY · $engineName", "VALMIS · $engineName")
                                } else {
                                    lang.t("NEEDS LOCAL MODEL", "VAATII MALLIN")
                                }
                                else -> m.tierTag
                            }
                            Text(
                                text = pillText,
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(accent.copy(alpha = 0.15f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Text(
                            text = m.hint(lang),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (selected) {
                        Spacer(Modifier.width(10.dp))
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = lang.t("Selected", "Valittu"),
                            tint = accent,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            // Live API model discovery + search for Gemini, OpenRouter ($0 free), and Claude
            val supportsLiveFetch = (selectedTab == Provider.GEMINI && providerHasKey) ||
                selectedTab == Provider.OPENROUTER ||
                (selectedTab == Provider.CLAUDE && providerHasKey)

            if (supportsLiveFetch) {
                var liveSearchQuery by remember(selectedTab) { mutableStateOf("") }
                val isBusy = if (selectedTab == Provider.GEMINI) state.keyTestBusy else state.providerModelsBusy
                val fetchMsg = if (selectedTab == Provider.GEMINI) state.keyTestMessage else state.providerModelsMessage
                val fetchOk = if (selectedTab == Provider.GEMINI) state.keyTestOk else state.providerModelsOk
                val rawLiveIds = when (selectedTab) {
                    Provider.GEMINI -> state.discoveredGeminiModels.filter { id -> Models.GEMINI.none { it.id == id } }
                    Provider.OPENROUTER -> state.discoveredOpenRouterFreeModels
                    Provider.CLAUDE -> state.discoveredClaudeModels.filter { id -> Models.CLAUDE.none { it.id == id } }
                    else -> emptyList()
                }
                val liveIds = remember(rawLiveIds, liveSearchQuery) {
                    val tokens = liveSearchQuery.trim().lowercase().split(" ").filter { it.isNotBlank() }
                    if (tokens.isEmpty()) rawLiveIds
                    else rawLiveIds.filter { id ->
                        val low = id.lowercase()
                        tokens.all { low.contains(it) }
                    }
                }
                val sectionLabel = when (selectedTab) {
                    Provider.OPENROUTER -> lang.t("SEARCH LIVE $0 FREE MODELS", "HAE NYT TOIMIVIA 0 € ILMAISMALLEJA")
                    Provider.CLAUDE -> lang.t("SEARCH LIVE CLAUDE MODELS", "HAE TOIMIVIA CLAUDE-MALLEJA")
                    else -> lang.t("SEARCH LIVE MODELS ON YOUR KEY", "HAE AVAIMELLASI SAATAVILLA OLEVIA")
                }

                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = sectionLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = { onFetchLiveModels(selectedTab) },
                        enabled = !isBusy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("fetch_live_models_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (isBusy) lang.t("Loading…", "Haetaan…") else lang.t("Refresh", "Hae"),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }

                if (rawLiveIds.size > 4) {
                    OutlinedTextField(
                        value = liveSearchQuery,
                        onValueChange = { liveSearchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("live_models_search_input"),
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = lang.t(
                                    "Filter ${rawLiveIds.size} live models (e.g. hydrogen, deepseek, qwen)…",
                                    "Suodata ${rawLiveIds.size} mallia (esim. hydrogen, deepseek, qwen)…",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accent,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        ),
                    )
                }

                fetchMsg?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = when (fetchOk) {
                            true -> accent
                            false -> MaterialTheme.colorScheme.error
                            null -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }

                if (liveIds.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        liveIds.take(40).forEach { id ->
                            val isSelected = state.settings.provider == selectedTab && state.settings.model == id
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isSelected) accent.copy(alpha = 0.16f)
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .border(
                                        1.dp,
                                        if (isSelected) accent else MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable {
                                        onSelectModel(selectedTab, id)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    text = id,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = if (isSelected) accent else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }

            if (selectedTab != Provider.ORBI_TOOLS && selectedTab != Provider.LOCAL) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = lang.t("CUSTOM MODEL ID (OPTIONAL)", "OMA MALLITUNNUS (VALINNAINEN)"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = customModelId,
                        onValueChange = { customModelId = it },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("custom_model_input"),
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = when (selectedTab) {
                                    Provider.GEMINI -> "e.g. gemini-4-hydrogen"
                                    Provider.OPENROUTER -> "e.g. openrouter/free"
                                    else -> "e.g. claude-fable-5-2"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accent,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        ),
                    )
                    Button(
                        onClick = {
                            if (customModelId.isNotBlank()) {
                                onSelectModel(selectedTab, customModelId.trim())
                                onDismiss()
                            }
                        },
                        enabled = customModelId.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accent,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("apply_custom_model_button"),
                    ) {
                        Text(lang.t("Use", "Käytä"))
                    }
                }
            }
        }
    }
}

@Composable
internal fun providerAccent(provider: Provider) = when (provider) {
    Provider.ORBI_TOOLS -> MaterialTheme.colorScheme.secondary
    Provider.LOCAL -> OrbiThemeTokens.extended.thinking
    Provider.GEMINI -> MaterialTheme.colorScheme.primary
    Provider.OPENROUTER -> OrbiThemeTokens.extended.speaking
    Provider.CLAUDE -> OrbiThemeTokens.extended.claudeAccent
}
