package com.example.orbi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.orbi.OrbiUiState
import com.example.orbi.core.Lang
import com.example.orbi.data.Settings
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun OrbiWelcomeWizardDialog(
    state: OrbiUiState,
    onUpdateSettings: (Settings) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onTestOrRequestOverlay: () -> Unit,
    onRunStarterCommand: (String) -> Unit,
    onFinish: () -> Unit,
) {
    var step by rememberSaveable { mutableStateOf(0) }
    val lang = state.lang
    val isDesktop = state.desktop.isDesktopApp

    Dialog(
        onDismissRequest = onFinish,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
                .padding(22.dp)
                .testTag("welcome_wizard_dialog"),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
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
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = lang.t("Welcome to Orbi", "Tervetuloa Orbiin"),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = "${step + 1}/3",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            when (step) {
                0 -> {
                    Text(
                        text = lang.t(
                            "Pick your language for voice recognition, replies, and buttons.",
                            "Valitse kieli puheentunnistukselle, vastauksille ja painikkeille.",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        listOf(Lang.EN to "English", Lang.FI to "Suomi").forEach { (choice, label) ->
                            val selected = state.settings.lang == choice
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    )
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant,
                                        shape = RoundedCornerShape(14.dp),
                                    )
                                    .clickable {
                                        onUpdateSettings(state.settings.copy(lang = choice))
                                    }
                                    .padding(vertical = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }

                1 -> {
                    if (isDesktop) {
                        Text(
                            text = lang.t(
                                "Your global Windows hotkeys work even inside games and other apps:",
                                "Globaalit Windows-pikanäppäimesi toimivat myös peleissä ja muissa sovelluksissa:",
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        WizardHotkeyRow(
                            keyLabel = state.desktop.talkKey.ifBlank { "F8" },
                            title = lang.t("Hold to Talk to Orbi", "Pidä pohjassa puhuaksesi Orbille"),
                            subtitle = lang.t("Run commands, open apps, or ask AI anything.", "Suorita komentoja, avaa sovelluksia tai kysy AI:lta."),
                        )
                        WizardHotkeyRow(
                            keyLabel = "F9",
                            title = lang.t("Dictate Here (Any App)", "Sanele mihin tahansa sovellukseen"),
                            subtitle = lang.t("Hold to speak and paste clean text straight at your cursor.", "Puhu ja liitä siistitty teksti suoraan kursorin kohdalle."),
                        )
                        WizardHotkeyRow(
                            keyLabel = "Ctrl+Shift+Space",
                            title = lang.t("Highlight-to-Rewrite", "Valitse teksti & muokkaa"),
                            subtitle = lang.t("Select text anywhere to fix grammar, summarize, or translate.", "Valitse teksti missä tahansa ja tiivistä, korjaa tai käännä."),
                        )
                    } else {
                        Text(
                            text = lang.t(
                                "Optional permissions unlock screen control and the floating voice bar over any app:",
                                "Valinnaiset oikeudet avaavat näytönohjauksen ja kelluvan puhepalkin muiden sovellusten päälle:",
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        WizardPermissionRow(
                            title = lang.t("Accessibility Service", "Esteettömyyspalvelu"),
                            subtitle = lang.t("Read screen, tap, drag, and dictate into fields.", "Lue näyttöä, paina, vedä ja sanele kenttiin."),
                            granted = state.accessibilityEnabled,
                            actionLabel = lang.t("Enable", "Ota käyttöön"),
                            onAction = onOpenAccessibilitySettings,
                        )
                        WizardPermissionRow(
                            title = lang.t("Floating Assist Popup", "Kelluva avustajaikkuna"),
                            subtitle = lang.t("Show the compact Orb bar over other apps.", "Näytä kompakti Orbi-palkki muiden sovellusten päällä."),
                            granted = state.overlayGranted,
                            actionLabel = lang.t("Allow", "Salli"),
                            onAction = onTestOrRequestOverlay,
                        )
                    }
                }

                else -> {
                    Text(
                        text = lang.t(
                            "Tap a starter command to see Orbi in action right away:",
                            "Napauta aloitusk komentoa kokeillaksesi Orbia heti:",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val starters = if (lang == Lang.FI) {
                        listOf(
                            "Mitä näytölläni on?",
                            "Aseta 5 minuutin ajastin",
                            "Avaa Spotify",
                        )
                    } else {
                        listOf(
                            "What's on my screen?",
                            "Set a 5 minute timer",
                            "Open Spotify",
                        )
                    }
                    starters.forEach { cmd ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                                .clickable {
                                    onFinish()
                                    onRunStarterCommand(cmd)
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Bolt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = cmd,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onFinish) {
                    Text(lang.t("Skip", "Ohita"))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (step > 0) {
                        OutlinedButton(
                            onClick = { step-- },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(lang.t("Back", "Takaisin"))
                        }
                    }
                    Button(
                        onClick = { if (step < 2) step++ else onFinish() },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = if (step < 2) lang.t("Next", "Seuraava") else lang.t("Start using Orbi", "Aloita käyttö"),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WizardHotkeyRow(keyLabel: String, title: String, subtitle: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Keyboard,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = keyLabel,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun WizardPermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (granted) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        } else {
            DesktopPillActionButton(label = actionLabel, onClick = onAction)
        }
    }
}
