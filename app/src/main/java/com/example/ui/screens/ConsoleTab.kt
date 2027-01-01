package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import com.example.audio.DolphinVoiceEngine
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.ai.AgentTaskPlan
import com.example.ai.AiImageGenerator
import com.example.ai.ClarificationPrompt
import com.example.ai.GeneratedImageAspect
import com.example.ai.PendingConfirmationRequest
import com.example.ai.RICH_MEDIA_BLOCK_LANGUAGE
import com.example.ai.RichMediaPayload
import com.example.ai.WebPhotoItem
import java.io.File
import java.util.Locale
import com.example.data.AgentModelOption
import com.example.data.AiConversation
import com.example.data.AiMessage
import com.example.data.UiState
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Emerald900
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Rose900
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire500
import com.example.ui.theme.Sapphire900

@Composable
fun ConsoleTab(
    conversationsState: UiState<List<AiConversation>>,
    activeConversationId: String?,
    messagesState: UiState<List<AiMessage>>,
    selectedModel: AgentModelOption,
    isOnline: Boolean,
    agentThinking: Boolean,
    imageGenerating: Boolean = false,
    ttsSpeechRate: Float = 0.86f,
    ttsPitch: Float = 1.04f,
    voiceLanguageCode: String = "auto",
    voiceGenderPref: String = "female",
    voiceName: String = "",
    preferredLanguage: String = "rn",
    defaultImageAspect: GeneratedImageAspect = GeneratedImageAspect.SQUARE,
    onSelectModel: (AgentModelOption) -> Unit,
    onSelectConversation: (String) -> Unit,
    onNewSession: () -> Unit,
    onDeleteConversation: (String) -> Unit,
    onSendPrompt: (String, Uri?) -> Unit,
    onGenerateImage: (String, GeneratedImageAspect, Uri?, String?) -> Unit = { _, _, _, _ -> },
    onSaveImageToGallery: (String) -> Unit = {},
    requestContactsEvent: Int = 0,
    onContactsPermissionResult: (Boolean) -> Unit = {},
    activeAgentPlan: AgentTaskPlan? = null,
    pendingConfirmation: PendingConfirmationRequest? = null,
    pendingClarification: ClarificationPrompt? = null,
    renderBackendUrl: String = "",
    onCancelActiveTask: () -> Unit = {},
    onApproveConfirmation: () -> Unit = {},
    onDenyConfirmation: () -> Unit = {},
    onSubmitClarification: (String) -> Unit = {},
    onDismissClarification: () -> Unit = {},
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var input by remember { mutableStateOf("") }
    var attachedImageUri by remember { mutableStateOf<Uri?>(null) }
    var editSourceFilePath by remember { mutableStateOf<String?>(null) }
    var imageMode by remember { mutableStateOf(false) }
    var selectedAspect by remember { mutableStateOf(defaultImageAspect) }
    var previewImagePath by remember { mutableStateOf<String?>(null) }
    var previewWebPhoto by remember { mutableStateOf<WebPhotoItem?>(null) }
    var modelMenuExpanded by remember { mutableStateOf(false) }
    var historyMenuExpanded by remember { mutableStateOf(false) }
    var showToolsSheet by remember { mutableStateOf(false) }
    var speakingMessageId by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(defaultImageAspect) {
        selectedAspect = defaultImageAspect
    }

    val voiceEngine = remember(context) {
        DolphinVoiceEngine(context) { finishedId ->
            if (speakingMessageId == finishedId) speakingMessageId = null
        }
    }
    DisposableEffect(voiceEngine) {
        onDispose {
            voiceEngine.release()
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            attachedImageUri = uri
            editSourceFilePath = null
        }
    }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        onContactsPermissionResult(granted)
    }

    LaunchedEffect(requestContactsEvent) {
        if (requestContactsEvent > 0) {
            contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                input = if (input.isBlank()) spoken else "$input $spoken"
            }
        }
    }

    val conversations = (conversationsState as? UiState.Success)?.data.orEmpty()
    val messages = (messagesState as? UiState.Success)?.data.orEmpty()

    LaunchedEffect(messages.size, agentThinking, imageGenerating) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Compact single-row ChatGPT-style session header
        Surface(
            color = Obsidian900,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(vertical = 6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // Model selector dropdown (flexes cleanly so right actions never wrap)
                    Box(modifier = Modifier.weight(1f, fill = false)) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Obsidian850,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(12.dp),
                                )
                                .clickable { modelMenuExpanded = true }
                                .testTag("model_selector_button"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = Cyan400,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = selectedModel.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Select model",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = modelMenuExpanded,
                            onDismissRequest = { modelMenuExpanded = false },
                            modifier = Modifier.background(Obsidian850),
                        ) {
                            AgentModelOption.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = option.label,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = if (option == selectedModel) Cyan400 else MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = option.subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    },
                                    onClick = {
                                        onSelectModel(option)
                                        modelMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (conversations.isNotEmpty()) {
                            Box {
                                IconButton(
                                    onClick = { historyMenuExpanded = true },
                                    modifier = Modifier.testTag("chat_history_menu_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = "Chat history",
                                        tint = Cyan400,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                DropdownMenu(
                                    expanded = historyMenuExpanded,
                                    onDismissRequest = { historyMenuExpanded = false },
                                    modifier = Modifier.background(Obsidian850),
                                ) {
                                    conversations.take(15).forEach { conv ->
                                        val selected = conv.id == activeConversationId
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = conv.title.ifBlank { "Session" },
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    color = if (selected) Cyan400 else MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.widthIn(max = 220.dp),
                                                )
                                            },
                                            onClick = {
                                                onSelectConversation(conv.id)
                                                historyMenuExpanded = false
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        if (activeConversationId != null) {
                            IconButton(
                                onClick = { onDeleteConversation(activeConversationId) },
                                modifier = Modifier.testTag("delete_session_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete session",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(2.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Sapphire500,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { onNewSession() }
                                .testTag("new_session_button"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "New",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Messages area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Obsidian950)
        ) {
            when {
                messagesState is UiState.Loading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                        color = Sapphire400,
                    )
                }

                messagesState is UiState.Error -> {
                    ErrorNotice(
                        message = messagesState.message,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                    )
                }

                messages.isEmpty() && !imageGenerating -> {
                    ConsoleEmptyState(
                        onPickPrompt = { starter ->
                            input = starter
                        },
                        onStartImageMode = {
                            imageMode = true
                        },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                    )
                }

                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(messages, key = { it.id }) { msg ->
                            val isSpeaking = speakingMessageId == msg.id
                            AiMessageBubble(
                                message = msg,
                                isSpeaking = isSpeaking,
                                onToggleSpeak = {
                                    if (isSpeaking) {
                                        voiceEngine.stop()
                                        speakingMessageId = null
                                    } else {
                                        speakingMessageId = msg.id
                                        val started = voiceEngine.speak(
                                            rawText = msg.text,
                                            utteranceId = msg.id,
                                            preferredLanguage = preferredLanguage,
                                            speechRate = ttsSpeechRate,
                                            pitch = ttsPitch,
                                            voiceLanguageOverride = voiceLanguageCode,
                                            voiceGenderPref = voiceGenderPref,
                                            selectedVoiceName = voiceName,
                                        )
                                        if (!started) {
                                            speakingMessageId = null
                                        }
                                    }
                                },
                                onPreviewImage = { path -> previewImagePath = path },
                                onPreviewWebPhoto = { photo -> previewWebPhoto = photo },
                                onSaveImage = { path -> onSaveImageToGallery(path) },
                                onShareImage = { path, caption ->
                                    AiImageGenerator.shareImage(context, path, caption)
                                },
                                onEditImage = { path ->
                                    imageMode = true
                                    attachedImageUri = null
                                    editSourceFilePath = path
                                },
                            )
                        }

                        if (agentThinking) {
                            item(key = "thinking") {
                                ThinkingIndicatorBubble(modelLabel = selectedModel.label)
                            }
                        }

                        if (imageGenerating) {
                            item(key = "image_generating") {
                                ImageGeneratingBubble()
                            }
                        }
                    }
                }
            }
        }

        // Full-screen ChatGPT-style bottom composer anchored flush to the bottom edge
        Surface(
            color = Obsidian950,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                AnimatedVisibility(visible = activeAgentPlan != null) {
                    activeAgentPlan?.let { plan ->
                        AutonomousPhaseProgressBanner(
                            plan = plan,
                            onCancel = onCancelActiveTask,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                }
                AnimatedVisibility(visible = pendingConfirmation != null) {
                    pendingConfirmation?.let { req ->
                        SecurityConfirmationCard(
                            request = req,
                            onApprove = onApproveConfirmation,
                            onDeny = onDenyConfirmation,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                }
                AnimatedVisibility(visible = pendingClarification != null) {
                    pendingClarification?.let { clar ->
                        ClarificationPromptCard(
                            prompt = clar,
                            onPickSuggestion = onSubmitClarification,
                            onSubmitReply = onSubmitClarification,
                            onDismiss = onDismissClarification,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = Obsidian850,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = 1.dp,
                            color = if (imageMode) Cyan400.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(26.dp),
                        ),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                val hasAttachment = attachedImageUri != null || !editSourceFilePath.isNullOrBlank()
                if (hasAttachment) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, Cyan400.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
                        ) {
                            AsyncImage(
                                model = attachedImageUri ?: editSourceFilePath?.let { File(it) },
                                contentDescription = "Attached photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Text(
                            text = if (imageMode) {
                                "Ifoto yo guhindura (AI irayikora nshasha)"
                            } else {
                                "Ifoto yafashwe (AI irayisoma)"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = Cyan400,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = {
                                attachedImageUri = null
                                editSourceFilePath = null
                            },
                            modifier = Modifier.testTag("remove_console_photo_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Remove photo",
                                tint = Rose400,
                            )
                        }
                    }
                }

                // Aspect ratio row when AI Image Mode is active
                AnimatedVisibility(visible = imageMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            tint = Cyan400,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (hasAttachment) "Hindura ifoto" else "Kora ifoto ya AI",
                            style = MaterialTheme.typography.labelMedium,
                            color = Cyan400,
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        GeneratedImageAspect.entries.forEach { ratio ->
                            val selected = selectedAspect == ratio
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
                                    .clickable { selectedAspect = ratio }
                                    .testTag("aspect_chip_${ratio.wireValue.replace(':', '_')}"),
                            ) {
                                Text(
                                    text = ratio.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) Obsidian950 else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }

                // Quick multimodal toolbar row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(
                        onClick = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.testTag("console_attach_photo_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = "Attach photo for AI vision or editing",
                            tint = Cyan400,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (imageMode) Sapphire500.copy(alpha = 0.25f) else Obsidian850,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .border(
                                1.dp,
                                if (imageMode) Cyan400 else MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(999.dp),
                            )
                            .clickable { imageMode = !imageMode }
                            .testTag("console_image_mode_button"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoFixHigh,
                                contentDescription = "Toggle AI image creation mode",
                                tint = if (imageMode) Cyan400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Ifoto AI",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (imageMode) Cyan400 else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            val speechLang = when (preferredLanguage.lowercase(Locale.ROOT)) {
                                "sw" -> "sw-KE"
                                "fr" -> "fr-FR"
                                "en" -> "en-US"
                                else -> null
                            }
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                                if (speechLang != null) {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechLang)
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, speechLang)
                                }
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Vuga / Speak / Ongea...")
                            }
                            runCatching { speechLauncher.launch(intent) }
                        },
                        modifier = Modifier.testTag("console_voice_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = "Speak prompt",
                            tint = Sapphire400,
                        )
                    }
                    IconButton(
                        onClick = {
                            val query = input.trim().ifBlank { "Dolphin AI" }
                            val searchUri = Uri.parse("https://www.google.com/search?q=${Uri.encode(query)}")
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, searchUri).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }
                        },
                        enabled = input.isNotBlank(),
                        modifier = Modifier.testTag("console_web_search_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search public web",
                            tint = if (input.isNotBlank()) Emerald400 else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Obsidian850,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .border(1.dp, Cyan400.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                            .clickable { showToolsSheet = true }
                            .testTag("console_tools_button"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Build,
                                contentDescription = "Open modular tools and audit logs",
                                tint = Cyan400,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Tools (14)",
                                style = MaterialTheme.typography.labelMedium,
                                color = Cyan400,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val busy = agentThinking || imageGenerating
                    val canSend = (input.isNotBlank() || hasAttachment) && !busy
                    val submitPrompt = {
                        if (canSend) {
                            val prompt = input
                            val photoUri = attachedImageUri
                            val photoFile = editSourceFilePath
                            val ratio = selectedAspect
                            val generateMode = imageMode
                            input = ""
                            attachedImageUri = null
                            editSourceFilePath = null
                            imageMode = false
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            if (generateMode) {
                                onGenerateImage(prompt, ratio, photoUri, photoFile)
                            } else {
                                onSendPrompt(prompt, photoUri)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = {
                            Text(
                                text = when {
                                    imageMode && hasAttachment -> "Vuga ico ushaka guhindura kuri iyi foto..."
                                    imageMode -> "Sobanura ifoto ushaka ko AI igukorera..."
                                    hasAttachment -> "Baza AI ibijanye n'iyi foto..."
                                    isOnline -> "Baza Dolphin AI..."
                                    else -> "Offline: ubutumwa burabikwa..."
                                },
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        },
                        maxLines = 5,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submitPrompt() }),
                        shape = RoundedCornerShape(20.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = if (imageMode) Cyan400 else androidx.compose.ui.graphics.Color.Transparent,
                            unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                            focusedContainerColor = Obsidian850,
                            unfocusedContainerColor = Obsidian850,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("console_prompt_input"),
                    )

                    Surface(
                        shape = CircleShape,
                        color = when {
                            !canSend -> Obsidian800
                            imageMode -> Cyan400
                            else -> Sapphire500
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .clickable(enabled = canSend) { submitPrompt() }
                            .testTag("console_send_button"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (imageMode) Icons.Rounded.AutoFixHigh else Icons.AutoMirrored.Rounded.Send,
                                contentDescription = if (imageMode) "Generate AI image" else stringResource(R.string.send),
                                tint = when {
                                    !canSend -> MaterialTheme.colorScheme.onSurfaceVariant
                                    imageMode -> Obsidian950
                                    else -> MaterialTheme.colorScheme.onPrimary
                                },
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                    }
                }
            }
        }
    }

    previewImagePath?.let { path ->
        FullScreenImagePreviewDialog(
            imagePath = path,
            onDismiss = { previewImagePath = null },
            onSave = { onSaveImageToGallery(path) },
            onShare = { AiImageGenerator.shareImage(context, path) },
            onEdit = {
                previewImagePath = null
                imageMode = true
                attachedImageUri = null
                editSourceFilePath = path
            },
        )
    }

    previewWebPhoto?.let { photo ->
        FullScreenWebPhotoDialog(
            photo = photo,
            onDismiss = { previewWebPhoto = null },
        )
    }

    if (showToolsSheet) {
        ToolRegistryAndAuditSheet(
            isOnline = isOnline,
            renderUrl = renderBackendUrl,
            onSelectToolStarter = { starter -> input = starter },
            onDismiss = { showToolsSheet = false },
        )
    }
}

@Composable
private fun ConsoleEmptyState(
    onPickPrompt: (String) -> Unit,
    onStartImageMode: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val starters = listOf(
        "Amakuru agezweho y'uyu munsi",
        "Nkorera ifoto mpagaze kumubumbe wisi",
        "Sobanura iby'umubumbe wa Mars",
        "Fungura WhatsApp",
    )

    Column(
        modifier = modifier.widthIn(max = 460.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(
                    Brush.linearGradient(listOf(Sapphire900, Obsidian850))
                )
                .border(1.dp, Sapphire400.copy(alpha = 0.4f), RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = Cyan400,
                modifier = Modifier.size(30.dp),
            )
        }
        Text(
            text = stringResource(R.string.empty_console_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = stringResource(R.string.empty_console_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Spacer(modifier = Modifier.height(6.dp))
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Sapphire900.copy(alpha = 0.7f),
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .border(1.dp, Cyan400.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                .clickable { onStartImageMode() }
                .testTag("empty_start_image_mode"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoFixHigh,
                    contentDescription = null,
                    tint = Cyan400,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Kora ifoto ya AI (nka ChatGPT)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Cyan400,
                )
            }
        }
        starters.forEach { starter ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                    .clickable { onPickPrompt(starter) },
            ) {
                Text(
                    text = starter,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Sapphire400,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun AiMessageBubble(
    message: AiMessage,
    isSpeaking: Boolean = false,
    onToggleSpeak: () -> Unit = {},
    onPreviewImage: (String) -> Unit = {},
    onPreviewWebPhoto: (WebPhotoItem) -> Unit = {},
    onSaveImage: (String) -> Unit = {},
    onShareImage: (String, String) -> Unit = { _, _ -> },
    onEditImage: (String) -> Unit = {},
) {
    val isUser = message.role == "user"
    val isError = message.status == "error"
    val context = LocalContext.current
    val richMedia = remember(message.codeBlocks) {
        RichMediaPayload.fromCodeBlocks(message.codeBlocks)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = if (isUser) 20.dp else 4.dp,
                topEnd = if (isUser) 20.dp else 4.dp,
                bottomStart = if (isUser) 20.dp else 4.dp,
                bottomEnd = if (isUser) 6.dp else 4.dp,
            ),
            color = when {
                isError -> Rose900
                isUser -> Sapphire900
                else -> Obsidian950
            },
            modifier = Modifier
                .then(
                    if (isUser) Modifier.widthIn(max = 320.dp)
                    else Modifier.fillMaxWidth()
                )
                .border(
                    width = if (isUser || isError) 1.dp else 0.dp,
                    color = when {
                        isError -> Rose400.copy(alpha = 0.45f)
                        isUser -> Sapphire500.copy(alpha = 0.45f)
                        else -> androidx.compose.ui.graphics.Color.Transparent
                    },
                    shape = RoundedCornerShape(
                        topStart = if (isUser) 20.dp else 4.dp,
                        topEnd = if (isUser) 20.dp else 4.dp,
                        bottomStart = if (isUser) 20.dp else 4.dp,
                        bottomEnd = if (isUser) 6.dp else 4.dp,
                    ),
                ),
        ) {
            Column(modifier = Modifier.padding(horizontal = if (isUser) 14.dp else 2.dp, vertical = if (isUser) 10.dp else 6.dp)) {
                if (!isUser && message.model.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(bottom = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = Cyan400,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = AgentModelOption.fromId(message.model).label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Cyan400,
                        )
                    }
                }

                val generatedImageFile = remember(message.mediaPath) {
                    if (message.mediaPath.isNotBlank()) File(message.mediaPath) else null
                }
                if (generatedImageFile != null && generatedImageFile.exists()) {
                    AsyncImage(
                        model = generatedImageFile,
                        contentDescription = "AI generated image",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, Cyan400.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            .clickable { onPreviewImage(generatedImageFile.absolutePath) }
                            .testTag("generated_image_${message.id}"),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ImageActionPill(
                            icon = Icons.Rounded.Download,
                            label = "Bika",
                            tint = Emerald400,
                            testTag = "save_image_${message.id}",
                            onClick = { onSaveImage(generatedImageFile.absolutePath) },
                        )
                        ImageActionPill(
                            icon = Icons.Rounded.Share,
                            label = "Sangira",
                            tint = Sapphire400,
                            testTag = "share_image_${message.id}",
                            onClick = { onShareImage(generatedImageFile.absolutePath, message.text) },
                        )
                        ImageActionPill(
                            icon = Icons.Rounded.Edit,
                            label = "Hindura",
                            tint = Cyan400,
                            testTag = "edit_image_${message.id}",
                            onClick = { onEditImage(generatedImageFile.absolutePath) },
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                if (!isUser && richMedia != null && richMedia.images.isNotEmpty()) {
                    InlineStoryWithPhotos(
                        text = message.text,
                        photos = richMedia.images,
                        textColor = if (isError) Rose400 else MaterialTheme.colorScheme.onSurface,
                        messageId = message.id,
                        onOpenPhoto = onPreviewWebPhoto,
                    )
                } else {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (isError) Rose400 else MaterialTheme.colorScheme.onSurface,
                    )
                }

                // Tool call trace badges
                if (message.toolCalls.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        message.toolCalls.forEach { trace ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Emerald900.copy(alpha = 0.7f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        1.dp,
                                        Emerald400.copy(alpha = 0.35f),
                                        RoundedCornerShape(8.dp),
                                    ),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Build,
                                        contentDescription = null,
                                        tint = Emerald400,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = trace,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Emerald400,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                if (richMedia != null && (richMedia.articles.isNotEmpty() || richMedia.videoSearchUrl.isNotBlank() || (isUser && richMedia.images.isNotEmpty()))) {
                    Spacer(modifier = Modifier.height(10.dp))
                    RichMediaBubbleSection(
                        media = richMedia,
                        messageId = message.id,
                        includePhotos = isUser,
                        onOpenPhoto = onPreviewWebPhoto,
                    )
                }

                // Extracted copyable code blocks (excluding internal rich media block)
                val visibleCodeBlocks = remember(message.codeBlocks) {
                    message.codeBlocks.filter { it["language"] != RICH_MEDIA_BLOCK_LANGUAGE }
                }
                if (visibleCodeBlocks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        visibleCodeBlocks.forEach { block ->
                            val lang = block["language"].orEmpty().ifBlank { "code" }
                            val code = block["code"].orEmpty()
                            CodeSnippetCard(
                                language = lang,
                                code = code,
                                onCopy = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText(lang, code))
                                },
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (!isUser && !isError && message.text.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Obsidian800,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { onToggleSpeak() }
                                .testTag("speak_message_${message.id}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = if (isSpeaking) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = if (isSpeaking) "Stop reading" else "Read aloud",
                                    tint = if (isSpeaking) Rose400 else Cyan400,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = if (isSpeaking) "Hagarika" else "Soma",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSpeaking) Rose400 else Cyan400,
                                )
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val (statusIcon, statusTint, statusText) = when (message.status) {
                            "queued_offline" -> Triple(Icons.Rounded.Schedule, Amber400, stringResource(R.string.status_queued_offline))
                            "error" -> Triple(Icons.Rounded.ErrorOutline, Rose400, stringResource(R.string.status_error))
                            else -> Triple(Icons.Rounded.DoneAll, Sapphire400, stringResource(R.string.status_synced))
                        }
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = statusText,
                            tint = statusTint,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusTint,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeSnippetCard(
    language: String,
    code: String,
    onCopy: () -> Unit,
) {
    var copied by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Obsidian950,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Obsidian800)
                    .padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = Sapphire400,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = language.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Sapphire400,
                    )
                }
                IconButton(
                    onClick = {
                        onCopy()
                        copied = true
                    },
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = if (copied) stringResource(R.string.copied) else stringResource(R.string.copy_code),
                        tint = if (copied) Emerald400 else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                text = code,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
            )
        }
    }
}

@Composable
private fun ImageActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: androidx.compose.ui.graphics.Color,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Obsidian800,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .border(1.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
            .clickable { onClick() }
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
            )
        }
    }
}

@Composable
private fun ImageGeneratingBubble() {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Obsidian850,
        modifier = Modifier.border(1.dp, Cyan400.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = Cyan400,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Iriko irakora ifoto ya AI...",
                    style = MaterialTheme.typography.labelLarge,
                    color = Cyan400,
                )
                Text(
                    text = "Bishobora gufata amasegonda 30 kugeza kuri 60.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FullScreenImagePreviewDialog(
    imagePath: String,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Obsidian950.copy(alpha = 0.96f))
                .padding(16.dp),
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .testTag("close_image_preview_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close preview",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            AsyncImage(
                model = File(imagePath),
                contentDescription = "Full size AI image",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp)),
            )
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ImageActionPill(
                    icon = Icons.Rounded.Download,
                    label = "Bika",
                    tint = Emerald400,
                    testTag = "preview_save_image",
                    onClick = onSave,
                )
                ImageActionPill(
                    icon = Icons.Rounded.Share,
                    label = "Sangira",
                    tint = Sapphire400,
                    testTag = "preview_share_image",
                    onClick = onShare,
                )
                ImageActionPill(
                    icon = Icons.Rounded.Edit,
                    label = "Hindura",
                    tint = Cyan400,
                    testTag = "preview_edit_image",
                    onClick = onEdit,
                )
            }
        }
    }
}

@Composable
private fun ThinkingIndicatorBubble(modelLabel: String) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Obsidian850,
        modifier = Modifier.border(1.dp, Sapphire400.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = Cyan400,
            )
            Text(
                text = "$modelLabel is architecting & running tools...",
                style = MaterialTheme.typography.bodySmall,
                color = Cyan400,
            )
        }
    }
}

@Composable
fun ErrorNotice(message: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Rose900,
        modifier = modifier.border(1.dp, Rose400.copy(alpha = 0.4f), RoundedCornerShape(14.dp)),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = Rose400,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = Rose400,
            )
        }
    }
}
