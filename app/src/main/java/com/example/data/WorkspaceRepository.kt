package com.example.data

import com.example.data.local.AutomationTaskEntity
import com.example.data.local.CodeModuleEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.DailyActionEntity
import com.example.data.local.DirectChatEntity
import com.example.data.local.DirectMessageEntity
import com.example.data.local.MessageEntity
import com.example.data.local.StoryProjectEntity
import com.example.data.local.UserProfileEntity
import com.example.data.local.WorkspaceDao
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

class WorkspaceRepository(
    private val dao: WorkspaceDao,
) {
    // --- USER PROFILE & LOCAL PHONE ---

    fun observeUserProfile(): Flow<UserProfile?> =
        dao.observeProfile().map { entity ->
            entity?.let {
                UserProfile(
                    id = it.id,
                    uid = it.id,
                    displayName = it.displayName,
                    phoneNumber = it.phoneNumber,
                )
            }
        }

    suspend fun ensureUserProfile(displayName: String = "Heaven Architect"): Result<Unit> =
        try {
            val existing = dao.getProfile()
            if (existing == null) {
                dao.upsertProfile(
                    UserProfileEntity(
                        id = "local_owner",
                        displayName = displayName.trim().ifBlank { "Heaven Architect" }.take(80),
                        phoneNumber = "",
                    )
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun registerPhoneNumber(displayName: String, rawPhone: String): Result<String> {
        val normalized = PhoneUtils.normalizePhoneNumber(rawPhone)
        if (!PhoneUtils.isValidPhone(normalized)) {
            return Result.failure(
                IllegalArgumentException("Enter a valid international phone number (e.g. +25779123456).")
            )
        }
        return try {
            val safeName = displayName.trim().ifBlank { "Heaven Architect" }.take(80)
            dao.upsertProfile(
                UserProfileEntity(
                    id = "local_owner",
                    displayName = safeName,
                    phoneNumber = normalized,
                )
            )
            Result.success(normalized)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun findUserByPhone(rawPhone: String): Result<PhoneDirectoryEntry?> {
        val normalized = PhoneUtils.normalizePhoneNumber(rawPhone)
        if (!PhoneUtils.isValidPhone(normalized)) {
            return Result.failure(
                IllegalArgumentException("Enter a valid international phone number (e.g. +25779123456).")
            )
        }
        return try {
            val existing = dao.findDirectChatByPhone(normalized)
            if (existing == null) {
                Result.success(null)
            } else {
                Result.success(
                    PhoneDirectoryEntry(
                        id = existing.id,
                        userId = existing.id,
                        displayName = existing.peerName,
                        phoneNumber = existing.peerPhone,
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- AI CONVERSATIONS & MESSAGES ---

    fun observeConversations(): Flow<List<AiConversation>> =
        dao.observeConversations().map { list ->
            list.map {
                AiConversation(
                    id = it.id,
                    title = it.title,
                    lastMessage = it.lastMessage,
                    createdAtMs = it.createdAtMs,
                    updatedAtMs = it.updatedAtMs,
                )
            }
        }

    fun observeMessages(conversationId: String): Flow<List<AiMessage>> =
        dao.observeMessages(conversationId).map { list ->
            list.map { entity ->
                AiMessage(
                    id = entity.id,
                    conversationId = entity.conversationId,
                    role = entity.role,
                    text = entity.text,
                    model = entity.model,
                    status = entity.status,
                    toolCalls = decodeStringList(entity.toolCallsJson),
                    codeBlocks = decodeCodeBlocks(entity.codeBlocksJson),
                    mediaPath = entity.mediaPath,
                    createdAtMs = entity.createdAtMs,
                    updatedAtMs = entity.updatedAtMs,
                )
            }
        }

    suspend fun createConversation(title: String, preview: String): Result<String> =
        try {
            val id = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            dao.upsertConversation(
                ConversationEntity(
                    id = id,
                    title = title.trim().ifBlank { "Autonomous Session" }.take(120),
                    lastMessage = preview.trim().ifBlank { "Ready for commands." }.take(500),
                    createdAtMs = now,
                    updatedAtMs = now,
                )
            )
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun deleteConversation(conversationId: String): Result<Unit> =
        try {
            val mediaPaths = dao.getMessageMediaPaths(conversationId)
            mediaPaths.forEach { path -> runCatching { java.io.File(path).delete() } }
            dao.deleteMessagesForConversation(conversationId)
            dao.deleteConversation(conversationId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun addAiMessage(
        conversationId: String,
        role: String,
        text: String,
        status: String,
        model: String? = null,
        toolCalls: List<String> = emptyList(),
        codeBlocks: List<Map<String, String>> = emptyList(),
        mediaPath: String = "",
        updateConversationTitle: String? = null,
    ): Result<String> =
        try {
            val msgId = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val cleanText = text.trim().ifBlank { "Executed." }.take(30000)

            dao.insertMessage(
                MessageEntity(
                    id = msgId,
                    conversationId = conversationId,
                    role = if (role == "assistant") "assistant" else "user",
                    text = cleanText,
                    model = model.orEmpty().take(80),
                    status = status,
                    toolCallsJson = encodeStringList(toolCalls.take(20)),
                    codeBlocksJson = encodeCodeBlocks(codeBlocks.take(10)),
                    mediaPath = mediaPath,
                    createdAtMs = now,
                    updatedAtMs = now,
                )
            )

            val preview = cleanText.take(160)
            if (!updateConversationTitle.isNullOrBlank()) {
                dao.updateConversationTitleAndPreview(
                    id = conversationId,
                    title = updateConversationTitle.trim().take(120),
                    preview = preview,
                    now = now,
                )
            } else {
                dao.updateConversationPreview(
                    id = conversationId,
                    preview = preview,
                    now = now,
                )
            }
            Result.success(msgId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun updateAiMessageStatus(messageId: String, status: String): Result<Unit> =
        try {
            dao.updateMessageStatus(
                messageId = messageId,
                status = status,
                now = System.currentTimeMillis(),
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    // --- DYNAMIC CODE MODULES ---

    fun observeModules(): Flow<List<CodeModule>> =
        dao.observeModules().map { list ->
            list.map { it.toDomain() }
        }

    suspend fun saveDynamicModule(
        userId: String,
        rawModuleId: String,
        filename: String,
        language: String,
        summary: String,
        code: String,
    ): Result<Pair<String, Long>> =
        try {
            val safeId = PhoneUtils.sanitizeSlug(rawModuleId, "module")
            val existing = dao.getModule(safeId)
            val now = System.currentTimeMillis()
            val nextVersion = (existing?.version ?: 0L) + 1L
            dao.upsertModule(
                CodeModuleEntity(
                    moduleId = safeId,
                    filename = filename.trim().ifBlank { "$safeId.kt" }.take(160),
                    language = language.trim().ifBlank { "kotlin" }.take(40),
                    summary = summary.trim().take(1000),
                    code = code.ifBlank { "// Empty module" }.take(100000),
                    version = nextVersion,
                    createdAtMs = existing?.createdAtMs ?: now,
                    updatedAtMs = now,
                )
            )
            Result.success(safeId to nextVersion)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun listDynamicModulesSnapshot(userId: String): Result<List<CodeModule>> =
        try {
            Result.success(dao.listModules().map { it.toDomain() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun readDynamicModule(userId: String, rawModuleId: String): Result<CodeModule?> =
        try {
            val safeId = PhoneUtils.sanitizeSlug(rawModuleId, "module")
            Result.success(dao.getModule(safeId)?.toDomain())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun deleteModule(moduleId: String): Result<Unit> =
        try {
            dao.deleteModule(moduleId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    // --- AUTOMATION TASKS ---

    fun observeTasks(): Flow<List<AutomationTask>> =
        dao.observeTasks().map { list ->
            list.map {
                AutomationTask(
                    id = it.id,
                    title = it.title,
                    status = it.status,
                    details = it.details,
                    createdAtMs = it.createdAtMs,
                    updatedAtMs = it.updatedAtMs,
                )
            }
        }

    suspend fun createAutomationTask(
        userId: String,
        title: String,
        status: String,
        details: String,
    ): Result<String> =
        try {
            val id = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            dao.upsertTask(
                AutomationTaskEntity(
                    id = id,
                    title = title.trim().ifBlank { "Autonomous Task" }.take(140),
                    status = TaskStatus.fromWire(status).wireValue,
                    details = details.trim().take(2000),
                    createdAtMs = now,
                    updatedAtMs = now,
                )
            )
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun updateAutomationTask(
        userId: String,
        taskId: String,
        status: String,
        details: String? = null,
    ): Result<Unit> =
        try {
            val existing = dao.getTask(taskId)
            if (existing != null) {
                dao.updateTask(
                    taskId = taskId,
                    status = TaskStatus.fromWire(status).wireValue,
                    details = details?.trim()?.take(2000) ?: existing.details,
                    now = System.currentTimeMillis(),
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun deleteTask(taskId: String): Result<Unit> =
        try {
            dao.deleteTask(taskId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    // --- LOCAL CONTACTS & DIRECT NOTES/CHATS ---

    fun observeDirectChats(): Flow<List<DirectChat>> =
        dao.observeDirectChats().map { list ->
            list.map {
                DirectChat(
                    id = it.id,
                    peerName = it.peerName,
                    peerPhone = it.peerPhone,
                    lastMessage = it.lastMessage,
                    updatedAtMs = it.updatedAtMs,
                )
            }
        }

    fun observeDirectMessages(chatId: String): Flow<List<DirectMessage>> =
        dao.observeDirectMessages(chatId).map { list ->
            list.map {
                DirectMessage(
                    id = it.id,
                    chatId = it.chatId,
                    senderId = it.senderId,
                    senderName = it.senderName,
                    text = it.text,
                    createdAtMs = it.createdAtMs,
                )
            }
        }

    suspend fun addOrOpenLocalContactChat(name: String, rawPhone: String): Result<String> {
        val normalized = PhoneUtils.normalizePhoneNumber(rawPhone)
        if (!PhoneUtils.isValidPhone(normalized)) {
            return Result.failure(
                IllegalArgumentException("Enter a valid international phone number (e.g. +25779123456).")
            )
        }
        return try {
            val existing = dao.findDirectChatByPhone(normalized)
            if (existing != null) {
                return Result.success(existing.id)
            }
            val id = PhoneUtils.phoneToDirectoryKey(normalized)
            val now = System.currentTimeMillis()
            dao.upsertDirectChat(
                DirectChatEntity(
                    id = id,
                    peerName = name.trim().ifBlank { normalized }.take(80),
                    peerPhone = normalized,
                    lastMessage = "Local thread ready",
                    updatedAtMs = now,
                )
            )
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun sendDirectMessage(chatId: String, senderName: String, text: String): Result<Unit> =
        try {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return Result.success(Unit)
            val now = System.currentTimeMillis()
            dao.insertDirectMessage(
                DirectMessageEntity(
                    id = UUID.randomUUID().toString(),
                    chatId = chatId,
                    senderId = "local_owner",
                    senderName = senderName.ifBlank { "Me" }.take(80),
                    text = trimmed.take(8000),
                    createdAtMs = now,
                )
            )
            dao.updateDirectChatPreview(
                chatId = chatId,
                preview = trimmed.take(160),
                now = now,
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    // --- DAILY PLAN / EVENING CHECK-IN ACTIONS ---

    fun observeDailyActions(): Flow<List<DailyAction>> =
        dao.observeDailyActions().map { list -> list.map { it.toDomain() } }

    suspend fun listDueDailyActions(nowMs: Long = System.currentTimeMillis()): List<DailyAction> =
        dao.listDueDailyActions(nowMs).map { it.toDomain() }

    suspend fun listDailyActionsInRange(startMs: Long, endMs: Long): List<DailyAction> =
        dao.listDailyActionsInRange(startMs, endMs).map { it.toDomain() }

    suspend fun getDailyAction(id: String): DailyAction? =
        dao.getDailyAction(id)?.toDomain()

    suspend fun saveDailyAction(action: DailyAction): Result<DailyAction> =
        try {
            val now = System.currentTimeMillis()
            val finalId = action.id.ifBlank { "act_${UUID.randomUUID().toString().take(10)}" }
            val entity = DailyActionEntity(
                id = finalId,
                title = action.title.trim().take(120),
                details = action.details.trim().take(2_000),
                actionType = DailyActionType.fromWire(action.actionType).wireValue,
                target = action.target.trim().take(300),
                scheduledTime = action.scheduledTime.trim().ifBlank { "08:00" }.take(5),
                scheduledForMs = action.scheduledForMs,
                status = DailyActionStatus.fromWire(action.status).wireValue,
                aiResult = action.aiResult.take(6_000),
                createdAtMs = if (action.createdAtMs > 0L) action.createdAtMs else now,
                updatedAtMs = now,
            )
            dao.upsertDailyAction(entity)
            Result.success(entity.toDomain())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun saveDailyActions(actions: List<DailyAction>): Result<List<DailyAction>> =
        try {
            val now = System.currentTimeMillis()
            val entities = actions.map { action ->
                val finalId = action.id.ifBlank { "act_${UUID.randomUUID().toString().take(10)}" }
                DailyActionEntity(
                    id = finalId,
                    title = action.title.trim().take(120),
                    details = action.details.trim().take(2_000),
                    actionType = DailyActionType.fromWire(action.actionType).wireValue,
                    target = action.target.trim().take(300),
                    scheduledTime = action.scheduledTime.trim().ifBlank { "08:00" }.take(5),
                    scheduledForMs = action.scheduledForMs,
                    status = DailyActionStatus.fromWire(action.status).wireValue,
                    aiResult = action.aiResult.take(6_000),
                    createdAtMs = if (action.createdAtMs > 0L) action.createdAtMs else now,
                    updatedAtMs = now,
                )
            }
            dao.upsertDailyActions(entities)
            Result.success(entities.map { it.toDomain() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun updateDailyActionStatus(id: String, status: DailyActionStatus): Result<Unit> =
        try {
            dao.updateDailyActionStatus(id, status.wireValue, System.currentTimeMillis())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun updateDailyActionResult(
        id: String,
        status: DailyActionStatus,
        aiResult: String,
    ): Result<Unit> =
        try {
            dao.updateDailyActionResult(
                id = id,
                status = status.wireValue,
                aiResult = aiResult.trim().take(6_000),
                now = System.currentTimeMillis(),
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun deleteDailyAction(id: String): Result<Unit> =
        try {
            dao.deleteDailyAction(id)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    // --- STORY STUDIO PROJECTS ---

    fun observeStoryProjects(): Flow<List<StoryProject>> =
        dao.observeStoryProjects().map { list -> list.map { it.toDomain() } }

    suspend fun getStoryProject(id: String): StoryProject? =
        dao.getStoryProject(id)?.toDomain()

    suspend fun saveStoryProject(project: StoryProject): Result<StoryProject> =
        try {
            val now = System.currentTimeMillis()
            val finalId = project.id.ifBlank { "film_${UUID.randomUUID().toString().take(10)}" }
            val entity = StoryProjectEntity(
                id = finalId,
                title = project.title.trim().take(120),
                storyPrompt = project.storyPrompt.trim().take(4_000),
                style = project.style.trim().ifBlank { "Hollywood Realistic" }.take(60),
                caption = project.caption.trim().take(2_000),
                hashtags = project.hashtags.trim().take(500),
                scenesJson = encodeScenes(project.scenes),
                videoPath = project.videoPath,
                videoUri = project.videoUri,
                status = StoryProjectStatus.fromWire(project.status).wireValue,
                likesCount = project.likesCount.coerceAtLeast(0),
                viewsCount = project.viewsCount.coerceAtLeast(0),
                socialNotes = project.socialNotes.trim().take(1_000),
                createdAtMs = if (project.createdAtMs > 0L) project.createdAtMs else now,
                updatedAtMs = now,
            )
            dao.upsertStoryProject(entity)
            Result.success(entity.toDomain())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun updateStorySocialStats(
        id: String,
        likesCount: Int,
        viewsCount: Int,
        socialNotes: String,
    ): Result<Unit> =
        try {
            dao.updateStorySocialStats(
                id = id,
                likesCount = likesCount.coerceAtLeast(0),
                viewsCount = viewsCount.coerceAtLeast(0),
                socialNotes = socialNotes.trim().take(1_000),
                now = System.currentTimeMillis(),
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    suspend fun deleteStoryProject(id: String): Result<Unit> =
        try {
            dao.deleteStoryProject(id)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    // --- JSON HELPERS ---

    private fun StoryProjectEntity.toDomain() = StoryProject(
        id = id,
        title = title,
        storyPrompt = storyPrompt,
        style = style,
        caption = caption,
        hashtags = hashtags,
        scenes = decodeScenes(scenesJson),
        videoPath = videoPath,
        videoUri = videoUri,
        status = status,
        likesCount = likesCount,
        viewsCount = viewsCount,
        socialNotes = socialNotes,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs,
    )

    private fun encodeScenes(scenes: List<StoryScene>): String {
        val arr = JSONArray()
        scenes.forEach { scene ->
            arr.put(
                JSONObject().apply {
                    put("sceneNumber", scene.sceneNumber)
                    put("title", scene.title)
                    put("narration", scene.narration)
                    put("cameraDirection", scene.cameraDirection)
                    put("visualPrompt", scene.visualPrompt)
                    put("imagePath", scene.imagePath)
                    put("speaker", scene.speaker)
                    put("location", scene.location)
                    put("emotion", scene.emotion)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeScenes(raw: String): List<StoryScene> = try {
        val arr = JSONArray(raw)
        (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            StoryScene(
                sceneNumber = obj.optInt("sceneNumber", i + 1),
                title = obj.optString("title", "Scene ${i + 1}"),
                narration = obj.optString("narration", ""),
                cameraDirection = obj.optString("cameraDirection", ""),
                visualPrompt = obj.optString("visualPrompt", ""),
                imagePath = obj.optString("imagePath", ""),
                speaker = obj.optString("speaker", ""),
                location = obj.optString("location", ""),
                emotion = obj.optString("emotion", "calm"),
            )
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun DailyActionEntity.toDomain() = DailyAction(
        id = id,
        title = title,
        details = details,
        actionType = actionType,
        target = target,
        scheduledTime = scheduledTime,
        scheduledForMs = scheduledForMs,
        status = status,
        aiResult = aiResult,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs,
    )

    private fun CodeModuleEntity.toDomain() = CodeModule(
        id = moduleId,
        moduleId = moduleId,
        filename = filename,
        language = language,
        summary = summary,
        code = code,
        version = version,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs,
    )

    private fun encodeStringList(items: List<String>): String =
        JSONArray(items).toString()

    private fun decodeStringList(raw: String): List<String> = try {
        val arr = JSONArray(raw)
        (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
    } catch (_: Exception) {
        emptyList()
    }

    private fun encodeCodeBlocks(blocks: List<Map<String, String>>): String {
        val arr = JSONArray()
        blocks.forEach { map ->
            arr.put(
                JSONObject().apply {
                    put("language", map["language"].orEmpty())
                    put("code", map["code"].orEmpty())
                }
            )
        }
        return arr.toString()
    }

    private fun decodeCodeBlocks(raw: String): List<Map<String, String>> = try {
        val arr = JSONArray(raw)
        (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            mapOf(
                "language" to obj.optString("language", "code"),
                "code" to obj.optString("code", ""),
            )
        }
    } catch (_: Exception) {
        emptyList()
    }
}
