package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.audio.DolphinVoiceEngine
import com.example.audio.InstalledVoiceInfo
import com.example.data.AppSettings
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire900
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceSettingsCard(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
) {
    val context = LocalContext.current
    var engineReadyTick by remember { mutableIntStateOf(0) }
    var isPreviewSpeaking by remember { mutableStateOf(false) }

    var voiceEngine by remember(context) { mutableStateOf<DolphinVoiceEngine?>(null) }

    LaunchedEffect(context) {
        // Defer TTS binder setup so scrolling past VoiceSettingsCard never stalls a frame
        delay(220L)
        if (voiceEngine == null) {
            voiceEngine = DolphinVoiceEngine(
                context = context,
                onUtteranceFinished = { isPreviewSpeaking = false },
                onReady = { engineReadyTick += 1 },
            )
        }
    }

    DisposableEffect(context) {
        onDispose {
            voiceEngine?.release()
            voiceEngine = null
        }
    }

    var allLanguages by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var filteredVoices by remember { mutableStateOf<List<InstalledVoiceInfo>>(emptyList()) }
    var allInstalledVoices by remember { mutableStateOf<List<InstalledVoiceInfo>>(emptyList()) }

    var showLanguageDialog by remember { mutableStateOf(false) }
    var showVoiceDialog by remember { mutableStateOf(false) }
    var showAllDeviceVoices by remember { mutableStateOf(false) }

    LaunchedEffect(voiceEngine, engineReadyTick, settings.voiceLanguageCode, showAllDeviceVoices) {
        val engine = voiceEngine ?: return@LaunchedEffect
        val (langs, allV, filtV) = withContext(Dispatchers.Default) {
            val l = engine.getAllSelectableLanguages()
            val allList = engine.listInstalledVoices(null)
            val filt = if (showAllDeviceVoices) allList else engine.listInstalledVoices(settings.voiceLanguageCode)
            Triple(l, allList, filt)
        }
        allLanguages = langs
        allInstalledVoices = allV
        filteredVoices = filtV
    }

    val selectedLangLabel = allLanguages
        .firstOrNull { it.first.equals(settings.voiceLanguageCode, ignoreCase = true) }
        ?.second
        ?: settings.voiceLanguageCode

    val selectedVoiceLabel = remember(settings.voiceName, allInstalledVoices) {
        if (settings.voiceName.isBlank()) {
            "Auto (ryiza kuruta)"
        } else {
            allInstalledVoices.firstOrNull { it.name == settings.voiceName }?.displayLabel
                ?: settings.voiceName.substringAfterLast("-").ifBlank { settings.voiceName }
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Cyan400.copy(alpha = 0.25f), RoundedCornerShape(18.dp)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = null,
                    tint = Cyan400,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Settings Zose z'Amajwi",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Hindura ururimi rwose kw'isi, ijwi, ubwoko (umukobwa/umuhungu), umuvuduko n'uburebure.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 0. Silent command execution toggle (OFF by default per owner preference)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Obsidian800,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Vuga inyishu (Read replies aloud)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (settings.speakCommandReplies) {
                                "Iracanye — irasoma ivyo ikoze n'ijwi."
                            } else {
                                "Irazimijwe (Silent) — irakora ivyo utegetse itavuze."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (settings.speakCommandReplies) Cyan400 else Emerald400,
                        )
                    }
                    Switch(
                        checked = settings.speakCommandReplies,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(speakCommandReplies = enabled) }
                        },
                        modifier = Modifier.testTag("speak_command_replies_switch"),
                    )
                }
            }

            // 1. World Voice Language Selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Ururimi rw'Ijwi (Kw'isi yose)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Obsidian800,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .border(1.dp, Sapphire400.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .clickable { showLanguageDialog = true }
                        .testTag("voice_language_picker"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.Language, contentDescription = null, tint = Cyan400, modifier = Modifier.size(20.dp))
                        Text(
                            text = selectedLangLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "Hindura",
                            style = MaterialTheme.typography.labelMedium,
                            color = Sapphire400,
                        )
                    }
                }
            }

            // 2. Voice Gender Preference
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Ubwoko bw'Ijwi",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        "female" to "Umukobwa",
                        "male" to "Umuhungu",
                        "auto" to "Auto",
                    ).forEach { (key, label) ->
                        val selected = settings.voiceGenderPref.equals(key, ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = {
                                onUpdateSettings { it.copy(voiceGenderPref = key, voiceName = "") }
                            },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Sapphire900,
                                selectedLabelColor = Cyan400,
                            ),
                            modifier = Modifier.testTag("voice_gender_$key"),
                        )
                    }
                }
            }

            // 3. Specific Installed Device Voice Picker
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Ijwi ryo kuri telefone (${allInstalledVoices.size} aboneka)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Obsidian800,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .border(1.dp, Sapphire400.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                        .clickable { showVoiceDialog = true }
                        .testTag("voice_model_picker"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, tint = Emerald400, modifier = Modifier.size(20.dp))
                        Text(
                            text = selectedVoiceLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "Hitamwo",
                            style = MaterialTheme.typography.labelMedium,
                            color = Sapphire400,
                        )
                    }
                }
            }

            // 4. Speech Rate (Umuvuduko) + Quick Presets
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Umuvuduko w'ijwi", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        String.format(Locale.US, "%.2fx", settings.ttsSpeechRate),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = Cyan400,
                    )
                }
                Slider(
                    value = settings.ttsSpeechRate,
                    onValueChange = { v -> onUpdateSettings { it.copy(ttsSpeechRate = v) } },
                    valueRange = 0.40f..2.00f,
                    colors = SliderDefaults.colors(
                        thumbColor = Cyan400,
                        activeTrackColor = Cyan400,
                    ),
                    modifier = Modifier.testTag("tts_speed_slider"),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(
                        0.65f to "Buhoro cane",
                        0.85f to "Yitonze",
                        1.00f to "Bisanzwe",
                        1.25f to "Yihuta",
                    ).forEach { (rate, label) ->
                        val active = kotlin.math.abs(settings.ttsSpeechRate - rate) < 0.04f
                        FilterChip(
                            selected = active,
                            onClick = { onUpdateSettings { it.copy(ttsSpeechRate = rate) } },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("tts_preset_${(rate * 100).toInt()}"),
                        )
                    }
                }
            }

            // 5. Pitch (Uburebure / Ubujepfo bw'ijwi)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Uburebure bw'ijwi (Pitch)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        String.format(Locale.US, "%.2fx", settings.ttsPitch),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = Cyan400,
                    )
                }
                Slider(
                    value = settings.ttsPitch,
                    onValueChange = { v -> onUpdateSettings { it.copy(ttsPitch = v) } },
                    valueRange = 0.60f..1.50f,
                    colors = SliderDefaults.colors(
                        thumbColor = Sapphire400,
                        activeTrackColor = Sapphire400,
                    ),
                    modifier = Modifier.testTag("tts_pitch_slider"),
                )
            }

            // 6. Preview, Stop & Download More Language Packs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        val previewLang = if (settings.voiceLanguageCode.equals("auto", ignoreCase = true)) {
                            settings.appLanguage
                        } else {
                            settings.voiceLanguageCode
                        }
                        val sample = DolphinVoiceEngine.sampleSentenceFor(previewLang)
                        val engine = voiceEngine ?: DolphinVoiceEngine(
                            context = context,
                            onUtteranceFinished = { isPreviewSpeaking = false },
                            onReady = { engineReadyTick += 1 },
                        ).also { voiceEngine = it }
                        isPreviewSpeaking = true
                        val started = engine.speakWithSettings(
                            rawText = sample,
                            utteranceId = "settings_voice_preview_${System.currentTimeMillis()}",
                            settings = settings,
                            fallbackLanguage = previewLang,
                        )
                        if (!started) isPreviewSpeaking = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("tts_preview_button"),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp), tint = Cyan400)
                    Spacer(Modifier.width(6.dp))
                    Text("Umva ijwi", color = Cyan400)
                }
                if (isPreviewSpeaking) {
                    OutlinedButton(
                        onClick = {
                            voiceEngine?.stop()
                            isPreviewSpeaking = false
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("tts_stop_button"),
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = "Hagarika", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Hagarika")
                    }
                }
            }

            OutlinedButton(
                onClick = { DolphinVoiceEngine.openSystemTtsSettings(context) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("open_system_tts_settings"),
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Shiramwo izindi ndimi (Android TTS)")
            }
        }
    }

    if (showLanguageDialog) {
        VoiceLanguagePickerDialog(
            languages = allLanguages,
            selectedCode = settings.voiceLanguageCode,
            onSelect = { code ->
                onUpdateSettings { it.copy(voiceLanguageCode = code, voiceName = "") }
                showLanguageDialog = false
            },
            onDismiss = { showLanguageDialog = false },
        )
    }

    if (showVoiceDialog) {
        InstalledVoicePickerDialog(
            voices = filteredVoices,
            selectedVoiceName = settings.voiceName,
            showingAll = showAllDeviceVoices,
            onToggleShowAll = { showAllDeviceVoices = !showAllDeviceVoices },
            onSelect = { name ->
                onUpdateSettings { it.copy(voiceName = name) }
                showVoiceDialog = false
            },
            onDismiss = { showVoiceDialog = false },
        )
    }
}

@Composable
private fun VoiceLanguagePickerDialog(
    languages: List<Pair<String, String>>,
    selectedCode: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val visible = remember(languages, query) {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) languages
        else languages.filter { (code, label) ->
            label.lowercase(Locale.ROOT).contains(q) || code.lowercase(Locale.ROOT).contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Obsidian900,
        title = { Text("Hitamwo ururimi rw'ijwi", color = MaterialTheme.colorScheme.onSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Rondera ururimi (ex: English, Swahili, Arabic...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("voice_lang_search_input"),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(visible, key = { it.first }) { (code, label) ->
                        val isSelected = code.equals(selectedCode, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .background(
                                    color = if (isSelected) Sapphire900 else Obsidian850,
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .clickable { onSelect(code) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.bodyMedium, color = if (isSelected) Cyan400 else MaterialTheme.colorScheme.onSurface)
                                Text(code, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (isSelected) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = Cyan400)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Funga") }
        },
    )
}

@Composable
private fun InstalledVoicePickerDialog(
    voices: List<InstalledVoiceInfo>,
    selectedVoiceName: String,
    showingAll: Boolean,
    onToggleShowAll: () -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val visible = remember(voices, query) {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) voices
        else voices.filter { v ->
            v.displayLabel.lowercase(Locale.ROOT).contains(q) ||
                v.languageLabel.lowercase(Locale.ROOT).contains(q) ||
                v.localeTag.lowercase(Locale.ROOT).contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Obsidian900,
        title = { Text("Hitamwo ijwi riri kuri telefone", color = MaterialTheme.colorScheme.onSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Rondera ijwi canke ururimi...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("voice_model_search_input"),
                )
                FilterChip(
                    selected = showingAll,
                    onClick = onToggleShowAll,
                    label = { Text(if (showingAll) "Erekana iz'ururimi gusa" else "Erekana amajwi yose kuri telefone") },
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    item {
                        val isAuto = selectedVoiceName.isBlank()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .background(
                                    color = if (isAuto) Sapphire900 else Obsidian850,
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .clickable { onSelect("") }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Auto (hitamwo ijwi ryiza kuruta)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isAuto) Cyan400 else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (isAuto) Icon(Icons.Rounded.Check, contentDescription = null, tint = Cyan400)
                        }
                    }
                    if (visible.isEmpty()) {
                        item {
                            Text(
                                "Nta majwi y'uru rurimi aboneka kuri telefone. Fyonda 'Erekana amajwi yose' canke 'Android TTS' kugira ushiremwo ururimi.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                    } else {
                        items(visible, key = { it.name }) { voice ->
                            val isSelected = voice.name == selectedVoiceName
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .background(
                                        color = if (isSelected) Sapphire900 else Obsidian850,
                                        shape = RoundedCornerShape(10.dp),
                                    )
                                    .clickable { onSelect(voice.name) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        voice.displayLabel,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (isSelected) Cyan400 else MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        "${voice.languageLabel} (${voice.localeTag})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (isSelected) Icon(Icons.Rounded.Check, contentDescription = null, tint = Cyan400)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Funga") }
        },
    )
}
