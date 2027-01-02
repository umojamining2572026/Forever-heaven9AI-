package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.example.audio.DolphinVoiceEngine
import com.example.data.AgentModelOption
import com.example.data.AiConversation
import com.example.data.AiMessage
import com.example.data.UiState
import com.example.ui.theme.Amber400
import com.example.ui.theme.GptAccentGreen
import com.example.ui.theme.GptBorder
import com.example.ui.theme.GptBubbleUser
import com.example.ui.theme.GptCanvas
import com.example.ui.theme.GptSendBg
import com.example.ui.theme.GptSendIcon
import com.example.ui.theme.GptSurface
import com.example.ui.theme.GptTextMuted
import com.example.ui.theme.GptTextPrimary
import com.example.ui.theme.GptTextSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.Rose400
import com.example.ui.theme.Rose900
import java.io.File
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun ConsoleTab(
    conversationsState: UiState<List<AiConversation>>,
    activeConversationId: String?,
    messagesState: UiState<List<AiMessage>>,
    selectedModel: AgentModelOption,
    isOnline: Boolean,
    agentThinking: Boolean,
    streamingMessageText: String? = null,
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
    onStopGeneration: () -> Unit = onCancelActiveTask,
    onRegenerateMessage: (String) -> Unit = {},
    onOpenHome: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    onApproveConfirmation: () -> Unit = {},
    onDenyConfirmation: () -> Unit = {},
    onSubmitClarification: (String) -> Unit = {},
    onDismissClarification: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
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
    var drawerOpen by remember { mutableStateOf(false) }
    var showAttachmentSheet by remember { mutableStateOf(false) }
    var showToolsSheet by remember { mutableStateOf(false) }
    var showPermissionsDialog by remember { mutableStateOf(false) }
    var speakingMessageId by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    BackHandler(enabled = drawerOpen) {
        drawerOpen = false
    }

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

    val launchVoiceInput = {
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
        Unit
    }

    val launchWebSearch = {
        val query = input.trim().ifBlank { "Dolphin AI" }
        val searchUri = Uri.parse("https://www.google.com/search?q=${Uri.encode(query)}")
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, searchUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
        Unit
    }

    val conversations = (conversationsState as? UiState.Success)?.data.orEmpty()
    val messages = (messagesState as? UiState.Success)?.data.orEmpty()
    val hasStreaming = !streamingMessageText.isNullOrBlank()
    val showScrollToBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible < total - 2
        }
    }

    LaunchedEffect(messages.size, agentThinking, imageGenerating, streamingMessageText?.length) {
        val target = messages.size + (if (hasStreaming || agentThinking || imageGenerating) 0 else -1)
        if (target >= 0 && messages.isNotEmpty()) {
            listState.animateScrollToItem(target.coerceAtMost(maxOf(0, listState.layoutInfo.totalItemsCount - 1)))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GptCanvas),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
        ) {
            ChatGptTopBar(
                selectedModel = selectedModel,
                modelMenuExpanded = modelMenuExpanded,
                onToggleModelMenu = { modelMenuExpanded = it },
                onSelectModel = onSelectModel,
                onOpenDrawer = { drawerOpen = true },
                onNewSession = onNewSession,
                isOnline = isOnline,
            )

            // Messages viewport
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(GptCanvas),
            ) {
                when {
                    messagesState is UiState.Loading -> {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center),
                            color = GptTextPrimary,
                            strokeWidth = 2.dp,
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

                    messages.isEmpty() && !imageGenerating && !agentThinking && !hasStreaming -> {
                        ChatGptEmptyState(
                            onPickPrompt = { starter -> input = starter },
                            onStartImageMode = { imageMode = true },
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 24.dp),
                        )
                    }

                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 780.dp)
                                .align(Alignment.TopCenter),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            items(messages, key = { it.id }) { msg ->
                                val isSpeaking = speakingMessageId == msg.id
                                ChatGptMessageItem(
                                    message = msg,
                                    isSpeaking = isSpeaking,
                                    isBusy = agentThinking || imageGenerating,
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
                                            if (!started) speakingMessageId = null
                                        }
                                    },
                                    onRegenerate = { onRegenerateMessage(msg.id) },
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

                            if (hasStreaming) {
                                item(key = "streaming_assistant") {
                                    StreamingAssistantBubble(text = streamingMessageText.orEmpty())
                                }
                            } else if (agentThinking) {
                                item(key = "thinking") {
                                    ChatGptThinkingDots()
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

                // Floating scroll-to-bottom button just like ChatGPT
                androidx.compose.animation.AnimatedVisibility(
                    visible = showScrollToBottom && messages.isNotEmpty(),
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(150)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = GptSurface,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(38.dp)
                            .border(1.dp, GptBorder, CircleShape)
                            .clickable {
                                scope.launch {
                                    val lastIdx = maxOf(0, listState.layoutInfo.totalItemsCount - 1)
                                    listState.animateScrollToItem(lastIdx)
                                }
                            }
                            .testTag("scroll_to_bottom_button"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowDownward,
                                contentDescription = "Scroll to latest message",
                                tint = GptTextPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // Bottom floating ChatGPT pill composer
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GptCanvas)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AnimatedVisibility(visible = activeAgentPlan != null) {
                    activeAgentPlan?.let { plan ->
                        AutonomousPhaseProgressBanner(
                            plan = plan,
                            onCancel = onCancelActiveTask,
                            modifier = Modifier
                                .widthIn(max = 780.dp)
                                .padding(bottom = 8.dp),
                        )
                    }
                }
                AnimatedVisibility(visible = pendingConfirmation != null) {
                    pendingConfirmation?.let { req ->
                        SecurityConfirmationCard(
                            request = req,
                            onApprove = onApproveConfirmation,
                            onDeny = onDenyConfirmation,
                            modifier = Modifier
                                .widthIn(max = 780.dp)
                                .padding(bottom = 8.dp),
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
                            modifier = Modifier
                                .widthIn(max = 780.dp)
                                .padding(bottom = 8.dp),
                        )
                    }
                }

                val hasAttachment = attachedImageUri != null || !editSourceFilePath.isNullOrBlank()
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

                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = GptBubbleUser,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 780.dp)
                        .border(1.dp, GptBorder.copy(alpha = 0.65f), RoundedCornerShape(28.dp)),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Attached image preview inside pill
                        if (hasAttachment) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 8.dp, top = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AsyncImage(
                                    model = attachedImageUri ?: editSourceFilePath?.let { File(it) },
                                    contentDescription = "Attached photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(1.dp, GptBorder, RoundedCornerShape(12.dp)),
                                )
                                Text(
                                    text = if (imageMode) "Ifoto yo guhindura" else "Ifoto yafashwe",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = GptTextSecondary,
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
                                        tint = GptTextSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }

                        // Active AI Image mode chip inside pill
                        AnimatedVisibility(visible = imageMode) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 10.dp, top = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = GptSurface,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable { imageMode = false }
                                        .testTag("console_image_mode_button"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoFixHigh,
                                            contentDescription = "Image mode active",
                                            tint = GptAccentGreen,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Text(
                                            text = "Ifoto AI (${selectedAspect.label})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = GptTextPrimary,
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Turn off image mode",
                                            tint = GptTextSecondary,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // Main ChatGPT composer row: [+]  [Ask anything...]  [Mic] [Send/Stop/Voice]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 4.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            IconButton(
                                onClick = { showAttachmentSheet = true },
                                modifier = Modifier.testTag("console_attach_photo_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Add attachment or tools",
                                    tint = GptTextPrimary,
                                    modifier = Modifier.size(24.dp),
                                )
                            }

                            TextField(
                                value = input,
                                onValueChange = { input = it },
                                placeholder = {
                                    Text(
                                        text = when {
                                            imageMode -> "Sobanura ifoto ushaka..."
                                            hasAttachment -> "Baza ibijanye n'iyi foto..."
                                            !isOnline -> "Offline — andika ubutumwa..."
                                            else -> "Baza ikibazo cose..."
                                        },
                                        color = GptTextSecondary,
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                },
                                maxLines = 5,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { submitPrompt() }),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                    focusedTextColor = GptTextPrimary,
                                    unfocusedTextColor = GptTextPrimary,
                                    cursorColor = GptTextPrimary,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("console_prompt_input"),
                            )

                            when {
                                busy -> {
                                    IconButton(
                                        onClick = { onStopGeneration() },
                                        modifier = Modifier.testTag("stop_generation_button"),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(GptSendBg),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Stop,
                                                contentDescription = "Stop generating",
                                                tint = GptSendIcon,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }

                                canSend -> {
                                    IconButton(
                                        onClick = submitPrompt,
                                        modifier = Modifier.testTag("console_send_button"),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(GptSendBg),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = if (imageMode) Icons.Rounded.AutoFixHigh else Icons.Rounded.ArrowUpward,
                                                contentDescription = if (imageMode) "Generate AI image" else stringResource(R.string.send),
                                                tint = GptSendIcon,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        }
                                    }
                                }

                                else -> {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = launchVoiceInput,
                                            modifier = Modifier.testTag("console_mic_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Mic,
                                                contentDescription = "Speak prompt",
                                                tint = GptTextPrimary,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = launchVoiceInput,
                                            modifier = Modifier.testTag("console_voice_button"),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(GptSendBg),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.GraphicEq,
                                                    contentDescription = "Voice conversation",
                                                    tint = GptSendIcon,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Dolphin AI irashobora gukora amakosa. Suzuma amakuru ahambaye.",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = GptTextMuted,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // Slide-over ChatGPT-style history sidebar drawer
        ChatGptHistoryDrawer(
            visible = drawerOpen,
            conversations = conversations,
            activeConversationId = activeConversationId,
            onSelectConversation = onSelectConversation,
            onDeleteConversation = onDeleteConversation,
            onNewSession = onNewSession,
            onClose = { drawerOpen = false },
            onOpenHome = onOpenHome,
            onOpenSettings = onOpenSettings,
            onOpenPermissions = { showPermissionsDialog = true },
        )
    }

    if (showAttachmentSheet) {
        ChatGptAttachmentSheet(
            imageMode = imageMode,
            selectedAspect = selectedAspect,
            onDismiss = { showAttachmentSheet = false },
            onAttachPhoto = {
                photoPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onToggleImageMode = { imageMode = !imageMode },
            onSelectAspect = { selectedAspect = it },
            onVoiceInput = launchVoiceInput,
            onWebSearch = launchWebSearch,
            onOpenTools = { showToolsSheet = true },
            onOpenPermissions = { showPermissionsDialog = true },
        )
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

    if (showPermissionsDialog) {
        GrantAllPermissionsDialog(
            onDismiss = { showPermissionsDialog = false },
        )
    }
}

@Composable
private fun ChatGptEmptyState(
    onPickPrompt: (String) -> Unit,
    onStartImageMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.widthIn(max = 460.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text(
            text = "Nshobora kugufasha iki?",
            style = MaterialTheme.typography.headlineSmall.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.3).sp,
            ),
            color = GptTextPrimary,
            textAlign = TextAlign.Center,
        )

        // Minimal two-row quick action pills like ChatGPT home
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GptQuickStarterPill(
                    icon = Icons.Rounded.AutoFixHigh,
                    label = "Kora ifoto",
                    tint = GptAccentGreen,
                    testTag = "empty_start_image_mode",
                    onClick = onStartImageMode,
                )
                GptQuickStarterPill(
                    icon = Icons.Rounded.Public,
                    label = "Amakuru",
                    tint = GptTextPrimary,
                    testTag = "empty_news_starter",
                    onClick = { onPickPrompt("Amakuru agezweho y'uyu munsi") },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GptQuickStarterPill(
                    icon = Icons.Rounded.SmartToy,
                    label = "Sobanura",
                    tint = GptTextPrimary,
                    testTag = "empty_explain_starter",
                    onClick = { onPickPrompt("Sobanura iby'umubumbe wa Mars") },
                )
                GptQuickStarterPill(
                    icon = Icons.Rounded.Build,
                    label = "WhatsApp",
                    tint = GptTextPrimary,
                    testTag = "empty_phone_starter",
                    onClick = { onPickPrompt("Fungura WhatsApp") },
                )
            }
        }
    }
}

@Composable
private fun GptQuickStarterPill(
    icon: ImageVector,
    label: String,
    tint: Color,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = GptSurface,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .border(1.dp, GptBorder, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = GptTextPrimary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ChatGptMessageItem(
    message: AiMessage,
    isSpeaking: Boolean,
    isBusy: Boolean,
    onToggleSpeak: () -> Unit,
    onRegenerate: () -> Unit,
    onPreviewImage: (String) -> Unit,
    onPreviewWebPhoto: (WebPhotoItem) -> Unit,
    onSaveImage: (String) -> Unit,
    onShareImage: (String, String) -> Unit,
    onEditImage: (String) -> Unit,
) {
    val isUser = message.role == "user"
    val isError = message.status == "error"
    val context = LocalContext.current
    val richMedia = remember(message.codeBlocks) {
        RichMediaPayload.fromCodeBlocks(message.codeBlocks)
    }
    var copied by remember { mutableStateOf(false) }

    if (isUser) {
        // Right-aligned soft charcoal ChatGPT user pill
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End,
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = GptBubbleUser,
                modifier = Modifier.widthIn(max = 310.dp),
            ) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 23.sp),
                    color = GptTextPrimary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                )
            }
            if (message.status == "queued_offline") {
                Row(
                    modifier = Modifier.padding(top = 4.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = "Queued offline",
                        tint = Amber400,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = stringResource(R.string.status_queued_offline),
                        style = MaterialTheme.typography.labelSmall,
                        color = Amber400,
                    )
                }
            }
        }
        return
    }

    // Full-width borderless ChatGPT assistant response
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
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
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, GptBorder, RoundedCornerShape(16.dp))
                    .clickable { onPreviewImage(generatedImageFile.absolutePath) }
                    .testTag("generated_image_${message.id}"),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ImageActionPill(
                    icon = Icons.Rounded.Download,
                    label = "Bika",
                    testTag = "save_image_${message.id}",
                    onClick = { onSaveImage(generatedImageFile.absolutePath) },
                )
                ImageActionPill(
                    icon = Icons.Rounded.Share,
                    label = "Sangira",
                    testTag = "share_image_${message.id}",
                    onClick = { onShareImage(generatedImageFile.absolutePath, message.text) },
                )
                ImageActionPill(
                    icon = Icons.Rounded.Edit,
                    label = "Hindura",
                    testTag = "edit_image_${message.id}",
                    onClick = { onEditImage(generatedImageFile.absolutePath) },
                )
            }
        }

        if (isError) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Rose900,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Rose400.copy(alpha = 0.4f), RoundedCornerShape(14.dp)),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = "Error",
                        tint = Rose400,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Rose400,
                    )
                }
            }
        } else if (richMedia != null && richMedia.images.isNotEmpty()) {
            InlineStoryWithPhotos(
                text = message.text,
                photos = richMedia.images,
                textColor = GptTextPrimary,
                messageId = message.id,
                onOpenPhoto = onPreviewWebPhoto,
            )
        } else if (message.text.isNotBlank()) {
            ChatGptMarkdownText(
                text = message.text,
                textColor = GptTextPrimary,
            )
        }

        if (message.toolCalls.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                message.toolCalls.forEach { trace ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = GptSurface,
                        modifier = Modifier.border(1.dp, GptBorder, RoundedCornerShape(999.dp)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Build,
                                contentDescription = null,
                                tint = GptAccentGreen,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = trace,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = GptTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        if (richMedia != null && (richMedia.articles.isNotEmpty() || richMedia.videoSearchUrl.isNotBlank())) {
            RichMediaBubbleSection(
                media = richMedia,
                messageId = message.id,
                includePhotos = false,
                onOpenPhoto = onPreviewWebPhoto,
            )
        }

        val visibleCodeBlocks = remember(message.codeBlocks) {
            message.codeBlocks.filter { it["language"] != RICH_MEDIA_BLOCK_LANGUAGE }
        }
        visibleCodeBlocks.forEach { block ->
            val lang = block["language"].orEmpty().ifBlank { "code" }
            val code = block["code"].orEmpty()
            GptCodeBlock(
                language = lang,
                code = code,
                onCopy = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText(lang, code))
                },
            )
        }

        // Authentic ChatGPT subtle action row below every assistant reply
        if (message.text.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                IconButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Dolphin AI", message.text))
                        copied = true
                    },
                    modifier = Modifier.testTag("copy_message_${message.id}"),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = if (copied) "Copied" else "Copy message",
                        tint = if (copied) GptAccentGreen else GptTextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }

                IconButton(
                    onClick = onToggleSpeak,
                    modifier = Modifier.testTag("speak_message_${message.id}"),
                ) {
                    Icon(
                        imageVector = if (isSpeaking) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = if (isSpeaking) "Stop reading" else "Read aloud",
                        tint = if (isSpeaking) Rose400 else GptTextSecondary,
                        modifier = Modifier.size(19.dp),
                    )
                }

                if (!isBusy) {
                    IconButton(
                        onClick = onRegenerate,
                        modifier = Modifier.testTag("regenerate_message_${message.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Regenerate response",
                            tint = GptTextSecondary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }

                IconButton(
                    onClick = {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, message.text)
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(sendIntent, "Sangira"))
                        }
                    },
                    modifier = Modifier.testTag("share_message_${message.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Share response",
                        tint = GptTextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamingAssistantBubble(text: String) {
    val pulse = rememberInfiniteTransition(label = "streamCursor")
    val alpha by pulse.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(450), RepeatMode.Reverse),
        label = "cursorAlpha",
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ChatGptMarkdownText(
            text = text,
            textColor = GptTextPrimary,
        )
        Box(
            modifier = Modifier
                .size(10.dp)
                .alpha(alpha)
                .clip(CircleShape)
                .background(GptTextPrimary),
        )
    }
}

@Composable
private fun ChatGptThinkingDots() {
    val transition = rememberInfiniteTransition(label = "thinkingDot")
    val alpha by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(550), RepeatMode.Reverse),
        label = "dotAlpha",
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(vertical = 8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .alpha(alpha)
                .clip(CircleShape)
                .background(GptTextPrimary),
        )
        Text(
            text = "Iriko iratekereza...",
            style = MaterialTheme.typography.bodyMedium,
            color = GptTextSecondary,
        )
    }
}

@Composable
private fun ImageActionPill(
    icon: ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = GptSurface,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .border(1.dp, GptBorder, RoundedCornerShape(999.dp))
            .clickable { onClick() }
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = GptTextPrimary,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = GptTextPrimary,
            )
        }
    }
}

@Composable
private fun ImageGeneratingBubble() {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = GptSurface,
        modifier = Modifier.border(1.dp, GptBorder, RoundedCornerShape(16.dp)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = GptTextPrimary,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Iriko irakora ifoto ya AI...",
                    style = MaterialTheme.typography.labelLarge,
                    color = GptTextPrimary,
                )
                Text(
                    text = "Bishobora gufata amasegonda make.",
                    style = MaterialTheme.typography.bodySmall,
                    color = GptTextSecondary,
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
                .background(GptCanvas.copy(alpha = 0.98f))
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
                    tint = GptTextPrimary,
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
                    testTag = "preview_save_image",
                    onClick = onSave,
                )
                ImageActionPill(
                    icon = Icons.Rounded.Share,
                    label = "Sangira",
                    testTag = "preview_share_image",
                    onClick = onShare,
                )
                ImageActionPill(
                    icon = Icons.Rounded.Edit,
                    label = "Hindura",
                    testTag = "preview_edit_image",
                    onClick = onEdit,
                )
            }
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
