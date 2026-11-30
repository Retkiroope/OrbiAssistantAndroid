package com.example.orbi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.orbi.OrbiUiState
import com.example.orbi.core.Models
import com.example.orbi.core.Provider
import com.example.orbi.data.Settings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens

@Composable
fun UsageScreen(
    state: OrbiUiState,
    showBack: Boolean,
    onUpdateSettings: (Settings) -> Unit,
    onResetMonthCounter: () -> Unit,
    onNewChat: () -> Unit,
    onBack: () -> Unit,
) {
    val l = state.lang
    val s = state.settings
    val ext = OrbiThemeTokens.extended
    val uriHandler = LocalUriHandler.current

    val userMsgs = state.turns.count { it.role == "user" }
    val totalTurns = state.turns.count { it.role == "user" || it.role == "assistant" }
    val chatTokens = state.turns.sumOf { it.text.length } / 4
    val activeModelLabel = if (state.desktop.bridgeConnected && state.desktop.activeModelLabel.isNotBlank()) {
        state.desktop.activeModelLabel
    } else {
        Models.shortLabel(s.model)
    }
    val accent = providerAccent(s.provider)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        ScreenHeader(
            title = l.t("Usage & Limits", "Käyttö & rajat"),
            showBack = showBack,
            onBack = onBack,
        )

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 700.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Active Engine Banner
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = l.t("ACTIVE ENGINE", "AKTIIVINEN MOOTTORI"),
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                        )
                        Text(
                            text = activeModelLabel,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (state.desktop.bridgeConnected) {
                                l.t(
                                    "Windows Orbi Engine · Mode: ${state.desktop.activeMode.ifBlank { "ready" }}",
                                    "Windowsin Orbi-moottori · Tila: ${state.desktop.activeMode.ifBlank { "valmis" }}",
                                )
                            } else when (s.provider) {
                                Provider.ORBI_TOOLS -> if (s.orbiToolsModel == Models.ORBI_TOOLS_SMART_ID) {
                                    l.t(
                                        "OrbiTools powered by Local AI (${Models.shortLabel(s.localModel)}) · Free & Offline",
                                        "Paikallisen AI:n tehostama OrbiTools (${Models.shortLabel(s.localModel)}) · Ilmainen & Offline",
                                    )
                                } else {
                                    l.t(
                                        "Instant rule-based phone tools · 0 MB AI RAM · Zero API calls",
                                        "Välittömät puhelintyökalut · 0 Mt AI-muistia · Ei API-kutsuja",
                                    )
                                }
                                Provider.LOCAL -> l.t(
                                    "On-device LiteRT-LM · Free & Offline · ${s.model}",
                                    "Laitteella LiteRT-LM · Ilmainen & Offline · ${s.model}",
                                )
                                Provider.GEMINI -> {
                                    val keyTag = if (s.freeOnly) l.t("Key 1 Free", "Avain 1 Ilmainen")
                                    else if (state.hasGeminiKey2) l.t("Key 2 Paid", "Avain 2 Maksullinen")
                                    else l.t("Key 1", "Avain 1")
                                    "Google AI Studio ($keyTag) · ${s.model}"
                                }
                                Provider.OPENROUTER -> "OpenRouter (Free Tier) · ${s.model}"
                                Provider.CLAUDE -> if (state.isClaudeUsingVertex) {
                                    "Vertex AI (${s.vertexRegion}) · ${s.model}"
                                } else {
                                    "Anthropic Direct · ${s.model}"
                                }
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Windows Engine Live Usage Summary (when connected to desktop_host.py)
                if (state.desktop.usageSummaryLines.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = l.t("WINDOWS ENGINE USAGE TODAY", "WINDOWS-MOOTTORIN KÄYTTÖ TÄNÄÄN"),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        state.desktop.usageSummaryLines.forEach { (k, v) ->
                            QuotaLine(name = k, detail = v)
                        }
                    }
                }

                // Monthly Google AI Ultra Credit Monitor & Cap Protection
                MonthlyCreditMonitorCard(
                    state = state,
                    onUpdateSettings = onUpdateSettings,
                    onResetMonthCounter = onResetMonthCounter,
                )

                // 2x2 Telemetry Metric Grid
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MetricCard(
                        label = l.t("SESSION REQUESTS", "SESSIOPYYNNÖT"),
                        value = "${state.sessionRequests}",
                        accent = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    MetricCard(
                        label = l.t("SESSION TOKENS", "SESSIOTOKENIT"),
                        value = "~${state.sessionTokens}",
                        accent = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MetricCard(
                        label = l.t("CHAT CONTEXT", "KESKUSTELUN KOKO"),
                        value = "~$chatTokens tok",
                        accent = ext.thinking,
                        modifier = Modifier.weight(1f),
                    )
                    MetricCard(
                        label = l.t("TURNS / PROMPTS", "VUOROT / VIESTIT"),
                        value = "$totalTurns / $userMsgs",
                        accent = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Free Tier Guide
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = l.t("HIGHEST FREE-TIER LIMITS", "PARHAAT ILMAISKIINTIÖT"),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    QuotaLine(
                        name = "OrbiTools (Offline)",
                        detail = l.t("Unlimited · 0 API usage — runs all local phone, math, timer & accessibility commands", "Rajaton · 0 API-kutsua — kaikki paikalliset puhelin-, laskin-, ajastin- ja näyttökomennot"),
                    )
                    QuotaLine(
                        name = "OpenRouter Free (openrouter/free & live $0 models)",
                        detail = l.t("50 free req/day (1,000/day with $10 credit) — openrouter/free auto-routes to live $0 models · openrouter.ai", "50 ilmaista pyyntöä/vrk — openrouter/free valitsee aina toimivan 0 € mallin · openrouter.ai"),
                    )
                    QuotaLine(
                        name = "Gemini Key 1 (Free) & Key 2 (Paid / All models)",
                        detail = l.t("Free mode strictly uses Key 1 (never touches Paid Key 2). All-models mode switches to Key 2.", "Ilmaistila käyttää vain Avainta 1 (ei koske Avain 2:een). Kaikki mallit -tila käyttää Avainta 2."),
                    )
                    Text(
                        text = l.t(
                            "Tip: On transient 429/503 errors, Orbi automatically waits with a live countdown and retries your chosen model without switching models.",
                            "Vinkki: Ruuhkavirheissä (429/503) Orbi odottaa automaattisesti laskurilla ja yrittää samaa mallia uudelleen.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            val url = when (s.provider) {
                                Provider.CLAUDE -> if (state.isClaudeUsingVertex) {
                                    "https://console.cloud.google.com/billing"
                                } else {
                                    "https://console.anthropic.com"
                                }
                                Provider.OPENROUTER -> "https://openrouter.ai/keys"
                                else -> "https://aistudio.google.com/rate-limit"
                            }
                            uriHandler.openUri(url)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_provider_console_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Text(
                            when (s.provider) {
                                Provider.CLAUDE -> if (state.isClaudeUsingVertex) "Vertex Billing ↗" else "Claude Console ↗"
                                Provider.OPENROUTER -> "OpenRouter ↗"
                                else -> "AI Studio Limits ↗"
                            }
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            onNewChat()
                            onBack()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("usage_reset_chat_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(l.t("Reset Chat", "Uusi keskustelu"))
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = accent,
        )
    }
}

@Composable
private fun QuotaLine(name: String, detail: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Text(text = detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
