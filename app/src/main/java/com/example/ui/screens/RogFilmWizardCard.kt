package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.audio.DolphinVoiceEngine
import com.example.studio.CastCharacter
import com.example.studio.RogFilmConfig
import com.example.studio.RogFilmLanguage
import com.example.studio.SoundtrackMood
import com.example.studio.VideoAspectPreset
import com.example.studio.VoiceEmotion
import com.example.studio.VoiceGender
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire500
import com.example.ui.theme.Sapphire900
import com.example.ui.theme.Slate50
import java.util.UUID

private val ROG_STEPS = listOf(
    "1. Tangura",
    "2. Amafoto",
    "3. Inkuru",
    "4. Abakinnyi",
    "5. Ururimi",
    "6. Amajwi",
    "7. Kora Film",
)

private val ROG_STYLES = listOf(
    "Hollywood Realistic",
    "African Cinema",
    "Sci-Fi Thriller",
    "Documentary",
    "Noir Classic",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RogFilmWizardCard(
    storyInput: String,
    onStoryChange: (String) -> Unit,
    selectedStyle: String,
    onStyleChange: (String) -> Unit,
    selectedAspect: VideoAspectPreset,
    onAspectChange: (VideoAspectPreset) -> Unit,
    selectedMood: SoundtrackMood,
    onMoodChange: (SoundtrackMood) -> Unit,
    selectedPhotoUris: List<Uri>,
    onPickPhotos: () -> Unit,
    onRemovePhoto: (Uri) -> Unit,
    rogConfig: RogFilmConfig,
    onRogConfigChange: (RogFilmConfig) -> Unit,
    pipelineState: StudioPipelineState,
    onGenerateFilm: () -> Unit,
) {
    val context = LocalContext.current
    val voiceEngine = remember(context) { DolphinVoiceEngine(context) }
    DisposableEffect(voiceEngine) {
        onDispose { voiceEngine.release() }
    }

    var activeStep by remember { mutableIntStateOf(0) }
    var newCharName by remember { mutableStateOf("") }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Sapphire400.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .testTag("rog_film_wizard_card"),
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        listOf(Sapphire900.copy(alpha = 0.55f), Obsidian850),
                    ),
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(Sapphire500, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = Slate50,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ROG AI FILM STUDIO",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Slate50,
                    )
                    Text(
                        text = "1. Tangura → 7. Kora Film → 8. Reba → 9. Tunganya → 10. Tangaza",
                        style = MaterialTheme.typography.labelSmall,
                        color = Cyan400,
                    )
                }
            }

            // Stepper Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ROG_STEPS.forEachIndexed { idx, label ->
                    val selected = activeStep == idx
                    FilterChip(
                        selected = selected,
                        onClick = { activeStep = idx },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Sapphire500,
                            selectedLabelColor = Slate50,
                            containerColor = Obsidian800,
                        ),
                        modifier = Modifier.testTag("rog_step_chip_$idx"),
                    )
                }
            }

            // Active Step Content
            when (activeStep) {
                // Step 1: Create New Film
                0 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = rogConfig.title,
                        onValueChange = { onRogConfigChange(rogConfig.copy(title = it.take(60))) },
                        label = { Text("Izina rya Film (Title)") },
                        placeholder = { Text("Akarorero: Inyenyeri z'i Burundi") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("rog_title_input"),
                    )
                    OutlinedTextField(
                        value = rogConfig.directorName,
                        onValueChange = { onRogConfigChange(rogConfig.copy(directorName = it.take(40))) },
                        label = { Text("Umuyobozi wa Film (Director)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("rog_director_input"),
                    )
                    Text("Style ya Cinema:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ROG_STYLES.forEach { style ->
                            FilterChip(
                                selected = selectedStyle == style,
                                onClick = { onStyleChange(style) },
                                label = { Text(style) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Sapphire500,
                                    selectedLabelColor = Slate50,
                                ),
                            )
                        }
                    }
                    Text("Format ya Video:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        VideoAspectPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = selectedAspect == preset,
                                onClick = { onAspectChange(preset) },
                                label = {
                                    Text(
                                        when (preset) {
                                            VideoAspectPreset.CINEMA_16_9 -> "16:9 YouTube"
                                            VideoAspectPreset.REELS_9_16 -> "9:16 TikTok/Reels"
                                            VideoAspectPreset.SQUARE_1_1 -> "1:1 Instagram"
                                        }
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Sapphire500,
                                    selectedLabelColor = Slate50,
                                ),
                            )
                        }
                    }
                    Text("Umuziki wa Cinema:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SoundtrackMood.entries.forEach { mood ->
                            FilterChip(
                                selected = selectedMood == mood,
                                onClick = { onMoodChange(mood) },
                                label = { Text(mood.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Sapphire500,
                                    selectedLabelColor = Slate50,
                                ),
                            )
                        }
                    }
                }

                // Step 2: Upload Photos
                1 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onPickPhotos,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("rog_upload_photos_button"),
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Hitamwo ifoto 1–6 kuri Gallery (${selectedPhotoUris.size}/6)")
                    }
                    if (selectedPhotoUris.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            selectedPhotoUris.forEach { uri ->
                                Box(modifier = Modifier.size(74.dp)) {
                                    AsyncImage(
                                        model = uri,
                                        contentDescription = "Reference photo",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(74.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(1.dp, Cyan400.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
                                    )
                                    IconButton(
                                        onClick = { onRemovePhoto(uri) },
                                        modifier = Modifier.align(Alignment.TopEnd),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove photo",
                                            tint = Rose400,
                                            modifier = Modifier
                                                .size(18.dp)
                                                .background(Obsidian950.copy(alpha = 0.8f), RoundedCornerShape(9.dp)),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Surface(shape = RoundedCornerShape(10.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Shield, contentDescription = null, tint = Emerald400, modifier = Modifier.size(18.dp))
                            Text(
                                text = "ROG irabika isura n'imyambaro vy'abantu bari mu mafoto watanze. Ntukoreshe amafoto y'abandi utabafitiye uruhusha.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Step 3: Write Your Story
                2 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = storyInput,
                        onValueChange = onStoryChange,
                        label = { Text("Andika inkuru yawe (Intango, Hagati, Iherezo)") },
                        placeholder = { Text("Akarorero: Umwigeme mwiza yitwa Keza ahura na mugenziwe Ganza i Bujumbura bagashinga umugambi w'ikoranabuhanga...") },
                        minLines = 4,
                        maxLines = 7,
                        modifier = Modifier.fillMaxWidth().testTag("rog_story_input"),
                    )
                    Text("Ingero z'inkuru (Kirundi):", style = MaterialTheme.typography.labelSmall, color = Cyan400)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "Urukundo i Bujumbura" to "Keza na Ganza bahurira ku kiyaga Tanganyika, bakaganira ku nzozi zabo z'ejo hazaza, hagashika ikibazo bagafashanya bagatsinda.",
                            "Umugani w'ubutwari" to "Umusore w'umuhizi yitwa Kiza yubaka ikoranabuhanga rituma umudugudu wiwe uronka umuyagankuba n'ishure.",
                        ).forEach { (chipLabel, sample) ->
                            FilterChip(
                                selected = false,
                                onClick = { onStoryChange(sample) },
                                label = { Text(chipLabel) },
                            )
                        }
                    }
                }

                // Step 4: Choose Characters
                3 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = newCharName,
                            onValueChange = { newCharName = it.take(30) },
                            label = { Text("Izina ry'umukinnyi") },
                            placeholder = { Text("Akarorero: Keza, Ganza...") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("rog_char_name_input"),
                        )
                        Button(
                            onClick = {
                                val cleaned = newCharName.trim()
                                if (cleaned.isNotEmpty() && rogConfig.characters.size < 6) {
                                    val isFirst = rogConfig.characters.isEmpty()
                                    val nextPhoto = selectedPhotoUris.getOrNull(rogConfig.characters.size)
                                    val added = CastCharacter(
                                        id = "char_${UUID.randomUUID().toString().take(8)}",
                                        name = cleaned,
                                        isLead = isFirst,
                                        photoUri = nextPhoto,
                                        voiceGender = if (rogConfig.characters.size % 2 == 0) VoiceGender.FEMALE else VoiceGender.MALE,
                                    )
                                    onRogConfigChange(rogConfig.copy(characters = rogConfig.characters + added))
                                    newCharName = ""
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Sapphire500, contentColor = Slate50),
                            modifier = Modifier.height(48.dp).testTag("rog_add_char_button"),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Add")
                        }
                    }

                    if (rogConfig.characters.isEmpty()) {
                        Text(
                            text = "Ongeramwo abakinnyi kugira ROG ihe buri muntu ijwi ryiwe n'uruhara (Lead / Supporting).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        rogConfig.characters.forEach { c ->
                            Surface(shape = RoundedCornerShape(12.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = if (c.isLead) Icons.Rounded.Star else Icons.Rounded.Person,
                                        contentDescription = null,
                                        tint = if (c.isLead) Amber400 else Cyan400,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = c.name,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = Slate50,
                                        )
                                        Text(
                                            text = if (c.isLead) "Uruhara nyamukuru (Lead)" else "Umukinnyi wunganira (Supporting)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (c.isLead) Amber400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val updated = rogConfig.characters.map {
                                                it.copy(isLead = it.id == c.id)
                                            }
                                            onRogConfigChange(rogConfig.copy(characters = updated))
                                        },
                                        modifier = Modifier.height(48.dp),
                                    ) {
                                        Text(if (c.isLead) "Lead" else "Gira Lead")
                                    }
                                    IconButton(
                                        onClick = {
                                            onRogConfigChange(rogConfig.copy(characters = rogConfig.characters.filterNot { it.id == c.id }))
                                        },
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = Rose400)
                                    }
                                }
                            }
                        }
                    }
                }

                // Step 5: Choose Language
                4 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Hitamwo ururimi rwa Film (Ikirundi ciri imbere!):",
                        style = MaterialTheme.typography.labelLarge,
                        color = Slate50,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        RogFilmLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = rogConfig.language == lang,
                                onClick = { onRogConfigChange(rogConfig.copy(language = lang)) },
                                label = { Text(lang.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Sapphire500,
                                    selectedLabelColor = Slate50,
                                ),
                                modifier = Modifier.testTag("rog_lang_chip_${lang.wireValue.lowercase()}"),
                            )
                        }
                    }
                }

                // Step 6: Choose AI Voices per Character
                5 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, tint = Cyan400)
                        Text(
                            text = "Ijwi ritandukanye kuri buri mukinnyi:",
                            style = MaterialTheme.typography.labelLarge,
                            color = Slate50,
                        )
                    }
                    if (rogConfig.characters.isEmpty()) {
                        Text(
                            text = "Banza wongere abakinnyi muri '4. Abakinnyi' kugira uhe buri wese ijwi n'inyiyumvo ziwe.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Amber400,
                        )
                    } else {
                        rogConfig.characters.forEach { c ->
                            Surface(shape = RoundedCornerShape(12.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text("${c.name} (${c.voiceGender.label} · ${c.emotion.label})", style = MaterialTheme.typography.labelLarge, color = Cyan400)
                                        IconButton(
                                            onClick = {
                                                val sample = "Amahoro, nitwa ${c.name}. Iyi ni film yakozwe na ROG AI Film Studio mu ${rogConfig.language.wireValue}."
                                                voiceEngine.speak(
                                                    rawText = sample,
                                                    utteranceId = "preview_${c.id}",
                                                    preferredLanguage = when (rogConfig.language) {
                                                        RogFilmLanguage.FRENCH -> "fr"
                                                        RogFilmLanguage.ENGLISH -> "en"
                                                        RogFilmLanguage.SWAHILI -> "sw"
                                                        else -> "rn"
                                                    },
                                                    speechRate = c.effectiveRate(1.0f),
                                                    pitch = c.effectivePitch(),
                                                )
                                            },
                                            modifier = Modifier.testTag("preview_voice_${c.id}"),
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "Umviriza ijwi", tint = Emerald400)
                                        }
                                    }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        VoiceGender.entries.forEach { g ->
                                            FilterChip(
                                                selected = c.voiceGender == g,
                                                onClick = {
                                                    val next = rogConfig.characters.map { if (it.id == c.id) it.copy(voiceGender = g) else it }
                                                    onRogConfigChange(rogConfig.copy(characters = next))
                                                },
                                                label = { Text(g.label) },
                                            )
                                        }
                                    }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        VoiceEmotion.entries.forEach { em ->
                                            FilterChip(
                                                selected = c.emotion == em,
                                                onClick = {
                                                    val next = rogConfig.characters.map { if (it.id == c.id) it.copy(emotion = em) else it }
                                                    onRogConfigChange(rogConfig.copy(characters = next))
                                                },
                                                label = { Text(em.label) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Step 7: Generate Film
                else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Shiramwo ikirango ROG", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = rogConfig.showRogWatermark,
                            onCheckedChange = { onRogConfigChange(rogConfig.copy(showRogWatermark = it)) },
                            modifier = Modifier.testTag("rog_watermark_switch"),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Shiramwo Subtitles z'ibiganiro", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = rogConfig.showSubtitles,
                            onCheckedChange = { onRogConfigChange(rogConfig.copy(showSubtitles = it)) },
                            modifier = Modifier.testTag("rog_subtitles_switch"),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable { onRogConfigChange(rogConfig.copy(consentConfirmed = !rogConfig.consentConfirmed)) },
                    ) {
                        Checkbox(
                            checked = rogConfig.consentConfirmed,
                            onCheckedChange = { onRogConfigChange(rogConfig.copy(consentConfirmed = it)) },
                        )
                        Text(
                            text = "Ndemeza ko mfise uruhusha ku mafoto n'inkuru ntanga, kandi ntazokwigana ijwi ry'uwundi muntu.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Progress Bar when generating
            if (pipelineState.active) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = { pipelineState.progress.coerceIn(0f, 1f) },
                        color = Cyan400,
                        trackColor = Obsidian800,
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                    )
                    Text(
                        text = pipelineState.stageLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = Cyan400,
                    )
                }
            }

            // Footer Navigation + Primary Generate Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (activeStep > 0) {
                    OutlinedButton(
                        onClick = { activeStep -= 1 },
                        modifier = Modifier.height(48.dp).weight(1f),
                    ) {
                        Text("Subira")
                    }
                }
                if (activeStep < ROG_STEPS.lastIndex) {
                    Button(
                        onClick = { activeStep += 1 },
                        colors = ButtonDefaults.buttonColors(containerColor = Sapphire500, contentColor = Slate50),
                        modifier = Modifier.height(48.dp).weight(1f).testTag("rog_next_step_button"),
                    ) {
                        Text("Ibikurikira")
                    }
                } else {
                    Button(
                        onClick = onGenerateFilm,
                        enabled = !pipelineState.active && rogConfig.consentConfirmed && (storyInput.isNotBlank() || selectedPhotoUris.isNotEmpty()),
                        colors = ButtonDefaults.buttonColors(containerColor = Sapphire500, contentColor = Slate50),
                        modifier = Modifier.height(48.dp).weight(1.4f).testTag("rog_generate_film_button"),
                    ) {
                        if (pipelineState.active) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Slate50)
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Kora Film MP4")
                        }
                    }
                }
            }
        }
    }
}
