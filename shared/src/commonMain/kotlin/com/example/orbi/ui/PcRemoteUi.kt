package com.example.orbi.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.orbi.core.Lang
import com.example.orbi.remote.PcRemoteConfirm
import com.example.orbi.remote.PcRemoteConnectionStatus
import com.example.orbi.remote.PcRemoteQuickItem
import com.example.orbi.remote.PcRemoteUiState
import com.example.orbi.remote.PcRemoteUrlParser
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens

/**
 * Connected PC Remote status banner shown at the top of ChatScreen when PC Remote Mode is active.
 */
@Composable
fun PcRemoteStatusBanner(
    pc: PcRemoteUiState,
    lang: Lang,
    onReconnect: () -> Unit,
    onOpenConnectSheet: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ext = OrbiThemeTokens.extended
    val isConnected = pc.status == PcRemoteConnectionStatus.CONNECTED
    val isReconnecting = pc.status == PcRemoteConnectionStatus.RECONNECTING ||
        pc.status == PcRemoteConnectionStatus.CONNECTING
    val accent = when {
        isConnected -> MaterialTheme.colorScheme.primary
        isReconnecting -> ext.thinking
        else -> MaterialTheme.colorScheme.error
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(accent.copy(alpha = 0.12f))
            .border(width = 1.dp, color = accent.copy(alpha = 0.35f))
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag("pc_remote_status_banner"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Icon(
                imageVector = Icons.Filled.Computer,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                val hostLabel = pc.host.ifBlank { pc.baseUrl.substringAfter("://") }
                val verSuffix = pc.version.takeIf { it.isNotBlank() }?.let { " · v$it" }.orEmpty()
                Text(
                    text = "${lang.t("PC Remote", "PC-etäohjaus")} · $hostLabel$verSuffix",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = when {
                    !pc.errorMessage.isNullOrBlank() -> pc.errorMessage
                    isReconnecting -> lang.t("Reconnecting to Windows Orbi…", "Yhdistetään uudelleen Windowsin Orbiin…")
                    pc.clients > 1 -> lang.t("Connected · ${pc.clients} clients", "Yhdistetty · ${pc.clients} laitetta")
                    else -> lang.t("Connected · Live sync active", "Yhdistetty · Suora synkronointi")
                }
                Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (pc.status == PcRemoteConnectionStatus.ERROR) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (pc.status == PcRemoteConnectionStatus.ERROR) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .clickable {
                            if (pc.hasSavedToken) onReconnect() else onOpenConnectSheet()
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("pc_remote_repair_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = lang.t("Reconnect", "Yhdistä"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                    .clickable(onClick = onDisconnect)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("pc_remote_disconnect_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.LinkOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = lang.t("Disconnect", "Katkaise"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/**
 * High-visibility Allow / Deny confirmation card emitted by Windows Orbi (`confirm` SSE event).
 */
@Composable
fun PcRemoteConfirmBanner(
    confirm: PcRemoteConfirm?,
    lang: Lang,
    onRespond: (id: String, allow: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ext = OrbiThemeTokens.extended
    AnimatedVisibility(
        visible = confirm != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        confirm?.let { c ->
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.5.dp, ext.thinking.copy(alpha = 0.75f), RoundedCornerShape(18.dp))
                    .padding(14.dp)
                    .testTag("pc_remote_confirm_banner"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Security,
                        contentDescription = null,
                        tint = ext.thinking,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = c.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (c.message.isNotBlank()) {
                    Text(
                        text = c.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (c.detail.isNotBlank()) {
                    Text(
                        text = c.detail,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { onRespond(c.id, false) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("pc_confirm_deny_button"),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(lang.t("Deny", "Estä"))
                    }
                    Button(
                        onClick = { onRespond(c.id, true) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("pc_confirm_allow_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(lang.t("Allow", "Salli"))
                    }
                }
            }
        }
    }
}

/**
 * Compact scrollable Quick Bar populated from Windows Orbi's `quick` array.
 */
@Composable
fun PcRemoteQuickBar(
    items: List<PcRemoteQuickItem>,
    onRunQuick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .testTag("pc_remote_quick_bar"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { idx, item ->
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                    .clickable { onRunQuick(item.prompt) }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .testTag("pc_quick_chip_$idx"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Pairing & connection modal bottom sheet supporting:
 * - One-tap Quick Reconnect to last paired PC
 * - QR / Pairing URL paste (`http://<ip>:<port>/#pin=<pin>`) with instant auto-parsing
 * - Manual Host/IP + Port (8765) + PIN entry + Test (`/api/ping`)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PcRemoteConnectSheet(
    pc: PcRemoteUiState,
    lang: Lang,
    onPing: (baseUrl: String) -> Unit,
    onPairAndConnect: (baseUrl: String, pin: String) -> Unit,
    onReconnectSaved: () -> Unit,
    onDisconnect: () -> Unit,
    onClearFeedback: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current

    val initialParsed = remember(pc.lastSavedBaseUrl) {
        pc.lastSavedBaseUrl?.let { PcRemoteUrlParser.parse(it) }
    }
    var urlInput by remember { mutableStateOf("") }
    var hostInput by remember { mutableStateOf(initialParsed?.host ?: "") }
    var portInput by remember { mutableStateOf((initialParsed?.port ?: PcRemoteUrlParser.DEFAULT_PORT).toString()) }
    var pinInput by remember { mutableStateOf("") }
    var scheme by remember { mutableStateOf(initialParsed?.scheme ?: "http") }

    fun applyParsedUrl(raw: String) {
        urlInput = raw
        onClearFeedback()
        PcRemoteUrlParser.parse(raw)?.let { parsed ->
            scheme = parsed.scheme
            hostInput = parsed.host
            portInput = parsed.port.toString()
            if (!parsed.pin.isNullOrBlank()) {
                pinInput = parsed.pin
            }
        }
    }

    val resolvedBaseUrl = remember(scheme, hostInput, portInput, urlInput) {
        val rawHost = hostInput.trim()
        if (rawHost.isNotEmpty()) {
            val withScheme = if (rawHost.startsWith("http://", true) || rawHost.startsWith("https://", true)) {
                rawHost
            } else {
                "$scheme://$rawHost"
            }
            PcRemoteUrlParser.buildBaseUrl(withScheme, portInput)
        } else {
            PcRemoteUrlParser.parse(urlInput)?.baseUrl
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Computer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = lang.t("Connect to Windows Orbi", "Yhdistä Windowsin Orbiin"),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = lang.t(
                            "Start Remote Server on PC, then paste the QR link or enter IP & PIN.",
                            "Käynnistä Remote Server PC:llä, liitä QR-linkki tai syötä IP & PIN.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Saved PC quick reconnect card
            if (pc.hasSavedToken && !pc.lastSavedBaseUrl.isNullOrBlank() && !pc.isConnected) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = pc.lastSavedHost?.ifBlank { pc.lastSavedBaseUrl } ?: pc.lastSavedBaseUrl,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = pc.lastSavedBaseUrl,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Button(
                        onClick = onReconnectSaved,
                        enabled = !pc.pairingBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("pc_quick_reconnect_button"),
                    ) {
                        Text(lang.t("Reconnect", "Yhdistä"))
                    }
                }
            }

            // QR / Pairing URL field + 1-tap paste
            OutlinedTextField(
                value = urlInput,
                onValueChange = { applyParsedUrl(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pc_qr_url_input"),
                label = { Text(lang.t("QR / Pairing URL (auto-fills below)", "QR- tai paritusosoite (täyttää kentät)")) },
                placeholder = { Text("http://192.168.1.50:8765/#pin=123456") },
                singleLine = true,
                trailingIcon = {
                    IconButton(
                        onClick = {
                            clipboard.getText()?.text?.takeIf { it.isNotBlank() }?.let { pasted ->
                                applyParsedUrl(pasted)
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("pc_paste_url_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentPaste,
                            contentDescription = lang.t("Paste URL", "Liitä osoite"),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
            )

            // Manual Host/IP + Port row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = hostInput,
                    onValueChange = {
                        hostInput = it
                        onClearFeedback()
                    },
                    modifier = Modifier
                        .weight(1.7f)
                        .testTag("pc_host_input"),
                    label = { Text(lang.t("PC IP / Host", "PC:n IP / osoite")) },
                    placeholder = { Text("192.168.1.50") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = portInput,
                    onValueChange = { portInput = it.filter { ch -> ch.isDigit() }.take(5) },
                    modifier = Modifier
                        .weight(0.9f)
                        .testTag("pc_port_input"),
                    label = { Text(lang.t("Port", "Portti")) },
                    placeholder = { Text("8765") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }

            // Pairing PIN field
            OutlinedTextField(
                value = pinInput,
                onValueChange = {
                    pinInput = it.filter { ch -> ch.isDigit() }.take(8)
                    onClearFeedback()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pc_pin_input"),
                label = { Text(lang.t("Pairing PIN (from Windows Orbi)", "Paritus-PIN (Windowsin Orbista)")) },
                placeholder = { Text("123456") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )

            // Ping or Error feedback
            pc.pingResultText?.let { msg ->
                val ok = pc.pingOk == true
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            (if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                                .copy(alpha = 0.12f)
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            pc.errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { resolvedBaseUrl?.let(onPing) },
                    enabled = !pc.pingBusy && !pc.pairingBusy && !resolvedBaseUrl.isNullOrBlank(),
                    modifier = Modifier
                        .weight(0.9f)
                        .height(48.dp)
                        .testTag("pc_test_ping_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    if (pc.pingBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(lang.t("Test", "Testaa"))
                    }
                }
                Button(
                    onClick = {
                        resolvedBaseUrl?.let { url ->
                            onPairAndConnect(url, pinInput)
                        }
                    },
                    enabled = !pc.pairingBusy && !resolvedBaseUrl.isNullOrBlank() && pinInput.length >= 4,
                    modifier = Modifier
                        .weight(1.4f)
                        .height(48.dp)
                        .testTag("pc_pair_connect_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    if (pc.pairingBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(lang.t("Pair & Connect", "Parita & Yhdistä"))
                }
            }

            if (pc.isActive) {
                OutlinedButton(
                    onClick = {
                        onDisconnect()
                        onDismiss()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("pc_sheet_disconnect_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Filled.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(lang.t("Disconnect from PC", "Katkaise PC-yhteys"))
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }
}

/**
 * Bottom sheet for switching Windows Orbi's active Mode (`/api/mode`) and Model (`/api/model`).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PcRemoteModelSheet(
    pc: PcRemoteUiState,
    lang: Lang,
    onSelectMode: (String) -> Unit,
    onSelectModel: (mode: String, model: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val selectedModeObj = pc.modes.firstOrNull { it.id.equals(pc.mode, ignoreCase = true) }
        ?: pc.modes.firstOrNull()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = lang.t("Windows Orbi Mode & Model", "Windows Orbin tila & malli"),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "${pc.host.ifBlank { "PC" }} · ${pc.effectiveModelBadge}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )

            if (pc.modes.isNotEmpty()) {
                Text(
                    text = lang.t("MODE", "TILA"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pc.modes.forEach { modeOpt ->
                        val active = modeOpt.id.equals(pc.mode, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .clickable { onSelectMode(modeOpt.id) }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag("pc_mode_chip_${modeOpt.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (active) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Text(
                                text = modeOpt.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            val modelsForMode = selectedModeObj?.models.orEmpty()
            if (modelsForMode.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = lang.t("MODELS FOR ${selectedModeObj?.label?.uppercase() ?: ""}", "MALLIT"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    modelsForMode.forEach { m ->
                        val active = m.id.equals(pc.model, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (active) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = RoundedCornerShape(14.dp),
                                )
                                .clickable {
                                    onSelectModel(selectedModeObj?.id ?: pc.mode, m.id)
                                    onDismiss()
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                                .testTag("pc_model_option_${m.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = m.label,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (m.id != m.label) {
                                    Text(
                                        text = m.id,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (active) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            } else if (pc.modes.isEmpty()) {
                Text(
                    text = lang.t(
                        "No switchable modes reported by Windows Orbi yet.",
                        "Windows Orbi ei ilmoittanut vaihdettavia tiloja.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * Bottom sheet displaying saved PC chats (`/api/chats`, `/api/chats/open`, `/api/chats/delete`, `/api/new_chat`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PcRemoteChatsSheet(
    pc: PcRemoteUiState,
    lang: Lang,
    onRefresh: () -> Unit,
    onNewChat: () -> Unit,
    onOpenChat: (String) -> Unit,
    onDeleteChat: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(Unit) {
        onRefresh()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = lang.t("PC Saved Chats", "PC:n keskustelut"),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("pc_chats_refresh_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = lang.t("Refresh", "Päivitä"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(
                    onClick = {
                        onNewChat()
                        onDismiss()
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("pc_chats_new_button"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(lang.t("New", "Uusi"))
                }
            }

            if (pc.savedChatsLoading && pc.savedChats.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            } else if (pc.savedChats.isEmpty()) {
                Text(
                    text = lang.t("No saved PC chats yet.", "Ei tallennettuja PC-keskusteluja vielä."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(pc.savedChats, key = { it.id }) { chat ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                                .clickable {
                                    onOpenChat(chat.id)
                                    onDismiss()
                                }
                                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
                                .testTag("pc_saved_chat_${chat.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = chat.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val meta = buildList {
                                    if (chat.updatedLabel.isNotBlank()) add(chat.updatedLabel)
                                    if (chat.messageCount > 0) add("${chat.messageCount} ${lang.t("msgs", "viestiä")}")
                                }.joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onDeleteChat(chat.id) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("pc_delete_chat_${chat.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = lang.t("Delete chat", "Poista keskustelu"),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}
