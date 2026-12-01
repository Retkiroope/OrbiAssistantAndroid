package com.example.orbi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.orbi.LicenseState
import com.example.orbi.core.Lang
import com.example.ui.theme.JetBrainsMonoFontFamily

private const val ORBI_PRICING_URL = "https://orbiassistant.app/#pricing"

@Composable
fun OrbiLicenseGateScreen(
    license: LicenseState,
    lang: Lang,
    onActivate: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    var keyInput by rememberSaveable { mutableStateOf("") }
    val uriHandler = LocalUriHandler.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .imePadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Key,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
            }

            Text(
                text = lang.t("Activate Orbi", "Aktivoi Orbi"),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )

            Text(
                text = license.message.ifBlank {
                    lang.t(
                        "Your 24-hour free trial has ended. Enter your Orbi license key to continue using Orbi.",
                        "24 tunnin ilmainen kokeilu on päättynyt. Syötä Orbi-lisenssiavaimesi jatkaaksesi.",
                    )
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            OutlinedTextField(
                value = keyInput,
                onValueChange = { keyInput = it },
                singleLine = true,
                label = { Text(lang.t("License key", "Lisenssiavain")) },
                placeholder = { Text("ORBI-XXXX-XXXX-XXXX") },
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("license_gate_input"),
            )

            license.error?.takeIf { it.isNotBlank() }?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }

            Button(
                onClick = { onActivate(keyInput) },
                enabled = !license.busy && keyInput.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 13.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("license_gate_activate_button"),
            ) {
                if (license.busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(
                        text = lang.t("Activate License", "Aktivoi lisenssi"),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
            }

            OutlinedButton(
                onClick = { runCatching { uriHandler.openUri(ORBI_PRICING_URL) } },
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("license_gate_buy_button"),
            ) {
                Text(
                    text = lang.t("Get a license key · orbiassistant.app", "Hanki lisenssiavain · orbiassistant.app"),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            if (license.maskedKey != null) {
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !license.busy,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(lang.t("Re-check license online", "Tarkista lisenssi verkosta"))
                }
            }
        }
    }
}

@Composable
internal fun AndroidLicenseSettingsCard(
    license: LicenseState,
    lang: Lang,
    onActivate: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    var keyInput by remember { mutableStateOf("") }
    val uriHandler = LocalUriHandler.current
    val isActivated = license.valid && !license.isTrial && license.maskedKey != null

    DesktopSettingsSection(title = lang.t("Orbi License & Trial", "Orbi-lisenssi & kokeilu")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = if (isActivated) Icons.Filled.Verified else Icons.Filled.Key,
                contentDescription = null,
                tint = if (isActivated || license.isTrial) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = when {
                        isActivated && license.tier == "pro" -> lang.t("Orbi Pro · Activated", "Orbi Pro · Aktivoitu")
                        isActivated -> lang.t("Orbi Licensed · Activated", "Orbi-lisenssi · Aktivoitu")
                        license.isTrial -> {
                            val mins = ((license.secondsLeft + 59) / 60).coerceAtLeast(1)
                            val remStr = if (mins >= 60) {
                                val h = mins / 60
                                val m = mins % 60
                                if (m > 0) "${h}h ${m}m" else "${h}h"
                            } else {
                                "$mins min"
                            }
                            lang.t("24-hour free trial · $remStr left", "24 h kokeilu · $remStr jäljellä")
                        }
                        license.isDebugBypass -> lang.t("Debug build (trial enforced in release)", "Kehitysversio (kokeilu julkaisuversiossa)")
                        else -> lang.t("Trial ended · Activation required", "Kokeilu päättynyt · Aktivointi vaaditaan")
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val subtitle = when {
                    license.maskedKey != null -> "${lang.t("Key", "Avain")}: ${license.maskedKey}"
                    license.isDebugBypass && license.isTrial -> lang.t(
                        "Dev build bypasses lockout; release APK locks after 1 hour.",
                        "Kehitysversio ohittaa lukituksen; julkaisu-APK lukittuu tunnin jälkeen.",
                    )
                    else -> lang.t(
                        "Use your Orbi key from orbiassistant.app (works across PC & Android).",
                        "Käytä Orbi-avaintasi osoitteesta orbiassistant.app (toimii PC:llä ja Androidilla).",
                    )
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isActivated) {
                DesktopPillActionButton(
                    label = lang.t("Check", "Tarkista"),
                    onClick = onRefresh,
                    enabled = !license.busy,
                )
            }
        }

        if (!isActivated) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = keyInput,
                onValueChange = { keyInput = it },
                singleLine = true,
                label = { Text(lang.t("Orbi license key", "Orbi-lisenssiavain")) },
                placeholder = { Text("ORBI-XXXX-XXXX-XXXX") },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_license_key_input"),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { onActivate(keyInput) },
                    enabled = !license.busy && keyInput.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.testTag("settings_license_activate_button"),
                ) {
                    Text(
                        text = if (license.busy) lang.t("Activating…", "Aktivoidaan…") else lang.t("Activate", "Aktivoi"),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                DesktopPillActionButton(
                    label = lang.t("Get key", "Hanki avain"),
                    onClick = { runCatching { uriHandler.openUri(ORBI_PRICING_URL) } },
                )
            }
        }

        license.error?.takeIf { it.isNotBlank() }?.let { err ->
            Spacer(Modifier.height(6.dp))
            Text(
                text = err,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
