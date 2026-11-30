package com.example.orbi.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.orbi.OrbiUiState
import com.example.orbi.core.CreditMonitor
import com.example.orbi.data.Settings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens

@Composable
internal fun MonthlyCreditMonitorCard(
    state: OrbiUiState,
    onUpdateSettings: (Settings) -> Unit,
    onResetMonthCounter: () -> Unit,
) {
    val l = state.lang
    val s = state.settings
    val ext = OrbiThemeTokens.extended
    val credits = state.monthlyCredits
    val uriHandler = LocalUriHandler.current

    val budgetUsd = s.monthlyCreditBudgetUsd.toDouble()
    val spentUsd = credits.googleCloudTotalUsd
    val ratio = credits.percentOf(budgetUsd).coerceIn(0f, 1f)
    val barColor = when {
        spentUsd >= budgetUsd -> MaterialTheme.colorScheme.error
        spentUsd >= budgetUsd * 0.80 -> ext.thinking
        else -> MaterialTheme.colorScheme.primary
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, barColor.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = l.t(
                        "MONTHLY API CREDIT MONITOR",
                        "KUUKAUDEN API-KREDIITTISEURANTA",
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = barColor,
                )
                Text(
                    text = "${CreditMonitor.formatUsd(spentUsd)} / ${CreditMonitor.formatUsd(budgetUsd)}",
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = credits.monthKey,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }

        LinearProgressIndicator(
            progress = { ratio },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CreditBreakdownRow(
                label = l.t("Gemini Key 2 (Paid)", "Gemini Avain 2 (Maksullinen)"),
                detail = "${CreditMonitor.formatUsd(credits.geminiPaidUsd)} · ${credits.geminiPaidRequests} req · ${
                    CreditMonitor.formatCompactTokens(credits.geminiPaidInputTokens + credits.geminiPaidOutputTokens)
                } tok",
            )
            if (credits.anthropicDirectRequests > 0) {
                CreditBreakdownRow(
                    label = l.t("Anthropic Direct (separate)", "Anthropic suora (erillinen)"),
                    detail = "${CreditMonitor.formatUsd(credits.anthropicDirectUsd)} · ${credits.anthropicDirectRequests} req",
                )
            }
            CreditBreakdownRow(
                label = l.t("Free Models ($0)", "Ilmaismallit (0 €)"),
                detail = "${credits.freeRequests} req · ${CreditMonitor.formatCompactTokens(credits.freeTokens)} tok",
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = l.t("Monthly credit cap (USD)", "Kuukauden krediittiraja (USD)"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val presets = listOf(15f to "$15", 40f to "$40 · 5x", 100f to "$100 · 20x")
                for ((amount, title) in presets) {
                    val active = kotlin.math.abs(s.monthlyCreditBudgetUsd - amount) < 0.5f
                    val shape = RoundedCornerShape(10.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(shape)
                            .background(
                                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                            )
                            .border(
                                1.dp,
                                if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape,
                            )
                            .clickable { onUpdateSettings(s.copy(monthlyCreditBudgetUsd = amount)) }
                            .padding(vertical = 8.dp)
                            .testTag("credit_budget_${amount.toInt()}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }

        SettingsRowDivider()

        SettingsToggleRow(
            label = l.t("Enforce monthly credit cap", "Estä krediittirajan ylitys"),
            hint = l.t(
                "Protects you from out-of-pocket cloud charges past your monthly budget.",
                "Suojaa yllättäviltä pilvikuluilta kuukausirajan täyttyessä.",
            ),
            checked = s.enforceCreditCap,
            testTag = "enforce_credit_cap_switch",
            onCheckedChange = { onUpdateSettings(s.copy(enforceCreditCap = it)) },
        )

        AnimatedVisibility(visible = s.enforceCreditCap) {
            SettingsToggleRow(
                label = l.t("Auto-switch to Free models at cap", "Vaihda ilmaismalleihin rajan täyttyessä"),
                hint = l.t(
                    "Automatically switches to Free Key 1 instead of blocking when cap is hit.",
                    "Vaihtaa automaattisesti ilmaiseen Avain 1:een estämisen sijaan.",
                ),
                checked = s.autoFallbackToFreeOnCap,
                testTag = "auto_fallback_free_switch",
                onCheckedChange = { onUpdateSettings(s.copy(autoFallbackToFreeOnCap = it)) },
            )
        }

        Text(
            text = l.t(
                "Estimated from exact API token counts. Never touches Claude Pro.",
                "Arvioitu tarkkojen API-tokenien perusteella. Ei koske Claude Pro -tilaukseen.",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { runCatching { uriHandler.openUri("https://aistudio.google.com/usage") } },
                modifier = Modifier
                    .weight(1f)
                    .testTag("open_gcp_billing_button"),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = l.t("AI Studio Usage ↗", "AI Studio -käyttö ↗"),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            OutlinedButton(
                onClick = onResetMonthCounter,
                modifier = Modifier
                    .weight(1f)
                    .testTag("reset_monthly_credits_button"),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = l.t("Reset Counter", "Nollaa laskuri"),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun CreditBreakdownRow(
    label: String,
    detail: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}
