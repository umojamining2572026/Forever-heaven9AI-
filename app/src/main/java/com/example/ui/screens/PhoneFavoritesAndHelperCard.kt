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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AssistChip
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.AppSettingsStore
import com.example.data.PhoneFavoriteItem
import com.example.data.PhoneFavoritesStore
import com.example.planner.AppCommandLauncher
import com.example.planner.PhoneSettingsController
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire900

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhoneFavoritesAndHelperCard(
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val settingsStore = remember(context) { AppSettingsStore(context.applicationContext) }

    var problemInput by remember { mutableStateOf("") }
    var lastHelperReply by remember { mutableStateOf<String?>(null) }

    var favDraft by remember { mutableStateOf("") }
    var remindersEnabled by remember { mutableStateOf(PhoneFavoritesStore.isRemindersEnabled(context)) }
    var favorites by remember { mutableStateOf<List<PhoneFavoriteItem>>(emptyList()) }
    var topUsage by remember { mutableStateOf(PhoneFavoritesStore.getTopUsage(context, limit = 5)) }

    LaunchedEffect(Unit) {
        favorites = PhoneFavoritesStore.getFavorites(context)
        topUsage = PhoneFavoritesStore.getTopUsage(context, limit = 5)
    }

    fun runPhoneFix(command: String) {
        keyboard?.hide()
        val clean = command.trim()
        if (clean.isBlank()) return
        val res = PhoneSettingsController.tryExecute(context, clean, settingsStore)
            ?: AppCommandLauncher.tryExecutePhoneCommand(context, clean)?.let {
                com.example.planner.SettingsCommandResult(it.handled, it.replyText)
            }
        val msg = res?.replyText
            ?: "Nagerageje kugufasha kuri \"$clean\". Fungura Settings canke ubaze mu kadirisha ka Dolphin AI."
        lastHelperReply = msg
        onShowMessage(msg)
        topUsage = PhoneFavoritesStore.getTopUsage(context, limit = 5)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Emerald400.copy(alpha = 0.30f), RoundedCornerShape(18.dp)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Section A: Kirundi Phone Helper / Troubleshooter
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Build, contentDescription = null, tint = Emerald400, modifier = Modifier.size(24.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Fasha Telefone (mu Kirundi)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Andika ikibazo telefone ifise canke ico ushaka guhindura (nk'umuco, itara, ububiko, internet, batiri).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = problemInput,
                    onValueChange = { problemInput = it },
                    placeholder = { Text("Urugero: genda wongeze umuco witelephone") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("phone_helper_input"),
                )
                Button(
                    onClick = {
                        runPhoneFix(problemInput)
                        problemInput = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("phone_helper_run_button"),
                ) {
                    Text("Kora", color = Cyan400)
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(
                    "Ongera umuco" to "genda wongeze umuco witelephone",
                    "Gabanya umuco" to "gabanya umuco witelephone",
                    "Itara" to "cana itara",
                    "Ububiko bwuzuye" to "ububiko bwuzuye",
                    "Batiri ishira" to "batiri ishira vuba",
                    "Rezo / Internet" to "internet ntikora",
                    "Igenda buhoro" to "telefone igenda buhoro",
                ).forEach { (label, cmd) ->
                    AssistChip(
                        onClick = { runPhoneFix(cmd) },
                        label = { Text(label) },
                    )
                }
            }

            if (!lastHelperReply.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Obsidian800,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = lastHelperReply.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = Emerald400,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            // Section B: Favorites & Reminders on Phone
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Favorite, contentDescription = null, tint = Rose400, modifier = Modifier.size(22.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ivyo Nkunda kuri Telefone",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Dolphin iraza irakwibutsa apps n'ibikorwa ukunda kuri telefone yawe.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = remindersEnabled,
                    onCheckedChange = { enabled ->
                        remindersEnabled = enabled
                        PhoneFavoritesStore.setRemindersEnabled(context, enabled)
                    },
                    modifier = Modifier.testTag("favorites_reminder_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = favDraft,
                    onValueChange = { favDraft = it },
                    placeholder = { Text("Ongerako ico ukunda (ex: YouTube, Ikirere & Amabuye)") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("favorite_item_input"),
                )
                IconButton(
                    onClick = {
                        if (favDraft.isNotBlank()) {
                            favorites = PhoneFavoritesStore.addFavorite(context, favDraft)
                            favDraft = ""
                        }
                    },
                    modifier = Modifier
                        .background(Sapphire900, RoundedCornerShape(12.dp))
                        .testTag("favorite_item_add_button"),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Ongerako", tint = Cyan400)
                }
            }

            if (favorites.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    favorites.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Obsidian800, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (item.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        favorites = PhoneFavoritesStore.toggleFavorite(context, item.id)
                                    },
                            )
                            IconButton(
                                onClick = { runPhoneFix(item.command.ifBlank { "fungura ${item.title}" }) },
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Fungura", tint = Cyan400)
                            }
                            IconButton(
                                onClick = { favorites = PhoneFavoritesStore.removeFavorite(context, item.id) },
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Siba", tint = Rose400)
                            }
                        }
                    }
                }
            }

            if (topUsage.isNotEmpty()) {
                Text(
                    text = "Apps ukoresha cane: " + topUsage.joinToString(", ") { "${it.label} (${it.count}x)" },
                    style = MaterialTheme.typography.labelSmall,
                    color = Sapphire400,
                )
            }

            OutlinedButton(
                onClick = {
                    val sent = PhoneFavoritesStore.postReminderNotification(context)
                    onShowMessage(
                        if (sent) "Urwibutso rwarungitswe muri notifications!"
                        else "Emera Notifications kugira ubone urwibutso."
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("favorites_test_reminder_button"),
            ) {
                Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Nyibutsa ubu (Notification)")
            }
        }
    }
}
