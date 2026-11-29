package com.example.orbi.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.orbi.OrbiUiState
import com.example.orbi.core.Lang
import com.example.orbi.core.Models
import com.example.orbi.core.Provider
import com.example.orbi.data.Settings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens

@Composable
internal fun LocalAiSettingsSection(
    state: OrbiUiState,
    settings: Settings,
    lang: Lang,
    onSetLocalAiEnabled: (Boolean) -> Unit,
    onUpdateSettings: (Settings) -> Unit,
    onSelectLocalModel: (String) -> Unit,
    onDownloadLocalModel: (String) -> Unit,
    onCancelLocalDownload: () -> Unit,
    onImportLocalModelUri: (Uri) -> Unit,
    onDeleteLocalModel: (String) -> Unit,
    onUnloadLocalModel: () -> Unit,
) {
    val llm = state.localLlm
    val ext = OrbiThemeTokens.extended
    val accent = ext.thinking

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportLocalModelUri(uri)
    }

    DesktopSettingsSection(
        title = lang.t(
            "On-Device Local AI (Free · Offline)",
            "Paikallinen AI (Ilmainen · Offline)",
        )
    ) {
        // Live RAM / Power status row + one-tap Unload button
        val statusLabel = when {
            !settings.localAiEnabled -> lang.t("OFF · 0 MB RAM", "POIS · 0 Mt RAM")
            llm.isLoading -> lang.t("Loading into RAM…", "Ladataan muistiin…")
            llm.isGenerating -> lang.t(
                "Running · ${llm.loadedBackend ?: "CPU"}",
                "Käynnissä · ${llm.loadedBackend ?: "CPU"}",
            )
            llm.isLoaded -> lang.t(
                "Loaded in RAM · ${llm.loadedBackend ?: "CPU"}",
                "Muistissa · ${llm.loadedBackend ?: "CPU"}",
            )
            else -> lang.t("Standby · 0 MB RAM", "Valmiustila · 0 Mt RAM")
        }
        val statusColor = when {
            !settings.localAiEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
            llm.isLoaded || llm.isLoading || llm.isGenerating -> accent
            else -> MaterialTheme.colorScheme.primary
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(statusColor.copy(alpha = 0.14f))
                    .border(1.dp, statusColor.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.weight(1f))
            if (llm.isLoaded || llm.isLoading) {
                DesktopPillActionButton(
                    label = lang.t("Unload RAM", "Vapauta RAM"),
                    onClick = onUnloadLocalModel,
                    modifier = Modifier.testTag("local_ai_unload_button"),
                )
            }
        }

        SettingsToggleRow(
            label = lang.t("Enable On-Device Local AI", "Ota paikallinen AI käyttöön"),
            hint = lang.t(
                "100% free & private on this phone. Never runs in the background — loads only when asked and frees RAM automatically when idle or turned off.",
                "100 % ilmainen ja yksityinen tällä puhelimella. Ei pyöri taustalla — latautuu vain kysyttäessä ja vapauttaa muistin automaattisesti.",
            ),
            checked = settings.localAiEnabled,
            testTag = "local_ai_enabled_switch",
            onCheckedChange = onSetLocalAiEnabled,
        )

        AnimatedVisibility(visible = settings.localAiEnabled) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsRowDivider()

                val isOrbiToolsSmartActive = settings.provider == Provider.ORBI_TOOLS &&
                    settings.orbiToolsModel == Models.ORBI_TOOLS_SMART_ID
                SettingsToggleRow(
                    label = lang.t("Use OrbiTools Smart mode", "Käytä OrbiTools Smart -tilaa"),
                    hint = lang.t(
                        "Powers OrbiTools with your Local AI so natural commands are translated into phone tools or answered offline.",
                        "Tehostaa OrbiToolsin paikallisella AI:lla, jolloin luonnolliset komennot käännetään puhelintyökaluiksi tai vastataan offline-tilassa.",
                    ),
                    checked = isOrbiToolsSmartActive,
                    testTag = "local_assist_orbitools_switch",
                    onCheckedChange = { enable ->
                        onUpdateSettings(
                            if (enable) {
                                settings.copy(
                                    provider = Provider.ORBI_TOOLS,
                                    orbiToolsModel = Models.ORBI_TOOLS_SMART_ID,
                                    localAiEnabled = true,
                                )
                            } else {
                                settings.copy(orbiToolsModel = Models.ORBI_TOOLS_ID)
                            }
                        )
                    },
                )

                SettingsToggleRow(
                    label = lang.t("Local-first smart router (save credits)", "Paikallinen reititin (säästä krediittejä)"),
                    hint = lang.t(
                        "Even when Claude, Gemini, or OpenRouter is active, Local AI handles simple phone actions first and automatically escalates complex questions to your cloud model.",
                        "Vaikka Claude, Gemini tai OpenRouter on valittuna, paikallinen AI hoitaa yksinkertaiset puhelinkomennot ensin ja siirtää vaativammat kysymykset automaattisesti pilvimallille.",
                    ),
                    checked = settings.localFirstRouter,
                    testTag = "local_first_router_switch",
                    onCheckedChange = { onUpdateSettings(settings.copy(localFirstRouter = it)) },
                )

                SettingsToggleRow(
                    label = lang.t("GPU Acceleration (auto CPU fallback)", "GPU-kiihdytys (automaattinen CPU-varatila)"),
                    hint = lang.t(
                        "Faster replies on supported GPUs. Automatically falls back to CPU if unsupported.",
                        "Nopeammat vastaukset tuetuilla GPU:illa. Vaihtaa automaattisesti CPU:lle jos ei tuettu.",
                    ),
                    checked = settings.localUseGpu,
                    testTag = "local_use_gpu_switch",
                    onCheckedChange = { onUpdateSettings(settings.copy(localUseGpu = it)) },
                )

                // Auto-unload idle timer selector
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Memory,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = lang.t("Auto-unload from RAM after idle", "Vapauta muistista käyttämättömänä"),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val options = listOf(
                            0 to lang.t("Instant", "Heti"),
                            2 to lang.t("2 min", "2 min"),
                            5 to lang.t("5 min", "5 min"),
                            15 to lang.t("15 min", "15 min"),
                        )
                        for ((mins, label) in options) {
                            val selected = settings.localAutoUnloadMinutes == mins
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (selected) accent.copy(alpha = 0.16f)
                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant,
                                        shape = RoundedCornerShape(10.dp),
                                    )
                                    .clickable { onUpdateSettings(settings.copy(localAutoUnloadMinutes = mins)) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("local_auto_unload_$mins"),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }

        SettingsRowDivider()

        // Downloadable free open-weight models
        Text(
            text = lang.t("OFFLINE MODELS (FREE DOWNLOAD)", "OFFLINE-MALLIT (ILMAINEN LATAUS)"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        for (spec in Models.LOCAL_SPECS) {
            val bytes = llm.downloadedSizes[spec.id] ?: 0L
            val downloaded = bytes > 0L
            val isDownloadingThis = llm.downloadingModelId == spec.id
            val isAnyDownloading = llm.downloadingModelId != null
            val isSelected = settings.localModel == spec.id && settings.provider == Provider.LOCAL
            val sizeText = if (downloaded) {
                val mb = (bytes / (1024L * 1024L)).toInt()
                if (mb >= 1000) String.format("%.1f GB", mb / 1024f) else "$mb MB"
            } else {
                "~${if (spec.approxSizeMb >= 1000) String.format("%.1f GB", spec.approxSizeMb / 1024f) else "${spec.approxSizeMb} MB"}"
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (isSelected) accent.copy(alpha = 0.10f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    )
                    .border(
                        width = 1.dp,
                        color = if (isSelected) accent.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(14.dp),
                    )
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = spec.label,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = sizeText,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = if (downloaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (downloaded) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surface
                                    )
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Text(
                            text = spec.hint(lang),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (isDownloadingThis) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { llm.downloadProgress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = accent,
                            trackColor = MaterialTheme.colorScheme.surface,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${llm.downloadedMb} / ${llm.totalMb} MB",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = accent,
                            )
                            OutlinedButton(
                                onClick = onCancelLocalDownload,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("cancel_local_download_button"),
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(lang.t("Cancel", "Peruuta"), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!downloaded) {
                            Button(
                                onClick = { onDownloadLocalModel(spec.id) },
                                enabled = !isAnyDownloading,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = accent,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                modifier = Modifier.testTag("download_local_${spec.id}"),
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(lang.t("Download", "Lataa"), style = MaterialTheme.typography.labelMedium)
                            }
                        } else {
                            Button(
                                onClick = { onSelectLocalModel(spec.id) },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isSelected) MaterialTheme.colorScheme.primary else accent,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                modifier = Modifier.testTag("use_local_${spec.id}"),
                            ) {
                                if (isSelected) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                }
                                Text(
                                    text = if (isSelected) lang.t("Active", "Aktiivinen") else lang.t("Use Model", "Käytä mallia"),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(
                                onClick = { onDeleteLocalModel(spec.id) },
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("delete_local_${spec.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = lang.t("Delete model", "Poista malli"),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Import any custom .litertlm file from phone storage
        val importedBytes = llm.downloadedSizes[Models.LOCAL_IMPORTED_ID] ?: 0L
        val hasImported = importedBytes > 0L
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { runCatching { filePicker.launch(arrayOf("*/*")) } },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag("import_local_model_button"),
            ) {
                Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = lang.t("Import .litertlm file", "Tuo .litertlm-tiedosto"),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            if (hasImported) {
                val mb = (importedBytes / (1024L * 1024L)).toInt()
                Text(
                    text = "${llm.importedFileName ?: "custom.litertlm"} ($mb MB)",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { onDeleteLocalModel(Models.LOCAL_IMPORTED_ID) },
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = lang.t("Remove imported model", "Poista tuotu malli"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        llm.statusMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        llm.lastError?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
