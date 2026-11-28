package com.example.orbi.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.orbi.core.CommandParamKind
import com.example.orbi.core.CustomCommand
import com.example.orbi.core.CustomCommands
import com.example.orbi.core.Fast
import com.example.orbi.core.FastCommands
import com.example.orbi.core.Lang
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiThemeTokens
import kotlin.math.roundToInt

/**
 * Settings card for building custom instant command shortcuts:
 * - Parameterized chips: Open <app>, Volume <%>, Timer <time>, Alarm <time>, Settings <page>, Search, Remember
 *   open a quick inline picker (app presets + custom name, volume slider, duration picker, etc.)
 * - One-tap instant chips: Mute, Vol +/-, Pause/Play/Next, Flashlight, Time, Battery, Clipboard, Coin/Dice
 * - Editable combined sentence box so the user can still readjust anything freely with live validation
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomCommandsCard(
    commands: List<CustomCommand>,
    lang: Lang,
    onSaveCommand: (trigger: String, sentence: String, existingId: String?) -> Boolean,
    onRemoveCommand: (String) -> Unit,
    onRunCommand: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ext = OrbiThemeTokens.extended
    var editingId by remember { mutableStateOf<String?>(null) }
    var triggerInput by remember { mutableStateOf("") }
    var sentenceInput by remember { mutableStateOf("") }

    // Inline parameter configurator state
    var activeParam by remember { mutableStateOf<CommandParamKind?>(null) }
    var appInput by remember { mutableStateOf("Spotify") }
    var volumePercent by remember { mutableFloatStateOf(50f) }
    var timerAmount by remember { mutableStateOf("5") }
    var timerUnit by remember { mutableStateOf("min") }
    var alarmTime by remember { mutableStateOf("07:00") }
    var waitSeconds by remember { mutableStateOf("3") }
    var queryInput by remember { mutableStateOf("") }

    fun appendBlock(snippet: String) {
        sentenceInput = CustomCommands.appendSnippet(
            current = sentenceInput,
            snippet = snippet,
            lang = lang,
        )
    }

    val parsedPreview = remember(sentenceInput) {
        if (sentenceInput.isBlank()) null else FastCommands.parse(sentenceInput)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
            .padding(16.dp)
            .testTag("custom_commands_card"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Bolt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = lang.t("CUSTOM INSTANT COMMANDS", "OMAT PIKAKOMENNOT"),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Text(
            text = lang.t(
                "Tap customizable blocks (like Open <app> or Volume <%>) or one-tap actions to chain them, then readjust the sentence freely.",
                "Napauta muokattavia palikoita (kuten Avaa <sovellus> tai Ääni <%>) tai pikatoimintoja yhdistääksesi ne, ja viimeistele lause vapaasti.",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // 1. Trigger phrase input
        OutlinedTextField(
            value = triggerInput,
            onValueChange = { triggerInput = it },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("custom_cmd_trigger_input"),
            singleLine = true,
            label = { Text(lang.t("When I say or type…", "Kun sanon tai kirjoitan…")) },
            placeholder = {
                Text(
                    lang.t("e.g. good night, driving mode, workout", "esim. hyvää yötä, ajotila, treeni"),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            ),
        )

        // 2. Customizable parameterized blocks
        Text(
            text = lang.t("CUSTOMIZABLE BLOCKS (TAP TO PICK VALUE)", "MUOKATTAVAT KOMENNOT (NAPAUTA VALITAKSESI)"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CustomCommands.PARAM_BLOCKS.forEachIndexed { idx, block ->
                val selected = activeParam == block.paramKind
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        )
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = if (selected) 1f else 0.55f),
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable {
                            activeParam = if (selected) null else block.paramKind
                            if (!selected) {
                                queryInput = ""
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("custom_cmd_param_block_$idx"),
                ) {
                    Text(
                        text = "+ ${block.label(lang)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // Inline value picker panel for the selected parameterized block
        AnimatedVisibility(
            visible = activeParam != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            activeParam?.let { kind ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f))
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                        .padding(12.dp)
                        .testTag("custom_cmd_param_editor"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = when (kind) {
                                CommandParamKind.APP -> lang.t("Pick or type app name", "Valitse tai kirjoita sovellus")
                                CommandParamKind.VOLUME_PERCENT -> lang.t("Choose volume percentage", "Valitse äänenvoimakkuus")
                                CommandParamKind.TIMER_DURATION -> lang.t("Choose timer duration", "Valitse ajastimen kesto")
                                CommandParamKind.ALARM_TIME -> lang.t("Choose alarm time (HH:MM)", "Valitse herätysaika (HH:MM)")
                                CommandParamKind.SETTINGS_PAGE -> lang.t("Tap a settings page to add", "Napauta asetussivua lisätäksesi")
                                CommandParamKind.YOUTUBE_QUERY -> lang.t("YouTube search query", "YouTube-hakusana")
                                CommandParamKind.WEB_QUERY -> lang.t("Google search query", "Google-hakusana")
                                CommandParamKind.NOTE_TEXT -> lang.t("Note to remember", "Muistettava asia")
                                CommandParamKind.WAIT_SECONDS -> lang.t("Wait before next step (seconds)", "Odota ennen seuraavaa vaihetta (s)")
                                CommandParamKind.NONE -> ""
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        IconButton(
                            onClick = { activeParam = null },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = lang.t("Close", "Sulje"),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    when (kind) {
                        CommandParamKind.APP -> {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                CustomCommands.APP_PRESETS.forEach { preset ->
                                    val isChosen = appInput.equals(preset, ignoreCase = true)
                                    MiniChoiceChip(
                                        text = preset,
                                        selected = isChosen,
                                        onClick = { appInput = preset },
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = appInput,
                                    onValueChange = { appInput = it },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("param_app_input"),
                                    singleLine = true,
                                    placeholder = { Text(lang.t("Any app name…", "Mikä tahansa sovellus…")) },
                                    shape = RoundedCornerShape(10.dp),
                                )
                                AddParamButton(
                                    enabled = appInput.isNotBlank(),
                                    lang = lang,
                                    onClick = {
                                        appendBlock(CustomCommands.buildParamSnippet(kind, appInput, lang))
                                        activeParam = null
                                    },
                                )
                            }
                        }

                        CommandParamKind.VOLUME_PERCENT -> {
                            val pct = volumePercent.roundToInt()
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    listOf(0, 20, 35, 50, 75, 100).forEach { preset ->
                                        MiniChoiceChip(
                                            text = "$preset%",
                                            selected = pct == preset,
                                            onClick = { volumePercent = preset.toFloat() },
                                        )
                                    }
                                }
                                Text(
                                    text = "$pct%",
                                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Slider(
                                value = volumePercent,
                                onValueChange = { volumePercent = it.roundToInt().toFloat() },
                                valueRange = 0f..100f,
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                ),
                                modifier = Modifier.testTag("param_volume_slider"),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                AddParamButton(
                                    enabled = true,
                                    lang = lang,
                                    label = lang.t("Add ($pct%)", "Lisää ($pct%)"),
                                    onClick = {
                                        appendBlock(CustomCommands.buildParamSnippet(kind, pct.toString(), lang))
                                        activeParam = null
                                    },
                                )
                            }
                        }

                        CommandParamKind.TIMER_DURATION -> {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf("1", "3", "5", "10", "15", "30").forEach { mins ->
                                    MiniChoiceChip(
                                        text = "$mins ${lang.t("min", "min")}",
                                        selected = timerAmount == mins && timerUnit == "min",
                                        onClick = {
                                            timerAmount = mins
                                            timerUnit = "min"
                                        },
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OutlinedTextField(
                                    value = timerAmount,
                                    onValueChange = { timerAmount = it.filter { c -> c.isDigit() }.take(3) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("param_timer_input"),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    placeholder = { Text("5") },
                                    shape = RoundedCornerShape(10.dp),
                                )
                                listOf(
                                    "sec" to lang.t("sec", "s"),
                                    "min" to lang.t("min", "min"),
                                    "hr" to lang.t("hr", "h"),
                                ).forEach { (code, label) ->
                                    MiniChoiceChip(
                                        text = label,
                                        selected = timerUnit == code,
                                        onClick = { timerUnit = code },
                                    )
                                }
                                AddParamButton(
                                    enabled = (timerAmount.toIntOrNull() ?: 0) > 0,
                                    lang = lang,
                                    onClick = {
                                        appendBlock(CustomCommands.buildParamSnippet(kind, timerAmount, lang, timerUnit))
                                        activeParam = null
                                    },
                                )
                            }
                        }

                        CommandParamKind.ALARM_TIME -> {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf("06:30", "07:00", "07:30", "08:00", "09:00").forEach { preset ->
                                    MiniChoiceChip(
                                        text = preset,
                                        selected = alarmTime == preset,
                                        onClick = { alarmTime = preset },
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = alarmTime,
                                    onValueChange = { alarmTime = it.take(5) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("param_alarm_input"),
                                    singleLine = true,
                                    placeholder = { Text("07:00") },
                                    shape = RoundedCornerShape(10.dp),
                                )
                                AddParamButton(
                                    enabled = alarmTime.matches(Regex("^\\d{1,2}[:.]\\d{2}$")),
                                    lang = lang,
                                    onClick = {
                                        appendBlock(CustomCommands.buildParamSnippet(kind, alarmTime, lang))
                                        activeParam = null
                                    },
                                )
                            }
                        }

                        CommandParamKind.SETTINGS_PAGE -> {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                CustomCommands.SETTINGS_PAGES.forEach { (en, fi, key) ->
                                    MiniChoiceChip(
                                        text = "+ ${if (lang == Lang.FI) fi else en}",
                                        selected = false,
                                        onClick = {
                                            appendBlock(CustomCommands.buildParamSnippet(kind, key, lang))
                                            activeParam = null
                                        },
                                    )
                                }
                            }
                        }

                        CommandParamKind.YOUTUBE_QUERY,
                        CommandParamKind.WEB_QUERY,
                        CommandParamKind.NOTE_TEXT -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = queryInput,
                                    onValueChange = { queryInput = it },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("param_text_input"),
                                    singleLine = true,
                                    placeholder = {
                                        Text(
                                            when (kind) {
                                                CommandParamKind.YOUTUBE_QUERY -> lang.t("e.g. chill music", "esim. chill musiikki")
                                                CommandParamKind.WEB_QUERY -> lang.t("e.g. weather today", "esim. sää tänään")
                                                else -> lang.t("e.g. take vitamins", "esim. ota vitamiinit")
                                            }
                                        )
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                )
                                AddParamButton(
                                    enabled = queryInput.isNotBlank(),
                                    lang = lang,
                                    onClick = {
                                        appendBlock(CustomCommands.buildParamSnippet(kind, queryInput, lang))
                                        queryInput = ""
                                        activeParam = null
                                    },
                                )
                            }
                        }

                        CommandParamKind.WAIT_SECONDS -> {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf("1", "2", "3", "5", "10").forEach { sec ->
                                    MiniChoiceChip(
                                        text = "${sec}s",
                                        selected = waitSeconds == sec,
                                        onClick = { waitSeconds = sec },
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = waitSeconds,
                                    onValueChange = { waitSeconds = it.filter { c -> c.isDigit() }.take(2) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("param_wait_input"),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    placeholder = { Text("3") },
                                    shape = RoundedCornerShape(10.dp),
                                )
                                AddParamButton(
                                    enabled = (waitSeconds.toIntOrNull() ?: 0) in 1..60,
                                    lang = lang,
                                    onClick = {
                                        appendBlock(CustomCommands.buildParamSnippet(kind, waitSeconds, lang))
                                        activeParam = null
                                    },
                                )
                            }
                        }

                        CommandParamKind.NONE -> Unit
                    }
                }
            }
        }

        // 3. One-tap instant action chips
        Text(
            text = lang.t("ONE-TAP INSTANT ACTIONS", "YHDEN NAPAUTUKSEN KOMENNOT"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CustomCommands.INSTANT_BLOCKS.forEachIndexed { idx, block ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                        .clickable { appendBlock(block.snippet(lang)) }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("custom_cmd_block_$idx"),
                ) {
                    Text(
                        text = "+ ${block.label(lang)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        // 4. Editable combined sentence
        OutlinedTextField(
            value = sentenceInput,
            onValueChange = { sentenceInput = it },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("custom_cmd_sentence_input"),
            minLines = 2,
            maxLines = 4,
            label = { Text(lang.t("Combined command (edit freely)", "Yhdistetty komento (muokkaa vapaasti)")) },
            placeholder = {
                Text(
                    lang.t(
                        "e.g. set volume to 30 and open spotify and play music",
                        "esim. äänenvoimakkuus 30 ja avaa spotify ja jatka musiikkia",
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

        // Live validation feedback
        if (sentenceInput.isNotBlank()) {
            val isOfflineInstant = parsedPreview != null
            val badgeColor = if (isOfflineInstant) MaterialTheme.colorScheme.primary else ext.thinking
            val statusText = when (parsedPreview) {
                is Fast.Chain -> {
                    val stepPreview = parsedPreview.steps.joinToString(" → ") { step ->
                        com.example.orbi.core.PhoneTools.step(step.name, lang).trimEnd('…')
                    }
                    lang.t(
                        "Instant offline (${parsedPreview.steps.size} steps): $stepPreview",
                        "Pikakomento offline (${parsedPreview.steps.size} vaihetta): $stepPreview",
                    )
                }
                is Fast.Delayed -> lang.t(
                    "Instant delayed offline action ready (${parsedPreview.label})",
                    "Ajastettu offline-komento valmiina (${parsedPreview.label})",
                )
                is Fast.Tool -> {
                    val stepName = com.example.orbi.core.PhoneTools.step(parsedPreview.name, lang).trimEnd('…')
                    lang.t(
                        "Instant offline (1 step): $stepName",
                        "Pikakomento offline (1 vaihe): $stepName",
                    )
                }
                is Fast.CancelTimers, is Fast.NewChat -> lang.t(
                    "Instant offline · 1 command ready",
                    "Pikakomento offline · 1 komento valmiina",
                )
                null -> lang.t(
                    "Custom phrase · will run via active AI model (tip: separate offline actions with commas, \"and\", \"then\", or \"ja\")",
                    "Vapaa lause · ajetaan AI-mallilla (vinkki: erota pikakomennot pilkulla, \"ja\" tai \"sitten\")",
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(badgeColor.copy(alpha = 0.12f))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (isOfflineInstant) Icons.Filled.CheckCircle else Icons.Outlined.Info,
                    contentDescription = null,
                    tint = badgeColor,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor,
                )
            }
        }

        // Action buttons: Clear + Save / Update
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (triggerInput.isNotBlank() || sentenceInput.isNotBlank() || editingId != null) {
                OutlinedButton(
                    onClick = {
                        editingId = null
                        triggerInput = ""
                        sentenceInput = ""
                        activeParam = null
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier.testTag("custom_cmd_clear_button"),
                ) {
                    Text(lang.t("Clear", "Tyhjennä"))
                }
            }
            Button(
                onClick = {
                    if (onSaveCommand(triggerInput, sentenceInput, editingId)) {
                        editingId = null
                        triggerInput = ""
                        sentenceInput = ""
                        activeParam = null
                    }
                },
                enabled = triggerInput.trim().length >= 2 && sentenceInput.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("custom_cmd_save_button"),
            ) {
                Text(
                    if (editingId != null) {
                        lang.t("Update Command", "Päivitä komento")
                    } else {
                        lang.t("Save Custom Command", "Tallenna pikakomento")
                    }
                )
            }
        }

        // 5. Saved custom commands list
        if (commands.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            commands.forEach { cmd ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
                        .testTag("saved_custom_cmd_${cmd.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "\"${cmd.trigger}\"",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = cmd.sentence,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = { onRunCommand(cmd.trigger) },
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = lang.t("Run command", "Suorita komento"),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    IconButton(
                        onClick = {
                            editingId = cmd.id
                            triggerInput = cmd.trigger
                            sentenceInput = cmd.sentence
                            activeParam = null
                        },
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = lang.t("Edit command", "Muokkaa komentoa"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    IconButton(
                        onClick = {
                            if (editingId == cmd.id) {
                                editingId = null
                                triggerInput = ""
                                sentenceInput = ""
                            }
                            onRemoveCommand(cmd.id)
                        },
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = lang.t("Delete command", "Poista komento"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surface
            )
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun AddParamButton(
    enabled: Boolean,
    lang: Lang,
    label: String = lang.t("Add", "Lisää"),
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        modifier = Modifier.testTag("param_add_button"),
    ) {
        Icon(
            imageVector = Icons.Filled.Add,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        Text(text = label, style = MaterialTheme.typography.labelMedium)
    }
}
