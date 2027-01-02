package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agent.DolphinAccessibilityService
import com.example.ai.AgentClarifierAndLearner
import com.example.ai.AgentExecutionPhase
import com.example.ai.AgentTaskPlan
import com.example.ai.AgentTaskPriority
import com.example.ai.AgentTaskRunner
import com.example.ai.AgentTaskStatus
import com.example.ai.AgentTaskStep
import com.example.ai.AgentToolId
import com.example.ai.AgentToolRegistry
import com.example.ai.AiImageGenerator
import com.example.ai.AutonomousTaskManager
import com.example.ai.ChatIntentDetector
import com.example.ai.ClarificationPrompt
import com.example.ai.ForeverHeavenAgent
import com.example.ai.GeneratedImageAspect
import com.example.ai.NewsAndMediaClient
import com.example.ai.PendingConfirmationRequest
import com.example.ai.PhoneAiAgentExecutor
import com.example.ai.RenderBackendClient
import com.example.ai.RichMediaPayload
import com.example.ai.SimpleMathEvaluator
import com.example.ai.StepExecutionOutcome
import com.example.auth.AgentExecutionLogStore
import com.example.auth.SafeFileValidator
import com.example.data.AgentModelOption
import com.example.data.AppSettings
import com.example.data.AppSettingsStore
import com.example.data.AiConversation
import com.example.data.AiMessage
import com.example.data.AutomationTask
import com.example.data.CodeModule
import com.example.data.DailyAction
import com.example.data.DailyActionStatus
import com.example.data.DailyActionType
import com.example.data.DirectChat
import com.example.data.DirectMessage
import com.example.data.DolphinMemoryStore
import com.example.data.NetworkMonitor
import com.example.diagnostics.OwnerDiagnosticsHelper
import com.example.diagnostics.PerformanceMonitor
import com.example.data.PhoneDirectoryEntry
import com.example.data.PlannerPreferences
import com.example.data.PlannerPreferencesStore
import com.example.data.StoryProject
import com.example.data.StoryProjectStatus
import com.example.data.TaskStatus
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.data.WorkspaceRepository
import com.example.learn.GradeResult
import com.example.learn.LearningCoachClient
import com.example.learn.LearningCourse
import com.example.learn.LearningLevel
import com.example.learn.LearningReminderPrefs
import com.example.learn.LearningState
import com.example.learn.LearningStore
import com.example.learn.PracticeSession
import com.example.music.DolphinMusicPlayer
import com.example.music.MusicPlayerState
import com.example.music.PhoneMusicRepository
import com.example.music.PhoneSong
import com.example.music.YouTubeSearchClient
import com.example.overlay.DolphinNotificationStore
import com.example.overlay.DolphinOverlayService
import com.example.planner.AppCommandLauncher
import com.example.planner.DailyPlannerNotifications
import com.example.planner.DailyPlannerScheduler
import com.example.planner.ParsedContactAction
import com.example.planner.PhoneActionLauncher
import com.example.planner.PhoneSettingsController
import com.example.planner.SocialAppActionHelper
import com.example.social.SocialBackendClient
import com.example.studio.CinematicMp4Renderer
import com.example.studio.RogFilmConfig
import com.example.studio.SoundtrackMood
import com.example.studio.StoryMovieAgent
import com.example.studio.VideoAspectPreset
import com.example.ui.screens.StudioPipelineState
import java.io.File
import java.net.UnknownHostException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val TAG = "WorkspaceViewModel"
private const val STOP_TIMEOUT_MS = 5000L
private const val LOCAL_USER_ID = "local_owner"

@OptIn(ExperimentalCoroutinesApi::class)
class WorkspaceViewModel(
    private val appContext: Context,
    private val repository: WorkspaceRepository,
    private val agent: ForeverHeavenAgent,
    val backendClient: RenderBackendClient,
    private val networkMonitor: NetworkMonitor,
    private val prefsStore: PlannerPreferencesStore,
    private val appSettingsStore: AppSettingsStore,
) : ViewModel() {

    val appSettings: StateFlow<AppSettings> = appSettingsStore.settings

    val currentUserId: String = LOCAL_USER_ID

    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = networkMonitor.isCurrentlyOnline(),
        )

    private val _selectedModel = MutableStateFlow(
        AgentModelOption.fromId(appSettingsStore.current().defaultAiModelId)
    )
    val selectedModel: StateFlow<AgentModelOption> = _selectedModel.asStateFlow()

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _activeDirectChatId = MutableStateFlow<String?>(null)
    val activeDirectChatId: StateFlow<String?> = _activeDirectChatId.asStateFlow()

    private val _agentThinking = MutableStateFlow(false)
    val agentThinking: StateFlow<Boolean> = _agentThinking.asStateFlow()

    private val _streamingMessageText = MutableStateFlow<String?>(null)
    val streamingMessageText: StateFlow<String?> = _streamingMessageText.asStateFlow()

    private val _imageGenerating = MutableStateFlow(false)
    val imageGenerating: StateFlow<Boolean> = _imageGenerating.asStateFlow()

    private var activeChatJob: Job? = null
    private var activeStreamingConvId: String? = null

    private val imageGenerator = AiImageGenerator(backendClient)
    private val newsMediaClient = NewsAndMediaClient(backendClient)

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    @Volatile
    private var autonomousStopRequested = false

    val agentTaskPlans: StateFlow<List<AgentTaskPlan>> = AutonomousTaskManager.plans
    val activeAgentPlan: StateFlow<AgentTaskPlan?> = AutonomousTaskManager.activePlan
    val pendingTaskConfirmation: StateFlow<PendingConfirmationRequest?> = AutonomousTaskManager.pendingConfirmation

    private val _pendingClarification = MutableStateFlow<ClarificationPrompt?>(null)
    val pendingClarification: StateFlow<ClarificationPrompt?> = _pendingClarification.asStateFlow()
    private var pendingClarificationAttachmentUri: Uri? = null
    private var pendingConfirmedEmail: Triple<String, String, String>? = null
    private var pendingConfirmedConversationId: String? = null

    fun stopAutonomousPhoneTask() {
        autonomousStopRequested = true
        AutonomousTaskManager.cancelAllActiveTasks(appContext, reason = "Yahagaritswe na Stop")
        AutonomousTaskManager.setLiveBannerPlan(null)
        _agentThinking.value = false
        _bannerMessage.value = "Ndiriko ndahagarika igikorwa ca AI..."
    }

    fun dismissClarification() {
        _pendingClarification.value = null
        pendingClarificationAttachmentUri = null
    }

    fun submitClarificationReply(reply: String) {
        val pending = _pendingClarification.value ?: return
        val attachment = pendingClarificationAttachmentUri
        _pendingClarification.value = null
        pendingClarificationAttachmentUri = null
        val combined = "${pending.originalPrompt}: ${reply.trim()}".trim()
        dispatchAiPrompt(combined, attachment, bypassClarification = true)
    }

    fun respondToPendingConfirmation(approved: Boolean) {
        val pending = AutonomousTaskManager.pendingConfirmation.value
        val emailTriple = pendingConfirmedEmail
        val convId = pendingConfirmedConversationId ?: _activeConversationId.value
        AutonomousTaskManager.confirmPendingAuthorization(
            context = appContext,
            approved = approved,
            stepExecutor = { _, _, toolId, _ ->
                if (toolId == AgentToolId.EMAIL_OPERATIONS && emailTriple != null) {
                    val (to, subject, body) = emailTriple
                    pendingConfirmedEmail = null
                    val res = AgentToolRegistry.openEmailComposerDraft(
                        context = appContext,
                        recipientEmail = to,
                        subject = subject,
                        body = body,
                        taskId = pending?.planId ?: "email",
                    )
                    res.fold(
                        onSuccess = { msg ->
                            StepExecutionOutcome(succeeded = true, verified = true, summary = msg)
                        },
                        onFailure = { err ->
                            StepExecutionOutcome(
                                succeeded = false,
                                verified = false,
                                errorDetail = err.localizedMessage ?: "Failed to open email draft",
                            )
                        },
                    )
                } else {
                    StepExecutionOutcome(succeeded = true, verified = true, summary = "Confirmed & completed")
                }
            },
        )
        if (!convId.isNullOrBlank()) {
            viewModelScope.launch {
                val reportMsg = if (approved) {
                    if (emailTriple != null) {
                        "Wemeje igikorwa (${pending?.toolId?.title ?: "Email"}). App ya Email yafunguwe kuri ${emailTriple.first} kugira urungike ubutumwa."
                    } else {
                        "Wemeje igikorwa: ${pending?.stepTitle.orEmpty()}."
                    }
                } else {
                    pendingConfirmedEmail = null
                    "Wanze ko igikorwa gikorwa: ${pending?.stepTitle.orEmpty()}. Nta butumwa bwasohotse."
                }
                repository.addAiMessage(
                    conversationId = convId,
                    role = "assistant",
                    text = reportMsg,
                    status = "delivered",
                    model = "Dolphin Security Gate",
                )
            }
        }
    }

    fun launchMultiTaskGoal(goal: String, priority: AgentTaskPriority = AgentTaskPriority.HIGH) {
        val clean = goal.trim()
        if (clean.isEmpty()) return
        val onlineNow = isOnline.value
        val result = AutonomousTaskManager.launchAutonomousExecution(
            context = appContext,
            goal = clean,
            language = appSettings.value.appLanguage,
            priority = priority,
            backendClient = backendClient,
            isOnline = onlineNow,
            stepExecutor = { _, step, toolId, _ ->
                executeModularStep(step.title, toolId, onlineNow)
            },
        )
        result.onSuccess {
            _bannerMessage.value = "Igikorwa '${clean.take(40)}' catanguye (${priority.label})."
        }.onFailure { err ->
            _bannerMessage.value = err.localizedMessage ?: "Iki gikorwa gisanzwe kiriko kirakorwa."
        }
    }

    fun resumeAgentPlan(planId: String) {
        val plan = AutonomousTaskManager.plans.value.firstOrNull { it.id == planId } ?: return
        launchMultiTaskGoal(plan.goal, plan.priority)
    }

    private suspend fun executeModularStep(
        stepTitle: String,
        toolId: AgentToolId,
        onlineNow: Boolean,
    ): StepExecutionOutcome {
        return when (toolId) {
            AgentToolId.CALENDAR_REMINDER -> {
                AgentToolRegistry.openCalendarEventDraft(appContext, stepTitle).fold(
                    onSuccess = { StepExecutionOutcome(succeeded = true, verified = true, summary = it) },
                    onFailure = { StepExecutionOutcome(succeeded = false, errorDetail = it.localizedMessage ?: "Calendar unavailable") },
                )
            }
            AgentToolId.PHONE_FUNCTIONS, AgentToolId.APP_NAVIGATION, AgentToolId.PRODUCTIVITY_TOOLS -> {
                val res = PhoneAiAgentExecutor.executePhoneGoal(
                    context = appContext,
                    rawPrompt = stepTitle,
                    settingsStore = appSettingsStore,
                    socialClient = socialClient,
                    isOnline = onlineNow,
                    language = appSettings.value.appLanguage,
                )
                StepExecutionOutcome(
                    succeeded = res.plan.overallStatus == AgentTaskStatus.COMPLETED,
                    verified = res.plan.overallStatus == AgentTaskStatus.COMPLETED,
                    summary = res.replyText,
                    errorDetail = if (res.plan.overallStatus == AgentTaskStatus.FAILED) res.replyText else "",
                )
            }
            AgentToolId.SCREEN_CONTROL -> {
                if (!DolphinAccessibilityService.isRunning()) {
                    StepExecutionOutcome(succeeded = false, errorDetail = "Accessibility Service ntabwo ifunguye.")
                } else {
                    val res = PhoneAiAgentExecutor.executePhoneGoal(
                        context = appContext,
                        rawPrompt = stepTitle,
                        settingsStore = appSettingsStore,
                        socialClient = socialClient,
                        isOnline = onlineNow,
                        language = appSettings.value.appLanguage,
                    )
                    StepExecutionOutcome(
                        succeeded = res.plan.overallStatus == AgentTaskStatus.COMPLETED,
                        verified = res.plan.overallStatus == AgentTaskStatus.COMPLETED,
                        summary = res.replyText,
                    )
                }
            }
            else -> {
                val reply = buildSmartOfflineReply(stepTitle)
                if (reply != null) {
                    StepExecutionOutcome(succeeded = true, verified = true, summary = reply)
                } else if (!onlineNow) {
                    StepExecutionOutcome(
                        succeeded = false,
                        errorDetail = "Nta internet iriho kugira nkore '${stepTitle.take(40)}'.",
                        recoverable = true,
                    )
                } else {
                    val aiResp = agent.runAutonomousTurn(
                        userId = LOCAL_USER_ID,
                        history = emptyList(),
                        prompt = stepTitle,
                        modelOption = _selectedModel.value,
                        preferredLanguage = appSettings.value.appLanguage,
                        memoryContext = DolphinMemoryStore.buildContextPrompt(appContext, stepTitle),
                        autoModelRouting = appSettings.value.autoModelRouting,
                        streamingEnabled = false,
                    )
                    StepExecutionOutcome(
                        succeeded = aiResp.text.isNotBlank(),
                        verified = aiResp.text.isNotBlank(),
                        summary = aiResp.text,
                        recoverable = false,
                    )
                }
            }
        }
    }

    private var pendingContactAction: ParsedContactAction? = null
    private val _requestContactsPermissionEvent = MutableStateFlow(0)
    val requestContactsPermissionEvent: StateFlow<Int> = _requestContactsPermissionEvent.asStateFlow()

    private val _contactSearchState = MutableStateFlow<UiState<PhoneDirectoryEntry?>?>(null)
    val contactSearchState: StateFlow<UiState<PhoneDirectoryEntry?>?> = _contactSearchState.asStateFlow()

    private val _phoneSaving = MutableStateFlow(false)
    val phoneSaving: StateFlow<Boolean> = _phoneSaving.asStateFlow()

    val plannerPrefs: StateFlow<PlannerPreferences> = prefsStore.preferences

    private val _planningInProgress = MutableStateFlow(false)
    val planningInProgress: StateFlow<Boolean> = _planningInProgress.asStateFlow()

    private val _executingActionId = MutableStateFlow<String?>(null)
    val executingActionId: StateFlow<String?> = _executingActionId.asStateFlow()

    val socialClient = SocialBackendClient(backendClient)
    private val storyMovieAgent = StoryMovieAgent(backendClient)
    private val learningStore = LearningStore(appContext)
    private val learningCoach = LearningCoachClient(backendClient)
    val learningState: StateFlow<LearningState> = learningStore.state

    private val _learningLessonLoading = MutableStateFlow(false)
    val learningLessonLoading: StateFlow<Boolean> = _learningLessonLoading.asStateFlow()

    private val _learningQuizLoading = MutableStateFlow(false)
    val learningQuizLoading: StateFlow<Boolean> = _learningQuizLoading.asStateFlow()

    private val _learningGrading = MutableStateFlow(false)
    val learningGrading: StateFlow<Boolean> = _learningGrading.asStateFlow()

    private val _learningTutorLoading = MutableStateFlow(false)
    val learningTutorLoading: StateFlow<Boolean> = _learningTutorLoading.asStateFlow()

    private val _activePractice = MutableStateFlow<PracticeSession?>(null)
    val activePractice: StateFlow<PracticeSession?> = _activePractice.asStateFlow()

    private val _lastOpenGrade = MutableStateFlow<GradeResult?>(null)
    val lastOpenGrade: StateFlow<GradeResult?> = _lastOpenGrade.asStateFlow()

    private val _lastAwardedXp = MutableStateFlow<Int?>(null)
    val lastAwardedXp: StateFlow<Int?> = _lastAwardedXp.asStateFlow()

    private val _tutorReply = MutableStateFlow<String?>(null)
    val tutorReply: StateFlow<String?> = _tutorReply.asStateFlow()

    private val _studioPipeline = MutableStateFlow(StudioPipelineState())
    val studioPipeline: StateFlow<StudioPipelineState> = _studioPipeline.asStateFlow()

    private val musicPlayer = com.example.music.DolphinMusicPlayerHolder.get(appContext)
    val musicPlayerState: StateFlow<MusicPlayerState> = musicPlayer.state

    private val _phoneSongs = MutableStateFlow<List<PhoneSong>>(emptyList())
    val phoneSongs: StateFlow<List<PhoneSong>> = _phoneSongs.asStateFlow()

    private val _phoneSongsLoading = MutableStateFlow(false)
    val phoneSongsLoading: StateFlow<Boolean> = _phoneSongsLoading.asStateFlow()

    private val _backendTestStatus = MutableStateFlow<String?>(null)
    val backendTestStatus: StateFlow<String?> = _backendTestStatus.asStateFlow()

    private val _backendTesting = MutableStateFlow(false)
    val backendTesting: StateFlow<Boolean> = _backendTesting.asStateFlow()

    fun testRenderBackendUrl(candidateUrl: String) {
        if (_backendTesting.value) return
        viewModelScope.launch {
            _backendTesting.value = true
            _backendTestStatus.value = null
            try {
                val result = backendClient.checkHealth(candidateUrl)
                result.onSuccess { msg ->
                    _backendTestStatus.value = msg
                }.onFailure { e ->
                    _backendTestStatus.value = e.localizedMessage ?: "Ntivyakunze guhura na server."
                }
            } finally {
                _backendTesting.value = false
            }
        }
    }

    private val dispatchingQueuedIds = mutableSetOf<String>()
    private val executingDailyActionIds = mutableSetOf<String>()

    private fun <T> Flow<T>.toUiState(label: String): StateFlow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Error observing $label", error)
                emit(UiState.Error(error.localizedMessage ?: "Failed to load $label"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading,
            )

    val userProfile: StateFlow<UiState<UserProfile?>> =
        repository.observeUserProfile().toUiState("profile")

    val conversations: StateFlow<UiState<List<AiConversation>>> =
        repository.observeConversations().toUiState("conversations")

    val activeMessages: StateFlow<UiState<List<AiMessage>>> =
        _activeConversationId.flatMapLatest { convId ->
            if (convId.isNullOrBlank()) flowOf(emptyList())
            else repository.observeMessages(convId)
        }.toUiState("messages")

    val modules: StateFlow<UiState<List<CodeModule>>> =
        repository.observeModules().toUiState("modules")

    val tasks: StateFlow<UiState<List<AutomationTask>>> =
        repository.observeTasks().toUiState("tasks")

    val dailyActions: StateFlow<UiState<List<DailyAction>>> =
        repository.observeDailyActions().toUiState("daily plan")

    val storyProjects: StateFlow<UiState<List<StoryProject>>> =
        repository.observeStoryProjects().toUiState("story studio")

    val directChats: StateFlow<UiState<List<DirectChat>>> =
        repository.observeDirectChats().toUiState("direct chats")

    val activeDirectMessages: StateFlow<UiState<List<DirectMessage>>> =
        _activeDirectChatId.flatMapLatest { chatId ->
            if (chatId.isNullOrBlank()) flowOf(emptyList())
            else repository.observeDirectMessages(chatId)
        }.toUiState("direct messages")

    init {
        DailyPlannerNotifications.ensureChannels(appContext)
        DailyPlannerScheduler.syncDailySchedules(appContext, prefsStore.current())

        viewModelScope.launch {
            repository.ensureUserProfile()
        }

        viewModelScope.launch(Dispatchers.IO) {
            AutonomousTaskManager.refreshFromDisk(appContext)
            SafeFileValidator.pruneOldUploads(appContext)
        }

        if (PhoneMusicRepository.hasAudioPermission(appContext)) {
            refreshPhoneSongs()
        }

        viewModelScope.launch {
            conversations.collect { state ->
                if (state is UiState.Success && _activeConversationId.value == null && state.data.isNotEmpty()) {
                    _activeConversationId.value = state.data.first().id
                }
            }
        }

        viewModelScope.launch {
            isOnline.collect { online ->
                if (online) {
                    val convId = _activeConversationId.value
                    val state = activeMessages.value
                    if (convId != null && state is UiState.Success) {
                        val queued = state.data.filter {
                            it.role == "user" && it.status == "queued_offline" && !dispatchingQueuedIds.contains(it.id)
                        }
                        queued.forEach { msg ->
                            dispatchingQueuedIds.add(msg.id)
                            runAgentForPrompt(convId, state.data, msg.text, msg.id)
                        }
                    }
                    executeDueAiActions()
                }
            }
        }
    }

    fun selectModel(option: AgentModelOption) {
        _selectedModel.value = option
        appSettingsStore.update { it.copy(defaultAiModelId = option.modelId) }
    }

    fun updateAppSettings(transform: (AppSettings) -> AppSettings) {
        appSettingsStore.update(transform)
        _selectedModel.value = AgentModelOption.fromId(appSettingsStore.current().defaultAiModelId)
    }

    fun setCustomAppPhoto(uri: Uri) {
        viewModelScope.launch {
            appSettingsStore.setCustomPhotoFromUri(uri)
                .onSuccess {
                    _bannerMessage.value = "Ifoto y'imbere ya porogaramu yahinduwe!"
                }
                .onFailure { e ->
                    _bannerMessage.value = e.localizedMessage ?: "Ntivyakunze guhindura ifoto."
                }
        }
    }

    fun resetCustomAppPhoto() {
        appSettingsStore.resetCustomPhoto()
        _bannerMessage.value = "Ifoto yasubijwe ku ya mbere."
    }

    fun resetAllAppSettings() {
        appSettingsStore.resetAllDefaults()
        _selectedModel.value = AgentModelOption.HYDROGEN
        _bannerMessage.value = "Settings zose zasubijwe ku ntangiriro."
    }

    fun selectConversation(conversationId: String) {
        _activeConversationId.value = conversationId
    }

    fun createNewSession() {
        viewModelScope.launch {
            val currentCount = (conversations.value as? UiState.Success)?.data?.size ?: 0
            repository.createConversation(
                title = "Session ${currentCount + 1}",
                preview = "Ready for autonomous commands.",
            ).onSuccess { newId ->
                _activeConversationId.value = newId
            }.onFailure { e ->
                _bannerMessage.value = e.localizedMessage ?: "Unable to create session."
            }
        }
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            repository.deleteConversation(conversationId).onSuccess {
                if (_activeConversationId.value == conversationId) {
                    val remaining = (conversations.value as? UiState.Success)?.data
                        ?.filter { it.id != conversationId }
                    _activeConversationId.value = remaining?.firstOrNull()?.id
                }
            }.onFailure { e ->
                _bannerMessage.value = e.localizedMessage ?: "Unable to delete session."
            }
        }
    }

    fun sendAiPrompt(rawPrompt: String, attachmentUri: Uri? = null) {
        dispatchAiPrompt(rawPrompt, attachmentUri, bypassClarification = false)
    }

    private fun dispatchAiPrompt(rawPrompt: String, attachmentUri: Uri?, bypassClarification: Boolean) {
        val text = rawPrompt.trim()
        if ((text.isEmpty() && attachmentUri == null) || _agentThinking.value) return

        // Always learn explicit owner behavioral instructions in long-term memory
        AgentClarifierAndLearner.capturePersistentInstructionIfPresent(appContext, text)

        if (!bypassClarification && attachmentUri == null) {
            val clarification = AgentClarifierAndLearner.analyzeClarificationNeed(
                prompt = text,
                hasAttachment = false,
                preferredLanguage = appSettings.value.appLanguage,
            )
            if (clarification != null) {
                pendingClarificationAttachmentUri = null
                _pendingClarification.value = clarification
                return
            }
        }

        // Check Facebook photo fetch vs share/profile upload BEFORE image generation
        val isFbPhotosFetch = attachmentUri == null && PhoneAiAgentExecutor.isFacebookPhotosFetchCommand(text)
        val isFbPhotoShare = !isFbPhotosFetch && SocialAppActionHelper.isFacebookPhotoShareCommand(text)
        if (!isFbPhotoShare && !isFbPhotosFetch) {
            // Route natural-language image requests directly to image creation (e.g. "Nkorera ifoto mpagaze kumubumbe wisi")
            val autoImagePrompt = ChatIntentDetector.extractImageGenerationPrompt(
                rawText = text,
                hasAttachment = attachmentUri != null,
            )
            if (autoImagePrompt != null) {
                val defaultAspect = GeneratedImageAspect.entries.firstOrNull {
                    it.wireValue == appSettings.value.defaultImageAspect
                } ?: GeneratedImageAspect.SQUARE
                generateChatImage(
                    rawPrompt = autoImagePrompt,
                    aspect = defaultAspect,
                    sourceUri = attachmentUri,
                )
                return
            }
        }

        viewModelScope.launch {
            var targetConvId = _activeConversationId.value
            val isNewConv = targetConvId.isNullOrBlank()
            val displayPrompt = when {
                attachmentUri != null && text.isBlank() -> "[Ifoto] Sobanura iyi foto."
                attachmentUri != null -> "[Ifoto] $text"
                else -> text
            }
            if (targetConvId.isNullOrBlank()) {
                val createResult = repository.createConversation(
                    title = displayPrompt.take(40),
                    preview = displayPrompt.take(120),
                )
                targetConvId = createResult.getOrNull() ?: run {
                    _bannerMessage.value = createResult.exceptionOrNull()?.localizedMessage
                        ?: "Failed to create session."
                    return@launch
                }
                _activeConversationId.value = targetConvId
            }

            if (attachmentUri != null) {
                val mime = runCatching { appContext.contentResolver.getType(attachmentUri) }.getOrNull().orEmpty()
                if (!mime.startsWith("image/")) {
                    val safeCheck = SafeFileValidator.validateAndCopyToSandbox(appContext, attachmentUri)
                    if (safeCheck.isFailure) {
                        val errMsg = safeCheck.exceptionOrNull()?.localizedMessage ?: "Iyi dosiye ntiyemewe kubera umutekano."
                        repository.addAiMessage(
                            conversationId = targetConvId,
                            role = "assistant",
                            text = "Security guard yahagaritse iyi dosiye: $errMsg",
                            status = "delivered",
                            model = "Dolphin Security Guard",
                        )
                        return@launch
                    }
                }
            }

            val detectedTool = AgentToolRegistry.selectToolForStep(text, hasImageAttachment = attachmentUri != null)
            val isCalendarToolRequest = attachmentUri == null &&
                detectedTool == AgentToolId.CALENDAR_REMINDER &&
                !text.contains("?") &&
                text.length >= 6
            val emailMatch = if (attachmentUri == null && detectedTool == AgentToolId.EMAIL_OPERATIONS) {
                Regex("[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}").find(text)?.value
            } else null

            val isDownloadFirst = attachmentUri == null && !isFbPhotoShare && !isFbPhotosFetch &&
                AppCommandLauncher.isDownloadOrVidmateCommand(text)
            val musicQuery = if (attachmentUri == null && !isFbPhotoShare && !isFbPhotosFetch && !isDownloadFirst &&
                !isCalendarToolRequest && emailMatch == null &&
                !PhoneAiAgentExecutor.isPhoneRelatedCommand(text)
            ) {
                PhoneMusicRepository.extractMusicQuery(text)
            } else null
            val isPhoneAgentTask = attachmentUri == null && !isFbPhotoShare && musicQuery == null &&
                !isCalendarToolRequest && emailMatch == null &&
                (isFbPhotosFetch || isDownloadFirst || PhoneAiAgentExecutor.isPhoneRelatedCommand(text))
            val newsQuery = if (attachmentUri == null && !isFbPhotoShare && musicQuery == null &&
                !isCalendarToolRequest && emailMatch == null && !isPhoneAgentTask
            ) {
                ChatIntentDetector.extractNewsQuery(text)
            } else null

            val online = isOnline.value
            val handledLocally = isFbPhotoShare || musicQuery != null || isPhoneAgentTask || isCalendarToolRequest || emailMatch != null
            val msgStatus = if (online || handledLocally) "sent" else "queued_offline"
            val existingHistory = (activeMessages.value as? UiState.Success)?.data.orEmpty()
            val updateTitle = if (isNewConv || existingHistory.isEmpty()) displayPrompt.take(44) else null

            val userMsgId = repository.addAiMessage(
                conversationId = targetConvId,
                role = "user",
                text = displayPrompt,
                status = msgStatus,
                updateConversationTitle = updateTitle,
            ).getOrElse { e ->
                _bannerMessage.value = e.localizedMessage ?: "Failed to save message."
                return@launch
            }

            if (isCalendarToolRequest) {
                val calRes = AgentToolRegistry.openCalendarEventDraft(appContext, title = text.take(90))
                val reply = calRes.getOrElse { it.localizedMessage ?: "Calendar ntishobora gufungurwa ubu." }
                repository.addAiMessage(
                    conversationId = targetConvId,
                    role = "assistant",
                    text = reply,
                    status = "delivered",
                    model = "Dolphin Calendar",
                    toolCalls = listOf("calendar_reminder"),
                )
                return@launch
            }

            if (emailMatch != null) {
                pendingConfirmedEmail = Triple(emailMatch, "DOLPHIN AI 10", text)
                pendingConfirmedConversationId = targetConvId
                AutonomousTaskManager.launchAutonomousExecution(
                    context = appContext,
                    goal = "Send email draft to $emailMatch",
                    language = appSettings.value.appLanguage,
                    priority = AgentTaskPriority.HIGH,
                    backendClient = backendClient,
                    isOnline = online,
                    allowDuplicate = true,
                    stepExecutor = { _, _, _, _ -> StepExecutionOutcome(succeeded = true, summary = "Email draft ready") },
                )
                repository.addAiMessage(
                    conversationId = targetConvId,
                    role = "assistant",
                    text = "Rindira gato: emera mu gikarata kiri hasi kugira mfungure email kuri **$emailMatch**.",
                    status = "delivered",
                    model = "Dolphin Security Gate",
                    toolCalls = listOf("email_operations"),
                )
                return@launch
            }

            if (isFbPhotoShare) {
                val replyText = if (attachmentUri != null) {
                    val res = SocialAppActionHelper.sharePhotoToFacebook(appContext, attachmentUri, "")
                    _bannerMessage.value = res.replyText.take(120)
                    res.replyText
                } else {
                    "Fyonda akamenyetso k'ifoto (Gallery) hepfo utore ifoto ushaka, hama wongere uvuge ngo \"ukira iyi foto uyishire kuri Facebook / profile\"."
                }
                repository.addAiMessage(
                    conversationId = targetConvId,
                    role = "assistant",
                    text = replyText,
                    status = "delivered",
                    model = "Dolphin Social",
                )
                return@launch
            }

            if (isPhoneAgentTask) {
                autonomousStopRequested = false
                _agentThinking.value = true
                val liveTrackId = "live_${UUID.randomUUID().toString().take(8)}"
                fun pushPhase(phase: AgentExecutionPhase, detail: String) {
                    AutonomousTaskManager.setLiveBannerPlan(
                        AgentTaskPlan(
                            id = liveTrackId,
                            goal = text,
                            phase = phase,
                            priority = AgentTaskPriority.HIGH,
                            phaseDetail = detail,
                            steps = listOf(AgentTaskStep(order = 1, title = text, status = AgentTaskStatus.IN_PROGRESS)),
                        )
                    )
                }
                var fellThroughToChat = false
                try {
                    pushPhase(AgentExecutionPhase.PLANNING, "Irimo gutegura igikorwa ca terefone...")
                    pushPhase(AgentExecutionPhase.EXECUTING, "Irimo gukoresha ibikoresho vy'imbere...")
                    val agentResult = PhoneAiAgentExecutor.executePhoneGoal(
                        context = appContext,
                        rawPrompt = text,
                        settingsStore = appSettingsStore,
                        socialClient = socialClient,
                        isOnline = online,
                        language = appSettings.value.appLanguage,
                    )
                    AgentExecutionLogStore.append(
                        context = appContext,
                        taskId = agentResult.plan.id,
                        stepTitle = text,
                        toolId = agentResult.toolCalls.firstOrNull() ?: "phone_agent",
                        permissionState = if (agentResult.needsContactsPermission) "missing_contacts" else "granted",
                        confirmationState = "safe_auto",
                        outcome = if (agentResult.plan.overallStatus == AgentTaskStatus.COMPLETED) "completed" else agentResult.plan.overallStatus.wireValue,
                        detail = agentResult.replyText.take(160),
                    )
                    val wasUnhandledLocal = agentResult.toolCalls == listOf("local_agent") &&
                        agentResult.plan.overallStatus == com.example.ai.AgentTaskStatus.FAILED
                    val needsToggleFollowThrough =
                        com.example.planner.PhoneSettingsController.wantsScreenToggleFollowThrough(text) &&
                            com.example.agent.DolphinAccessibilityService.isRunning() &&
                            online
                    if (needsToggleFollowThrough) {
                        pushPhase(AgentExecutionPhase.EXECUTING, "Autonomous Screen Agent iriko irakora...")
                        kotlinx.coroutines.delay(950L)
                        val langDir = languageDirectiveForChat(appSettings.value.appLanguage)
                        val loopResult = com.example.agent.DolphinAutonomousLoop.runGoal(
                            context = appContext,
                            goal = text,
                            settingsStore = appSettingsStore,
                            backendClient = backendClient,
                            languageDirective = langDir,
                            isCancelled = { autonomousStopRequested },
                            onProgress = { _, _, statusText ->
                                pushPhase(AgentExecutionPhase.EXECUTING, statusText)
                                _bannerMessage.value = statusText
                            },
                        )
                        pushPhase(AgentExecutionPhase.VERIFYING, "Kugenzura ko vyagenze neza...")
                        _bannerMessage.value = loopResult.summary.take(120)
                        repository.addAiMessage(
                            conversationId = targetConvId,
                            role = "assistant",
                            text = loopResult.summary,
                            status = "delivered",
                            model = "Dolphin AI Screen Agent",
                            toolCalls = (agentResult.toolCalls + "autonomous_screen_agent").distinct(),
                        )
                    } else if (wasUnhandledLocal && online && com.example.agent.DolphinAccessibilityService.isRunning()) {
                        pushPhase(AgentExecutionPhase.EXECUTING, "Autonomous Screen Agent iriko irakora...")
                        val langDir = languageDirectiveForChat(appSettings.value.appLanguage)
                        val loopResult = com.example.agent.DolphinAutonomousLoop.runGoal(
                            context = appContext,
                            goal = text,
                            settingsStore = appSettingsStore,
                            backendClient = backendClient,
                            languageDirective = langDir,
                            isCancelled = { autonomousStopRequested },
                            onProgress = { _, _, statusText ->
                                pushPhase(AgentExecutionPhase.EXECUTING, statusText)
                                _bannerMessage.value = statusText
                            },
                        )
                        pushPhase(AgentExecutionPhase.VERIFYING, "Kugenzura ko vyagenze neza...")
                        _bannerMessage.value = loopResult.summary.take(120)
                        repository.addAiMessage(
                            conversationId = targetConvId,
                            role = "assistant",
                            text = loopResult.summary,
                            status = "delivered",
                            model = "Dolphin AI Screen Agent",
                            toolCalls = listOf("autonomous_screen_agent"),
                        )
                    } else if (wasUnhandledLocal && online) {
                        fellThroughToChat = true
                    } else {
                        pushPhase(AgentExecutionPhase.VERIFYING, "Kugenzura ibyakozwe...")
                        if (agentResult.needsContactsPermission && agentResult.pendingContactAction != null) {
                            pendingContactAction = agentResult.pendingContactAction
                            _requestContactsPermissionEvent.value += 1
                        }
                        _bannerMessage.value = agentResult.replyText.take(120)
                        val codeBlocks = if (agentResult.returnedPhotos.isNotEmpty()) {
                            listOf(RichMediaPayload(images = agentResult.returnedPhotos).toCodeBlockMap())
                        } else {
                            emptyList()
                        }
                        repository.addAiMessage(
                            conversationId = targetConvId,
                            role = "assistant",
                            text = agentResult.replyText,
                            status = "delivered",
                            model = "Dolphin AI Agent (${agentResult.plan.overallStatus.displayLabel})",
                            toolCalls = agentResult.toolCalls,
                            codeBlocks = codeBlocks,
                        )
                    }
                } finally {
                    AutonomousTaskManager.refreshFromDisk(appContext)
                    _agentThinking.value = false
                }
                if (!fellThroughToChat) return@launch
            }

            // Route any natural screen/multi-step hands-free phone request directly to the AI Screen Agent!
            val isAutonomousScreenGoal = attachmentUri == null && !isFbPhotoShare && musicQuery == null && newsQuery == null &&
                !isCalendarToolRequest && emailMatch == null &&
                (com.example.agent.DolphinScreenAgent.isMultiStepAutonomousGoal(text) ||
                    com.example.agent.DolphinScreenAgent.isScreenContextRequest(text))
            if (isAutonomousScreenGoal && online) {
                if (!com.example.agent.DolphinAccessibilityService.isRunning()) {
                    val msg = "Kugira AI igenzure telefone yawe kandi ifyonde kumabuto ubwayo, cana \"Dolphin AI Eyes & Hands\" muri Settings → Accessibility hama wongere umbwire."
                    _bannerMessage.value = msg.take(120)
                    repository.addAiMessage(
                        conversationId = targetConvId,
                        role = "assistant",
                        text = msg,
                        status = "delivered",
                        model = "Dolphin AI Screen Agent",
                    )
                    return@launch
                }
                autonomousStopRequested = false
                _agentThinking.value = true
                AutonomousTaskManager.setLiveBannerPlan(
                    AgentTaskPlan(
                        goal = text,
                        phase = AgentExecutionPhase.EXECUTING,
                        priority = AgentTaskPriority.HIGH,
                        phaseDetail = "Screen Agent iriko irakora...",
                        steps = listOf(AgentTaskStep(order = 1, title = text, status = AgentTaskStatus.IN_PROGRESS)),
                    )
                )
                try {
                    val langDir = languageDirectiveForChat(appSettings.value.appLanguage)
                    val loopResult = com.example.agent.DolphinAutonomousLoop.runGoal(
                        context = appContext,
                        goal = text,
                        settingsStore = appSettingsStore,
                        backendClient = backendClient,
                        languageDirective = langDir,
                        isCancelled = { autonomousStopRequested },
                        onProgress = { _, _, statusText -> _bannerMessage.value = statusText },
                    )
                    _bannerMessage.value = loopResult.summary.take(120)
                    repository.addAiMessage(
                        conversationId = targetConvId,
                        role = "assistant",
                        text = loopResult.summary,
                        status = "delivered",
                        model = "Dolphin AI Screen Agent",
                        toolCalls = listOf("autonomous_screen_agent"),
                    )
                } finally {
                    AutonomousTaskManager.refreshFromDisk(appContext)
                    _agentThinking.value = false
                }
                return@launch
            }

            if (musicQuery != null) {
                handleMusicCommandFromChat(targetConvId, musicQuery, text)
                return@launch
            }

            if (!online) {
                _bannerMessage.value = "Queued offline. Will auto-execute when internet returns."
                return@launch
            }

            if (newsQuery != null) {
                handleNewsCommandFromChat(targetConvId, newsQuery)
                return@launch
            }

            val attachedBitmap = attachmentUri?.let { decodeAttachmentBitmap(it) }
            runAgentForPrompt(
                conversationId = targetConvId,
                history = existingHistory,
                prompt = text.ifBlank { "Describe and analyze this image clearly." },
                userMessageId = userMsgId,
                attachedImage = attachedBitmap,
            )
        }
    }

    private fun languageDirectiveForChat(appLanguage: String): String = when (appLanguage.lowercase(java.util.Locale.ROOT)) {
        "fr" -> "French (unless the user wrote in another language, then match their language)"
        "en" -> "English (unless the user wrote in another language, then match their language)"
        "sw" -> "Swahili (unless the user wrote in another language, then match their language)"
        "auto" -> "the exact same language the user just wrote in (default to Kirundi if unclear)"
        else -> "natural Kirundi (unless the user wrote in another language, then match their language)"
    }

    fun onContactsPermissionResult(granted: Boolean) {
        val pending = pendingContactAction
        pendingContactAction = null
        if (!granted) {
            _bannerMessage.value = "Uruhusha rwa Contacts rwanse. Urashobora kurwemerera muri Social tab."
            return
        }
        if (pending == null) {
            _bannerMessage.value = "Uruhusha rwa Contacts rwemerewe!"
            return
        }
        viewModelScope.launch {
            val res = SocialAppActionHelper.executeContactAction(appContext, pending)
            _bannerMessage.value = res.replyText.take(120)
            val convId = _activeConversationId.value
            if (!convId.isNullOrBlank()) {
                repository.addAiMessage(
                    conversationId = convId,
                    role = "assistant",
                    text = res.replyText,
                    status = "delivered",
                    model = "Dolphin Call",
                )
            }
        }
    }

    private fun handleFacebookNewsCommand(
        conversationId: String,
        online: Boolean,
    ) {
        viewModelScope.launch {
            _agentThinking.value = true
            try {
                DolphinNotificationStore.hydrate(appContext)
                val fbNotifs = DolphinNotificationStore.notifications.value.filter {
                    val key = it.appKey.lowercase()
                    val pkg = it.packageName.lowercase()
                    key == "facebook" || key == "messenger" || pkg.contains("facebook") || pkg.contains("orca")
                }.take(6)

                val sb = StringBuilder()
                if (online) {
                    val analytics = socialClient.fetchFacebookAnalytics().getOrNull()
                    if (analytics != null && analytics.connected) {
                        sb.append("Amakuru yo kuri paji yawe ya Facebook **${analytics.pageName}** (${analytics.followers} followers, ${analytics.likes} likes, ${analytics.comments} comments, ${analytics.shares} shares):\n")
                        if (analytics.recentPosts.isNotEmpty()) {
                            analytics.recentPosts.take(4).forEachIndexed { idx, post ->
                                val preview = post.message.ifBlank { "(Post/Video)" }.take(120)
                                sb.append("${idx + 1}. $preview — Likes: ${post.likes}, Comments: ${post.comments}\n")
                            }
                        } else {
                            sb.append("• Nta posts nshasha zihari ubu.\n")
                        }
                        sb.append("\n")
                    }
                }

                var openedFb = false
                if (fbNotifs.isNotEmpty()) {
                    sb.append("Ubutumwa n'amakuru bishasha vyinjiye kuri Facebook / Messenger:\n")
                    fbNotifs.forEachIndexed { idx, n ->
                        sb.append("${idx + 1}. **${n.senderTitle}** (${n.appLabel}): ${n.messageText.take(120)}\n")
                    }
                } else if (sb.isEmpty()) {
                    sb.append("Sinabonye ubutumwa bushasha bwa Facebook mu vyinjiye kuri iyi telefone ubu (canke paji ntirahuza na server). Ndagufunguriye Facebook kugira uyirabe neza!")
                    SocialAppActionHelper.openFacebookApp(appContext)
                    openedFb = true
                }

                if (!openedFb && fbNotifs.isEmpty()) {
                    SocialAppActionHelper.openFacebookApp(appContext)
                }

                repository.addAiMessage(
                    conversationId = conversationId,
                    role = "assistant",
                    text = sb.toString().trim(),
                    status = "delivered",
                    model = "Dolphin Social",
                )
            } finally {
                _agentThinking.value = false
            }
        }
    }

    private fun handleNewsCommandFromChat(
        conversationId: String,
        newsQuery: String,
    ) {
        viewModelScope.launch {
            _agentThinking.value = true
            try {
                val newsResult = newsMediaClient.fetchNewsWithMedia(
                    query = newsQuery,
                    preferredLanguage = appSettings.value.appLanguage,
                )
                val blocks = if (!newsResult.media.isEmpty()) {
                    listOf(newsResult.media.toCodeBlockMap())
                } else {
                    emptyList()
                }
                repository.addAiMessage(
                    conversationId = conversationId,
                    role = "assistant",
                    text = ChatIntentDetector.sanitizeHumanReply(newsResult.summary),
                    status = "delivered",
                    model = newsResult.modelUsed,
                    codeBlocks = blocks,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "News fetch failed", e)
                repository.addAiMessage(
                    conversationId = conversationId,
                    role = "assistant",
                    text = "Sinashoboye kuronka amakuru agezweho ubu: ${e.localizedMessage ?: "Suzuma internet."}",
                    status = "error",
                )
            } finally {
                _agentThinking.value = false
            }
        }
    }

    fun generateChatImage(
        rawPrompt: String,
        aspect: GeneratedImageAspect,
        sourceUri: Uri? = null,
        sourceFilePath: String? = null,
    ) {
        val text = rawPrompt.trim()
        val hasSource = sourceUri != null || !sourceFilePath.isNullOrBlank()
        if ((text.isEmpty() && !hasSource) || _agentThinking.value || _imageGenerating.value) return

        viewModelScope.launch {
            var targetConvId = _activeConversationId.value
            val isNewConv = targetConvId.isNullOrBlank()
            val displayPrompt = if (hasSource) {
                "[Hindura Ifoto · ${aspect.label}] ${text.ifBlank { "Enhance photo" }}"
            } else {
                "[Ifoto AI · ${aspect.label}] $text"
            }

            if (targetConvId.isNullOrBlank()) {
                val createResult = repository.createConversation(
                    title = displayPrompt.take(40),
                    preview = displayPrompt.take(120),
                )
                targetConvId = createResult.getOrNull() ?: run {
                    _bannerMessage.value = createResult.exceptionOrNull()?.localizedMessage
                        ?: "Failed to create session."
                    return@launch
                }
                _activeConversationId.value = targetConvId
            }

            val existingHistory = (activeMessages.value as? UiState.Success)?.data.orEmpty()
            val updateTitle = if (isNewConv || existingHistory.isEmpty()) displayPrompt.take(44) else null

            repository.addAiMessage(
                conversationId = targetConvId,
                role = "user",
                text = displayPrompt,
                status = if (isOnline.value) "sent" else "error",
                updateConversationTitle = updateTitle,
            )

            if (!isOnline.value) {
                repository.addAiMessage(
                    conversationId = targetConvId,
                    role = "assistant",
                    text = "Gukora ifoto ya AI bikeneye internet. Subira ugerageze umaze kuronka umuyoboro.",
                    status = "error",
                )
                return@launch
            }

            _imageGenerating.value = true
            var sourceBitmap: Bitmap? = null
            try {
                sourceBitmap = when {
                    sourceUri != null -> decodeAttachmentBitmap(sourceUri)
                    !sourceFilePath.isNullOrBlank() -> withContext(Dispatchers.IO) {
                        runCatching {
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(sourceFilePath, bounds)
                            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                            var sampleSize = 1
                            val longest = maxOf(bounds.outWidth, bounds.outHeight)
                            while (longest / sampleSize > 1024) sampleSize *= 2
                            BitmapFactory.decodeFile(
                                sourceFilePath,
                                BitmapFactory.Options().apply { inSampleSize = sampleSize },
                            )
                        }.getOrNull()
                    }
                    else -> null
                }

                val generated = imageGenerator.generateOrEditImage(
                    context = appContext,
                    prompt = text,
                    aspect = aspect,
                    sourceImage = sourceBitmap,
                )
                repository.addAiMessage(
                    conversationId = targetConvId,
                    role = "assistant",
                    text = generated.caption,
                    status = "delivered",
                    model = generated.modelUsed,
                    mediaPath = generated.filePath,
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI image generation timed out", e)
                val fallbackPhotos = if (sourceBitmap == null) {
                    runCatching {
                        newsMediaClient.fetchRelatedPhotos(
                            query = text,
                            preferredLanguage = appSettings.value.appLanguage,
                            limit = 3,
                        )
                    }.getOrDefault(emptyList())
                } else emptyList()
                if (fallbackPhotos.isNotEmpty()) {
                    val mediaBlock = RichMediaPayload(images = fallbackPhotos).toCodeBlockMap()
                    repository.addAiMessage(
                        conversationId = targetConvId,
                        role = "assistant",
                        text = "Gukora ifoto ya AI vyatevye, ariko nakuzaniye ifoto nyakuri ya **$text** ivuye kuri Wikipedia / Wikimedia:",
                        status = "delivered",
                        model = "Wikipedia / Wikimedia",
                        codeBlocks = listOf(mediaBlock),
                    )
                } else {
                    repository.addAiMessage(
                        conversationId = targetConvId,
                        role = "assistant",
                        text = "Gukora ifoto vyafashe umwanya muremure (timeout). Subira ugerageze mu masegonda make.",
                        status = "error",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI image generation failed", e)
                val fallbackPhotos = if (sourceBitmap == null) {
                    runCatching {
                        newsMediaClient.fetchRelatedPhotos(
                            query = text,
                            preferredLanguage = appSettings.value.appLanguage,
                            limit = 3,
                        )
                    }.getOrDefault(emptyList())
                } else emptyList()
                if (fallbackPhotos.isNotEmpty()) {
                    val mediaBlock = RichMediaPayload(images = fallbackPhotos).toCodeBlockMap()
                    repository.addAiMessage(
                        conversationId = targetConvId,
                        role = "assistant",
                        text = "Server ya AI ntiyashoboye gukora ifoto nshasha ubu, ariko nakuzaniye ifoto nyakuri ya **$text** ivuye kuri Wikipedia / Wikimedia:",
                        status = "delivered",
                        model = "Wikipedia / Wikimedia",
                        codeBlocks = listOf(mediaBlock),
                    )
                } else {
                    val rawErr = e.localizedMessage ?: e.message ?: "Unknown error"
                    val lower = rawErr.lowercase()
                    val friendlyErr = when {
                        "unable to resolve host" in lower || "no address associated with hostname" in lower ||
                            "failed to connect" in lower || e is java.net.UnknownHostException || e is java.net.ConnectException ->
                            "Internet ya telefone ntiriko irashika kuri server ya Render (DNS / Wi-Fi). Suzuma ko connection ikora neza, hama usubiremwo."
                        "timed out" in lower || "timeout" in lower ->
                            "Server yatevye kwishura mu gukora ifoto (timeout). Subira ugerageze."
                        "gemini-2.5-flash-image-preview" in lower || ("404" in lower && "not_found" in lower) ->
                            "Ntivyakunze gukora ifoto: $rawErr (Server ya Render iracakoresha modele ya kera. Kora Sync to GitHub hama ukore Deploy kuri Render.)"
                        "quota" in lower || "billing" in lower || "429" in lower ||
                            "permission" in lower || "api_key" in lower || "render backend" in lower ->
                            "Ntivyakunze gukora ifoto: $rawErr (Suzuma Render Backend URL muri Settings hamwe na GEMINI_API_KEY kuri server yawe.)"
                        else -> "Ntivyakunze gukora ifoto: $rawErr"
                    }
                    repository.addAiMessage(
                        conversationId = targetConvId,
                        role = "assistant",
                        text = friendlyErr,
                        status = "error",
                    )
                }
            } finally {
                sourceBitmap?.recycle()
                _imageGenerating.value = false
            }
        }
    }

    fun saveGeneratedImageToGallery(imagePath: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                AiImageGenerator.saveToGallery(appContext, imagePath)
            }
            result.onSuccess {
                _bannerMessage.value = "Ifoto yabitswe muri Gallery (Pictures/DolphinAI)."
            }.onFailure { e ->
                _bannerMessage.value = e.localizedMessage ?: "Ntivyakunze kubika ifoto muri Gallery."
            }
        }
    }

    private suspend fun decodeAttachmentBitmap(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sampleSize = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / sampleSize > 1024) sampleSize *= 2
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inSampleSize = sampleSize })
            }
        }.getOrNull()
    }

    fun stopChatGeneration() {
        val job = activeChatJob
        val partial = _streamingMessageText.value?.trim().orEmpty()
        val convId = activeStreamingConvId ?: _activeConversationId.value
        autonomousStopRequested = true
        job?.cancel()
        activeChatJob = null
        activeStreamingConvId = null
        _streamingMessageText.value = null
        _agentThinking.value = false
        if (partial.isNotBlank() && !convId.isNullOrBlank()) {
            viewModelScope.launch {
                repository.addAiMessage(
                    conversationId = convId,
                    role = "assistant",
                    text = "$partial\n\n*(Yahagaritswe)*",
                    status = "delivered",
                    model = _selectedModel.value.modelId,
                )
            }
        }
    }

    fun regenerateMessage(assistantMessageId: String) {
        if (_agentThinking.value || _imageGenerating.value) return
        val convId = _activeConversationId.value ?: return
        val messages = (activeMessages.value as? UiState.Success)?.data.orEmpty()
        val idx = messages.indexOfFirst { it.id == assistantMessageId }
        if (idx <= 0) return
        val prevUser = messages.subList(0, idx).lastOrNull { it.role == "user" } ?: return
        val cleanPrompt = prevUser.text.removePrefix("[Ifoto]").trim()
        if (cleanPrompt.isBlank()) return
        val historyBefore = messages.subList(0, messages.indexOf(prevUser))
        runAgentForPrompt(
            conversationId = convId,
            history = historyBefore,
            prompt = cleanPrompt,
            userMessageId = prevUser.id,
            attachedImage = null,
        )
    }

    private fun runAgentForPrompt(
        conversationId: String,
        history: List<AiMessage>,
        prompt: String,
        userMessageId: String,
        attachedImage: Bitmap? = null,
    ) {
        activeChatJob?.cancel()
        activeStreamingConvId = conversationId
        _streamingMessageText.value = null
        activeChatJob = viewModelScope.launch {
            _agentThinking.value = true
            val streamBuffer = StringBuilder()
            try {
                repository.updateAiMessageStatus(
                    messageId = userMessageId,
                    status = "sent",
                )
                val visualQuery = if (attachedImage == null) {
                    ChatIntentDetector.extractVisualSearchQuery(prompt)
                } else null
                val settingsSnap = appSettings.value
                val memoryContext = DolphinMemoryStore.buildContextPrompt(appContext, prompt)
                val result = agent.runAutonomousTurn(
                    userId = LOCAL_USER_ID,
                    history = history,
                    prompt = prompt,
                    modelOption = _selectedModel.value,
                    attachedImage = attachedImage,
                    preferredLanguage = settingsSnap.appLanguage,
                    includeMedia = visualQuery != null,
                    mediaQuery = visualQuery,
                    memoryContext = memoryContext,
                    autoModelRouting = settingsSnap.autoModelRouting,
                    streamingEnabled = settingsSnap.streamingEnabled,
                    onStreamDelta = { delta ->
                        if (delta.isNotEmpty()) {
                            streamBuffer.append(delta)
                            _streamingMessageText.value = streamBuffer.toString()
                        }
                    },
                )
                val filteredResultImages = if (visualQuery != null) {
                    result.webImages.filter {
                        NewsAndMediaClient.isRelevantPhoto(visualQuery, it.title, it.imageUrl)
                    }
                } else {
                    result.webImages
                }
                val photos = if (filteredResultImages.size >= 3) {
                    filteredResultImages.take(4)
                } else if (visualQuery != null) {
                    val fetched = runCatching {
                        newsMediaClient.fetchRelatedPhotos(
                            query = visualQuery,
                            preferredLanguage = appSettings.value.appLanguage,
                            limit = 4,
                        )
                    }.getOrDefault(emptyList())
                    (filteredResultImages + fetched).distinctBy { it.imageUrl }.take(4)
                } else {
                    filteredResultImages
                }
                val mergedBlocks = if (photos.isNotEmpty()) {
                    val mediaBlock = RichMediaPayload(images = photos).toCodeBlockMap()
                    (result.codeBlocks + mediaBlock).take(10)
                } else {
                    result.codeBlocks
                }
                repository.addAiMessage(
                    conversationId = conversationId,
                    role = "assistant",
                    text = result.text,
                    status = "delivered",
                    model = result.modelUsed,
                    toolCalls = result.toolCalls,
                    codeBlocks = mergedBlocks,
                )
                DolphinMemoryStore.recordConversationMemory(
                    context = appContext,
                    userText = prompt,
                    assistantText = result.text,
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI agent timed out", e)
                PerformanceMonitor.recordNetworkFailure()
                PerformanceMonitor.recordModuleIssue(appContext, "AI Chat", "Request timed out")
                val visualFallback = if (attachedImage == null) {
                    ChatIntentDetector.extractVisualSearchQuery(prompt)?.let { q ->
                        runCatching {
                            newsMediaClient.fetchRelatedPhotos(q, appSettings.value.appLanguage, limit = 3)
                        }.getOrDefault(emptyList())
                    }.orEmpty()
                } else emptyList()
                val localReply = if (appSettings.value.offlineLocalFallbackEnabled) buildSmartOfflineReply(prompt) else null
                when {
                    localReply != null -> {
                        repository.addAiMessage(
                            conversationId = conversationId,
                            role = "assistant",
                            text = localReply,
                            status = "delivered",
                            model = "local-offline",
                        )
                    }
                    visualFallback.isNotEmpty() -> {
                        repository.addAiMessage(
                            conversationId = conversationId,
                            role = "assistant",
                            text = "Server ya AI yatevye kwishura ubu, ariko nakuzaniye aya mafoto ajanye n'ivyo wasavye (Wikipedia / Wikimedia):",
                            status = "delivered",
                            model = "Wikipedia / Wikimedia",
                            codeBlocks = listOf(RichMediaPayload(images = visualFallback).toCodeBlockMap()),
                        )
                    }
                    else -> {
                        repository.addAiMessage(
                            conversationId = conversationId,
                            role = "assistant",
                            text = "Server yatevye kwishura (timeout). Subiramwo mu masegonda make canke uhindure kuri **Gemini 3.5 Flash-Lite** kugira yihute.",
                            status = "error",
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI agent failed", e)
                PerformanceMonitor.recordNetworkFailure()
                val rawErr = e.localizedMessage ?: e.javaClass.simpleName
                val isTimeout = e is java.net.SocketTimeoutException ||
                    rawErr.contains("timed out", ignoreCase = true) ||
                    rawErr.contains("timeout", ignoreCase = true)
                val isDnsOrConnectError = e is java.net.UnknownHostException ||
                    e is java.net.ConnectException ||
                    rawErr.contains("Unable to resolve host", ignoreCase = true) ||
                    rawErr.contains("No address associated with hostname", ignoreCase = true) ||
                    rawErr.contains("Failed to connect", ignoreCase = true)
                PerformanceMonitor.recordModuleIssue(appContext, "AI Chat", rawErr)
                val visualFallback = if (attachedImage == null && isTimeout) {
                    ChatIntentDetector.extractVisualSearchQuery(prompt)?.let { q ->
                        runCatching {
                            newsMediaClient.fetchRelatedPhotos(q, appSettings.value.appLanguage, limit = 3)
                        }.getOrDefault(emptyList())
                    }.orEmpty()
                } else emptyList()
                val localReply = if (appSettings.value.offlineLocalFallbackEnabled) buildSmartOfflineReply(prompt) else null
                when {
                    localReply != null -> {
                        repository.addAiMessage(
                            conversationId = conversationId,
                            role = "assistant",
                            text = localReply,
                            status = "delivered",
                            model = "local-offline",
                        )
                        DolphinMemoryStore.recordConversationMemory(
                            context = appContext,
                            userText = prompt,
                            assistantText = localReply,
                        )
                    }
                    visualFallback.isNotEmpty() -> {
                        repository.addAiMessage(
                            conversationId = conversationId,
                            role = "assistant",
                            text = "Server ya AI yatevye kwishura ubu, ariko nakuzaniye aya mafoto ajanye n'ivyo wasavye (Wikipedia / Wikimedia):",
                            status = "delivered",
                            model = "Wikipedia / Wikimedia",
                            codeBlocks = listOf(RichMediaPayload(images = visualFallback).toCodeBlockMap()),
                        )
                    }
                    isTimeout -> {
                        repository.addAiMessage(
                            conversationId = conversationId,
                            role = "assistant",
                            text = "Server yatevye kwishura (timeout). Subiramwo mu masegonda make canke uhindure kuri **Gemini 3.5 Flash-Lite** kugira yihute.",
                            status = "error",
                        )
                    }
                    isDnsOrConnectError -> {
                        repository.addAiMessage(
                            conversationId = conversationId,
                            role = "assistant",
                            text = "Internet ya telefone ntiriko irashika kuri server ya Render (DNS / Wi-Fi). Suzuma ko Wi-Fi canke data ikora neza, hama usubiremwo.",
                            status = "error",
                        )
                    }
                    else -> {
                        repository.addAiMessage(
                            conversationId = conversationId,
                            role = "assistant",
                            text = "Habaye ikosa mu gusaba AI: $rawErr",
                            status = "error",
                        )
                    }
                }
            } finally {
                attachedImage?.recycle()
                _streamingMessageText.value = null
                activeStreamingConvId = null
                activeChatJob = null
                _agentThinking.value = false
                dispatchingQueuedIds.remove(userMessageId)
            }
        }
    }

    private fun buildSmartOfflineReply(rawPrompt: String): String? {
        val text = rawPrompt.trim()
        val low = text.lowercase(java.util.Locale.ROOT)
        if (text.isBlank()) return null

        // 1. Direct arithmetic expression support offline (e.g. "25 * 4", "100+250", "kubarura 1200 / 4")
        val exprMatch = Regex("(-?\\d+(?:\\.\\d+)?(?:\\s*[+\\-*/]\\s*-?\\d+(?:\\.\\d+)?)+)").find(text)
        if (exprMatch != null) {
            val expr = exprMatch.groupValues[1]
            val calc = runCatching { SimpleMathEvaluator.evaluate(expr) }.getOrNull()
            if (calc != null && !calc.isNaN() && !calc.isInfinite()) {
                val formatted = if (calc % 1.0 == 0.0) calc.toLong().toString() else String.format(java.util.Locale.US, "%.4f", calc).trimEnd('0').trimEnd('.')
                return "Inyishu ya $expr = $formatted"
            }
        }

        // 2. Date / time queries
        if (low.contains("isaha") || low.contains("what time") || low.contains("quelle heure") || low.contains("saa ngapi")) {
            val now = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
            return "Ubu ni isaha $now."
        }
        if (low.contains("itariki") || low.contains("umusi") || low.contains("today") || low.contains("date") || low.contains("aujourd'hui")) {
            val date = java.text.SimpleDateFormat("EEEE, dd MMMM yyyy", java.util.Locale.getDefault()).format(java.util.Date())
            return "Uyu musi ni $date."
        }

        // 3. Battery / storage / network status offline
        if (low.contains("battery") || low.contains("bateri") || low.contains("umuriro") || low.contains("charge")) {
            val health = OwnerDiagnosticsHelper.readDeviceHealth(appContext)
            val chargeLabel = if (health.isCharging) "iriko iracajwa" else "ntiriko iracajwa"
            return "Battery ya telephone iri kuri ${health.batteryPercent}% ($chargeLabel)."
        }
        if (low.contains("storage") || low.contains("ububiko") || low.contains("memoire") || low.contains("space") || low.contains("ram")) {
            val health = OwnerDiagnosticsHelper.readDeviceHealth(appContext)
            return String.format(
                java.util.Locale.US,
                "Storage isigaye: %.1f / %.1f GB · RAM isigaye: %d / %d MB.",
                health.storageFreeGb,
                health.storageTotalGb,
                health.ramFreeMb,
                health.ramTotalMb,
            )
        }

        // 4. Memory recall queries offline
        if (low.contains("wibuka") || low.contains("remember") || low.contains("memory") || low.contains("ivyo twaganiriye") || low.contains("twavuganye")) {
            val mems = DolphinMemoryStore.getAll(appContext).take(6)
            if (mems.isEmpty()) {
                return "Sindabika ibintu vyinshi muri Memory. Komeza kumbwira ivyo ukunda canke ibibazo vyawe, nzobibika vyose."
            }
            val lines = mems.joinToString("\n") { "• [${it.category}] ${it.content}" }
            return "Ego, ndavyibuka! Ngibi ibintu vya vuba nabitse:\n$lines"
        }

        // 5. WhatsApp notifications offline fallback
        if (com.example.planner.SocialAppActionHelper.isWhatsAppInboxReadCommand(text)) {
            com.example.overlay.DolphinNotificationStore.hydrate(appContext)
            val listenerEnabled = com.example.overlay.DolphinPermissionsHelper.isNotificationListenerEnabled(appContext)
            val waNotifs = com.example.overlay.DolphinNotificationStore.notifications.value.filter {
                it.appKey.equals("whatsapp", ignoreCase = true) || it.packageName.contains("whatsapp", ignoreCase = true)
            }.take(8)
            return when {
                waNotifs.isNotEmpty() -> "Ngibi ibintu biheruka kuza kuri WhatsApp yawe:\n" +
                    waNotifs.joinToString("\n") { "• ${it.senderTitle}: ${it.messageText.take(120)}" }
                !listenerEnabled ->
                    "Sinshobora gusoma ubutumwa bwa WhatsApp ubu kuko **Notification Listener** itaremerwa muri Settings."
                else ->
                    "Notification Listener irakora, ariko nta butumwa bushasha bwa WhatsApp burafatwa ubu."
            }
        }

        return null
    }

    // --- MODULES ---

    fun deleteModule(moduleId: String) {
        viewModelScope.launch {
            repository.deleteModule(moduleId).onFailure { e ->
                _bannerMessage.value = e.localizedMessage ?: "Failed to delete module."
            }
        }
    }

    // --- TASKS ---

    fun cycleTaskStatus(task: AutomationTask) {
        val nextStatus = when (TaskStatus.fromWire(task.status)) {
            TaskStatus.QUEUED -> TaskStatus.RUNNING
            TaskStatus.RUNNING -> TaskStatus.COMPLETED
            TaskStatus.COMPLETED -> TaskStatus.QUEUED
            TaskStatus.FAILED -> TaskStatus.QUEUED
        }
        viewModelScope.launch {
            repository.updateAutomationTask(
                userId = LOCAL_USER_ID,
                taskId = task.id,
                status = nextStatus.wireValue,
            ).onFailure { e ->
                _bannerMessage.value = e.localizedMessage ?: "Failed to update task."
            }
        }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            repository.deleteTask(taskId).onFailure { e ->
                _bannerMessage.value = e.localizedMessage ?: "Failed to delete task."
            }
        }
    }

    fun createManualTask(title: String, details: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            repository.createAutomationTask(
                userId = LOCAL_USER_ID,
                title = title,
                status = TaskStatus.QUEUED.wireValue,
                details = details.ifBlank { "Created manually in Tasks Monitor." },
            ).onFailure { e ->
                _bannerMessage.value = e.localizedMessage ?: "Failed to create task."
            }
        }
    }

    // --- LOCAL PHONE & CONTACTS ---

    fun registerMyPhone(rawPhone: String) {
        viewModelScope.launch {
            _phoneSaving.value = true
            val profile = (userProfile.value as? UiState.Success)?.data
            val displayName = profile?.displayName?.ifBlank { "Heaven Architect" } ?: "Heaven Architect"
            repository.registerPhoneNumber(
                displayName = displayName,
                rawPhone = rawPhone,
            ).onSuccess { normalized ->
                _bannerMessage.value = "Saved phone $normalized on this device."
            }.onFailure { e ->
                _bannerMessage.value = e.localizedMessage ?: "Failed to save phone number."
            }
            _phoneSaving.value = false
        }
    }

    fun searchOrAddContact(name: String, rawPhone: String) {
        viewModelScope.launch {
            _contactSearchState.value = UiState.Loading
            repository.addOrOpenLocalContactChat(name, rawPhone)
                .onSuccess { chatId ->
                    _activeDirectChatId.value = chatId
                    _contactSearchState.value = null
                }
                .onFailure { e ->
                    _contactSearchState.value = UiState.Error(e.localizedMessage ?: "Invalid phone number.")
                }
        }
    }

    fun selectDirectChat(chatId: String?) {
        _activeDirectChatId.value = chatId
    }

    fun sendDirectMessage(chat: DirectChat, text: String) {
        viewModelScope.launch {
            val profile = (userProfile.value as? UiState.Success)?.data
            val myName = profile?.displayName?.ifBlank { "Me" } ?: "Me"
            repository.sendDirectMessage(
                chatId = chat.id,
                senderName = myName,
                text = text,
            ).onFailure { e ->
                _bannerMessage.value = e.localizedMessage ?: "Failed to save message."
            }
        }
    }

    // --- EVENING CHECK-IN & DAILY PLAN ---

    fun updatePlannerSchedule(updated: PlannerPreferences) {
        prefsStore.save(updated)
        DailyPlannerScheduler.syncDailySchedules(appContext, updated)
        val eveningLabel = DailyPlannerScheduler.formatTime(updated.eveningHour, updated.eveningMinute)
        val morningLabel = DailyPlannerScheduler.formatTime(updated.morningHour, updated.morningMinute)
        _bannerMessage.value = "Igihe cahinduwe: Umugoroba $eveningLabel · Mugitondo $morningLabel"
    }

    fun sendTestEveningNotification() {
        if (!DailyPlannerNotifications.hasNotificationPermission(appContext)) {
            _bannerMessage.value = "Emera amakuru (Notifications) kugira ikwibutse buri mugoroba."
            return
        }
        DailyPlannerNotifications.showEveningCheckIn(appContext)
        _bannerMessage.value = "Ubutumwa bwo kumugoroba bwarungitswe."
    }

    fun submitEveningPlan(rawInstructions: String) {
        val text = rawInstructions.trim()
        if (text.isEmpty() || _planningInProgress.value) return

        viewModelScope.launch {
            _planningInProgress.value = true
            try {
                val planned = if (isOnline.value) {
                    try {
                        val aiItems = agent.planTomorrowActions(text)
                        if (aiItems.isNotEmpty()) aiItems else agent.parseFallbackActionsOffline(text)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Falling back to offline planner parser", e)
                        agent.parseFallbackActionsOffline(text)
                    }
                } else {
                    agent.parseFallbackActionsOffline(text)
                }

                if (planned.isEmpty()) {
                    _bannerMessage.value = "Andika n'igikorwa kimwe ushaka gukora ejo."
                    return@launch
                }

                repository.saveDailyActions(planned).onSuccess { saved ->
                    prefsStore.saveLastEveningSummary(text)
                    saved.forEach { action ->
                        DailyPlannerScheduler.scheduleAction(appContext, action)
                        // Also mirror into Tasks monitor so everything stays visible in one place
                        repository.createAutomationTask(
                            userId = LOCAL_USER_ID,
                            title = "${action.scheduledTime} · ${action.title}",
                            status = TaskStatus.QUEUED.wireValue,
                            details = action.details,
                        )
                    }
                    _bannerMessage.value = "Ibikorwa ${saved.size} vy'ejo vyabitswe kandi vyashizwe ku gihe."
                }.onFailure { e ->
                    _bannerMessage.value = e.localizedMessage ?: "Vyaranse kubika ibikorwa."
                }
            } finally {
                _planningInProgress.value = false
            }
        }
    }

    fun executeDueAiActions() {
        if (!isOnline.value) return
        viewModelScope.launch {
            val due = repository.listDueDailyActions(System.currentTimeMillis())
                .filter {
                    DailyActionType.fromWire(it.actionType) == DailyActionType.AI_TASK &&
                        !executingDailyActionIds.contains(it.id)
                }
            for (action in due) {
                executeAiActionInternal(action)
            }
        }
    }

    fun runDailyActionNow(action: DailyAction) {
        val type = DailyActionType.fromWire(action.actionType)
        when (type) {
            DailyActionType.AI_TASK -> {
                if (!isOnline.value) {
                    _bannerMessage.value = "Iki gikorwa ca AI gikeneye internet."
                    return
                }
                viewModelScope.launch { executeAiActionInternal(action) }
            }

            DailyActionType.SMS_DRAFT,
            DailyActionType.WHATSAPP_DRAFT,
            DailyActionType.CALL_REMINDER,
            DailyActionType.OPEN_URL -> {
                val opened = PhoneActionLauncher.launch(appContext, action)
                if (opened) {
                    viewModelScope.launch {
                        repository.updateDailyActionStatus(action.id, DailyActionStatus.COMPLETED)
                    }
                } else {
                    _bannerMessage.value = "Ntivyakunze gufungura porogaramu isabwa kuri iyi terefone."
                }
            }

            DailyActionType.NOTE_REMINDER -> {
                viewModelScope.launch {
                    repository.updateDailyActionStatus(action.id, DailyActionStatus.COMPLETED)
                }
            }
        }
    }

    private suspend fun executeAiActionInternal(action: DailyAction) {
        if (executingDailyActionIds.contains(action.id)) return
        executingDailyActionIds.add(action.id)
        _executingActionId.value = action.id
        try {
            repository.updateDailyActionStatus(action.id, DailyActionStatus.RUNNING)
            val result = agent.executePlannedAiAction(action)
            if (result.isNotBlank()) {
                repository.updateDailyActionResult(action.id, DailyActionStatus.READY, result)
                DailyPlannerNotifications.showActionReady(
                    appContext,
                    action.copy(status = DailyActionStatus.READY.wireValue, aiResult = result),
                )
            } else {
                repository.updateDailyActionStatus(action.id, DailyActionStatus.FAILED)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed executing scheduled AI action ${action.id}", e)
            repository.updateDailyActionStatus(action.id, DailyActionStatus.FAILED)
            _bannerMessage.value = "Ikosa mu gukora igikorwa: ${e.localizedMessage ?: "AI ntiyashoboye gushika"}"
        } finally {
            executingDailyActionIds.remove(action.id)
            if (_executingActionId.value == action.id) {
                _executingActionId.value = null
            }
        }
    }

    fun toggleDailyActionDone(action: DailyAction) {
        val next = if (DailyActionStatus.fromWire(action.status) == DailyActionStatus.COMPLETED) {
            DailyActionStatus.SCHEDULED
        } else {
            DailyActionStatus.COMPLETED
        }
        viewModelScope.launch {
            repository.updateDailyActionStatus(action.id, next)
            if (next == DailyActionStatus.COMPLETED) {
                DailyPlannerScheduler.cancelAction(appContext, action.id)
            } else {
                DailyPlannerScheduler.scheduleAction(appContext, action)
            }
        }
    }

    fun deleteDailyAction(actionId: String) {
        DailyPlannerScheduler.cancelAction(appContext, actionId)
        viewModelScope.launch {
            repository.deleteDailyAction(actionId).onFailure { e ->
                _bannerMessage.value = e.localizedMessage ?: "Ntivyakunze gusiba igikorwa."
            }
        }
    }

    // --- STORY TO FILM STUDIO ---

    fun createStoryFilm(
        storyPrompt: String,
        style: String,
        photoUris: List<Uri> = emptyList(),
        aspectPreset: VideoAspectPreset = VideoAspectPreset.CINEMA_16_9,
        soundtrackMood: SoundtrackMood = SoundtrackMood.EPIC_DRAMA,
        rogConfig: RogFilmConfig = RogFilmConfig(),
    ) {
        val cleaned = storyPrompt.trim()
        if ((cleaned.isEmpty() && photoUris.isEmpty()) || _studioPipeline.value.active) return
        val directorName = rogConfig.directorName.trim().ifBlank {
            (userProfile.value as? UiState.Success)?.data?.displayName?.trim().orEmpty().ifBlank { "Delphine" }
        }

        viewModelScope.launch {
            val projectId = "film_${UUID.randomUUID().toString().take(10)}"
            _studioPipeline.value = StudioPipelineState(
                active = true,
                stageLabel = if (photoUris.isNotEmpty()) {
                    "Iriko irategura amafoto yawe..."
                } else {
                    "Iriko irandika inkuru ya filme..."
                },
                progress = 0.08f,
            )
            try {
                // Path A: User selected real photos from Gallery (100% FREE — zero Blaze needed!)
                if (photoUris.isNotEmpty()) {
                    val savedPaths = storyMovieAgent.importGalleryPhotos(appContext, projectId, photoUris)
                    if (savedPaths.isEmpty()) {
                        _studioPipeline.value = StudioPipelineState(
                            active = false,
                            errorMessage = "Ntivyakunze gusoma amafoto watoye muri gallery.",
                        )
                        return@launch
                    }

                    val script = if (isOnline.value) {
                        _studioPipeline.value = StudioPipelineState(
                            active = true,
                            stageLabel = "AI iriko irareba amafoto n'inkuru...",
                            progress = 0.25f,
                        )
                        try {
                            storyMovieAgent.generateScreenplayForPhotos(
                                story = cleaned,
                                style = style,
                                photoPaths = savedPaths,
                                language = rogConfig.language.wireValue,
                                directorName = directorName,
                                characters = rogConfig.characters,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Multimodal script failed; using story text directly", e)
                            buildOfflinePhotoScript(cleaned, savedPaths)
                        }
                    } else {
                        buildOfflinePhotoScript(cleaned, savedPaths)
                    }

                    val filmTitle = rogConfig.title.trim().ifBlank { script.title }
                    val workingProject = StoryProject(
                        id = projectId,
                        title = filmTitle,
                        storyPrompt = cleaned,
                        style = style,
                        caption = script.caption,
                        hashtags = script.hashtags,
                        scenes = script.scenes,
                        status = StoryProjectStatus.RENDERING_MP4.wireValue,
                    )
                    repository.saveStoryProject(workingProject)

                    val rendered = CinematicMp4Renderer.renderStoryToMp4(
                        context = appContext,
                        projectId = projectId,
                        title = workingProject.title,
                        scenes = script.scenes,
                        style = style,
                        sceneSeconds = appSettings.value.videoSceneSeconds,
                        fps = appSettings.value.videoFps,
                        aspectPreset = aspectPreset,
                        soundtrackMood = soundtrackMood,
                        directorName = directorName,
                        showRogWatermark = rogConfig.showRogWatermark,
                        showSubtitles = rogConfig.showSubtitles,
                        onProgress = { pct ->
                            val label = when {
                                pct < 0.88f -> "Iriko irakora Filme HD (${(pct * 100).toInt()}%)..."
                                pct < 0.96f -> "Iriko irashiramwo umuziki wa cinema..."
                                else -> "Iriko irabika Filme muri Gallery..."
                            }
                            _studioPipeline.value = StudioPipelineState(
                                active = true,
                                stageLabel = label,
                                progress = 0.40f + pct * 0.60f,
                            )
                        },
                    )

                    repository.saveStoryProject(
                        workingProject.copy(
                            videoPath = rendered.filePath,
                            videoUri = rendered.galleryUri?.toString().orEmpty(),
                            status = StoryProjectStatus.READY.wireValue,
                        )
                    )
                    _studioPipeline.value = StudioPipelineState()
                    _bannerMessage.value = "Filme '${workingProject.title}' MP4 irateguwe!"
                    return@launch
                }

                // Path B: No gallery photos — generate scenes with Gemini AI (requires Blaze plan)
                if (!isOnline.value) {
                    _studioPipeline.value = StudioPipelineState(
                        active = false,
                        errorMessage = "Internet irakenewe kugira AI ikore inkuru n'amafoto ya filme.",
                    )
                    return@launch
                }

                val script = storyMovieAgent.generateScreenplay(
                    story = cleaned,
                    style = style,
                    language = rogConfig.language.wireValue,
                    directorName = directorName,
                    characters = rogConfig.characters,
                )
                val filmTitle = rogConfig.title.trim().ifBlank { script.title }
                var workingProject = StoryProject(
                    id = projectId,
                    title = filmTitle,
                    storyPrompt = cleaned,
                    style = style,
                    caption = script.caption,
                    hashtags = script.hashtags,
                    scenes = script.scenes,
                    status = StoryProjectStatus.GENERATING_FRAMES.wireValue,
                )
                repository.saveStoryProject(workingProject)

                val updatedScenes = script.scenes.toMutableList()
                val totalScenes = updatedScenes.size.coerceAtLeast(1)
                var imageError: String? = null

                for (i in updatedScenes.indices) {
                    val scene = updatedScenes[i]
                    val stageFraction = 0.15f + (i.toFloat() / totalScenes.toFloat()) * 0.55f
                    _studioPipeline.value = StudioPipelineState(
                        active = true,
                        stageLabel = "Ifoto ${i + 1}/$totalScenes (AI Cinema)...",
                        progress = stageFraction,
                    )
                    try {
                        val path = storyMovieAgent.generateSceneImage(
                            context = appContext,
                            projectId = projectId,
                            scene = scene,
                            style = style,
                        )
                        updatedScenes[i] = scene.copy(imagePath = path)
                        workingProject = workingProject.copy(scenes = updatedScenes.toList())
                        repository.saveStoryProject(workingProject)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Scene image generation failed on scene ${scene.sceneNumber}", e)
                        imageError = e.localizedMessage ?: "AI image generation failed."
                        break
                    }
                }

                val readyFrames = updatedScenes.count { it.imagePath.isNotBlank() && File(it.imagePath).exists() }
                if (readyFrames == 0) {
                    val msg = buildString {
                        append("Inkuru n'ibice vyayo vyabitswe, ariko gukora amafoto ya AI vyanse: ")
                        append(imageError ?: "No images generated.")
                        append(" (Check your Render Backend URL in Settings and server GEMINI_API_KEY / quota.)")
                    }
                    repository.saveStoryProject(
                        workingProject.copy(status = StoryProjectStatus.FAILED.wireValue)
                    )
                    _studioPipeline.value = StudioPipelineState(
                        active = false,
                        errorMessage = msg,
                    )
                    return@launch
                }

                _studioPipeline.value = StudioPipelineState(
                    active = true,
                    stageLabel = "Iriko irakora Video MP4...",
                    progress = 0.72f,
                )
                workingProject = workingProject.copy(status = StoryProjectStatus.RENDERING_MP4.wireValue)
                repository.saveStoryProject(workingProject)

                val rendered = CinematicMp4Renderer.renderStoryToMp4(
                    context = appContext,
                    projectId = projectId,
                    title = workingProject.title,
                    scenes = updatedScenes,
                    style = style,
                    sceneSeconds = appSettings.value.videoSceneSeconds,
                    fps = appSettings.value.videoFps,
                    aspectPreset = aspectPreset,
                    soundtrackMood = soundtrackMood,
                    directorName = directorName,
                    showRogWatermark = rogConfig.showRogWatermark,
                    showSubtitles = rogConfig.showSubtitles,
                    onProgress = { renderPct ->
                        val label = when {
                            renderPct < 0.88f -> "Iriko irakora Filme HD (${(renderPct * 100).toInt()}%)..."
                            renderPct < 0.96f -> "Iriko irashiramwo umuziki wa cinema..."
                            else -> "Iriko irabika Filme muri Gallery..."
                        }
                        _studioPipeline.value = StudioPipelineState(
                            active = true,
                            stageLabel = label,
                            progress = 0.70f + renderPct * 0.30f,
                        )
                    },
                )

                repository.saveStoryProject(
                    workingProject.copy(
                        scenes = updatedScenes.toList(),
                        videoPath = rendered.filePath,
                        videoUri = rendered.galleryUri?.toString().orEmpty(),
                        status = StoryProjectStatus.READY.wireValue,
                    )
                )

                _studioPipeline.value = StudioPipelineState(
                    active = false,
                    errorMessage = imageError?.let { "Video yakozwe ku bice $readyFrames/$totalScenes. Ikosa ku kindi gice: $it" },
                )
                _bannerMessage.value = "Filme '${workingProject.title}' MP4 irateguwe!"
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnknownHostException) {
                Log.e(TAG, "Cannot resolve Render backend host", e)
                _studioPipeline.value = StudioPipelineState(
                    active = false,
                    errorMessage = "Internet canke Render Backend URL ntiriko iraboneka (${e.localizedMessage}). Suzuma Wi-Fi/Data canke Settings → Render Backend URL, canke utore amafoto kuri Gallery kugira ukore filme offline!",
                )
            } catch (e: Exception) {
                Log.e(TAG, "Story film creation failed", e)
                _studioPipeline.value = StudioPipelineState(
                    active = false,
                    errorMessage = e.localizedMessage ?: "Vyaranse gukora filme.",
                )
            }
        }
    }

    fun attachGalleryPhotosAndRender(project: StoryProject, photoUris: List<Uri>) {
        if (photoUris.isEmpty() || _studioPipeline.value.active) return
        viewModelScope.launch {
            _studioPipeline.value = StudioPipelineState(
                active = true,
                stageLabel = "Iriko irashira amafoto muri filme...",
                progress = 0.12f,
            )
            try {
                val savedPaths = storyMovieAgent.importGalleryPhotos(appContext, project.id, photoUris)
                if (savedPaths.isEmpty()) {
                    _studioPipeline.value = StudioPipelineState(
                        active = false,
                        errorMessage = "Ntivyakunze gusoma amafoto watoye muri gallery.",
                    )
                    return@launch
                }

                val updatedScenes = savedPaths.mapIndexed { idx, path ->
                    val existing = project.scenes.getOrNull(idx)
                    com.example.data.StoryScene(
                        sceneNumber = idx + 1,
                        title = existing?.title?.ifBlank { "Scene ${idx + 1}" } ?: "Scene ${idx + 1}",
                        narration = existing?.narration.orEmpty().ifBlank {
                            if (idx == 0) project.storyPrompt.take(100) else ""
                        },
                        cameraDirection = existing?.cameraDirection.orEmpty(),
                        visualPrompt = existing?.visualPrompt.orEmpty(),
                        imagePath = path,
                    )
                }

                val updatedProject = project.copy(
                    scenes = updatedScenes,
                    status = StoryProjectStatus.RENDERING_MP4.wireValue,
                )
                repository.saveStoryProject(updatedProject)

                val directorName = (userProfile.value as? UiState.Success)?.data?.displayName
                    ?.trim()?.ifBlank { "Delphine" } ?: "Delphine"
                val rendered = CinematicMp4Renderer.renderStoryToMp4(
                    context = appContext,
                    projectId = project.id,
                    title = updatedProject.title,
                    scenes = updatedScenes,
                    style = updatedProject.style,
                    sceneSeconds = appSettings.value.videoSceneSeconds,
                    fps = appSettings.value.videoFps,
                    directorName = directorName,
                    onProgress = { pct ->
                        val label = when {
                            pct < 0.88f -> "Iriko irakora Filme HD (${(pct * 100).toInt()}%)..."
                            pct < 0.96f -> "Iriko irashiramwo umuziki wa cinema..."
                            else -> "Iriko irabika Filme muri Gallery..."
                        }
                        _studioPipeline.value = StudioPipelineState(
                            active = true,
                            stageLabel = label,
                            progress = 0.2f + pct * 0.8f,
                        )
                    },
                )
                repository.saveStoryProject(
                    updatedProject.copy(
                        videoPath = rendered.filePath,
                        videoUri = rendered.galleryUri?.toString().orEmpty(),
                        status = StoryProjectStatus.READY.wireValue,
                    )
                )
                _studioPipeline.value = StudioPipelineState()
                _bannerMessage.value = "Video MP4 ya '${updatedProject.title}' irateguwe!"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Attaching gallery photos failed", e)
                _studioPipeline.value = StudioPipelineState(
                    active = false,
                    errorMessage = e.localizedMessage ?: "Vyaranse gukora MP4.",
                )
            }
        }
    }

    private fun buildOfflinePhotoScript(
        story: String,
        photoPaths: List<String>,
    ): com.example.studio.StoryScriptResult {
        val parts = story.split(Regex("(?<=\\.)\\s+|\\n+"))
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val title = story.take(36).ifBlank { "Dolphin AI Film" }
        val scenes = photoPaths.mapIndexed { idx, path ->
            com.example.data.StoryScene(
                sceneNumber = idx + 1,
                title = "Scene ${idx + 1}",
                narration = parts.getOrNull(idx).orEmpty().take(110),
                imagePath = path,
            )
        }
        return com.example.studio.StoryScriptResult(
            title = title,
            caption = story.take(300),
            hashtags = "#DolphinAI #StoryFilm",
            scenes = scenes,
        )
    }

    fun renderExistingProjectMp4(project: StoryProject) {
        if (_studioPipeline.value.active) return
        viewModelScope.launch {
            _studioPipeline.value = StudioPipelineState(
                active = true,
                stageLabel = "Iriko irakora Video MP4...",
                progress = 0.1f,
            )
            try {
                val directorName = (userProfile.value as? UiState.Success)?.data?.displayName
                    ?.trim()?.ifBlank { "Delphine" } ?: "Delphine"
                val rendered = CinematicMp4Renderer.renderStoryToMp4(
                    context = appContext,
                    projectId = project.id,
                    title = project.title,
                    scenes = project.scenes,
                    style = project.style,
                    sceneSeconds = appSettings.value.videoSceneSeconds,
                    fps = appSettings.value.videoFps,
                    directorName = directorName,
                    onProgress = { pct ->
                        val label = when {
                            pct < 0.88f -> "Iriko irakora Filme HD (${(pct * 100).toInt()}%)..."
                            pct < 0.96f -> "Iriko irashiramwo umuziki wa cinema..."
                            else -> "Iriko irabika Filme muri Gallery..."
                        }
                        _studioPipeline.value = StudioPipelineState(
                            active = true,
                            stageLabel = label,
                            progress = pct,
                        )
                    },
                )
                repository.saveStoryProject(
                    project.copy(
                        videoPath = rendered.filePath,
                        videoUri = rendered.galleryUri?.toString().orEmpty(),
                        status = StoryProjectStatus.READY.wireValue,
                    )
                )
                _studioPipeline.value = StudioPipelineState()
                _bannerMessage.value = "Video MP4 ya '${project.title}' irateguwe!"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Re-render MP4 failed", e)
                _studioPipeline.value = StudioPipelineState(
                    active = false,
                    errorMessage = e.localizedMessage ?: "Vyaranse gukora MP4.",
                )
            }
        }
    }

    fun updateAndRerenderProject(updated: StoryProject) {
        if (_studioPipeline.value.active) return
        viewModelScope.launch {
            repository.saveStoryProject(updated.copy(status = StoryProjectStatus.RENDERING_MP4.wireValue))
            renderExistingProjectMp4(updated)
        }
    }

    fun updateStorySocialStats(projectId: String, likesCount: Int, viewsCount: Int, notes: String) {
        viewModelScope.launch {
            repository.updateStorySocialStats(projectId, likesCount, viewsCount, notes)
                .onSuccess {
                    _bannerMessage.value = "Ama likes yabitswe ($likesCount likes · $viewsCount views)."
                }
                .onFailure { e ->
                    _bannerMessage.value = e.localizedMessage ?: "Ntivyakunze kubika."
                }
        }
    }

    fun deleteStoryProject(projectId: String) {
        viewModelScope.launch {
            val existing = repository.getStoryProject(projectId)
            repository.deleteStoryProject(projectId).onSuccess {
                existing?.videoPath?.takeIf { it.isNotBlank() }?.let { runCatching { File(it).delete() } }
                runCatching { File(appContext.filesDir, "story_frames/$projectId").deleteRecursively() }
            }
        }
    }

    fun clearStudioError() {
        _studioPipeline.value = _studioPipeline.value.copy(errorMessage = null)
    }

    // --- UNIVERSAL AI TUTOR & DAILY PRACTICE COACH ---

    fun addLearningCourse(topic: String, level: LearningLevel, language: String) {
        if (topic.isBlank()) return
        val course = learningStore.addCourse(topic, level, language)
        _tutorReply.value = null
        if (isOnline.value) {
            _bannerMessage.value = "Icirwa '${course.topic}' congewemwo hamwe n'amasomo 5! Ndiriko ndongerako ayandi mashasha..."
            generateMultipleLessons(course, count = 5)
        } else {
            _bannerMessage.value = "Icirwa '${course.topic}' congewemwo hamwe n'amasomo 5 n'amajambo yo kwandika (offline)!"
        }
    }

    fun askQuickLearnTutor(question: String, language: String) {
        if (_learningTutorLoading.value || question.isBlank()) return
        if (!isOnline.value) {
            _bannerMessage.value = "Kubaza mwarimu bikeneye internet."
            return
        }
        viewModelScope.launch {
            _learningTutorLoading.value = true
            try {
                learningCoach.askAnything(question, language)
                    .onSuccess { reply -> _tutorReply.value = reply }
                    .onFailure { e ->
                        _bannerMessage.value = e.localizedMessage ?: "Ntivyakunze kubaza mwarimu."
                    }
            } finally {
                _learningTutorLoading.value = false
            }
        }
    }

    fun selectLearningCourse(courseId: String) {
        learningStore.selectCourse(courseId)
        _activePractice.value = null
        _lastOpenGrade.value = null
        _tutorReply.value = null
    }

    fun deleteLearningCourse(courseId: String) {
        learningStore.deleteCourse(courseId)
        if (_activePractice.value?.courseId == courseId) {
            _activePractice.value = null
        }
        _tutorReply.value = null
    }

    fun generateNextLesson(course: LearningCourse) {
        if (_learningLessonLoading.value) return
        if (!isOnline.value) {
            _bannerMessage.value = "Gukora isomo rishasha bikeneye internet. Amasomo yabitswe urayabona offline."
            return
        }
        viewModelScope.launch {
            _learningLessonLoading.value = true
            try {
                learningCoach.generateLesson(course)
                    .onSuccess { lesson ->
                        learningStore.appendLesson(course.id, lesson)
                        _bannerMessage.value = "Isomo ${lesson.lessonNumber} ryateguwe kandi ryabitswe offline!"
                    }
                    .onFailure { e ->
                        _bannerMessage.value = e.localizedMessage ?: "Ntivyakunze gukora isomo."
                    }
            } finally {
                _learningLessonLoading.value = false
            }
        }
    }

    fun generateMultipleLessons(course: LearningCourse, count: Int = 5) {
        if (_learningLessonLoading.value) return
        if (!isOnline.value) {
            val fallback = com.example.learn.StarterCurriculumLibrary.buildDefaultLessons(course.topic, course.language)
            learningStore.appendLessons(course.id, fallback)
            _bannerMessage.value = "Nongeyeko ivyigwa ${fallback.size} offline!"
            return
        }
        viewModelScope.launch {
            _learningLessonLoading.value = true
            try {
                learningCoach.generateLessonBatch(course, count = count)
                    .onSuccess { lessons ->
                        learningStore.appendLessons(course.id, lessons)
                        _bannerMessage.value = "Ivyigwa ${lessons.size} bishasha vyateguwe kandi vyabitswe offline!"
                    }
                    .onFailure {
                        // Fall back cleanly to single AI lesson or structured offline pack
                        learningCoach.generateLesson(course)
                            .onSuccess { lesson ->
                                learningStore.appendLesson(course.id, lesson)
                                _bannerMessage.value = "Isomo ${lesson.lessonNumber} ryateguwe!"
                            }
                            .onFailure { e ->
                                _bannerMessage.value = e.localizedMessage ?: "Ntivyakunze gukora ivyigwa bishasha."
                            }
                    }
            } finally {
                _learningLessonLoading.value = false
            }
        }
    }

    fun generateSpellingWords(course: LearningCourse, count: Int = 8) {
        if (_learningQuizLoading.value) return
        if (!isOnline.value) {
            _bannerMessage.value = "Amajambo ya offline arahari — kugira utegure amashasha na AI bikenera internet."
            return
        }
        viewModelScope.launch {
            _learningQuizLoading.value = true
            try {
                learningCoach.generateSpellingWords(course, count = count)
                    .onSuccess { words ->
                        learningStore.addSpellingWords(course.id, words)
                        _bannerMessage.value = "Amajambo ${words.size} mashasha yo kwandika yongewemwo!"
                    }
                    .onFailure { e ->
                        _bannerMessage.value = e.localizedMessage ?: "Ntivyakunze gutegura amajambo."
                    }
            } finally {
                _learningQuizLoading.value = false
            }
        }
    }

    fun recordSpellingAttempt(courseId: String, correct: Boolean) {
        val xp = learningStore.recordSpellingCompletion(courseId, correct)
        if (correct) {
            _bannerMessage.value = "Vyiza cane! Wanditse ijambo neza (+${xp} XP)!"
        }
    }

    fun startOrResumeTwoHourTimer() {
        learningStore.startOrResumeTwoHourTimer()
        _bannerMessage.value = "Practice y'amasaha 2 (iminota 120) iratangiye! Komeza utacika intege."
    }

    fun pauseTwoHourTimer() {
        learningStore.pauseTwoHourTimer()
    }

    fun resetTwoHourTimer() {
        learningStore.resetTwoHourTimer()
    }

    fun startDailyPractice(course: LearningCourse) {
        if (_learningQuizLoading.value) return
        if (!isOnline.value) {
            _bannerMessage.value = "Gutangura practice nshasha na Dolphin AI bikeneye internet."
            return
        }
        viewModelScope.launch {
            _learningQuizLoading.value = true
            _lastOpenGrade.value = null
            _lastAwardedXp.value = null
            try {
                learningCoach.generatePracticeQuiz(course, count = 6)
                    .onSuccess { session ->
                        _activePractice.value = session
                    }
                    .onFailure { e ->
                        _bannerMessage.value = e.localizedMessage ?: "Ntivyakunze gukora practice."
                    }
            } finally {
                _learningQuizLoading.value = false
            }
        }
    }

    fun gradePracticeOpenAnswer(course: LearningCourse, questionIndex: Int, userAnswer: String) {
        val question = _activePractice.value?.questions?.getOrNull(questionIndex) ?: return
        if (_learningGrading.value || userAnswer.isBlank()) return
        viewModelScope.launch {
            _learningGrading.value = true
            try {
                learningCoach.gradeOpenAnswer(course, question, userAnswer)
                    .onSuccess { result -> _lastOpenGrade.value = result }
                    .onFailure { e ->
                        _bannerMessage.value = e.localizedMessage ?: "Ntivyakunze gukosora igisubizo."
                    }
            } finally {
                _learningGrading.value = false
            }
        }
    }

    fun clearOpenGrade() {
        _lastOpenGrade.value = null
    }

    fun completePracticeSession(courseId: String, scorePercent: Int) {
        val xp = learningStore.recordPracticeCompletion(courseId, scorePercent)
        _lastAwardedXp.value = xp
    }

    fun closePracticeSession() {
        _activePractice.value = null
        _lastOpenGrade.value = null
        _lastAwardedXp.value = null
    }

    fun askCourseTutor(course: LearningCourse, question: String) {
        if (_learningTutorLoading.value || question.isBlank()) return
        if (!isOnline.value) {
            _bannerMessage.value = "Kubaza mwarimu bikeneye internet."
            return
        }
        viewModelScope.launch {
            _learningTutorLoading.value = true
            try {
                learningCoach.askTutor(course, question)
                    .onSuccess { reply -> _tutorReply.value = reply }
                    .onFailure { e ->
                        _bannerMessage.value = e.localizedMessage ?: "Ntivyakunze kubaza mwarimu."
                    }
            } finally {
                _learningTutorLoading.value = false
            }
        }
    }

    fun updateLearningReminder(prefs: LearningReminderPrefs) {
        learningStore.updateReminder(prefs)
        if (prefs.enabled) {
            DailyPlannerScheduler.scheduleLearningReminder(appContext, prefs.hour, prefs.minute)
            val timeLabel = DailyPlannerScheduler.formatTime(prefs.hour, prefs.minute)
            _bannerMessage.value = "Kwibutsa Practice vyashizwe kuri $timeLabel buri musi."
        } else {
            DailyPlannerScheduler.cancelLearningReminder(appContext)
            _bannerMessage.value = "Kwibutsa Practice vyahagaritswe."
        }
    }

    fun sendTestLearningReminder() {
        if (!DailyPlannerNotifications.hasNotificationPermission(appContext)) {
            _bannerMessage.value = "Emera amakuru (Notifications) kugira ikwibutse practice buri musi."
            return
        }
        val state = learningStore.current()
        val active = state.courses.firstOrNull { it.id == state.activeCourseId } ?: state.courses.firstOrNull()
        DailyPlannerNotifications.showLearningReminder(
            context = appContext,
            subjectTitle = active?.topic.orEmpty(),
            streakDays = state.streakDays,
        )
        _bannerMessage.value = "Ubutumwa bwo kwibutsa practice bwarungitswe!"
    }

    // --- PHONE MUSIC & YOUTUBE PLAYER ---

    fun refreshPhoneSongs() {
        if (_phoneSongsLoading.value) return
        if (!PhoneMusicRepository.hasAudioPermission(appContext)) return
        viewModelScope.launch {
            _phoneSongsLoading.value = true
            try {
                _phoneSongs.value = PhoneMusicRepository.loadAllSongs(appContext)
            } finally {
                _phoneSongsLoading.value = false
            }
        }
    }

    private suspend fun getOrLoadPhoneSongs(): List<PhoneSong> {
        val cached = _phoneSongs.value
        if (cached.isNotEmpty()) return cached
        if (!PhoneMusicRepository.hasAudioPermission(appContext)) return emptyList()
        _phoneSongsLoading.value = true
        return try {
            PhoneMusicRepository.loadAllSongs(appContext).also { _phoneSongs.value = it }
        } finally {
            _phoneSongsLoading.value = false
        }
    }

    private suspend fun handleMusicCommandFromChat(
        conversationId: String,
        query: String,
        rawPrompt: String = query,
    ) {
        val prefersMiniYt = PhoneMusicRepository.prefersYouTubeMiniWindow(rawPrompt)
        val hasPerm = PhoneMusicRepository.hasAudioPermission(appContext)
        val match = if (!prefersMiniYt) {
            val songs = getOrLoadPhoneSongs()
            PhoneMusicRepository.findBestMatch(songs, query)?.let { it to songs }
        } else {
            null
        }

        val reply = if (match != null) {
            val (song, songs) = match
            musicPlayer.playSong(song, songs)
            _bannerMessage.value = "Iriko iravuza: ${song.title}"
            "Ndiriko ndavuza \"${song.title}\" — ${song.artist} iri muri phone yawe."
        } else {
            val videos = YouTubeSearchClient.searchVideos(
                query = query,
                backendClient = backendClient,
                limit = 6,
            )
            val top = videos.firstOrNull()
            if (top != null) {
                val openedMini = DolphinOverlayService.showYouTubeMiniPlayer(
                    context = appContext,
                    query = query,
                    videoId = top.videoId,
                    title = top.title,
                    channel = top.channel,
                )
                musicPlayer.markYouTubeFallback(query)
                if (openedMini) {
                    _bannerMessage.value = "YouTube: ${top.title}"
                    "Nakuzaniye \"${top.title}\" (${top.channel}) mu kadirisha gato ka YouTube!"
                } else {
                    YouTubeSearchClient.openVideoOnYouTube(appContext, top.videoId)
                    "Nafunguye \"${top.title}\" kuri YouTube. Emera uruhusha rwa **Display over other apps** kugira ivugire mu kadirisha gato."
                }
            } else {
                val opened = PhoneMusicRepository.openOnYouTube(appContext, query)
                musicPlayer.markYouTubeFallback(query)
                when {
                    opened && !hasPerm ->
                        "Sinashoboye kuyizana mu kadirisha ubu, naciye nkuronderera \"$query\" kuri YouTube."
                    opened ->
                        "Sinabonye \"$query\" muri phone canke mu kadirisha ka YouTube, naciye nyigufungurira kuri YouTube."
                    else ->
                        "Sinabonye \"$query\" muri phone canke kuri YouTube. Suzuma internet."
                }
            }
        }
        repository.addAiMessage(
            conversationId = conversationId,
            role = "assistant",
            text = reply,
            status = "delivered",
            model = "Dolphin YouTube",
        )
    }

    fun searchAndPlaySong(rawQuery: String) {
        val query = rawQuery.trim()
        if (query.isEmpty()) return
        viewModelScope.launch {
            val hasPerm = PhoneMusicRepository.hasAudioPermission(appContext)
            val songs = getOrLoadPhoneSongs()
            val match = PhoneMusicRepository.findBestMatch(songs, query)
            if (match != null) {
                musicPlayer.playSong(match, songs)
                _bannerMessage.value = "Iriko iravuza: ${match.title}"
            } else {
                val opened = PhoneMusicRepository.openOnYouTube(appContext, query)
                musicPlayer.markYouTubeFallback(query)
                _bannerMessage.value = when {
                    opened && !hasPerm -> "Emera uburenganzira bw'indirimbo kugira nshakire muri phone. Nafunguye YouTube kuri \"$query\"."
                    opened -> "\"$query\" ntiyabonetse muri phone — nafunguye YouTube."
                    else -> "Ntivyakunze gufungura YouTube kuri \"$query\"."
                }
            }
        }
    }

    fun playSong(song: PhoneSong, queue: List<PhoneSong>) {
        musicPlayer.playSong(song, queue)
    }

    fun playPickedAudioUri(uri: Uri, displayName: String) {
        musicPlayer.playPickedAudioUri(uri, displayName)
    }

    fun toggleMusicPlayPause() {
        musicPlayer.togglePlayPause()
    }

    fun playNextSong() {
        musicPlayer.playNext()
    }

    fun playPreviousSong() {
        musicPlayer.playPrevious()
    }

    fun seekMusicTo(positionMs: Long) {
        musicPlayer.seekTo(positionMs)
    }

    fun toggleMusicShuffle() {
        musicPlayer.toggleShuffle()
    }

    fun toggleMusicRepeatOne() {
        musicPlayer.cycleRepeatMode()
    }

    fun setMusicPlaybackSpeed(speed: Float) {
        musicPlayer.setPlaybackSpeed(speed)
    }

    fun setMusicEqPreset(preset: String) {
        musicPlayer.setEqPreset(preset)
    }

    fun setMusicBassBoost(percent: Int) {
        musicPlayer.setBassBoostPercent(percent)
    }

    fun setMusicSleepTimer(minutes: Int) {
        musicPlayer.setSleepTimerMinutes(minutes)
    }

    fun toggleMusicFavorite(songId: Long) {
        musicPlayer.toggleFavorite(songId)
    }

    fun setMusicSortMode(mode: com.example.music.SongSortMode) {
        musicPlayer.setSortMode(mode)
    }

    fun stopMusic() {
        musicPlayer.stop()
    }

    fun openSongOnYouTube(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        val opened = PhoneMusicRepository.openOnYouTube(appContext, clean)
        musicPlayer.markYouTubeFallback(clean)
        _bannerMessage.value = if (opened) {
            "Nafunguye \"$clean\" kuri YouTube."
        } else {
            "Ntivyakunze gufungura YouTube."
        }
    }

    suspend fun draftSocialReply(
        appLabel: String,
        sender: String,
        message: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val awayNote = appSettings.value.awayReplyNote.trim()
            val extraNote = if (awayNote.isNotBlank()) "\nOwner's away note: \"$awayNote\"." else ""
            val prompt = buildString {
                append("Reply directly AS Delphine herself (NEVER say you are an AI, assistant, bot, or automated message).\n")
                append("App: $appLabel | Sender: $sender\n")
                append("Incoming message: \"$message\"$extraNote\n")
                append("Write ONLY 1 short, warm, natural human sentence (4 to 20 words max) in the EXACT SAME language as the incoming message (Kirundi, English, French, or Swahili; default to Kirundi if unclear). Never guess prices, times, locations, or promises you do not know. If unsure, politely say you will check and reply shortly. No quotes or prefixes.")
            }
            val payload = JSONObject().apply {
                put("prompt", prompt)
                put("isAutoReply", true)
                put("model", appSettings.value.defaultAiModelId)
            }
            val raw = backendClient.postJson(RenderBackendClient.CHAT_ENDPOINT, payload, readTimeoutMs = 20_000)
            val reply = com.example.overlay.DolphinNotificationListener.trimToConciseHumanReply(
                ChatIntentDetector.sanitizeHumanReply(
                    RenderBackendClient.extractTextFromResponse(raw).trim().trim('"').take(240)
                )
            )
            require(reply.isNotBlank()) { "Ntivyakunze gutegura igisubizo." }
            reply
        }
    }

    fun showInfoBanner(message: String) {
        _bannerMessage.value = message
    }

    fun clearBanner() {
        _bannerMessage.value = null
    }

    override fun onCleared() {
        // Keep Dolphin Music playing in background & lock-screen widget (VLC-style)
        if (!musicPlayer.state.value.isPlaying) {
            com.example.music.DolphinMusicService.sync(appContext, isPlayingOrActive = false)
        }
        super.onCleared()
    }
}
