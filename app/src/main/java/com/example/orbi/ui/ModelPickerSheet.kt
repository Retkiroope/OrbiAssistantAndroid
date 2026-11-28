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
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ModelPickerSheet(
    state: OrbiUiState,
    onSelectModel: (Provider, String) -> Unit,
    onFetchLiveModels: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lang = state.lang
    val ext = OrbiThemeTokens.extended
    val availableProviders = if (state.settings.freeOnly) {
        listOf(Provider.ORBI_TOOLS, Provider.GEMINI, Provider.GROQ, Provider.OPENROUTER)
    } else {
        listOf(Provider.ORBI_TOOLS, Provider.GEMINI, Provider.GROQ, Provider.OPENROUTER, Provider.CLAUDE)
    }
    var selectedTab by remember {
        mutableStateOf(
            if (state.settings.freeOnly && state.settings.provider == Provider.CLAUDE) Provider.GEMINI
            else state.settings.provider
        )
    }
    var customModelId by remember { mutableStateOf("") }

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
                if (state.settings.freeOnly) {
                    Text(
                        text = lang.t("FREE ONLY", "VAIN ILMAISET"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            // Horizontally scrollable provider tabs: OrbiTools | Gemini | Groq | OpenRouter | Claude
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
                        Provider.GEMINI -> state.hasGeminiKey1 || state.hasGeminiKey2
                        Provider.GROQ -> state.hasGroqKey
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
                Provider.GEMINI -> state.hasGeminiKey1 || state.hasGeminiKey2
                Provider.GROQ -> state.hasGroqKey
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
                            Provider.GEMINI -> lang.t(
                                "No Gemini key yet — tap to add free key (aistudio.google.com)",
                                "Ei Gemini-avainta — lisää ilmainen avain Asetuksissa (aistudio.google.com)",
                            )
                            Provider.GROQ -> lang.t(
                                "No Groq key yet — tap to add free high-limit key (console.groq.com)",
                                "Ei Groq-avainta — lisää ilmainen korkean rajan avain (console.groq.com)",
                            )
                            Provider.OPENROUTER -> lang.t(
                                "No OpenRouter key yet — tap to add free key (openrouter.ai)",
                                "Ei OpenRouter-avainta — lisää ilmainen avain Asetuksissa (openrouter.ai)",
                            )
                            else -> lang.t(
                                "No Claude API key yet — tap to add in Settings",
                                "Ei Claude API -avainta — lisää Asetuksissa",
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            val models = Models.forProvider(selectedTab, state.settings.freeOnly)
            val accent = providerAccent(selectedTab)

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
                            Text(
                                text = m.tierTag,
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

            // Live API model discovery for Gemini keys
            if (selectedTab == Provider.GEMINI && providerHasKey) {
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = lang.t("LIVE MODELS ON YOUR KEY", "AVAIMELLASI SAATAVILLA OLEVAT"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onFetchLiveModels,
                        enabled = !state.keyTestBusy,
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
                            text = if (state.keyTestBusy) lang.t("Loading…", "Haetaan…") else lang.t("Refresh", "Hae"),
                            style = MaterialTheme.typography.labelSmall,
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

                val extraModels = state.discoveredGeminiModels.filter { id ->
                    Models.GEMINI.none { it.id == id }
                }
                if (extraModels.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        extraModels.forEach { id ->
                            val isSelected = state.settings.provider == Provider.GEMINI && state.settings.model == id
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .border(
                                        1.dp,
                                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable {
                                        onSelectModel(Provider.GEMINI, id)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    text = id,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }

            if (selectedTab != Provider.ORBI_TOOLS) {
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
                                    Provider.GEMINI -> "e.g. gemini-3.8-flash"
                                    Provider.GROQ -> "e.g. llama-3.3-70b-versatile"
                                    Provider.OPENROUTER -> "e.g. openrouter/free"
                                    else -> "e.g. claude-sonnet-5-5"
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
    Provider.GEMINI -> MaterialTheme.colorScheme.primary
    Provider.GROQ -> OrbiThemeTokens.extended.thinking
    Provider.OPENROUTER -> OrbiThemeTokens.extended.speaking
    Provider.CLAUDE -> OrbiThemeTokens.extended.claudeAccent
}
