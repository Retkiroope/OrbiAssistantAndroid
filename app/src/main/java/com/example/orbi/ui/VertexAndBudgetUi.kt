package com.example.orbi.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.orbi.OrbiUiState
import com.example.orbi.core.CreditMonitor
import com.example.orbi.core.Lang
import com.example.orbi.core.VertexAuth
import com.example.orbi.data.Settings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens

@Composable
internal fun VertexAiSettingsSection(
    state: OrbiUiState,
    lang: Lang,
    onUpdateSettings: (Settings) -> Unit,
    onSaveVertexJson: (String) -> Unit,
    onImportVertexUri: (Uri) -> Unit,
    onTestVertex: () -> Unit,
) {
    val s = state.settings
    val ctx = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var pasteExpanded by remember { mutableStateOf(false) }
    var jsonText by remember { mutableStateOf("") }

    val jsonPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportVertexUri(uri)
    }

    fun openExternal(url: String) {
        runCatching { uriHandler.openUri(url) }
            .onFailure {
                runCatching {
                    ctx.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(url))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
    }

    DesktopSettingsSection(
        title = lang.t(
            "Vertex AI · Google Ultra Credits",
            "Vertex AI · Google Ultra -krediitit",
        )
    ) {
        // Header + status badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = lang.t("Claude via Vertex AI", "Claude Vertex AI:n kautta"),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (state.hasVertexAccount) {
                    state.vertexProjectPreview ?: lang.t("SAVED ✓", "TALLENNETTU ✓")
                } else {
                    lang.t("NOT SET", "PUUTTUU")
                },
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = if (state.hasVertexAccount) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (state.hasVertexAccount) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }

        Text(
            text = lang.t(
                "Uses your monthly Google AI Ultra cloud credits for Claude models without touching your Claude Pro subscription. Requires a Service Account JSON with the Vertex AI User role.",
                "Käyttää kuukausittaisia Google AI Ultra -pilvikrediittejä Claude-malleihin koskematta Claude Pro -tilaukseesi. Vaatii Service Account JSON -avaimen (Vertex AI User -rooli).",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // Helpful Console links
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VertexLinkChip(
                label = lang.t("Enable Claude · Model Garden", "Ota Claude käyttöön · Model Garden"),
                testTag = "vertex_model_garden_link",
                onClick = { openExternal("https://console.cloud.google.com/vertex-ai/model-garden") },
            )
            VertexLinkChip(
                label = lang.t("Service Accounts", "Service Accounts"),
                testTag = "vertex_service_accounts_link",
                onClick = { openExternal("https://console.cloud.google.com/iam-admin/serviceaccounts") },
            )
        }

        // Toggle Claude -> Vertex AI
        SettingsToggleRow(
            label = lang.t("Route Claude through Vertex AI", "Reititä Claude Vertex AI:n kautta"),
            hint = lang.t(
                "On: bills Google Cloud / Ultra credits. Off: uses direct Anthropic API key.",
                "Päällä: käyttää Google Cloud / Ultra -krediittejä. Pois: käyttää suoraa Anthropic-avainta.",
            ),
            checked = s.claudeUseVertex,
            testTag = "claude_use_vertex_switch",
            onCheckedChange = { onUpdateSettings(s.copy(claudeUseVertex = it)) },
        )

        // Region selector
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = lang.t("Vertex AI Region", "Vertex AI -alue"),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (region in VertexAuth.SUPPORTED_REGIONS) {
                    val selected = s.vertexRegion == region
                    val shape = RoundedCornerShape(10.dp)
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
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
                            .clickable { onUpdateSettings(s.copy(vertexRegion = region)) }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("vertex_region_$region"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = region,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }

        // Import JSON / Paste JSON / Remove row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { jsonPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.testTag("vertex_import_json_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.UploadFile,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = lang.t("Import .json", "Tuo .json"),
                    maxLines = 1,
                    softWrap = false,
                )
            }

            DesktopPillActionButton(
                label = if (pasteExpanded) lang.t("Hide", "Piilota") else lang.t("Paste JSON", "Liitä JSON"),
                onClick = { pasteExpanded = !pasteExpanded },
                modifier = Modifier.testTag("vertex_toggle_paste_button"),
            )

            Spacer(Modifier.weight(1f))

            if (state.hasVertexAccount) {
                IconButton(
                    onClick = { onSaveVertexJson("") },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("vertex_remove_credentials_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = lang.t("Remove Vertex AI credentials", "Poista Vertex AI -tunnukset"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        AnimatedVisibility(visible = pasteExpanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = jsonText,
                    onValueChange = { jsonText = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 104.dp)
                        .testTag("vertex_json_input"),
                    maxLines = 5,
                    placeholder = {
                        Text(
                            text = lang.t(
                                "Paste Google Cloud Service Account JSON here…",
                                "Liitä Google Cloud Service Account JSON tähän…",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    ),
                )
                Button(
                    onClick = {
                        onSaveVertexJson(jsonText.trim())
                        jsonText = ""
                        pasteExpanded = false
                    },
                    enabled = jsonText.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.testTag("vertex_save_json_button"),
                ) {
                    Text(lang.t("Save Encrypted JSON", "Tallenna salattu JSON"))
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DesktopPillActionButton(
                label = if (state.vertexTestBusy) {
                    lang.t("Testing…", "Testataan…")
                } else {
                    lang.t("Test Vertex AI Auth", "Testaa Vertex AI")
                },
                onClick = onTestVertex,
                enabled = !state.vertexTestBusy && state.hasVertexAccount,
                modifier = Modifier.testTag("test_vertex_auth_button"),
            )
        }

        state.vertexTestMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = when (state.vertexTestOk) {
                    true -> MaterialTheme.colorScheme.primary
                    false -> MaterialTheme.colorScheme.error
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun VertexLinkChip(
    label: String,
    testTag: String,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier
                .clip(shape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f), shape)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Medium,
                    textDecoration = TextDecoration.Underline,
                ),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false,
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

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
                        "GOOGLE AI ULTRA CREDIT MONITOR",
                        "GOOGLE AI ULTRA -KREDIITTISEURANTA",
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

        // Breakdown rows
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CreditBreakdownRow(
                label = l.t("Claude via Vertex AI", "Claude (Vertex AI)"),
                detail = "${CreditMonitor.formatUsd(credits.vertexClaudeUsd)} · ${credits.vertexClaudeRequests} req · ${
                    CreditMonitor.formatCompactTokens(credits.vertexClaudeInputTokens + credits.vertexClaudeOutputTokens)
                } tok",
            )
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

        // Monthly budget presets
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
                "Protects you from out-of-pocket cloud charges past your Ultra monthly allowance.",
                "Suojaa yllättäviltä pilvikuluilta kuukausikrediittien täyttyessä.",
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
                "Estimated from exact API token counts. Never touches Claude Pro. Set a Google Cloud Billing Budget for server-side alerts.",
                "Arvioitu tarkkojen API-tokenien perusteella. Ei koske Claude Pro -tilaukseen. Aseta Google Cloud -budjettihälytys varmistukseksi.",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { runCatching { uriHandler.openUri("https://console.cloud.google.com/billing") } },
                modifier = Modifier
                    .weight(1f)
                    .testTag("open_gcp_billing_button"),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = l.t("Cloud Billing ↗", "Cloud-laskutus ↗"),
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
