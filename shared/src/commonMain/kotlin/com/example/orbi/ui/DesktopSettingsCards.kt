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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.orbi.OrbiController
import com.example.orbi.OrbiUiState
import com.example.orbi.core.Lang
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DesktopHostControlCards(
    state: OrbiUiState,
    controller: OrbiController,
    lang: Lang,
) {
    val d = state.desktop
    val ext = OrbiThemeTokens.extended
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var copiedRemoteUrl by remember { mutableStateOf(false) }
    var newFolderInput by remember { mutableStateOf("") }
    val folderPicker = rememberFolderPickerLauncher { picked ->
        controller.desktopAddTrustedFolder(picked)
    }

    LaunchedEffect(copiedRemoteUrl) {
        if (copiedRemoteUrl) {
            delay(1800L)
            copiedRemoteUrl = false
        }
    }

    // 1. Windows Desktop App & Global Talk Key Card
    DesktopSettingsSection(title = lang.t("Windows Desktop & Talk Key", "Windows-sovellus & Pikanäppäin")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val connectedColor = if (d.bridgeConnected) MaterialTheme.colorScheme.primary else ext.thinking
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(connectedColor),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (d.bridgeConnected) {
                        lang.t("Python Engine Connected (Live IPC)", "Python-moottori yhdistetty (Live IPC)")
                    } else {
                        lang.t("Standalone Cloud Mode (Python host offline)", "Itsenäinen pilvitila (Python-isäntä pois)")
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (d.bridgeStatus.isNotBlank() || d.micName.isNotBlank()) {
                    Text(
                        text = listOfNotNull(
                            d.bridgeStatus.takeIf { it.isNotBlank() },
                            d.micName.takeIf { it.isNotBlank() }?.let { "Mic: $it" },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!d.bridgeConnected) {
                DesktopPillActionButton(
                    label = lang.t("Reconnect", "Yhdistä"),
                    onClick = controller::desktopReconnectBridge,
                    emphasized = true,
                    modifier = Modifier.testTag("desktop_reconnect_bridge_button"),
                )
            }
        }

        SettingsRowDivider()

        // Global Talk Key capture row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Keyboard,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = lang.t("Global Hold-to-Talk Key", "Globaali puhepikanäppäin"),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = lang.t(
                        "Hold anywhere in Windows or games to talk to Orbi.",
                        "Pidä pohjassa missä tahansa Windowsissa tai peleissä puhuaksesi.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = d.talkKey.ifBlank { "F8" },
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
            DesktopPillActionButton(
                label = if (d.capturingKey) lang.t("Press key…", "Paina…") else lang.t("Change", "Vaihda"),
                onClick = controller::desktopCaptureTalkKey,
                enabled = d.bridgeConnected && !d.capturingKey,
                emphasized = d.capturingKey,
                modifier = Modifier.testTag("desktop_capture_talk_key_button"),
            )
        }

        SettingsRowDivider()

        SettingsToggleRow(
            label = lang.t("Pin window on top", "Pidä ikkuna päällimmäisenä"),
            hint = lang.t(
                "Keep Orbi floating above other desktop windows.",
                "Pidä Orbi muiden työpöytäikkunoiden päällä.",
            ),
            checked = d.alwaysOnTop,
            testTag = "desktop_always_on_top_switch",
            onCheckedChange = { controller.desktopToggleAlwaysOnTop() },
        )

        SettingsToggleRow(
            label = lang.t("Start with Windows", "Käynnistä Windowsin mukana"),
            hint = lang.t(
                "Launch Orbi automatically when you sign in to Windows.",
                "Käynnistä Orbi automaattisesti kirjautuessasi Windowsiin.",
            ),
            checked = d.startWithWindows,
            testTag = "desktop_start_with_windows_switch",
            onCheckedChange = { controller.desktopSetHostSetting("start_with_windows", it) },
        )

        SettingsToggleRow(
            label = lang.t("Start minimized", "Käynnistä pienennettynä"),
            hint = lang.t(
                "Start quietly in the background ready for your Talk Key.",
                "Käynnisty hiljaa taustalle valmiina pikanäppäimeen.",
            ),
            checked = d.startMinimized,
            testTag = "desktop_start_minimized_switch",
            onCheckedChange = { controller.desktopSetHostSetting("start_minimized", it) },
        )

        SettingsToggleRow(
            label = lang.t("Voice popup when minimized", "Ääni-ikkuna pienennettynä"),
            hint = lang.t(
                "Show compact frameless Orb popup when talking while minimized.",
                "Näytä kehyksetön pikkuikkuna puhuessasi Orbin ollessa pienennetty.",
            ),
            checked = d.popupWhenMinimized,
            testTag = "desktop_popup_minimized_switch",
            onCheckedChange = { controller.desktopSetHostSetting("popup_when_minimized", it) },
        )
    }

    // 2. Phone Remote Host Server (:8765) Card
    val rem = d.remoteHost
    DesktopSettingsSection(title = lang.t("Phone Remote Server (:8765)", "Puhelin-etäpalvelin (:8765)")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (rem.running) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Computer,
                    contentDescription = null,
                    tint = if (rem.running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (rem.running) {
                        lang.t(
                            "Running · ${rem.clientCount} phone(s) connected",
                            "Käynnissä · ${rem.clientCount} puhelinta yhdistetty",
                        )
                    } else {
                        lang.t("Stopped · LAN port ${rem.port}", "Pysäytetty · LAN-portti ${rem.port}")
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (rem.running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = lang.t(
                        "Connect Orbi Android over Wi-Fi/Tailscale using the 6-digit PIN or pairing URL.",
                        "Yhdistä Androidin Orbi Wi-Fi/Tailscale-verkossa 6-numeroisella PIN-koodilla tai linkillä.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = {
                    if (rem.running) controller.desktopStopRemoteServer()
                    else controller.desktopStartRemoteServer()
                },
                enabled = d.bridgeConnected,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (rem.running) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primary,
                    contentColor = if (rem.running) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                modifier = Modifier.testTag("desktop_remote_toggle_button"),
            ) {
                Icon(
                    imageVector = if (rem.running) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(if (rem.running) lang.t("Stop", "Pysäytä") else lang.t("Start", "Käynnistä"))
            }
        }

        SettingsToggleRow(
            label = lang.t("Auto-start Phone Remote Server", "Käynnistä etäpalvelin automaattisesti"),
            hint = lang.t(
                "Start the LAN remote server automatically whenever Orbi Desktop opens.",
                "Käynnistä LAN-etäpalvelin automaattisesti kun Orbi avataan.",
            ),
            checked = rem.autostart,
            testTag = "desktop_remote_autostart_switch",
            onCheckedChange = { controller.desktopSetHostSetting("remote_autostart", it) },
        )

        if (rem.pin.isNotBlank() || rem.pairUrl.isNotBlank()) {
            SettingsRowDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = lang.t("PAIRING PIN", "PARITUS-PIN"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = rem.pin.ifBlank { "------" },
                        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                OutlinedButton(
                    onClick = controller::desktopRegenerateRemotePin,
                    enabled = d.bridgeConnected,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("desktop_remote_new_pin_button"),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(lang.t("New PIN", "Uusi PIN"))
                }
                if (rem.clientCount > 0) {
                    OutlinedButton(
                        onClick = controller::desktopDisconnectAllRemoteClients,
                        enabled = d.bridgeConnected,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("desktop_remote_disconnect_all_button"),
                    ) {
                        Icon(Icons.Filled.LinkOff, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(lang.t("Revoke All", "Katkaise kaikki"))
                    }
                }
            }

            if (rem.pairUrl.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = rem.pairUrl,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(rem.pairUrl))
                            copiedRemoteUrl = true
                        },
                        modifier = Modifier
                            .size(38.dp)
                            .testTag("desktop_copy_pair_url_button"),
                    ) {
                        Icon(
                            imageVector = if (copiedRemoteUrl) Icons.Filled.Check else Icons.Outlined.ContentCopy,
                            contentDescription = lang.t("Copy pairing URL", "Kopioi paritusosoite"),
                            tint = if (copiedRemoteUrl) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }
    }

    // 3. Trusted Folders & File Permissions Card
    DesktopSettingsSection(title = lang.t("Trusted Folders & Permissions", "Luotetut kansiot & oikeudet")) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = lang.t("File & Tool Permission Mode", "Tiedosto- ja työkaluluvat"),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val modes = listOf(
                    "ask_once" to lang.t("Ask once", "Kysy kerran"),
                    "always_ask" to lang.t("Always ask", "Kysy aina"),
                    "dont_ask" to lang.t("Trusted auto", "Automaattinen"),
                    "never" to lang.t("Read-only", "Vain luku"),
                )
                for ((id, label) in modes) {
                    val selected = d.permissionMode == id
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                            )
                            .border(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(10.dp),
                            )
                            .clickable(enabled = d.bridgeConnected) {
                                controller.desktopSetHostSetting("permission_mode", id)
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        SettingsRowDivider()

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = newFolderInput,
                onValueChange = { newFolderInput = it },
                modifier = Modifier
                    .weight(1f)
                    .testTag("desktop_trusted_folder_input"),
                singleLine = true,
                placeholder = {
                    Text(
                        lang.t("Add project folder path…", "Lisää projektikansion polku…"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
                shape = RoundedCornerShape(12.dp),
            )
            IconButton(
                onClick = folderPicker,
                enabled = d.bridgeConnected,
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Icon(
                    imageVector = Icons.Filled.FolderOpen,
                    contentDescription = lang.t("Browse folder", "Selaa kansiota"),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Button(
                onClick = {
                    if (newFolderInput.isNotBlank()) {
                        controller.desktopAddTrustedFolder(newFolderInput.trim())
                        newFolderInput = ""
                    }
                },
                enabled = d.bridgeConnected && newFolderInput.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }

        if (d.trustedFolders.isEmpty()) {
            Text(
                text = lang.t("No trusted project folders added yet.", "Ei vielä lisättyjä luotettuja kansioita."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                d.trustedFolders.forEach { folder ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = folder,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { controller.desktopRemoveTrustedFolder(folder) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = lang.t("Remove folder", "Poista kansio"),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DesktopWindowsCredentialKeysCard(
    state: OrbiUiState,
    controller: OrbiController,
    lang: Lang,
) {
    val d = state.desktop
    if (!d.bridgeConnected) return

    DesktopSettingsSection(
        title = lang.t(
            "Windows Credential Manager Keys",
            "Windowsin valtuustietojen hallinnan avaimet",
        )
    ) {
        val slots = listOf(
            Triple("gemini", "Gemini API Key", "https://aistudio.google.com/apikey"),
            Triple("openrouter", "OpenRouter API Key", "https://openrouter.ai/keys"),
            Triple("claude", "Claude (Anthropic) Key", "https://console.anthropic.com/settings/keys"),
        )
        slots.forEachIndexed { idx, (mode, title, url) ->
            if (idx > 0) SettingsRowDivider()
            val info = d.windowsKeys[mode]
            KeyInputRow(
                label = info?.name?.takeIf { it.isNotBlank() } ?: title,
                hint = lang.t(
                    "Stored securely in Windows Credential Manager (shared with Windows Orbi).",
                    "Tallennettu turvallisesti Windowsin valtuustietoihin (jaettu Windowsin Orbin kanssa).",
                ),
                configured = info?.has == true,
                maskedPreview = info?.masked?.takeIf { it.isNotBlank() },
                lang = lang,
                testTagPrefix = "win_key_$mode",
                keyUrlLabel = url.removePrefix("https://"),
                keyUrl = url,
                onSave = { value -> controller.desktopSaveWindowsKey(mode, value) },
            )
            if (info?.has == true) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DesktopPillActionButton(
                        label = lang.t("Test $mode Key", "Testaa $mode-avain"),
                        onClick = { controller.desktopCheckWindowsKey(mode) },
                        modifier = Modifier.testTag("win_test_key_$mode"),
                    )
                }
            }
        }

        d.keyFeedback?.let { feedback ->
            Text(
                text = feedback,
                style = MaterialTheme.typography.bodySmall,
                color = if (d.keyFeedbackOk == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
    }
}
