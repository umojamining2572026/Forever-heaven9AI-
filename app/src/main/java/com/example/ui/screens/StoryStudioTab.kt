package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.StoryProject
import com.example.data.StoryProjectStatus
import com.example.data.UiState
import com.example.studio.RogFilmConfig
import com.example.studio.SoundtrackMood
import com.example.studio.StoryShareHelper
import com.example.studio.VideoAspectPreset
import com.example.ui.theme.Amber400
import com.example.ui.theme.Amber900
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Emerald500
import com.example.ui.theme.Emerald900
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Rose900
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire500
import com.example.ui.theme.Sapphire900
import java.io.File

private val FILM_STYLES = listOf(
    "Hollywood Realistic",
    "African Cinema",
    "Sci-Fi Thriller",
    "Documentary",
    "Noir Classic",
)

data class StudioPipelineState(
    val active: Boolean = false,
    val stageLabel: String = "",
    val progress: Float = 0f,
    val errorMessage: String? = null,
)

@Composable
fun StoryStudioTab(
    projectsState: UiState<List<StoryProject>>,
    pipelineState: StudioPipelineState,
    onCreateFilm: (String, String, List<Uri>, VideoAspectPreset, SoundtrackMood, RogFilmConfig) -> Unit,
    onAttachPhotosAndRender: (StoryProject, List<Uri>) -> Unit,
    onRenderProjectMp4: (StoryProject) -> Unit,
    onEditAndRerenderProject: (StoryProject) -> Unit = {},
    onUpdateStats: (String, Int, Int, String) -> Unit,
    onDeleteProject: (String) -> Unit,
    onClearError: () -> Unit,
) {
    val context = LocalContext.current
    var storyInput by remember { mutableStateOf("") }
    var selectedStyle by remember { mutableStateOf(FILM_STYLES.first()) }
    var selectedAspect by remember { mutableStateOf(VideoAspectPreset.CINEMA_16_9) }
    var selectedMood by remember { mutableStateOf(SoundtrackMood.EPIC_DRAMA) }
    var selectedPhotoUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var rogConfig by remember { mutableStateOf(RogFilmConfig()) }
    var pendingAttachProject by remember { mutableStateOf<StoryProject?>(null) }
    var editingStatsProject by remember { mutableStateOf<StoryProject?>(null) }
    var editingFilmProject by remember { mutableStateOf<StoryProject?>(null) }
    var publishingProject by remember { mutableStateOf<StoryProject?>(null) }

    val createPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(6),
    ) { uris ->
        if (uris.isNotEmpty()) {
            selectedPhotoUris = (selectedPhotoUris + uris).distinct().take(6)
        }
    }

    val attachPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(6),
    ) { uris ->
        val target = pendingAttachProject
        pendingAttachProject = null
        if (target != null && uris.isNotEmpty()) {
            onAttachPhotosAndRender(target, uris)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian950)
            .imePadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // ROG AI Film Studio Guided 10-Step Creator
        item {
            RogFilmWizardCard(
                storyInput = storyInput,
                onStoryChange = { storyInput = it },
                selectedStyle = selectedStyle,
                onStyleChange = { selectedStyle = it },
                selectedAspect = selectedAspect,
                onAspectChange = { selectedAspect = it },
                selectedMood = selectedMood,
                onMoodChange = { selectedMood = it },
                selectedPhotoUris = selectedPhotoUris,
                onPickPhotos = {
                    createPhotoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onRemovePhoto = { uri -> selectedPhotoUris = selectedPhotoUris.filterNot { it == uri } },
                rogConfig = rogConfig,
                onRogConfigChange = { rogConfig = it },
                pipelineState = pipelineState,
                onGenerateFilm = {
                    onCreateFilm(storyInput, selectedStyle, selectedPhotoUris, selectedAspect, selectedMood, rogConfig)
                },
            )
        }

        // Film Studio Creator Hero Card (Classic Quick Creator)
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(Sapphire900.copy(alpha = 0.9f), Obsidian850),
                        ),
                        shape = RoundedCornerShape(20.dp),
                    )
                    .border(1.dp, Cyan400.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                    .padding(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .background(Cyan400.copy(alpha = 0.16f), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Movie,
                                contentDescription = null,
                                tint = Cyan400,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.studio_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.studio_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    OutlinedTextField(
                        value = storyInput,
                        onValueChange = { storyInput = it },
                        placeholder = {
                            Text("Andika inkuru yawe... (akarorero: Umwana muto wo mu Burundi yubaka imashini y'umuyaga igatuma umudugudu wiwe uronka amatara)")
                        },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Cyan400,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            focusedContainerColor = Obsidian950.copy(alpha = 0.92f),
                            unfocusedContainerColor = Obsidian950.copy(alpha = 0.72f),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("story_prompt_input"),
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FILM_STYLES.forEach { style ->
                            val selected = selectedStyle == style
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) Sapphire500 else Obsidian800,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .border(
                                        1.dp,
                                        if (selected) Cyan400 else MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(999.dp),
                                    )
                                    .clickable { selectedStyle = style }
                                    .testTag("style_chip_${style.lowercase().replace(' ', '_')}"),
                            ) {
                                Text(
                                    text = style,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) Obsidian950 else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }

                    // Format selector (Cinema 16:9 / Reels 9:16 / Square 1:1)
                    Text(
                        text = "Ingano ya Video (Format)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        VideoAspectPreset.entries.forEach { preset ->
                            val selected = selectedAspect == preset
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) Sapphire900 else Obsidian800,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .border(
                                        1.dp,
                                        if (selected) Cyan400 else MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable { selectedAspect = preset }
                                    .testTag("aspect_chip_${preset.wireValue.replace(':', '_')}"),
                            ) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) Cyan400 else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }

                    // Built-in Cinema Soundtrack selector
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = Emerald400,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Umuziki wa Cinema (Soundtrack)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SoundtrackMood.entries.forEach { mood ->
                            val selected = selectedMood == mood
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) Emerald900 else Obsidian800,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .border(
                                        1.dp,
                                        if (selected) Emerald400 else MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable { selectedMood = mood }
                                    .testTag("soundtrack_chip_${mood.wireValue}"),
                            ) {
                                Text(
                                    text = mood.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) Emerald400 else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }

                    // Zero-permission Android Photo Picker button
                    OutlinedButton(
                        onClick = {
                            createPhotoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = !pipelineState.active,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("pick_gallery_photos_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            tint = Cyan400,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (selectedPhotoUris.isEmpty()) {
                                "Hitamwo amafoto kuri Gallery (ku buntu)"
                            } else {
                                "Amafoto yatowe: ${selectedPhotoUris.size}/6 · Ongerako"
                            },
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    if (selectedPhotoUris.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(selectedPhotoUris, key = { it.toString() }) { uri ->
                                Box(
                                    modifier = Modifier
                                        .width(108.dp)
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(1.dp, Cyan400.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
                                ) {
                                    AsyncImage(
                                        model = uri,
                                        contentDescription = "Selected gallery photo",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .minimumInteractiveComponentSize()
                                            .size(48.dp)
                                            .clickable {
                                                selectedPhotoUris = selectedPhotoUris.filterNot { it == uri }
                                            },
                                        contentAlignment = Alignment.TopEnd,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .padding(4.dp)
                                                .size(22.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(Obsidian950.copy(alpha = 0.8f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Remove photo",
                                                tint = Rose400,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            val prompt = storyInput.trim()
                            if (prompt.isNotEmpty() || selectedPhotoUris.isNotEmpty()) {
                                val chosen = selectedPhotoUris
                                onCreateFilm(prompt, selectedStyle, chosen, selectedAspect, selectedMood, rogConfig)
                                storyInput = ""
                                selectedPhotoUris = emptyList()
                            }
                        },
                        enabled = !pipelineState.active && (storyInput.isNotBlank() || selectedPhotoUris.isNotEmpty()),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Emerald500,
                            contentColor = Obsidian950,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("generate_film_button"),
                    ) {
                        if (pipelineState.active) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = Obsidian950,
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(pipelineState.stageLabel.ifBlank { "Iriko irakora filme..." })
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (selectedPhotoUris.isNotEmpty()) {
                                    "Kora Filme MP4 (${selectedPhotoUris.size} amafoto)"
                                } else {
                                    stringResource(R.string.create_mp4_film)
                                }
                            )
                        }
                    }

                    if (pipelineState.active) {
                        LinearProgressIndicator(
                            progress = { pipelineState.progress.coerceIn(0f, 1f) },
                            color = Cyan400,
                            trackColor = Obsidian800,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp)),
                        )
                    }

                    Text(
                        text = "Filme yose irakorwa muri HD 24fps hamwe n'izina ry'itanguriro, amabara ya cinema, amatara ya bokeh, camera igenda neza, umuziki wa filme, amajambo hasi n'ishikirizwa rya 'THE END'!",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Transparent Error Notice (if script/image/render fails)
        if (!pipelineState.errorMessage.isNullOrBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Rose900.copy(alpha = 0.7f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Rose400.copy(alpha = 0.4f), RoundedCornerShape(14.dp)),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = Rose400,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Hari ikitaragenze neza",
                                style = MaterialTheme.typography.titleSmall,
                                color = Rose400,
                            )
                            Text(
                                text = pipelineState.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        TextButton(onClick = onClearError) {
                            Text("OK")
                        }
                    }
                }
            }
        }

        // Film Library
        item {
            Text(
                text = "Amafirme yawe (MP4 Library)",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        when (projectsState) {
            is UiState.Loading -> item {
                Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Cyan400)
                }
            }

            is UiState.Error -> item {
                Text(
                    text = projectsState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = Rose400,
                )
            }

            is UiState.Success -> {
                val projects = projectsState.data
                if (projects.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Obsidian850.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .padding(24.dp)
                                    .widthIn(max = 380.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Movie,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(30.dp),
                                )
                                Text(
                                    text = "Nta filme irakorwa",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Andika inkuru hejuru, AI igukore ibice vyayo vyose n'amafoto n'amajambo ya cinema, hama ibice bihinduke video ya MP4.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    items(projects, key = { it.id }) { project ->
                        StoryProjectCard(
                            project = project,
                            busy = pipelineState.active,
                            onPlay = { StoryShareHelper.playMovie(context, project) },
                            onShare = { publishingProject = project },
                            onAttachGallery = {
                                pendingAttachProject = project
                                attachPhotoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onRenderMp4 = { onRenderProjectMp4(project) },
                            onEditStats = { editingStatsProject = project },
                            onEditFilm = { editingFilmProject = project },
                            onDelete = { onDeleteProject(project.id) },
                        )
                    }
                }
            }
        }
    }

    editingStatsProject?.let { project ->
        EditSocialStatsDialog(
            project = project,
            onDismiss = { editingStatsProject = null },
            onSave = { likes, views, notes ->
                onUpdateStats(project.id, likes, views, notes)
                editingStatsProject = null
            },
        )
    }

    editingFilmProject?.let { project ->
        RogEditFilmDialog(
            project = project,
            onDismiss = { editingFilmProject = null },
            onSaveAndRerender = { updated ->
                editingFilmProject = null
                onEditAndRerenderProject(updated)
            },
        )
    }

    publishingProject?.let { project ->
        RogPublishConfirmDialog(
            project = project,
            onDismiss = { publishingProject = null },
            onPreview = { StoryShareHelper.playMovie(context, project) },
            onConfirmPublish = { platform ->
                publishingProject = null
                StoryShareHelper.shareMovieToPlatform(context, project, platform)
            },
        )
    }
}

@Composable
private fun StoryProjectCard(
    project: StoryProject,
    busy: Boolean,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onAttachGallery: () -> Unit,
    onRenderMp4: () -> Unit,
    onEditStats: () -> Unit,
    onEditFilm: () -> Unit = {},
    onDelete: () -> Unit,
) {
    val status = StoryProjectStatus.fromWire(project.status)
    val hasMp4 = project.videoPath.isNotBlank() && File(project.videoPath).exists()
    val hasFrames = project.scenes.any { it.imagePath.isNotBlank() && File(it.imagePath).exists() }

    val (badgeBg, badgeFg) = when (status) {
        StoryProjectStatus.READY -> Emerald900 to Emerald400
        StoryProjectStatus.FAILED -> Rose900 to Rose400
        else -> Amber900 to Amber400
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(shape = RoundedCornerShape(8.dp), color = badgeBg) {
                    Text(
                        text = if (hasMp4) "MP4 Ready" else status.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                Text(
                    text = project.style,
                    style = MaterialTheme.typography.labelSmall,
                    color = Cyan400,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete film",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text(
                text = project.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            // Scene frames strip
            if (hasFrames) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(project.scenes.filter { it.imagePath.isNotBlank() && File(it.imagePath).exists() }) { scene ->
                        Box(
                            modifier = Modifier
                                .width(156.dp)
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                        ) {
                            AsyncImage(
                                model = File(scene.imagePath),
                                contentDescription = scene.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .background(Obsidian950.copy(alpha = 0.72f))
                                    .padding(horizontal = 6.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    text = "S${scene.sceneNumber} · ${scene.title}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Storyboard script preview
            if (project.caption.isNotBlank() || project.hashtags.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Obsidian900,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (project.caption.isNotBlank()) {
                            Text(
                                text = project.caption,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (project.hashtags.isNotBlank()) {
                            Text(
                                text = project.hashtags,
                                style = MaterialTheme.typography.labelSmall,
                                color = Sapphire400,
                            )
                        }
                    }
                }
            }

            // Social metrics row (user-recorded real stats)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Obsidian800)
                    .clickable { onEditStats() }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = "Likes",
                        tint = Rose400,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "${project.likesCount} likes",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Visibility,
                        contentDescription = "Views",
                        tint = Cyan400,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "${project.viewsCount} views",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Update likes",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }

            if (project.socialNotes.isNotBlank()) {
                Text(
                    text = project.socialNotes,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Action buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasMp4) {
                    Button(
                        onClick = onPlay,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Sapphire500),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("play_mp4_${project.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Play MP4")
                    }
                    Button(
                        onClick = onShare,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Emerald500,
                            contentColor = Obsidian950,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("share_mp4_${project.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Share")
                    }
                    if (hasFrames) {
                        IconButton(
                            onClick = onEditFilm,
                            enabled = !busy,
                            modifier = Modifier.testTag("edit_film_${project.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "9. Tunganya Film",
                                tint = Sapphire400,
                            )
                        }
                        IconButton(
                            onClick = onRenderMp4,
                            enabled = !busy,
                            modifier = Modifier.testTag("rerender_mp4_${project.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Re-render Cinema HD",
                                tint = Cyan400,
                            )
                        }
                    }
                } else if (hasFrames) {
                    OutlinedButton(
                        onClick = onRenderMp4,
                        enabled = !busy,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("render_mp4_${project.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Movie,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Kora Video MP4")
                    }
                } else {
                    Button(
                        onClick = onAttachGallery,
                        enabled = !busy,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Emerald500,
                            contentColor = Obsidian950,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("attach_gallery_${project.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Hitamwo amafoto & Kora MP4")
                    }
                }
            }
        }
    }
}

@Composable
private fun EditSocialStatsDialog(
    project: StoryProject,
    onDismiss: () -> Unit,
    onSave: (Int, Int, String) -> Unit,
) {
    var likesInput by remember { mutableStateOf(project.likesCount.toString()) }
    var viewsInput by remember { mutableStateOf(project.viewsCount.toString()) }
    var notesInput by remember { mutableStateOf(project.socialNotes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Obsidian900,
        title = { Text("Andika ama likes yabonetse") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Andika umubare nyakuri wabonye kuri TikTok, YouTube, Instagram canke Facebook.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = likesInput,
                    onValueChange = { likesInput = it.filter { c -> c.isDigit() } },
                    label = { Text("Likes") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("likes_input"),
                )
                OutlinedTextField(
                    value = viewsInput,
                    onValueChange = { viewsInput = it.filter { c -> c.isDigit() } },
                    label = { Text("Views") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("views_input"),
                )
                OutlinedTextField(
                    value = notesInput,
                    onValueChange = { notesInput = it },
                    label = { Text("Link canke ivyiyumviro") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("social_notes_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        likesInput.toIntOrNull() ?: 0,
                        viewsInput.toIntOrNull() ?: 0,
                        notesInput,
                    )
                },
                modifier = Modifier.testTag("save_social_stats_button"),
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
    )
}
