package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.StoryProject
import com.example.data.StoryScene
import com.example.studio.RogPublishPlatform
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire500
import com.example.ui.theme.Slate50

@Composable
fun RogEditFilmDialog(
    project: StoryProject,
    onDismiss: () -> Unit,
    onSaveAndRerender: (updatedProject: StoryProject) -> Unit,
) {
    var titleDraft by remember(project.id) { mutableStateOf(project.title) }
    var captionDraft by remember(project.id) { mutableStateOf(project.caption) }
    var scenesDraft by remember(project.id) { mutableStateOf(project.scenes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Obsidian850,
        title = { Text("9. Tunganya Film (Edit Film)") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it.take(60) },
                    label = { Text("Izina rya Film") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = captionDraft,
                    onValueChange = { captionDraft = it.take(240) },
                    label = { Text("Inyandiko (Caption)") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Ibice vya Film (${scenesDraft.size} scenes):", style = MaterialTheme.typography.labelLarge, color = Cyan400)
                scenesDraft.forEachIndexed { idx, scene ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Obsidian800,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Scene ${idx + 1}: ${scene.title}", style = MaterialTheme.typography.labelMedium, color = Slate50, modifier = Modifier.weight(1f))
                                if (idx > 0) {
                                    IconButton(onClick = {
                                        val copy = scenesDraft.toMutableList()
                                        val tmp = copy[idx - 1]
                                        copy[idx - 1] = copy[idx]
                                        copy[idx] = tmp
                                        scenesDraft = copy.mapIndexed { i, s -> s.copy(sceneNumber = i + 1) }
                                    }) {
                                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", tint = Cyan400, modifier = Modifier.size(18.dp))
                                    }
                                }
                                if (idx < scenesDraft.lastIndex) {
                                    IconButton(onClick = {
                                        val copy = scenesDraft.toMutableList()
                                        val tmp = copy[idx + 1]
                                        copy[idx + 1] = copy[idx]
                                        copy[idx] = tmp
                                        scenesDraft = copy.mapIndexed { i, s -> s.copy(sceneNumber = i + 1) }
                                    }) {
                                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", tint = Cyan400, modifier = Modifier.size(18.dp))
                                    }
                                }
                                if (scenesDraft.size > 1) {
                                    IconButton(onClick = {
                                        scenesDraft = scenesDraft.filterIndexed { i, _ -> i != idx }
                                            .mapIndexed { i, s -> s.copy(sceneNumber = i + 1) }
                                    }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete scene", tint = Rose400, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = scene.speaker,
                                onValueChange = { v ->
                                    scenesDraft = scenesDraft.mapIndexed { i, s ->
                                        if (i == idx) s.copy(speaker = v.take(28)) else s
                                    }
                                },
                                label = { Text("Uwuvuga (Speaker)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = scene.narration,
                                onValueChange = { v ->
                                    scenesDraft = scenesDraft.mapIndexed { i, s ->
                                        if (i == idx) s.copy(narration = v.take(180)) else s
                                    }
                                },
                                label = { Text("Amajambo / Subtitles") },
                                maxLines = 2,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Funga") }
        },
        confirmButton = {
            Button(
                onClick = {
                    val updated: StoryProject = project.copy(
                        title = titleDraft.trim().ifBlank { project.title },
                        caption = captionDraft.trim(),
                        scenes = scenesDraft.mapIndexed { i: Int, s: StoryScene -> s.copy(sceneNumber = i + 1) },
                    )
                    onSaveAndRerender(updated)
                },
                colors = ButtonDefaults.buttonColors(containerColor = Sapphire500, contentColor = Slate50),
                modifier = Modifier.height(48.dp).testTag("rog_save_rerender_button"),
            ) {
                Text("Bika & Subira Ukore MP4")
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RogPublishConfirmDialog(
    project: StoryProject,
    onDismiss: () -> Unit,
    onPreview: () -> Unit,
    onConfirmPublish: (RogPublishPlatform) -> Unit,
) {
    var selectedPlatform by remember { mutableStateOf(RogPublishPlatform.YOUTUBE) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Obsidian850,
        title = {
            Text("10. Emeza Gushira Film Ahabona", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(shape = RoundedCornerShape(10.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(project.title, style = MaterialTheme.typography.titleSmall, color = Cyan400)
                        if (project.caption.isNotBlank()) {
                            Text(project.caption, style = MaterialTheme.typography.bodySmall, color = Slate50)
                        }
                        if (project.hashtags.isNotBlank()) {
                            Text(project.hashtags, style = MaterialTheme.typography.labelSmall, color = Emerald400)
                        }
                    }
                }
                Text("Hitamwo urubuga rwo gushirako:", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RogPublishPlatform.entries.forEach { platform ->
                        FilterChip(
                            selected = selectedPlatform == platform,
                            onClick = { selectedPlatform = platform },
                            label = { Text("${platform.label} (${platform.recommendedAspect.wireValue})") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Sapphire500,
                                selectedLabelColor = Slate50,
                            ),
                        )
                    }
                }
                OutlinedButton(
                    onClick = onPreview,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("8. Banza Urabe Film")
                }
                Text(
                    text = "Umutekano: Film ntiyigera ishirwa ku mbuga nkoranyambaga utavyemeje ubwawe.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Reka") }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmPublish(selectedPlatform) },
                colors = ButtonDefaults.buttonColors(containerColor = Sapphire500, contentColor = Slate50),
                modifier = Modifier.height(48.dp).testTag("rog_confirm_publish_button"),
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Emeza & Tangaza")
            }
        },
    )
}
