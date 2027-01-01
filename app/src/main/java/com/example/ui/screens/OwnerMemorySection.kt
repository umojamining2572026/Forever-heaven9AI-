package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.AutomationStore
import com.example.data.DolphinMemoryStore
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire900

@Composable
fun OwnerMemorySection(
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    var memoryEnabled by remember { mutableStateOf(DolphinMemoryStore.isEnabled(context)) }
    var memories by remember { mutableStateOf(DolphinMemoryStore.getAll(context)) }
    var newMemoryText by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("Preference") }
    var editingId by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var filterCategory by remember { mutableStateOf("All") }
    val filteredMemories = remember(memories, searchQuery, filterCategory) {
        DolphinMemoryStore.search(context, searchQuery, filterCategory)
    }

    var notes by remember { mutableStateOf(AutomationStore.getNotes(context)) }
    var noteTitle by remember { mutableStateOf("") }
    var noteBody by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Intelligent Memory Manager
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, Cyan400.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Psychology, contentDescription = null, tint = Cyan400)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Intelligent Memory (Wemeye)", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "AI Dolphin yibuka gusa ivyo wemeye. Ntibika PIN, password, canke API keys.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = memoryEnabled,
                        onCheckedChange = {
                            memoryEnabled = it
                            DolphinMemoryStore.setEnabled(context, it)
                        },
                        modifier = Modifier.testTag("memory_enabled_switch"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("Preference", "Instruction", "Project", "Business").forEach { cat ->
                        val active = selectedCategory == cat
                        OutlinedButton(
                            onClick = { selectedCategory = cat },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(cat, color = if (active) Cyan400 else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }

                OutlinedTextField(
                    value = newMemoryText,
                    onValueChange = { newMemoryText = it },
                    label = { Text(if (editingId == null) "Bika amakuru mashasha" else "Hindura amakuru") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("memory_input"),
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val activeId = editingId
                            val res = if (activeId != null) {
                                DolphinMemoryStore.update(context, activeId, newMemoryText)
                            } else {
                                DolphinMemoryStore.add(context, selectedCategory, newMemoryText)
                            }
                            res.onSuccess {
                                memories = it
                                newMemoryText = ""
                                editingId = null
                                onMessage("Memory yabitswe neza!")
                            }.onFailure { err ->
                                onMessage(err.message ?: "Ntivyashoboye kubikwa.")
                            }
                        },
                        enabled = newMemoryText.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("memory_save_button"),
                    ) {
                        Text(if (editingId == null) "Bika muri Memory" else "Hindura", color = Cyan400)
                    }
                    if (editingId != null) {
                        OutlinedButton(
                            onClick = { editingId = null; newMemoryText = "" },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Cancel") }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = Cyan400) },
                    placeholder = { Text("Rondera muri Memory...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("memory_search_input"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("All", "Preference", "Instruction", "Project", "TaskResult", "LearnedRule", "Business", "Conversation").forEach { cat ->
                        val active = filterCategory == cat
                        OutlinedButton(
                            onClick = { filterCategory = cat },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(cat, color = if (active) Cyan400 else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        val json = DolphinMemoryStore.exportJson(context)
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_SUBJECT, "Dolphin Memory Backup")
                            putExtra(Intent.EXTRA_TEXT, json)
                        }
                        context.startActivity(Intent.createChooser(share, "Export Memory JSON"))
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export Memory (${memories.size})")
                }

                if (filteredMemories.isEmpty()) {
                    Text(
                        if (memories.isEmpty()) "Nta makuru arabikwa muri Memory. Ongerako ivyo ukunda canke ibikorwa vy'ubucuruzi."
                        else "Nta kintu gihuye n'iryo rondera.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Amber400,
                    )
                } else {
                    filteredMemories.forEach { m ->
                        Surface(shape = RoundedCornerShape(10.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(m.category, style = MaterialTheme.typography.labelSmall, color = Cyan400)
                                    Text(m.content, style = MaterialTheme.typography.bodySmall)
                                }
                                IconButton(onClick = { editingId = m.id; newMemoryText = m.content; selectedCategory = m.category }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Edit", tint = Amber400, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { memories = DolphinMemoryStore.delete(context, m.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = Rose400, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Personal Quick Notes
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.NoteAdd, contentDescription = null, tint = Amber400)
                    Text("Notes Zanje (${notes.size})", style = MaterialTheme.typography.titleSmall)
                }
                OutlinedTextField(value = noteTitle, onValueChange = { noteTitle = it }, label = { Text("Umutwe") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = noteBody, onValueChange = { noteBody = it }, label = { Text("Iciyumviro / Note...") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                OutlinedButton(
                    onClick = {
                        notes = AutomationStore.addNote(context, noteTitle, noteBody)
                        noteTitle = ""; noteBody = ""
                    },
                    enabled = noteTitle.isNotBlank() || noteBody.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Bika Note") }
                notes.take(8).forEach { n ->
                    Surface(shape = RoundedCornerShape(10.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(n.title, style = MaterialTheme.typography.labelLarge)
                                if (n.body.isNotBlank()) Text(n.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { notes = AutomationStore.deleteNote(context, n.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Siba", tint = Rose400, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
