package com.example.orbi.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.orbi.DesktopLocalAiModelOption
import com.example.orbi.DesktopProviderModelStat
import com.example.orbi.DesktopQuickItem
import com.example.orbi.OrbiController
import com.example.orbi.OrbiUiState
import com.example.orbi.core.Lang
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

enum class DesktopPanelTab {
    USAGE,
    STEPS,
    CHATS,
    REMOTE,
    WATCH,
    HOME,
    SETTINGS,
}

enum class DesktopSettingsSubTab {
    GENERAL,
    VOICE,
    AI,
    QUICK,
}

@Composable
fun DesktopSidePanel(
    state: OrbiUiState,
    controller: OrbiController,
    activeTab: DesktopPanelTab,
    settingsSubTab: DesktopSettingsSubTab,
    onSelectTab: (DesktopPanelTab) -> Unit,
    onSelectSettingsSubTab: (DesktopSettingsSubTab) -> Unit,
    onOpenModelPicker: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lang = state.lang
    val d = state.desktop
    val tabs = remember(d.isDev, lang) {
        buildList {
            add(DesktopPanelTab.USAGE to lang.t("Usage", "Käyttö"))
            add(DesktopPanelTab.STEPS to lang.t("Steps", "Vaiheet"))
            add(DesktopPanelTab.CHATS to lang.t("Chats", "Chatit"))
            add(DesktopPanelTab.REMOTE to lang.t("Remote", "Etä"))
            add(DesktopPanelTab.WATCH to lang.t("Live", "Live"))
            if (d.isDev || !d.sharedEdition) {
                add(DesktopPanelTab.HOME to lang.t("Home", "Koti"))
            }
            add(DesktopPanelTab.SETTINGS to lang.t("Settings", "Asetukset"))
        }
    }

    LaunchedEffect(activeTab) {
        when (activeTab) {
            DesktopPanelTab.USAGE -> controller.desktopRefreshUsage()
            DesktopPanelTab.CHATS -> controller.refreshChats()
            DesktopPanelTab.HOME -> controller.desktopRefreshHome()
            DesktopPanelTab.REMOTE -> controller.refreshPlatformStatus()
            DesktopPanelTab.WATCH -> controller.desktopRefreshLiveWatch(probe = true)
            DesktopPanelTab.SETTINGS -> {
                controller.refreshPlatformStatus()
                controller.desktopRefreshLocalAi()
            }
            DesktopPanelTab.STEPS -> Unit
        }
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF12141A))
            .border(1.dp, Color(0xFF1E222D), RoundedCornerShape(18.dp)),
    ) {
        // Segmented Top Panel Tabs + Close (✕)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0F1117))
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for ((tab, label) in tabs) {
                    val active = activeTab == tab
                    val shape = RoundedCornerShape(11.dp)
                    Box(
                        modifier = Modifier
                            .clip(shape)
                            .background(if (active) Color(0xFF1D2808) else Color.Transparent)
                            .border(
                                width = 1.dp,
                                color = if (active) Color(0x8CB8FF00) else Color.Transparent,
                                shape = shape,
                            )
                            .clickable { onSelectTab(tab) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("desktop_panel_tab_${tab.name.lowercase()}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }

            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(30.dp)
                    .testTag("desktop_panel_close_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = lang.t("Close panel (Esc)", "Sulje paneeli (Esc)"),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        HorizontalDivider(color = Color(0xFF1E222D))

        AnimatedContent(
            targetState = activeTab,
            transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(90)) },
            label = "desktop_side_panel_body",
            modifier = Modifier.weight(1f),
        ) { tab ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    DesktopPanelTab.USAGE -> DesktopUsagePanelBody(state, controller, lang)
                    DesktopPanelTab.STEPS -> DesktopStepsPanelBody(state, lang)
                    DesktopPanelTab.CHATS -> DesktopChatsPanelBody(state, controller, lang)
                    DesktopPanelTab.REMOTE -> DesktopRemotePanelBody(state, controller, lang)
                    DesktopPanelTab.WATCH -> DesktopLiveWatchPanelBody(state, controller, lang)
                    DesktopPanelTab.HOME -> DesktopHomePanelBody(state, controller, lang)
                    DesktopPanelTab.SETTINGS -> DesktopWindowsSettingsBody(
                        state = state,
                        controller = controller,
                        lang = lang,
                        subTab = settingsSubTab,
                        onSelectSubTab = onSelectSettingsSubTab,
                        onOpenModelPicker = onOpenModelPicker,
                    )
                }
            }
        }
    }
}

// ============================================================================
// 1. USAGE & LIMITS PANEL (Full Windows Breakdown)
// ============================================================================

@Composable
private fun DesktopUsagePanelBody(
    state: OrbiUiState,
    controller: OrbiController,
    lang: Lang,
) {
    val d = state.desktop
    val u = d.usageDetail
    val ext = OrbiThemeTokens.extended

    val userTurns = state.turns.count { it.role == "user" }
    val aiReplies = state.turns.count { it.role == "assistant" }
    val chatTok = (state.turns.sumOf { it.text.length } / 4).coerceAtLeast(0)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        PanelSectionLabel(lang.t("USAGE & LIMITS", "KÄYTTÖ & RAJAT"))
        PanelSmallButton(
            label = lang.t("Refresh", "Päivitä"),
            onClick = controller::desktopRefreshUsage,
        )
    }

    // Active Engine Hero
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF12170D))
            .border(1.dp, Color(0x73B8FF00), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = lang.t("ACTIVE ENGINE", "AKTIIVINEN MOOTTORI"),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = if (d.activeMode == "local") lang.t("OFFLINE", "PAIKALLINEN") else lang.t("ACTIVE", "KÄYTÖSSÄ"),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF1D2808))
                    .border(1.dp, Color(0x73B8FF00), RoundedCornerShape(999.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        Text(
            text = d.activeModelLabel.ifBlank { "Orbi" },
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = listOfNotNull(
                d.activeMode.takeIf { it.isNotBlank() },
                d.activeModelId.takeIf { it.isNotBlank() },
            ).joinToString(" · ").ifBlank { d.bridgeStatus },
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }

    // 4 KPI Grid
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KpiMetricCard(
            label = lang.t("TODAY REQUESTS", "PYYNNÖT TÄNÄÄN"),
            value = "${u.todayTotalReqs}",
            valueColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        KpiMetricCard(
            label = lang.t("TODAY TOKENS", "TOKENIT TÄNÄÄN"),
            value = "~${fmtCompactTokens(u.todayTotalTokens)}",
            valueColor = ext.speaking,
            modifier = Modifier.weight(1f),
        )
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KpiMetricCard(
            label = lang.t("CHAT CONTEXT", "CHAT-KONTEKSTI"),
            value = "~${fmtCompactTokens(chatTok.toLong())} tok",
            valueColor = ext.thinking,
            modifier = Modifier.weight(1f),
        )
        KpiMetricCard(
            label = lang.t("TURNS / PROMPTS", "VUOROT / VIESTIT"),
            value = "$aiReplies / $userTurns",
            valueColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }

    // Claude Pro Plan Windows
    PanelCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = lang.t("Claude Pro Plan Windows", "Claude Pro -rajat"),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
            )
            if (u.proSeenAt.isNotBlank()) {
                Text(
                    text = u.proSeenAt,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = ext.textTertiary,
                )
            }
        }
        if (u.claudeProWindows.isEmpty()) {
            Text(
                text = lang.t("No Claude Pro session limits recorded yet.", "Ei tallennettuja Claude Pro -rajoja vielä."),
                style = MaterialTheme.typography.bodySmall,
                color = ext.textTertiary,
            )
        } else {
            for (win in u.claudeProWindows) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = win.key.replace('_', ' '),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (win.resetsAt.isNotBlank()) {
                            Text(
                                text = "${lang.t("resets", "nollautuu")} ${win.resetsAt}  ",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.textTertiary,
                            )
                        }
                        Text(
                            text = "${win.usedPct}%",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { (win.usedPct / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = if (win.usedPct > 85) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        trackColor = Color(0xFF222631),
                    )
                }
            }
        }
    }

    // Antigravity Today
    ProviderUsageCard(
        title = "Antigravity ${lang.t("Today", "Tänään")}",
        titleColor = MaterialTheme.colorScheme.primary,
        rightSummary = "${u.antigravityTodayReqs} req · ~${fmtCompactTokens(u.antigravityTodayTokens)} tok",
        rows = u.antigravityModels,
        emptyText = lang.t("No Antigravity requests today.", "Ei Antigravity-pyyntöjä tänään."),
    )

    // Gemini Free Tier Today
    ProviderUsageCard(
        title = "Gemini Free Tier ${lang.t("Today", "Tänään")}",
        titleColor = ext.speaking,
        rightSummary = if (u.geminiResetAt.isNotBlank()) "${lang.t("Resets", "Nollautuu")} ${u.geminiResetAt}" else "",
        rows = u.geminiModels,
        emptyText = lang.t("No Gemini requests today.", "Ei Gemini-pyyntöjä tänään."),
    )

    // OpenCode Today
    ProviderUsageCard(
        title = "OpenCode ${lang.t("Today", "Tänään")}",
        titleColor = ext.thinking,
        rightSummary = "${u.openCodeTodayReqs} req",
        rows = u.openCodeModels,
        emptyText = lang.t("No OpenCode requests today.", "Ei OpenCode-pyyntöjä tänään."),
    )

    // Claude API Credits
    PanelCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = lang.t("Claude API Credits", "Claude API -krediitit"),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = ext.thinking,
            )
            Text(
                text = "${u.claudeTotalReqs} ${lang.t("total req", "pyyntöä")}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpendMiniCard(lang.t("Today", "Tänään"), u.claudeTodayUsd, Modifier.weight(1f))
            SpendMiniCard(lang.t("Month", "Kuukausi"), u.claudeMonthUsd, Modifier.weight(1f))
            SpendMiniCard(lang.t("All time", "Yhteensä"), u.claudeAllUsd, Modifier.weight(1f))
        }
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PanelPrimaryButton(
            label = lang.t("AI Studio Limits ↗", "AI Studio -rajat ↗"),
            onClick = { controller.desktopOpenExternalUrl("https://aistudio.google.com/usage") },
            modifier = Modifier.weight(1f),
        )
        PanelSmallButton(
            label = lang.t("Reset Chat", "Tyhjennä chat"),
            onClick = controller::newChat,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun KpiMetricCard(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF141720))
            .border(1.dp, Color(0xFF1E222D), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.ExtraBold,
            ),
            color = valueColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun SpendMiniCard(label: String, usd: Double, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF101218))
            .border(1.dp, Color(0xFF1E222D), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = OrbiThemeTokens.extended.textTertiary,
            maxLines = 1,
        )
        Text(
            text = String.format(Locale.US, "$%.2f", usd),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
            ),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun ProviderUsageCard(
    title: String,
    titleColor: Color,
    rightSummary: String,
    rows: List<DesktopProviderModelStat>,
    emptyText: String,
) {
    PanelCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = titleColor,
            )
            if (rightSummary.isNotBlank()) {
                Text(
                    text = rightSummary,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (rows.isEmpty()) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodySmall,
                color = OrbiThemeTokens.extended.textTertiary,
            )
        } else {
            for (r in rows) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF101218))
                        .border(1.dp, Color(0xFF1E222D), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = r.model,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (r.limitedNote.isNotBlank()) {
                            Text(
                                text = r.limitedNote,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "${r.requests} req",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (r.tokens > 0) {
                            Text(
                                text = "~${fmtCompactTokens(r.tokens)} tok",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// 2. LIVE ACTIVITY TRACE (STEPS) PANEL
// ============================================================================

@Composable
private fun DesktopStepsPanelBody(
    state: OrbiUiState,
    lang: Lang,
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val steps = state.desktop.detailedSteps
    val openIds = remember { mutableStateMapOf<String, Boolean>() }
    var copied by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        PanelSectionLabel(lang.t("LIVE ACTIVITY TRACE", "LIVE-VAIHEET"))
        if (steps.isNotEmpty()) {
            PanelSmallButton(
                label = if (copied) lang.t("Copied ✓", "Kopioitu ✓") else lang.t("Copy trace", "Kopioi"),
                onClick = {
                    val trace = steps.mapIndexed { idx, s ->
                        val head = "${idx + 1}. ${s.desc}" +
                            (if (s.cmd.isNotBlank()) " [${s.cmd}]" else "") +
                            " (${s.status}${if (s.durationSec > 0.05) String.format(Locale.US, ", %.1fs", s.durationSec) else ""})"
                        val extra = listOfNotNull(
                            s.detail.takeIf { it.isNotBlank() },
                            s.result.takeIf { it.isNotBlank() }?.let { "Result: $it" },
                        ).joinToString("\n   ")
                        if (extra.isNotBlank()) "$head\n   $extra" else head
                    }.joinToString("\n")
                    clipboard.setText(AnnotatedString(trace))
                    copied = true
                },
            )
        }
    }

    if (steps.isEmpty()) {
        PanelCard {
            Text(
                text = lang.t(
                    "No steps yet. Real-time tool calls and progress appear here while Orbi works.",
                    "Ei vaiheita vielä. Reaaliaikaiset työkalut näkyvät tässä, kun Orbi työskentelee.",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        steps.forEachIndexed { idx, s ->
            val hasInfo = s.detail.isNotBlank() || s.result.isNotBlank() || s.cmd.isNotBlank()
            val isOpen = hasInfo && openIds[s.id] == true
            val isRun = s.status == "running"
            val isErr = s.status == "error"
            val badgeFg = when {
                isRun -> OrbiThemeTokens.extended.thinking
                isErr -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.primary
            }
            val badgeBg = when {
                isRun -> Color(0xFF2B2009)
                isErr -> Color(0xFF2C1218)
                else -> Color(0xFF1D2808)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(13.dp))
                    .background(Color(0xFF161922))
                    .border(1.dp, if (isOpen) Color(0xFF2E3445) else Color(0xFF1E222D), RoundedCornerShape(13.dp)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = hasInfo) { openIds[s.id] = !isOpen }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(badgeBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = when {
                                isRun -> "●"
                                isErr -> "✕"
                                else -> "✓"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeFg,
                        )
                    }
                    Text(
                        text = "${idx + 1}. ${s.desc}",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = when {
                            isRun -> "live…"
                            s.durationSec > 0.05 -> String.format(Locale.US, "%.1fs", s.durationSec)
                            else -> ""
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (hasInfo) {
                        Icon(
                            imageVector = if (isOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null,
                            tint = OrbiThemeTokens.extended.textTertiary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                AnimatedVisibility(visible = isOpen) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color(0xFF0E1016))
                            .border(1.dp, Color(0xFF1E222D), RoundedCornerShape(9.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (s.detail.isNotBlank()) {
                            Text(
                                text = s.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (s.cmd.isNotBlank() && !s.detail.contains(s.cmd)) {
                            Text(
                                text = s.cmd,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (s.result.isNotBlank()) {
                            HorizontalDivider(color = Color(0xFF1E222D))
                            Text(
                                text = s.result,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = if (isErr) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// 3. CHATS HISTORY PANEL
// ============================================================================

@Composable
private fun DesktopChatsPanelBody(
    state: OrbiUiState,
    controller: OrbiController,
    lang: Lang,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        PanelSectionLabel(lang.t("SAVED CHATS", "TALLENNETUT KESKUSTELUT"))
        PanelPrimaryButton(
            label = "+ ${lang.t("New chat", "Uusi chat")}",
            onClick = controller::newChat,
        )
    }

    if (state.savedChats.isEmpty()) {
        PanelCard {
            Text(
                text = lang.t("No saved chats yet.", "Ei tallennettuja keskusteluja."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        for (chat in state.savedChats) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF161922))
                    .border(1.dp, Color(0xFF1E222D), RoundedCornerShape(14.dp))
                    .clickable { controller.openChat(chat) }
                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val parts = chat.title.split("  ·  ")
                    Text(
                        text = parts.getOrNull(1) ?: chat.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOfNotNull(
                            parts.firstOrNull()?.takeIf { parts.size > 1 },
                            if (chat.turns.isNotEmpty()) "${chat.turns.size} ${lang.t("messages", "viestiä")}" else null,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = { controller.deleteChat(chat) },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = lang.t("Delete", "Poista"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

// ============================================================================
// 4. PHONE REMOTE HOST PANEL (WITH NATIVE QR CODE)
// ============================================================================

@Composable
private fun DesktopRemotePanelBody(
    state: OrbiUiState,
    controller: OrbiController,
    lang: Lang,
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val rem = state.desktop.remoteHost
    var copied by remember { mutableStateOf(false) }

    PanelSectionLabel(lang.t("PHONE REMOTE CONTROL (API V2)", "PUHELIMEN ETÄOHJAUS (API V2)"))

    PanelCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = lang.t("LAN Remote Server", "Lähiverkon etäpalvelin"),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (rem.running) {
                        rem.url.ifBlank { "http://${rem.ip}:${rem.port}" }
                    } else {
                        lang.t("Stopped · Same Wi-Fi only", "Pysäytetty · Vain sama Wi-Fi")
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = if (rem.running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (rem.running) {
                PanelSmallButton(
                    label = lang.t("Stop", "Pysäytä"),
                    onClick = controller::desktopStopRemoteServer,
                )
            } else {
                PanelPrimaryButton(
                    label = lang.t("Start", "Käynnistä"),
                    onClick = { controller.desktopStartRemoteServer(rem.port.takeIf { it > 0 } ?: 8765) },
                )
            }
        }

        SettingsToggleRow(
            label = lang.t("Start Remote automatically with Orbi", "Käynnistä etäyhteys automaattisesti"),
            hint = lang.t("Keep LAN pairing ready whenever Orbi opens.", "Pidä lähiverkkoyhteys valmiina kun Orbi käynnistyy."),
            checked = rem.autostart,
            testTag = "remote_autostart_switch",
            onCheckedChange = { controller.desktopSetHostSetting("remote_autostart", it) },
        )

        val pairTarget = rem.pairUrl.ifBlank {
            if (rem.url.isNotBlank() && rem.pin.isNotBlank()) "${rem.url}#pin=${rem.pin}" else ""
        }
        if (rem.running && pairTarget.isNotBlank()) {
            HorizontalDivider(color = Color(0xFF1E222D))
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QrCodeCanvas(text = pairTarget, boxSize = 180.dp)
                Text(
                    text = lang.t(
                        "Scan from Orbi Android (PC button) or any phone camera on your Wi-Fi",
                        "Skannaa Orbi Androidilla (PC-nappi) tai puhelimen kameralla samassa Wi-Fi-verkossa",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (rem.pin.isNotBlank()) {
            HorizontalDivider(color = Color(0xFF1E222D))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = lang.t("6-digit Pairing PIN", "6-numeroinen parituskoodi"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = rem.pin,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PanelSmallButton(
                        label = lang.t("New PIN", "Uusi PIN"),
                        onClick = controller::desktopRegenerateRemotePin,
                    )
                    if (pairTarget.isNotBlank()) {
                        PanelSmallButton(
                            label = if (copied) lang.t("Copied ✓", "Kopioitu ✓") else lang.t("Copy URL", "Kopioi osoite"),
                            onClick = {
                                clipboard.setText(AnnotatedString(pairTarget))
                                copied = true
                            },
                        )
                    }
                }
            }
        }

        if (rem.clientCount > 0) {
            HorizontalDivider(color = Color(0xFF1E222D))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${rem.clientCount} ${lang.t("connected device(s)", "yhdistettyä laitetta")}: ${rem.clients.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                PanelSmallButton(
                    label = lang.t("Disconnect all", "Katkaise kaikki"),
                    onClick = controller::desktopDisconnectAllRemoteClients,
                )
            }
        }
    }
}

// ============================================================================
// 5. IKEA SMART HOME (TRÅDFRI) PANEL
// ============================================================================

@Composable
private fun DesktopHomePanelBody(
    state: OrbiUiState,
    controller: OrbiController,
    lang: Lang,
) {
    val h = state.desktop.home
    var pairIp by remember(h.discoveredIp) { mutableStateOf(h.discoveredIp) }
    var pairCode by remember { mutableStateOf("") }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        PanelSectionLabel(lang.t("IKEA SMART HOME", "IKEA ÄLYKOTI"))
        PanelSmallButton(
            label = lang.t("Refresh", "Päivitä"),
            onClick = controller::desktopRefreshHome,
        )
    }

    if (!h.loaded) {
        PanelCard {
            Text(
                text = lang.t("Loading lights…", "Ladataan valoja…"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    if (!h.ok) {
        PanelCard {
            Text(
                text = h.error.ifBlank { lang.t("Lights are not connected yet.", "Valoja ei ole vielä yhdistetty.") },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = lang.t("Pair IKEA TRÅDFRI Gateway", "Yhdistä IKEA TRÅDFRI -reititin"),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = pairIp,
                    onValueChange = { pairIp = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text(lang.t("Gateway IP (192.168.1.50)", "Reitittimen IP"), style = MaterialTheme.typography.bodySmall) },
                    shape = RoundedCornerShape(11.dp),
                    colors = panelTextFieldColors(),
                )
                PanelSmallButton(
                    label = lang.t("Find", "Etsi"),
                    onClick = controller::desktopDiscoverHomeGateway,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = pairCode,
                    onValueChange = { pairCode = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    placeholder = { Text(lang.t("Security code (under gateway)", "Turvakoodi"), style = MaterialTheme.typography.bodySmall) },
                    shape = RoundedCornerShape(11.dp),
                    colors = panelTextFieldColors(),
                )
                PanelPrimaryButton(
                    label = if (h.pairing) "…" else lang.t("Pair", "Yhdistä"),
                    enabled = !h.pairing && pairIp.isNotBlank() && pairCode.isNotBlank(),
                    onClick = { controller.desktopPairHomeGateway(pairIp.trim(), pairCode.trim()) },
                )
            }
            if (h.pairMessage.isNotBlank()) {
                Text(
                    text = h.pairMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelPrimaryButton(
                label = lang.t("All on", "Kaikki päälle"),
                onClick = { controller.desktopControlHome("on", "all") },
                modifier = Modifier.weight(1f),
            )
            PanelSmallButton(
                label = lang.t("All off", "Kaikki pois"),
                onClick = { controller.desktopControlHome("off", "all") },
                modifier = Modifier.weight(1f),
            )
        }

        for (g in h.groups) {
            PanelCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(g.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                        Text(lang.t("Room", "Huone"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (g.on) {
                        PanelPrimaryButton(
                            label = lang.t("On", "Päällä"),
                            onClick = { controller.desktopControlHome("off", g.name) },
                        )
                    } else {
                        PanelSmallButton(
                            label = lang.t("Off", "Pois"),
                            onClick = { controller.desktopControlHome("on", g.name) },
                        )
                    }
                }
            }
        }

        for (light in h.lights) {
            var sliderVal by remember(light.id, light.brightness) {
                mutableFloatStateOf((light.brightness ?: 50).toFloat())
            }
            PanelCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = light.name,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (light.brightness != null) {
                            Text(
                                text = "${sliderVal.roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    if (light.on) {
                        PanelPrimaryButton(
                            label = lang.t("On", "Päällä"),
                            onClick = { controller.desktopControlHome("off", light.name) },
                        )
                    } else {
                        PanelSmallButton(
                            label = lang.t("Off", "Pois"),
                            onClick = { controller.desktopControlHome("on", light.name) },
                        )
                    }
                }
                if (light.brightness != null) {
                    Slider(
                        value = sliderVal,
                        onValueChange = { sliderVal = it },
                        onValueChangeFinished = {
                            controller.desktopControlHome("on", light.name, sliderVal.roundToInt().coerceIn(1, 100))
                        },
                        valueRange = 1f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.onSurface,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = Color(0xFF222631),
                        ),
                    )
                }
            }
        }
    }
}

// ============================================================================
// 6. CLEAN WINDOWS-ONLY 4-TAB SETTINGS (General | Voice | AI & PC | Quick Bar)
// ============================================================================

@Composable
private fun DesktopWindowsSettingsBody(
    state: OrbiUiState,
    controller: OrbiController,
    lang: Lang,
    subTab: DesktopSettingsSubTab,
    onSelectSubTab: (DesktopSettingsSubTab) -> Unit,
    onOpenModelPicker: () -> Unit,
) {
    val d = state.desktop
    val s = state.settings
    val subTabs = listOf(
        DesktopSettingsSubTab.GENERAL to lang.t("General", "Yleiset"),
        DesktopSettingsSubTab.VOICE to lang.t("Voice", "Ääni"),
        DesktopSettingsSubTab.AI to lang.t("AI & PC", "AI & PC"),
        DesktopSettingsSubTab.QUICK to lang.t("Quick Bar", "Pikapalkki"),
    )

    // 4-column segmented sub-tab bar matching Windows WebView2
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(Color(0xFF181D28))
            .border(1.dp, Color(0xFF343E52), RoundedCornerShape(13.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((id, label) in subTabs) {
            val active = subTab == id
            val shape = RoundedCornerShape(10.dp)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(if (active) Color(0xFF1D2808) else Color.Transparent)
                    .border(1.dp, if (active) Color(0x80B8FF00) else Color.Transparent, shape)
                    .clickable { onSelectSubTab(id) }
                    .padding(vertical = 7.dp)
                    .testTag("desktop_settings_sub_${id.name.lowercase()}"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }

    when (subTab) {
        DesktopSettingsSubTab.GENERAL -> DesktopGeneralSubTab(state, controller, lang)
        DesktopSettingsSubTab.VOICE -> DesktopVoiceSubTab(state, controller, lang)
        DesktopSettingsSubTab.AI -> DesktopAiAndPcSubTab(state, controller, lang, onOpenModelPicker)
        DesktopSettingsSubTab.QUICK -> DesktopQuickBarSubTab(state, controller, lang)
    }
}

@Composable
private fun DesktopGeneralSubTab(
    state: OrbiUiState,
    controller: OrbiController,
    lang: Lang,
) {
    val d = state.desktop
    val s = state.settings
    var newNote by remember { mutableStateOf("") }

    PanelSectionLabel(lang.t("START & BACKGROUND POPUP", "KÄYNNISTYS & TAUSTAPOPUP"))
    PanelCard {
        SettingsToggleRow(
            label = lang.t("Start with Windows", "Käynnistä Windowsin mukana"),
            hint = lang.t("Launch Orbi automatically when you sign in.", "Käynnistä Orbi automaattisesti kirjautuessa."),
            checked = d.startWithWindows,
            testTag = "win_start_with_windows",
            onCheckedChange = { controller.desktopSetHostSetting("start_with_windows", it) },
        )
        SettingsToggleRow(
            label = lang.t("Open my last chat on start", "Avaa viimeisin keskustelu käynnistyksessä"),
            hint = lang.t("Pick up right where you left off.", "Jatka siitä mihin jäit."),
            checked = s.reopenLastChat,
            testTag = "win_reopen_last_chat",
            onCheckedChange = { controller.updateSettings(s.copy(reopenLastChat = it)) },
        )
        SettingsToggleRow(
            label = lang.t("Open Orbi minimized", "Avaa Orbi pienennettynä"),
            hint = lang.t("Start quietly in the background.", "Käynnistä hiljaa taustalle."),
            checked = d.startMinimized,
            testTag = "win_start_minimized",
            onCheckedChange = { controller.desktopSetHostSetting("start_minimized", it) },
        )
        SettingsToggleRow(
            label = lang.t("Show popup on background activity", "Näytä popup taustatoiminnassa"),
            hint = lang.t(
                "Automatically pops up while listening, thinking, or answering when minimized.",
                "Aukeaa automaattisesti kun Orbi kuuntelee, ajattelee tai vastaa pienennettynä.",
            ),
            checked = d.popupOnBackground,
            testTag = "win_popup_on_background",
            onCheckedChange = { controller.desktopSetHostSetting("popup_on_background", it) },
        )
        SettingsToggleRow(
            label = lang.t("Always show mini popup when minimized", "Näytä mini-popup aina pienennettynä"),
            hint = lang.t(
                "Keep the compact floating popup visible whenever you minimize Orbi.",
                "Pidä kompakti kelluva popup näkyvillä aina kun pienennät ikkunan.",
            ),
            checked = d.popupWhenMinimized,
            testTag = "win_popup_when_minimized",
            onCheckedChange = { controller.desktopSetHostSetting("popup_when_minimized", it) },
        )
    }

    PanelSectionLabel(lang.t("LANGUAGE", "KIELI"))
    PanelCard {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (opt in Lang.entries) {
                val active = s.lang == opt
                if (active) {
                    PanelPrimaryButton(
                        label = if (opt == Lang.FI) "Suomi (FI)" else "English (EN)",
                        onClick = { controller.updateSettings(s.copy(lang = opt)) },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    PanelSmallButton(
                        label = if (opt == Lang.FI) "Suomi (FI)" else "English (EN)",
                        onClick = { controller.updateSettings(s.copy(lang = opt)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    PanelSectionLabel(lang.t("SAVED NOTES", "MUISTIINPANOT"))
    PanelCard {
        if (state.notes.isEmpty()) {
            Text(
                text = lang.t(
                    "Nothing yet. Say \"remember that …\" or add a note below.",
                    "Ei vielä mitään. Sano \"muista että …\" tai lisää alle.",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            state.notes.forEachIndexed { idx, note ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF1E2433))
                        .border(1.dp, Color(0xFF364054), RoundedCornerShape(10.dp))
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { controller.removeNote(idx) }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = newNote,
                onValueChange = { newNote = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text(lang.t("Add a memory note…", "Lisää muistiinpano…"), style = MaterialTheme.typography.bodySmall) },
                shape = RoundedCornerShape(11.dp),
                colors = panelTextFieldColors(),
            )
            PanelPrimaryButton(
                label = lang.t("Add", "Lisää"),
                enabled = newNote.isNotBlank(),
                onClick = {
                    controller.addManualNote(newNote.trim())
                    newNote = ""
                },
            )
        }
    }

    PanelSectionLabel(lang.t("ABOUT", "TIETOJA"))
    PanelCard {
        val edLabel = if (d.isDev) "DEV Edition" else "Public Edition"
        Text(
            text = "Orbi v${d.version.ifBlank { "1.5.0" }} · Compose Desktop ($edLabel)",
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = d.bridgeStatus,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun DesktopVoiceSubTab(
    state: OrbiUiState,
    controller: OrbiController,
    lang: Lang,
) {
    val d = state.desktop
    val s = state.settings
    val pctDelta = ((s.speechRate - 1f) * 100f).roundToInt()

    PanelSectionLabel(lang.t("SPEECH OUTPUT", "PUHEEN TOISTO"))
    PanelCard {
        SettingsToggleRow(
            label = lang.t("Voice replies on", "Puhevastaukset päällä"),
            hint = lang.t("Speak Orbi's answers aloud.", "Lue Orbin vastaukset ääneen."),
            checked = s.voiceOn,
            testTag = "win_voice_on",
            onCheckedChange = { controller.updateSettings(s.copy(voiceOn = it)) },
        )
        SettingsToggleRow(
            label = lang.t("Read typed replies too", "Lue myös kirjoitetut vastaukset"),
            hint = lang.t("Off: only spoken questions are answered aloud.", "Pois: vain puhuttuihin vastataan ääneen."),
            checked = s.readTypedReplies,
            testTag = "win_read_typed",
            onCheckedChange = { controller.updateSettings(s.copy(readTypedReplies = it)) },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(lang.t("Speed", "Puheen nopeus"), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                Text(lang.t("How fast Orbi talks.", "Kuinka nopeasti Orbi puhuu."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (pctDelta > 0) "+$pctDelta%" else "$pctDelta%",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.primary,
                )
                PanelSmallButton(label = lang.t("Test", "Testaa"), onClick = controller::testVoice)
            }
        }
        Slider(
            value = s.speechRate,
            onValueChange = { raw ->
                val snapped = (raw * 20f).roundToInt() / 20f
                controller.updateSettings(s.copy(speechRate = snapped))
            },
            valueRange = 0.7f..1.4f,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.onSurface,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = Color(0xFF222631),
            ),
        )
    }

    PanelSectionLabel(lang.t("TALKING & MICROPHONE", "PUHUMINEN & MIKROFONI"))
    PanelCard {
        SettingsToggleRow(
            label = lang.t("Check speech before sending", "Tarkista puhe ennen lähetystä"),
            hint = lang.t(
                "Your spoken words go into the text box first so you can fix them.",
                "Puhutut sanat menevät ensin tekstikenttään tarkistettavaksi.",
            ),
            checked = s.reviewSpeech,
            testTag = "win_review_speech",
            onCheckedChange = { controller.updateSettings(s.copy(reviewSpeech = it)) },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "${lang.t("Talk key", "Puhenäppäin")}:",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = d.talkKey,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = lang.t(
                        "Hold to talk anywhere, tap to send checked text.",
                        "Pidä pohjassa puhuaksesi, napauta lähettääksesi.",
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            PanelSmallButton(
                label = if (d.capturingKey) lang.t("Press key…", "Paina…") else lang.t("Change", "Vaihda"),
                enabled = !d.capturingKey,
                onClick = controller::desktopCaptureTalkKey,
            )
        }
        if (d.micName.isNotBlank()) {
            Text(
                text = "${lang.t("Microphone", "Mikrofoni")}: ${d.micName}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF1E2433))
                    .border(1.dp, Color(0xFF364054), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopAiAndPcSubTab(
    state: OrbiUiState,
    controller: OrbiController,
    lang: Lang,
    onOpenModelPicker: () -> Unit,
) {
    val d = state.desktop
    val s = state.settings
    val loc = d.localAi
    var appName by remember { mutableStateOf("") }
    var appTarget by remember { mutableStateOf("") }
    var modelMenuOpen by remember { mutableStateOf(false) }
    var instructionsDraft by remember(d.customInstructions) { mutableStateOf(d.customInstructions) }

    // 1. SYSTEM INSTRUCTIONS (applies across all Windows AI brains)
    PanelSectionLabel(lang.t("SYSTEM INSTRUCTIONS", "JÄRJESTELMÄOHJEET"))
    PanelCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = lang.t("Custom tone & standing rules", "Oma tyyli ja pysyvät ohjeet"),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = lang.t(
                        "Optional instructions added to every AI brain on Windows.",
                        "Valinnaiset lisäohjeet kaikille Windowsin tekoälyille.",
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (d.customInstructions.isNotBlank() && instructionsDraft.trim() == d.customInstructions.trim()) {
                Text(
                    text = lang.t("ACTIVE ✓", "AKTIIVINEN ✓"),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color(0xFF1D2808))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }
        OutlinedTextField(
            value = instructionsDraft,
            onValueChange = { if (it.length <= 8000) instructionsDraft = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            maxLines = 6,
            placeholder = {
                Text(
                    text = lang.t(
                        "Optional tone, style, or standing instructions for the model…",
                        "Valinnaiset sävy-, tyyli- tai toimintaohjeet mallille…",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            shape = RoundedCornerShape(12.dp),
            colors = panelTextFieldColors(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${instructionsDraft.length} / 8000",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = OrbiThemeTokens.extended.textTertiary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (d.customInstructions.isNotBlank() || instructionsDraft.isNotBlank()) {
                    PanelSmallButton(
                        label = lang.t("Clear", "Tyhjennä"),
                        onClick = {
                            instructionsDraft = ""
                            controller.desktopSetHostSetting("custom_instructions", "")
                        },
                    )
                }
                PanelPrimaryButton(
                    label = lang.t("Save", "Tallenna"),
                    enabled = instructionsDraft.trim() != d.customInstructions.trim(),
                    onClick = { controller.desktopSetHostSetting("custom_instructions", instructionsDraft.trim()) },
                )
            }
        }
    }

    // 2. RUN TOOLS & WEB CONTEXT
    PanelSectionLabel(lang.t("RUN TOOLS & WEB CONTEXT", "TYÖKALUT JA VERKKOKONTEKSTI"))
    PanelCard {
        SettingsToggleRow(
            label = lang.t("Grounding with Google Search", "Google-haun maadoitus"),
            hint = lang.t(
                "Enable live Google Search on Gemini API (Antigravity & Claude Pro already search natively).",
                "Ottaa Google-haun käyttöön Gemini API -malleilla.",
            ),
            checked = d.googleSearchGrounding,
            testTag = "win_google_search_grounding",
            onCheckedChange = { controller.desktopSetHostSetting("google_search_grounding", it) },
        )
        SettingsToggleRow(
            label = lang.t("URL context", "URL-konteksti"),
            hint = lang.t(
                "Automatically read webpage text when you paste http/https links into chat.",
                "Lukee verkkosivun sisällön automaattisesti kun liität linkin viestiin.",
            ),
            checked = d.urlContext,
            testTag = "win_url_context",
            onCheckedChange = { controller.desktopSetHostSetting("url_context", it) },
        )
    }

    // 3. ADVANCED GENERATION SETTINGS
    PanelSectionLabel(lang.t("ADVANCED RUN SETTINGS", "EDISTYNEET AJOASETUKSET"))
    PanelCard {
        // Media / screenshot resolution
        Text(
            text = lang.t("Media & screenshot resolution", "Media- ja kuvakaappausresoluutio"),
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        val mediaOptions = listOf(
            "default" to lang.t("Default", "Oletus"),
            "low" to lang.t("Low", "Matala"),
            "medium" to lang.t("Medium", "Keskitaso"),
            "high" to lang.t("High", "Korkea"),
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for ((code, lbl) in mediaOptions) {
                if (d.mediaResolution == code) {
                    PanelPrimaryButton(label = lbl, onClick = { controller.desktopSetHostSetting("media_resolution", code) })
                } else {
                    PanelSmallButton(label = lbl, onClick = { controller.desktopSetHostSetting("media_resolution", code) })
                }
            }
        }

        HorizontalDivider(color = Color(0xFF1E222D))

        // Safety settings (Gemini API)
        Text(
            text = lang.t("Safety filter level (Gemini API)", "Turvasuodatin (Gemini API)"),
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        val safetyOptions = listOf(
            "default" to lang.t("Default", "Oletus"),
            "only_high" to lang.t("Block only high", "Estä vain vakavat"),
            "off" to lang.t("Off", "Pois"),
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for ((code, lbl) in safetyOptions) {
                if (d.safetyLevel == code) {
                    PanelPrimaryButton(label = lbl, onClick = { controller.desktopSetHostSetting("safety_level", code) })
                } else {
                    PanelSmallButton(label = lbl, onClick = { controller.desktopSetHostSetting("safety_level", code) })
                }
            }
        }

        HorizontalDivider(color = Color(0xFF1E222D))

        // Output length (max_output_tokens)
        Text(
            text = lang.t("Output length (max tokens)", "Vastauksen maksimipituus (tokenit)"),
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        val tokenOptions = listOf(
            0 to lang.t("Default", "Oletus"),
            8192 to "8 192",
            16384 to "16 384",
            32768 to "32 768",
            65536 to "65 536",
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for ((tok, lbl) in tokenOptions) {
                if (d.maxOutputTokens == tok) {
                    PanelPrimaryButton(label = lbl, onClick = { controller.desktopSetHostSetting("max_output_tokens", tok) })
                } else {
                    PanelSmallButton(label = lbl, onClick = { controller.desktopSetHostSetting("max_output_tokens", tok) })
                }
            }
        }
    }

    // 4. MODEL PREFERENCES (No model selector or thinking selector here — model picker lives in the top bar)
    PanelSectionLabel(lang.t("MODEL FILTER & HINTS", "MALLISUODATIN JA EHDOTUKSET"))
    PanelCard {
        SettingsToggleRow(
            label = lang.t("Free models only", "Vain ilmaiset mallit"),
            hint = lang.t("Hides paid API models from the picker.", "Piilottaa maksulliset mallit."),
            checked = s.freeOnly,
            testTag = "win_free_only",
            onCheckedChange = { controller.updateSettings(s.copy(freeOnly = it)) },
        )
        SettingsToggleRow(
            label = lang.t("Suggest a better model", "Ehdota parempaa mallia"),
            hint = lang.t("Warn when the selected model doesn't fit the task.", "Huomauta kun valittu malli ei sovi tehtävään."),
            checked = d.smartModelSuggest,
            testTag = "win_smart_suggest",
            onCheckedChange = { controller.desktopSetHostSetting("smart_model_suggest", it) },
        )
    }

    // 2. LOCAL AI (OLLAMA)
    PanelSectionLabel(lang.t("LOCAL AI (OLLAMA · OFFLINE & SMART COMMANDS)", "PAIKALLINEN AI (OLLAMA)"))
    PanelCard {
        val defaultModels = remember {
            listOf(
                DesktopLocalAiModelOption("qwen2.5:3b", "Qwen 2.5 3B", "Balanced & smart (~1.9 GB)"),
                DesktopLocalAiModelOption("qwen2.5:1.5b", "Qwen 2.5 1.5B", "Fastest & lightest (~1.0 GB)"),
                DesktopLocalAiModelOption("qwen2.5:7b", "Qwen 2.5 7B", "Smartest local (~4.7 GB)"),
                DesktopLocalAiModelOption("llama3.2:3b", "Llama 3.2 3B", "Fast everyday chat (~2.0 GB)"),
                DesktopLocalAiModelOption("gemma3:4b", "Gemma 3 4B", "Google local model (~3.3 GB)"),
            )
        }
        val rec = loc.recommended.ifEmpty { defaultModels }
        val hasPicked = loc.installedModels.any {
            it.equals(loc.model, ignoreCase = true) || it.equals("${loc.model}:latest", ignoreCase = true)
        }
        val badgeText = when {
            loc.installing -> lang.t("INSTALLING…", "ASENNETAAN…")
            loc.running && loc.modelReady && loc.enabled -> lang.t("READY", "VALMIS")
            loc.installed && hasPicked -> lang.t("INSTALLED", "ASENNETTU")
            loc.installed -> lang.t("MODEL NEEDED", "MALLI PUUTTUU")
            else -> lang.t("NOT INSTALLED", "EI ASENNETTU")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = lang.t("On-device Local AI", "Paikallinen tekoäly koneella"),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
                text = badgeText,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(Color(0xFF1D2808))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                OutlinedButton(
                    onClick = { if (!loc.installing) modelMenuOpen = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(11.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color(0xFF1E2433),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    border = BorderStroke(1.dp, Color(0xFF434E66)),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = loc.model,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            imageVector = Icons.Filled.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = modelMenuOpen,
                    onDismissRequest = { modelMenuOpen = false },
                    containerColor = Color(0xFF1E2433),
                ) {
                    for (opt in rec) {
                        val down = loc.installedModels.any {
                            it.equals(opt.id, true) || it.equals("${opt.id}:latest", true)
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "${opt.name} — ${opt.desc}${if (down) " ✓" else ""}",
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            onClick = {
                                modelMenuOpen = false
                                controller.desktopSetHostSetting("local_ai_model", opt.id)
                            },
                        )
                    }
                }
            }
            if (hasPicked && !loc.installing) {
                IconButton(
                    onClick = { controller.desktopDeleteLocalAi(loc.model) },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                }
            }
        }

        if (loc.installing) {
            LinearProgressIndicator(
                progress = { (loc.progress.coerceIn(5, 100)) / 100f },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color(0xFF0A0B0E),
            )
            Text(
                text = "${loc.message.ifBlank { lang.t("Installing…", "Asennetaan…") }} (${loc.progress}%)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PanelSmallButton(label = lang.t("Cancel", "Peruuta"), onClick = controller::desktopCancelLocalAi)
        } else if (!loc.installed || !hasPicked) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PanelPrimaryButton(
                    label = if (!loc.installed) lang.t("Install Local AI", "Asenna paikallinen AI")
                    else lang.t("Download ${loc.model}", "Lataa ${loc.model}"),
                    onClick = { controller.desktopInstallLocalAi(loc.model) },
                )
                PanelSmallButton(label = lang.t("Refresh", "Päivitä"), onClick = controller::desktopRefreshLocalAi)
            }
        }

        if (!loc.installing && loc.error.isNotBlank()) {
            Text("✗ ${loc.error}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        }

        if (loc.installed && hasPicked && !loc.installing) {
            HorizontalDivider(color = Color(0xFF1E222D))
            SettingsToggleRow(
                label = lang.t("Enable Local AI", "Ota paikallinen AI käyttöön"),
                hint = lang.t("Upgrades Orbi Tools to Local AI for offline chat & PC control.", "Ottaa paikallisen tekoälyn käyttöön."),
                checked = loc.enabled,
                testTag = "win_local_ai_enabled",
                onCheckedChange = { controller.desktopSetHostSetting("local_ai_enabled", it) },
            )
            if (loc.enabled) {
                SettingsToggleRow(
                    label = lang.t("Smart local command understanding", "Älykäs paikallinen komentojen tulkinta"),
                    hint = lang.t("Natural PC & Orbi commands run on Local AI with zero cloud quota.", "Luonnolliset PC-komennot ajetaan paikallisesti."),
                    checked = loc.smartRouting,
                    testTag = "win_local_ai_router",
                    onCheckedChange = { controller.desktopSetHostSetting("local_ai_router", it) },
                )
            }
        }
    }

    // 3. SINGLE CLEAN WINDOWS CREDENTIAL MANAGER KEYS SECTION (Zero Android Keystore Duplicates!)
    PanelSectionLabel(lang.t("AI KEYS (WINDOWS CREDENTIAL MANAGER)", "AI-AVAIMET (WINDOWS CREDENTIAL MANAGER)"))
    PanelCard {
        WindowsCredManKeyRow(
            label = lang.t("Gemini API key", "Gemini API -avain"),
            urlLabel = "aistudio.google.com/apikey",
            url = "https://aistudio.google.com/apikey",
            mode = "gemini",
            state = state,
            controller = controller,
            lang = lang,
        )
        HorizontalDivider(color = Color(0xFF1E222D))
        WindowsCredManKeyRow(
            label = lang.t("OpenRouter API key", "OpenRouter API -avain"),
            urlLabel = "openrouter.ai/keys",
            url = "https://openrouter.ai/keys",
            mode = "openrouter",
            state = state,
            controller = controller,
            lang = lang,
        )
        HorizontalDivider(color = Color(0xFF1E222D))
        WindowsCredManKeyRow(
            label = lang.t("Claude API key (credits)", "Claude API -avain"),
            urlLabel = "console.anthropic.com/settings/keys",
            url = "https://console.anthropic.com/settings/keys",
            mode = "claude",
            state = state,
            controller = controller,
            lang = lang,
        )
    }

    // 4. PC & FOLDER PERMISSIONS
    PanelSectionLabel(lang.t("PC & FOLDER PERMISSIONS", "TIETOKONEEN LUVAT"))
    PanelCard {
        val perms = listOf(
            "ask_once" to lang.t("Ask once per folder", "Kysy kerran per kansio"),
            "always_ask" to lang.t("Always ask", "Kysy aina"),
            "dont_ask" to lang.t("Always allow (don't ask)", "Salli aina (älä kysy)"),
            "never" to lang.t("Never allow (block)", "Älä koskaan salli (estä)"),
        )
        Text(
            text = lang.t("When AI wants to access a folder or run a command", "Kun AI haluaa käyttää kansiota tai ajaa komennon"),
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for ((code, lbl) in perms) {
                if (d.permissionMode == code) {
                    PanelPrimaryButton(label = lbl, onClick = { controller.desktopSetHostSetting("permission_mode", code) })
                } else {
                    PanelSmallButton(label = lbl, onClick = { controller.desktopSetHostSetting("permission_mode", code) })
                }
            }
        }
        if (d.sharedEdition) {
            SettingsToggleRow(
                label = lang.t("Full shell access", "Täysi komentorivin käyttö"),
                hint = lang.t("Allow CLI brains to run PowerShell and terminal commands.", "Salli komentorivin käyttö."),
                checked = d.shellAccess,
                testTag = "win_shell_access",
                onCheckedChange = { controller.desktopSetHostSetting("shell_access", it) },
            )
        }
        if (d.alwaysAllowList.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${lang.t("Always allowed", "Aina sallittu")}: ${d.alwaysAllowList.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                PanelSmallButton(
                    label = lang.t("Forget", "Unohda"),
                    onClick = { controller.desktopSetHostSetting("forget_always_allow", true) },
                )
            }
        }
    }

    // 5. PROJECT FOLDERS (DEV) / TRUSTED FOLDERS (PUBLIC)
    PanelSectionLabel(
        if (d.sharedEdition) lang.t("TRUSTED FOLDERS", "LUOTETUT KANSIOT")
        else lang.t("PROJECT FOLDERS", "PROJEKTIKANSIOT")
    )
    PanelCard {
        if (d.trustedFolders.isEmpty()) {
            Text(
                text = lang.t("No folders added yet.", "Ei kansioita vielä."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            for (folder in d.trustedFolders) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF1E2433))
                        .border(1.dp, Color(0xFF364054), RoundedCornerShape(10.dp))
                        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = folder,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = { controller.desktopRemoveTrustedFolder(folder) }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
        PanelSmallButton(
            label = "+ ${lang.t("Add folder…", "Lisää kansio…")}",
            onClick = { controller.desktopAddTrustedFolder("") },
        )
    }

    // 6. CUSTOM APPS
    PanelSectionLabel(lang.t("CUSTOM APPS", "OMAT OHJELMAT"))
    PanelCard {
        if (d.customApps.isEmpty()) {
            Text(
                text = lang.t(
                    "Add short names for apps or scripts so you can say \"open <name>\".",
                    "Lisää lyhyitä nimiä sovelluksille, jotta voit sanoa \"avaa <nimi>\".",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            for ((k, v) in d.customApps) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF1E2433))
                        .border(1.dp, Color(0xFF364054), RoundedCornerShape(10.dp))
                        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = k,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = v,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = { controller.desktopRemoveCustomApp(k) }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = appName,
                onValueChange = { appName = it },
                modifier = Modifier.width(110.dp),
                singleLine = true,
                placeholder = { Text(lang.t("Name", "Nimi"), style = MaterialTheme.typography.bodySmall) },
                shape = RoundedCornerShape(11.dp),
                colors = panelTextFieldColors(),
            )
            OutlinedTextField(
                value = appTarget,
                onValueChange = { appTarget = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text(lang.t("Path or command", "Polku tai komento"), style = MaterialTheme.typography.bodySmall) },
                shape = RoundedCornerShape(11.dp),
                colors = panelTextFieldColors(),
            )
            PanelPrimaryButton(
                label = lang.t("Add", "Lisää"),
                enabled = appName.isNotBlank() && appTarget.isNotBlank(),
                onClick = {
                    controller.desktopAddCustomApp(appName.trim(), appTarget.trim())
                    appName = ""
                    appTarget = ""
                },
            )
        }
    }
}

@Composable
private fun WindowsCredManKeyRow(
    label: String,
    urlLabel: String,
    url: String,
    mode: String,
    state: OrbiUiState,
    controller: OrbiController,
    lang: Lang,
) {
    val d = state.desktop
    val info = d.windowsKeys[mode]
    val hasKey = info?.has == true
    var input by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (hasKey) lang.t("SET", "ASETETTU") else lang.t("NOT SET", "EI ASETETTU"),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                color = if (hasKey) MaterialTheme.colorScheme.primary else OrbiThemeTokens.extended.textTertiary,
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (hasKey) Color(0xFF1D2808) else Color(0xFF222838))
                    .border(1.dp, if (hasKey) Color(0x80B8FF00) else Color(0xFF3E475B), RoundedCornerShape(7.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
        Text(
            text = "Get key · $urlLabel ↗",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xFF1D2808))
                .border(1.dp, Color(0x66B8FF00), RoundedCornerShape(999.dp))
                .clickable { controller.desktopOpenExternalUrl(url) }
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                placeholder = {
                    Text(
                        text = if (hasKey) "${lang.t("Saved", "Tallennettu")} ✓ ${info.masked}"
                        else lang.t("Paste API key…", "Liitä API-avain…"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
                trailingIcon = {
                    IconButton(onClick = { reveal = !reveal }, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = if (reveal) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                },
                shape = RoundedCornerShape(11.dp),
                colors = panelTextFieldColors(),
            )
            PanelPrimaryButton(
                label = lang.t("Save", "Tallenna"),
                enabled = input.isNotBlank(),
                onClick = {
                    controller.desktopSaveWindowsKey(mode, input.trim())
                    input = ""
                    reveal = false
                },
            )
            if (hasKey) {
                PanelSmallButton(
                    label = lang.t("Check", "Testaa"),
                    onClick = { controller.desktopCheckWindowsKey(mode) },
                )
                IconButton(
                    onClick = { controller.desktopSaveWindowsKey(mode, "") },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = lang.t("Remove key", "Poista avain"), tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                }
            }
        }
        if (d.keyFeedbackMode == mode && !d.keyFeedback.isNullOrBlank()) {
            Text(
                text = "${if (d.keyFeedbackOk == true) "✓ " else "✗ "}${d.keyFeedback}",
                style = MaterialTheme.typography.labelSmall,
                color = if (d.keyFeedbackOk == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
    }
}

// ============================================================================
// 7. QUICK BAR BUILDER SUB-TAB (Synced with Python orbi_combos.py)
// ============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopQuickBarSubTab(
    state: OrbiUiState,
    controller: OrbiController,
    lang: Lang,
) {
    val sourceItems = state.desktop.quickItems
    var draftLabel by remember { mutableStateOf("") }
    var draftCmd by remember { mutableStateOf("") }
    var draftAccent by remember { mutableStateOf("neutral") }

    val colorChoices = listOf(
        Triple("neutral", lang.t("Default", "Oletus"), Color(0xFFD0D7E6)),
        Triple("lime", lang.t("Green", "Vihreä"), MaterialTheme.colorScheme.primary),
        Triple("amber", lang.t("Orange", "Oranssi"), OrbiThemeTokens.extended.thinking),
        Triple("cyan", lang.t("Blue", "Sininen"), OrbiThemeTokens.extended.speaking),
    )

    PanelSectionLabel(lang.t("QUICK BAR SHORTCUTS", "PIKAPALKIN PIKAKOMENNOT"))
    PanelCard {
        Text(
            text = lang.t(
                "One-click desktop shortcuts shown above the chat input. Chain commands with \"and\" (e.g. \"volume 30 and open Spotify\").",
                "Yhden klikkauksen pikapainikkeet keskustelun alareunassa. Ketjuta komentoja sanalla \"ja\".",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = draftLabel,
            onValueChange = { draftLabel = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text(lang.t("Button label (e.g. Focus Mode)", "Painikkeen nimi"), style = MaterialTheme.typography.bodySmall) },
            shape = RoundedCornerShape(11.dp),
            colors = panelTextFieldColors(),
        )
        OutlinedTextField(
            value = draftCmd,
            onValueChange = { draftCmd = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text(lang.t("Command or prompt (e.g. mute and open VS Code)", "Komento tai viesti"), style = MaterialTheme.typography.bodySmall) },
            shape = RoundedCornerShape(11.dp),
            colors = panelTextFieldColors(),
        )

        Text(
            text = lang.t("Shortcut button color on main screen", "Pikapainikkeen korostusväri päänäkymässä"),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for ((acc, title, col) in colorChoices) {
                    val selected = draftAccent == acc
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) col.copy(alpha = 0.16f) else Color(0xFF1E2433))
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) col else Color(0xFF434E66),
                                shape = RoundedCornerShape(9.dp),
                            )
                            .clickable { draftAccent = acc }
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(col),
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (selected) col else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            PanelPrimaryButton(
                label = "+ ${lang.t("Add", "Lisää")}",
                enabled = draftLabel.isNotBlank() && draftCmd.isNotBlank(),
                onClick = {
                    val next = sourceItems + DesktopQuickItem(
                        id = "q_${UUID.randomUUID().toString().take(8)}",
                        label = draftLabel.trim(),
                        cmd = draftCmd.trim(),
                        accent = draftAccent,
                    )
                    controller.desktopSaveQuickItems(next)
                    draftLabel = ""
                    draftCmd = ""
                },
            )
        }
    }

    if (sourceItems.isNotEmpty()) {
        sourceItems.forEachIndexed { idx, item ->
            val itemDot = when (item.accent) {
                "lime" -> MaterialTheme.colorScheme.primary
                "amber" -> OrbiThemeTokens.extended.thinking
                "cyan" -> OrbiThemeTokens.extended.speaking
                else -> Color(0xFFD0D7E6)
            }
            PanelCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(itemDot),
                            )
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = item.cmd,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = { controller.send(item.cmd, spoken = false) },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = lang.t("Run", "Suorita"), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
                    }
                    if (idx > 0) {
                        IconButton(
                            onClick = {
                                val mut = sourceItems.toMutableList()
                                val tmp = mut[idx - 1]
                                mut[idx - 1] = mut[idx]
                                mut[idx] = tmp
                                controller.desktopSaveQuickItems(mut)
                            },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                        }
                    }
                    if (idx < sourceItems.lastIndex) {
                        IconButton(
                            onClick = {
                                val mut = sourceItems.toMutableList()
                                val tmp = mut[idx + 1]
                                mut[idx + 1] = mut[idx]
                                mut[idx] = tmp
                                controller.desktopSaveQuickItems(mut)
                            },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(Icons.Filled.ArrowDownward, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                        }
                    }
                    IconButton(
                        onClick = {
                            controller.desktopSaveQuickItems(sourceItems.filterIndexed { i, _ -> i != idx })
                        },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }
}

// ============================================================================
// LIVE SCREEN WATCH PANEL (Gemini Vision + Local Ollama Vision)
// ============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopLiveWatchPanelBody(
    state: OrbiUiState,
    controller: OrbiController,
    lang: Lang,
) {
    val w = state.desktop.liveWatch
    var objective by remember { mutableStateOf(w.objective) }
    var referencePath by remember { mutableStateOf(w.referencePath) }
    var backend by remember { mutableStateOf(w.backend) }
    var geminiModel by remember { mutableStateOf(w.geminiModel) }
    var ollamaModel by remember { mutableStateOf(w.ollamaModel) }
    var intervalSec by remember { mutableFloatStateOf(w.intervalSec) }
    var cooldownSec by remember { mutableFloatStateOf(w.cooldownSec) }
    var monitor by remember { mutableStateOf(w.monitor) }
    var minConfidence by remember { mutableIntStateOf(w.minConfidence) }
    var smartSkip by remember { mutableStateOf(w.smartSkip) }
    var initializedFromHost by remember { mutableStateOf(false) }

    // Hydrate local form fields once host snapshot/status arrives
    LaunchedEffect(w.objective, w.referencePath, w.backend, w.geminiModel, w.ollamaModel, w.intervalSec, w.cooldownSec, w.monitor, w.minConfidence, w.smartSkip) {
        if (!initializedFromHost && (w.objective.isNotBlank() || w.referencePath.isNotBlank() || w.geminiReady || w.ollamaRunning)) {
            initializedFromHost = true
            if (objective.isBlank()) objective = w.objective
            if (referencePath.isBlank()) referencePath = w.referencePath
            backend = w.backend
            geminiModel = w.geminiModel
            ollamaModel = w.ollamaModel
            intervalSec = w.intervalSec
            cooldownSec = w.cooldownSec
            monitor = w.monitor
            minConfidence = w.minConfidence
            smartSkip = w.smartSkip
        }
    }

    var refThumb by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(referencePath) {
        refThumb = if (referencePath.isNotBlank()) {
            runCatching { loadThumbnailBitmap(referencePath, 240) }.getOrNull()
        } else null
    }

    val picker = rememberAttachmentPicker(
        onPicked = { files ->
            val first = files.firstOrNull().orEmpty().trim()
            if (first.isNotBlank()) {
                referencePath = first
            }
        },
    )

    val canStart = (objective.isNotBlank() || referencePath.isNotBlank()) && state.desktop.bridgeConnected

    PanelSectionLabel(lang.t("LIVE SCREEN WATCH", "LIVE-NÄYTTÖVAHTI"))
    PanelCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (w.running) MaterialTheme.colorScheme.primary else Color(0xFF646C7C)),
                )
                Text(
                    text = if (w.running) {
                        lang.t("Watching screen live", "Valvoo näyttöä livenä")
                    } else {
                        lang.t("Idle", "Valmiina")
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (w.running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }

            IconButton(
                onClick = { controller.desktopRefreshLiveWatch(probe = true) },
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = lang.t("Refresh status", "Päivitä tila"),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        // Action row: Start / Stop + Test Now
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (w.running) {
                Button(
                    onClick = { controller.desktopStopLiveWatch() },
                    shape = RoundedCornerShape(11.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF8B1E2D),
                        contentColor = Color(0xFFFDF2F4),
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                    modifier = Modifier.weight(1f).height(34.dp).testTag("live_watch_stop_button"),
                ) {
                    Text(
                        text = lang.t("Stop Watching", "Lopeta valvonta"),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                }
            } else {
                PanelPrimaryButton(
                    label = lang.t("Start Live Watch", "Käynnistä Live-vahti"),
                    enabled = canStart,
                    onClick = {
                        controller.desktopStartLiveWatch(
                            objective = objective.trim(),
                            referencePath = referencePath.trim(),
                            backend = backend,
                            geminiModel = geminiModel.trim(),
                            ollamaModel = ollamaModel.trim(),
                            intervalSec = intervalSec,
                            cooldownSec = cooldownSec,
                            monitor = monitor,
                            minConfidence = minConfidence,
                            smartSkip = smartSkip,
                        )
                    },
                    modifier = Modifier.weight(1f).testTag("live_watch_start_button"),
                )
            }

            PanelSmallButton(
                label = if (w.testing) lang.t("Checking…", "Tarkistaa…") else lang.t("Test Now", "Testaa nyt"),
                enabled = canStart && !w.testing,
                onClick = {
                    controller.desktopTestLiveWatch(
                        objective = objective.trim(),
                        referencePath = referencePath.trim(),
                        backend = backend,
                        geminiModel = geminiModel.trim(),
                        ollamaModel = ollamaModel.trim(),
                        monitor = monitor,
                        minConfidence = minConfidence,
                    )
                },
                modifier = Modifier.testTag("live_watch_test_button"),
            )
        }

        // Live stats strip
        if (w.checksCount > 0 || w.skippedCount > 0 || w.hitsCount > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF11151E))
                    .border(1.dp, Color(0xFF262D3E), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = lang.t(
                        "Checks: ${w.checksCount} · Skipped: ${w.skippedCount} · Hits: ${w.hitsCount}",
                        "Tarkistukset: ${w.checksCount} · Ohitetut: ${w.skippedCount} · Osumat: ${w.hitsCount}",
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (w.lastLatencyMs > 0) {
                    Text(
                        text = "${w.lastLatencyMs} ms",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // Last verdict or error
        if (w.lastError.isNotBlank()) {
            Text(
                text = w.lastError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (w.lastCheckAt.isNotBlank()) {
            val wherePart = w.lastLocation.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
            val verdictLabel = if (w.lastFound) {
                lang.t("Found (${w.lastConfidence}%)$wherePart", "Löytyi (${w.lastConfidence}%)$wherePart")
            } else {
                lang.t("Not visible (${w.lastConfidence}%)", "Ei näkyvissä (${w.lastConfidence}%)")
            }
            Text(
                text = "${w.lastCheckAt} · $verdictLabel" +
                    (w.lastSummary.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()),
                style = MaterialTheme.typography.bodySmall,
                color = if (w.lastFound) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    // ---- TARGET OBJECTIVE + REFERENCE IMAGE ----
    PanelSectionLabel(lang.t("TARGET OBJECTIVE", "KOHDE"))
    PanelCard {
        OutlinedTextField(
            value = objective,
            onValueChange = { objective = it },
            label = { Text(lang.t("What should Orbi spot?", "Mitä Orbin pitää havaita?")) },
            placeholder = {
                Text(
                    lang.t(
                        "e.g. Orange electrical box with yellow lightning triangle",
                        "esim. Oranssi sähkökaappi keltaisella salamakolmiolla",
                    )
                )
            },
            singleLine = false,
            maxLines = 3,
            colors = panelTextFieldColors(),
            modifier = Modifier.fillMaxWidth().testTag("live_watch_objective_field"),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (refThumb != null) {
                Image(
                    bitmap = refThumb!!,
                    contentDescription = lang.t("Reference target image", "Mallikuva kohteesta"),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, Color(0x88B8FF00), RoundedCornerShape(10.dp)),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = if (referencePath.isNotBlank()) {
                        referencePath.substringAfterLast('\\').substringAfterLast('/')
                    } else {
                        lang.t("No reference image (optional, recommended for 3D objects)", "Ei mallikuvaa (valinnainen, suositeltu 3D-kohteille)")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (referencePath.isNotBlank()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PanelSmallButton(
                        label = if (referencePath.isNotBlank()) {
                            lang.t("Change Image", "Vaihda kuva")
                        } else {
                            lang.t("Pick Reference Image", "Valitse mallikuva")
                        },
                        onClick = { picker.pickPhotos() },
                        modifier = Modifier.testTag("live_watch_pick_image_button"),
                    )
                    if (referencePath.isNotBlank()) {
                        PanelSmallButton(
                            label = lang.t("Clear", "Poista"),
                            onClick = { referencePath = "" },
                        )
                    }
                }
            }
        }
    }

    // ---- VISION ENGINE (GEMINI VS LOCAL OLLAMA) ----
    PanelSectionLabel(lang.t("VISION ENGINE", "NÄKÖMOOTTORI"))
    PanelCard {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val isGemini = backend == "gemini"
            if (isGemini) {
                PanelPrimaryButton(
                    label = "Gemini Vision",
                    onClick = { backend = "gemini" },
                    modifier = Modifier.weight(1f),
                )
                PanelSmallButton(
                    label = "Local Ollama",
                    onClick = { backend = "ollama" },
                    modifier = Modifier.weight(1f),
                )
            } else {
                PanelSmallButton(
                    label = "Gemini Vision",
                    onClick = { backend = "gemini" },
                    modifier = Modifier.weight(1f),
                )
                PanelPrimaryButton(
                    label = "Local Ollama",
                    onClick = { backend = "ollama" },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (backend == "gemini") {
            Text(
                text = if (w.geminiReady) {
                    lang.t(
                        "✓ Gemini API key ready — best accuracy for 3D angles & distance.",
                        "✓ Gemini API-avain valmis — paras tarkkuus 3D-kulmille ja etäisyyksille.",
                    )
                } else {
                    lang.t(
                        "✗ No Gemini API key saved yet. Add a free key in Settings → AI, or switch to Local Ollama.",
                        "✗ Gemini API-avainta ei ole tallennettu. Lisää ilmainen avain Asetukset → AI tai vaihda Local Ollamaan.",
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (w.geminiReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (m in w.geminiModels) {
                    val sel = geminiModel == m
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (sel) Color(0xFF1D2808) else Color(0xFF1E2433))
                            .border(
                                1.dp,
                                if (sel) Color(0x8CB8FF00) else Color(0xFF333C50),
                                RoundedCornerShape(9.dp),
                            )
                            .clickable { geminiModel = m }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = m,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            Text(
                text = if (w.ollamaRunning) {
                    lang.t(
                        "✓ Ollama running on PC (100% free & unlimited). Pick a vision model like gemma3:4b or qwen2.5vl:3b.",
                        "✓ Ollama käynnissä PC:llä (100% ilmainen ja rajaton). Valitse näkömalli kuten gemma3:4b tai qwen2.5vl:3b.",
                    )
                } else {
                    lang.t(
                        "✗ Ollama is not running. Start Ollama (or install in Settings → AI) and pull gemma3:4b.",
                        "✗ Ollama ei ole käynnissä. Käynnistä Ollama (tai asenna Asetukset → AI) ja lataa gemma3:4b.",
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (w.ollamaRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )

            val suggestedOllama = remember(w.ollamaModels) {
                val base = linkedSetOf<String>()
                base.addAll(w.ollamaModels)
                base.add("gemma3:4b")
                base.add("qwen2.5vl:3b")
                base.toList()
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (m in suggestedOllama) {
                    val sel = ollamaModel == m
                    val installed = w.ollamaModels.any { it.equals(m, ignoreCase = true) }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (sel) Color(0xFF1D2808) else Color(0xFF1E2433))
                            .border(
                                1.dp,
                                if (sel) Color(0x8CB8FF00) else Color(0xFF333C50),
                                RoundedCornerShape(9.dp),
                            )
                            .clickable { ollamaModel = m }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = if (installed) "$m ✓" else m,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = ollamaModel,
                onValueChange = { ollamaModel = it },
                label = { Text(lang.t("Ollama vision model", "Ollama-näkömalli")) },
                singleLine = true,
                colors = panelTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    // ---- DETECTION TIMING & DISPLAY ----
    PanelSectionLabel(lang.t("DETECTION & HUD", "TUNNISTUS JA HUD"))
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = lang.t("Check every", "Tarkistusväli"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${intervalSec.roundToInt()} s",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = intervalSec.coerceIn(1f, 15f),
                onValueChange = { intervalSec = it.roundToInt().toFloat() },
                valueRange = 1f..15f,
                steps = 13,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = lang.t("Alert cooldown", "Ilmoitusten viive"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${cooldownSec.roundToInt()} s",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = cooldownSec.coerceIn(2f, 30f),
                onValueChange = { cooldownSec = it.roundToInt().toFloat() },
                valueRange = 2f..30f,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = lang.t("Minimum confidence", "Vähimmäisvarmuus"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "$minConfidence%",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = minConfidence.toFloat().coerceIn(40f, 95f),
                onValueChange = { minConfidence = it.roundToInt() },
                valueRange = 40f..95f,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (monitor == "main") {
                PanelPrimaryButton(
                    label = lang.t("Main Monitor", "Päänäyttö"),
                    onClick = { monitor = "main" },
                    modifier = Modifier.weight(1f),
                )
                PanelSmallButton(
                    label = lang.t("All Monitors", "Kaikki näytöt"),
                    onClick = { monitor = "all" },
                    modifier = Modifier.weight(1f),
                )
            } else {
                PanelSmallButton(
                    label = lang.t("Main Monitor", "Päänäyttö"),
                    onClick = { monitor = "main" },
                    modifier = Modifier.weight(1f),
                )
                PanelPrimaryButton(
                    label = lang.t("All Monitors", "Kaikki näytöt"),
                    onClick = { monitor = "all" },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        SettingsToggleRow(
            label = lang.t("Skip unchanged screen", "Ohita muuttumaton ruutu"),
            hint = lang.t(
                "Saves API quota when paused or standing still.",
                "Säästää API-kiintiötä kun peli on tauolla tai paikallaan.",
            ),
            checked = smartSkip,
            testTag = "live_watch_smart_skip",
            onCheckedChange = { smartSkip = it },
        )

        Text(
            text = lang.t(
                "Tip: Use Borderless Windowed mode in games so the small HUD popup appears on top without alt-tabbing.",
                "Vinkki: Käytä peleissä Borderless Windowed -tilaa, jotta pieni HUD-ilmoitus näkyy pelin päällä ilman alt-tabia.",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = OrbiThemeTokens.extended.textTertiary,
        )
    }
}

// ============================================================================
// SHARED COMPACT PANEL UI PRIMITIVES
// ============================================================================

@Composable
private fun panelTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color(0xFFF3F5F9),
    unfocusedTextColor = Color(0xFFF3F5F9),
    focusedContainerColor = Color(0xFF1E2433),
    unfocusedContainerColor = Color(0xFF1A202D),
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = Color(0xFF434E66),
    focusedPlaceholderColor = Color(0xFF9EA7B8),
    unfocusedPlaceholderColor = Color(0xFF9EA7B8),
    focusedTrailingIconColor = Color(0xFFD4DBE8),
    unfocusedTrailingIconColor = Color(0xFFB4BCCF),
    cursorColor = MaterialTheme.colorScheme.primary,
)

@Composable
private fun PanelSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 2.dp),
    )
}

@Composable
private fun PanelCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF171C26))
            .border(1.dp, Color(0xFF2D3648), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun PanelPrimaryButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(11.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = Color(0xFF262D3E),
            disabledContentColor = Color(0xFF9AA3B5),
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
        modifier = modifier.height(34.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1)
    }
}

@Composable
private fun PanelSmallButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(Color(0xFF222838))
            .border(1.dp, Color(0xFF434E66), RoundedCornerShape(11.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = if (enabled) MaterialTheme.colorScheme.onSurface else OrbiThemeTokens.extended.textTertiary,
            maxLines = 1,
        )
    }
}

private fun fmtCompactTokens(n: Long): String = when {
    n <= 0L -> "0"
    n >= 1_000_000L -> String.format(Locale.US, "%.2fM", n / 1_000_000.0)
    n >= 1_000L -> String.format(Locale.US, "%.1fk", n / 1_000.0)
    else -> n.toString()
}
