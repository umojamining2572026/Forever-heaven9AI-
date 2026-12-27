package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.ALL_COUNTRIES
import com.example.ui.components.CountryCodePickerButton
import com.example.data.DirectChat
import com.example.data.DirectMessage
import com.example.data.PhoneDirectoryEntry
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Emerald500
import com.example.ui.theme.Emerald900
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire400

@Composable
fun ContactsTab(
    currentUserId: String,
    userProfileState: UiState<UserProfile?>,
    directChatsState: UiState<List<DirectChat>>,
    activeChatId: String?,
    activeDirectMessagesState: UiState<List<DirectMessage>>,
    contactSearchState: UiState<PhoneDirectoryEntry?>?,
    phoneSaving: Boolean,
    onRegisterMyPhone: (String) -> Unit,
    onAddOrOpenContact: (String, String) -> Unit,
    onSelectChat: (String?) -> Unit,
    onSendDirectMessage: (DirectChat, String) -> Unit,
) {
    val chats = (directChatsState as? UiState.Success)?.data.orEmpty()
    val activeChat = chats.firstOrNull { it.id == activeChatId }

    if (activeChat != null) {
        BackHandler { onSelectChat(null) }
        DirectChatThreadView(
            chat = activeChat,
            currentUserId = currentUserId,
            messagesState = activeDirectMessagesState,
            onBack = { onSelectChat(null) },
            onSend = { text -> onSendDirectMessage(activeChat, text) },
        )
        return
    }

    val currentPhone = (userProfileState as? UiState.Success)?.data?.phoneNumber.orEmpty()
    var myCountry by remember { mutableStateOf(ALL_COUNTRIES.first()) }
    var myPhoneInput by remember(currentPhone) {
        mutableStateOf(currentPhone.removePrefix(myCountry.dialCode).ifBlank { "" })
    }
    var contactNameInput by remember { mutableStateOf("") }
    var contactCountry by remember { mutableStateOf(ALL_COUNTRIES.first()) }
    var contactPhoneInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian950),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // My Phone Registration Card (local profile)
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Phone,
                            contentDescription = null,
                            tint = Sapphire400,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stringResource(R.string.register_phone),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (currentPhone.isNotBlank()) {
                            "Saved on this device as $currentPhone"
                        } else {
                            "Save your international E.164 phone number locally."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CountryCodePickerButton(
                            selected = myCountry,
                            onSelect = { myCountry = it },
                            testTag = "my_country_picker_button",
                        )
                        OutlinedTextField(
                            value = myPhoneInput,
                            onValueChange = { myPhoneInput = it },
                            placeholder = { Text("79123456") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Sapphire400,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                focusedContainerColor = Obsidian950,
                                unfocusedContainerColor = Obsidian950,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("my_phone_input"),
                        )
                        Button(
                            onClick = {
                                val combined = if (myPhoneInput.trim().startsWith("+")) {
                                    myPhoneInput.trim()
                                } else {
                                    "${myCountry.dialCode}${myPhoneInput.trim().replace(" ", "")}"
                                }
                                onRegisterMyPhone(combined)
                            },
                            enabled = !phoneSaving,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .height(52.dp)
                                .testTag("save_my_phone_button"),
                        ) {
                            if (phoneSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Text(stringResource(R.string.save))
                            }
                        }
                    }
                }
            }
        }

        // Add or Open Local Contact Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Emerald400.copy(alpha = 0.25f), RoundedCornerShape(18.dp)),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PersonAdd,
                            contentDescription = null,
                            tint = Emerald400,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stringResource(R.string.discover_phone),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Add a contact name and phone number to open a local chat or notes thread.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = contactNameInput,
                        onValueChange = { contactNameInput = it },
                        placeholder = { Text("Contact name (e.g. Jean)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Emerald400,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            focusedContainerColor = Obsidian950,
                            unfocusedContainerColor = Obsidian950,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("contact_name_input"),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CountryCodePickerButton(
                            selected = contactCountry,
                            onSelect = { contactCountry = it },
                            testTag = "contact_country_picker_button",
                        )
                        OutlinedTextField(
                            value = contactPhoneInput,
                            onValueChange = { contactPhoneInput = it },
                            placeholder = { Text("79000000") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Emerald400,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                focusedContainerColor = Obsidian950,
                                unfocusedContainerColor = Obsidian950,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("search_phone_input"),
                        )
                        Button(
                            onClick = {
                                val nameToSave = contactNameInput.trim()
                                val phoneToSave = if (contactPhoneInput.trim().startsWith("+")) {
                                    contactPhoneInput.trim()
                                } else {
                                    "${contactCountry.dialCode}${contactPhoneInput.trim().replace(" ", "")}"
                                }
                                onAddOrOpenContact(nameToSave, phoneToSave)
                            },
                            enabled = contactSearchState !is UiState.Loading,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Emerald500,
                                contentColor = Obsidian950,
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .height(52.dp)
                                .testTag("add_contact_button"),
                        ) {
                            if (contactSearchState is UiState.Loading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = Obsidian950,
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Text(stringResource(R.string.add))
                            }
                        }
                    }

                    if (contactSearchState is UiState.Error) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = contactSearchState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = Rose400,
                        )
                    }
                }
            }
        }

        // Local Saved Chats List
        item {
            Text(
                text = "Saved Contact Threads",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (chats.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Obsidian850.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.People,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(28.dp),
                        )
                        Text(
                            text = stringResource(R.string.empty_contacts_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.empty_contacts_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(chats, key = { it.id }) { chat ->
                val peerName = chat.peerName.ifBlank { "Contact" }
                val peerPhone = chat.peerPhone

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Obsidian850,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                        .clickable { onSelectChat(chat.id) }
                        .testTag("contact_chat_card"),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Emerald900),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = peerName.take(1).uppercase(),
                                style = MaterialTheme.typography.titleMedium,
                                color = Emerald400,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = peerName,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = chat.lastMessage.ifBlank { peerPhone },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (peerPhone.isNotBlank()) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = peerPhone,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = Emerald400,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DirectChatThreadView(
    chat: DirectChat,
    currentUserId: String,
    messagesState: UiState<List<DirectMessage>>,
    onBack: () -> Unit,
    onSend: (String) -> Unit,
) {
    val peerName = chat.peerName.ifBlank { "Contact" }
    val peerPhone = chat.peerPhone
    val messages = (messagesState as? UiState.Success)?.data.orEmpty()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian950)
            .imePadding()
    ) {
        Surface(color = Obsidian900, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("direct_chat_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to contacts",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column {
                    Text(
                        text = peerName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (peerPhone.isNotBlank()) {
                        Text(
                            text = peerPhone,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = Emerald400,
                        )
                    }
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(messages, key = { it.id }) { msg ->
                val isOwn = msg.senderId == currentUserId
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start,
                ) {
                    Surface(
                        shape = RoundedCornerShape(
                            topStart = 16.dp,
                            topEnd = 16.dp,
                            bottomStart = if (isOwn) 16.dp else 4.dp,
                            bottomEnd = if (isOwn) 4.dp else 16.dp,
                        ),
                        color = if (isOwn) Emerald900 else Obsidian850,
                        modifier = Modifier
                            .widthIn(max = 520.dp)
                            .border(
                                1.dp,
                                if (isOwn) Emerald400.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(
                                    topStart = 16.dp,
                                    topEnd = 16.dp,
                                    bottomStart = if (isOwn) 16.dp else 4.dp,
                                    bottomEnd = if (isOwn) 4.dp else 16.dp,
                                ),
                            ),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = msg.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Icon(
                                imageVector = Icons.Rounded.DoneAll,
                                contentDescription = stringResource(R.string.status_synced),
                                tint = Emerald400,
                                modifier = Modifier.size(13.dp).align(Alignment.End),
                            )
                        }
                    }
                }
            }
        }

        Surface(color = Obsidian900, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val canSend = input.isNotBlank()
                val submitDirect = {
                    if (canSend) {
                        val text = input
                        input = ""
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        onSend(text)
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Write a note or message (saved locally)...") },
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submitDirect() }),
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Emerald400,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedContainerColor = Obsidian950,
                        unfocusedContainerColor = Obsidian950,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("direct_message_input"),
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (canSend) Emerald500 else Obsidian800,
                    modifier = Modifier
                        .size(52.dp)
                        .clickable(enabled = canSend) { submitDirect() }
                        .testTag("direct_message_send_button"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = stringResource(R.string.send),
                            tint = if (canSend) Obsidian950 else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}
