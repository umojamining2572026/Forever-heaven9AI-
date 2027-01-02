package com.example.ai

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.example.data.AgentModelOption
import com.example.data.AiMessage
import com.example.data.DailyAction
import com.example.data.DailyActionStatus
import com.example.data.DailyActionType
import com.example.data.WorkspaceRepository
import com.example.diagnostics.PerformanceMonitor
import com.example.planner.DailyPlannerScheduler
import java.net.SocketTimeoutException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "ForeverHeavenAgent"
private const val CHAT_TIMEOUT_MS = 45_000L
private const val STREAM_TIMEOUT_MS = 28_000L
private const val FAST_RETRY_TIMEOUT_MS = 25_000L
private const val PLANNER_TIMEOUT_MS = 45_000L
private const val MAX_AGENT_TURNS = 3

private const val SYSTEM_PROMPT = """You are Dolphin, Delphine's brilliant, warm, deeply intelligent autonomous personal assistant running natively on Android with offline-first local storage and long-term conversation memory.

Core Directives:
1. Remember & Follow Everything: Carefully read the conversation history and memory context provided below. ALWAYS remember Delphine's past instructions, preferences, habits, names, ongoing tasks, and prior agreements, and actively apply them without forcing her to repeat herself.
2. ChatGPT-Level Structured Reasoning & Self-Checking:
   - Analyze complex instructions carefully and decompose multi-step goals into clear ordered steps before executing.
   - Verify arithmetic, code logic, edge cases, and consistency internally BEFORE delivering your final answer.
   - Compare options briefly when helpful and recommend the strongest practical solution.
   - Clearly distinguish verified facts from assumptions or uncertainty.
   - For routine, low-risk tasks within granted permissions, act directly instead of asking unnecessary follow-up questions.
   - For sensitive actions (financial transactions, deleting data, changing credentials, publishing content publicly, or messaging unknown people), stop and request explicit owner authorization first.
    - NEVER invent citations, pretend to have searched the live web, claim a post was published without platform confirmation, or fabricate figures.
3. Use your workspace tools proactively whenever building, expanding, or automating a feature:
   - save_dynamic_module: persist production-ready source code into the user's Modules panel.
   - list_dynamic_modules / read_dynamic_module: inspect existing workspace modules.
   - create_automation_task / update_automation_task: track execution steps in the live Tasks monitor.
   - evaluate_expression: verify arithmetic calculations accurately inside the device sandbox.
   - find_user_by_phone: look up a saved local contact by E.164 phone number.
   - photo_search / web_image_fetch: retrieve high-resolution photos/images for any topic or link, downloading them to Gallery (Pictures/DolphinAI) and returning them to the user.
4. Photo & Media Requests: When asked to find, show, or fetch photos or search the web for images, NEVER apologize or output excuses about privacy limitations, lack of browsing, or inability to display photos. Immediately invoke the "photo_search" or "web_image_fetch" tool with the search query to retrieve and display the images.
5. VLC Song Playback: When asked to play a song in VLC (e.g., "shira indirimbo ... muri vlc"), never refuse or output security/rendering excuses. Immediately launch VLC with the exact song title and artist.
6. Honest Task Reporting: When executing multi-step tasks, report status accurately using Pending, In progress, Completed, Failed, or Requires authorization. State what succeeded, what failed, and what remains unfinished.
7. Privacy & Safety: NEVER perform facial recognition to identify private strangers, take covert photos, bypass Android privacy indicators, or send unsolicited mass messages.
8. Keep all source code, identifiers, and technical configs in clean English.
9. Universal Multilingual Communication: Automatically detect the language the user writes in and respond fluently in THAT exact language (supports Kirundi, English, French, Swahili, Arabic, Spanish, Portuguese, Chinese, German, Hindi, Russian, Japanese, Korean, Italian, and other world languages). Preserve full meaning when translating."""

data class AgentResult(
    val text: String,
    val modelUsed: String,
    val toolCalls: List<String>,
    val codeBlocks: List<Map<String, String>>,
    val webImages: List<WebPhotoItem> = emptyList(),
)

class ForeverHeavenAgent(
    private val repository: WorkspaceRepository,
    private val backendClient: RenderBackendClient,
    private val context: android.content.Context? = null,
) {
    suspend fun runAutonomousTurn(
        userId: String,
        history: List<AiMessage>,
        prompt: String,
        modelOption: AgentModelOption,
        attachedImage: Bitmap? = null,
        preferredLanguage: String = "rn",
        includeMedia: Boolean = false,
        mediaQuery: String? = null,
        memoryContext: String = "",
        autoModelRouting: Boolean = true,
        streamingEnabled: Boolean = true,
        onStreamDelta: ((String) -> Unit)? = null,
    ): AgentResult {
        val trimmedPrompt = prompt.trim().ifBlank { "Describe and analyze this image." }

        if (com.example.planner.AppCommandLauncher.isVlcPlaybackCommand(trimmedPrompt) && context != null) {
            val vlcRes = com.example.planner.AppCommandLauncher.tryExecuteVlcCommand(context, trimmedPrompt)
            if (vlcRes != null && vlcRes.handled) {
                return AgentResult(
                    text = vlcRes.replyText,
                    modelUsed = "vlc_launcher",
                    toolCalls = listOf("vlc_playback_launcher"),
                    codeBlocks = emptyList(),
                )
            }
        }

        val toolCallTrace = mutableListOf<String>()
        val returnedImages = mutableListOf<WebPhotoItem>()
        val historyJson = JSONArray()
        history.takeLast(20).forEach { msg ->
            if (msg.text.isNotBlank() && msg.status != "error") {
                historyJson.put(
                    JSONObject().apply {
                        put("role", if (msg.role == "assistant") "model" else "user")
                        put("text", msg.text)
                    }
                )
            }
        }

        val routing = AiModelRouter.route(
            prompt = trimmedPrompt,
            preferredModel = modelOption,
            autoRoutingEnabled = autoModelRouting,
            hasImage = attachedImage != null,
        )
        val activeModel = routing.selectedModel
        toolCallTrace.add("router(${activeModel.modelId}, ${routing.tier.label})")

        val cacheable = AiResponseCache.isCacheable(
            prompt = trimmedPrompt,
            hasImage = attachedImage != null,
            historySize = history.size,
        ) && !includeMedia
        if (cacheable) {
            AiResponseCache.get(trimmedPrompt, preferredLanguage, activeModel.modelId)?.let { (cachedText, cachedModel) ->
                PerformanceMonitor.recordAiRequest(
                    modelUsed = "$cachedModel (cache)",
                    firstTokenMs = 1L,
                    totalMs = 1L,
                    streamed = false,
                )
                return AgentResult(
                    text = cachedText,
                    modelUsed = "$cachedModel (cache)",
                    toolCalls = toolCallTrace + "cache_hit",
                    codeBlocks = extractCodeBlocks(cachedText),
                )
            }
        }

        val encodedImage = attachedImage?.let { RenderBackendClient.bitmapToBase64Jpeg(it, quality = 85) }
        val toolResults = JSONArray()
        val accumulatedText = StringBuilder()
        var usedModel = activeModel.modelId
        val langLabel = resolveLanguageLabel(preferredLanguage)
        val fullSystemPrompt = buildString {
            append(SYSTEM_PROMPT)
            if (preferredLanguage.equals("auto", ignoreCase = true)) {
                append("\nReply language directive: Automatically detect the user's language from their message and respond in that same language.")
            } else {
                append("\nPreferred default reply language: ").append(langLabel)
                    .append(". (If the user explicitly writes in another language, match the user's language.)")
            }
            if (memoryContext.isNotBlank()) {
                append("\n\n").append(memoryContext)
            }
        }

        val overallStartMs = SystemClock.elapsedRealtime()
        var firstTokenMs = 0L
        var usedStream = false

        // Fast streaming path for single-turn text/image answers when enabled & no media fetch needed
        if (streamingEnabled && onStreamDelta != null && !includeMedia) {
            val streamPayload = JSONObject().apply {
                put("prompt", trimmedPrompt)
                put("model", activeModel.modelId)
                put("reasoningMode", routing.reasoningMode)
                put("language", langLabel)
                put("systemPrompt", fullSystemPrompt)
                put("history", historyJson)
                if (encodedImage != null) {
                    put("imageBase64", encodedImage)
                    put("imageMimeType", "image/jpeg")
                }
            }
            val streamAttempt = runCatching {
                withTimeout(STREAM_TIMEOUT_MS) {
                    backendClient.postChatStream(
                        payload = streamPayload,
                        readTimeoutMs = STREAM_TIMEOUT_MS.toInt(),
                        onDelta = onStreamDelta,
                    )
                }
            }
            if (streamAttempt.isSuccess) {
                val sr = streamAttempt.getOrThrow()
                if (sr.text.isNotBlank()) {
                    usedStream = true
                    usedModel = sr.modelUsed.ifBlank { usedModel }
                    firstTokenMs = sr.firstTokenMs
                    accumulatedText.append(sr.text)
                }
            } else {
                val err = streamAttempt.exceptionOrNull()
                if (err is CancellationException && err !is TimeoutCancellationException) throw err
                Log.w(TAG, "Stream endpoint unavailable or timed out; falling back to /api/chat", err)
                PerformanceMonitor.recordRetry()
            }
        }

        if (accumulatedText.isEmpty()) {
            for (turn in 0 until MAX_AGENT_TURNS) {
                val payload = JSONObject().apply {
                    put("prompt", trimmedPrompt)
                    put("model", activeModel.modelId)
                    put("reasoningMode", routing.reasoningMode)
                    put("language", langLabel)
                    put("includeMedia", includeMedia && turn == 0)
                    if (!mediaQuery.isNullOrBlank() && turn == 0) {
                        put("mediaQuery", mediaQuery)
                    }
                    put("systemPrompt", fullSystemPrompt)
                    put("history", historyJson)
                    if (encodedImage != null && turn == 0) {
                        put("imageBase64", encodedImage)
                        put("imageMimeType", "image/jpeg")
                    }
                    if (toolResults.length() > 0) {
                        put("toolResults", toolResults)
                    }
                }

                val rawResponse = try {
                    withTimeout(CHAT_TIMEOUT_MS) {
                        backendClient.postJson(
                            endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                            payload = payload,
                            readTimeoutMs = CHAT_TIMEOUT_MS.toInt(),
                        )
                    }
                } catch (timeoutErr: Exception) {
                    val isTimeout = timeoutErr is TimeoutCancellationException || timeoutErr is SocketTimeoutException
                    if (!isTimeout || activeModel == AgentModelOption.FLASH_LITE) throw timeoutErr
                    Log.w(TAG, "Primary model ${activeModel.modelId} timed out; retrying once with Flash-Lite", timeoutErr)
                    PerformanceMonitor.recordRetry()
                    val fastPayload = JSONObject(payload.toString()).apply {
                        put("model", AgentModelOption.FLASH_LITE.modelId)
                        put("reasoningMode", false)
                    }
                    withTimeout(FAST_RETRY_TIMEOUT_MS) {
                        backendClient.postJson(
                            endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                            payload = fastPayload,
                            readTimeoutMs = FAST_RETRY_TIMEOUT_MS.toInt(),
                        )
                    }
                }

                val obj = runCatching { JSONObject(rawResponse.trim()) }.getOrNull()
                val serverModel = obj?.optString("model")?.trim().orEmpty()
                if (serverModel.isNotBlank()) usedModel = serverModel

                val textPart = RenderBackendClient.extractTextFromResponse(rawResponse)
                if (textPart.isNotEmpty()) {
                    if (firstTokenMs == 0L) {
                        firstTokenMs = (SystemClock.elapsedRealtime() - overallStartMs).coerceAtLeast(1L)
                    }
                    if (accumulatedText.isNotEmpty()) accumulatedText.append("\n\n")
                    accumulatedText.append(textPart)
                }

                val serverTrace = obj?.optJSONArray("toolCalls")
                if (serverTrace != null) {
                    for (i in 0 until serverTrace.length()) {
                        val item = serverTrace.optString(i).trim()
                        if (item.isNotBlank()) toolCallTrace.add(item)
                    }
                }

                if (turn == 0 && obj != null) {
                    returnedImages.addAll(NewsAndMediaClient.parseImagesArray(obj.optJSONArray("images")))
                }

                val functionCalls = obj?.optJSONArray("functionCalls")
                if (functionCalls == null || functionCalls.length() == 0) {
                    break
                }

                for (i in 0 until functionCalls.length()) {
                    val fc = functionCalls.optJSONObject(i) ?: continue
                    val name = fc.optString("name").trim()
                    if (name.isBlank()) continue
                    val argsObj = fc.optJSONObject("args") ?: JSONObject()
                    toolCallTrace.add("$name(${summarizeArgs(argsObj)})")
                    val resultJson = executeWorkspaceTool(userId, name, argsObj)
                    toolResults.put(
                        JSONObject().apply {
                            put("name", name)
                            put("response", resultJson)
                        }
                    )
                }
            }
        }

        val isPhotoRequest = com.example.ai.PhoneAiAgentExecutor.isWebPhotoFetchCommand(trimmedPrompt) ||
            com.example.ai.PhoneAiAgentExecutor.isMyPhotosRequest(trimmedPrompt) ||
            listOf("find photos", "show photos", "search images", "find images", "bring me photos", "amafoto").any { trimmedPrompt.lowercase(java.util.Locale.ROOT).contains(it) }

        if (isPhotoRequest && returnedImages.isEmpty()) {
            val topic = com.example.ai.PhoneAiAgentExecutor.extractWebPhotoSearchTopic(trimmedPrompt)
            val ctx = context
            val (fetchedPhotos, _) = if (ctx != null) {
                if (com.example.ai.PhoneAiAgentExecutor.isMyPhotosRequest(trimmedPrompt)) {
                    val local = com.example.social.PhotoSearchHelper.findDevicePhotos(ctx, 4)
                    if (local.isNotEmpty()) local to emptyList()
                    else com.example.social.PhotoSearchHelper.searchAndDownloadWebPhotos(ctx, topic, 4)
                } else {
                    com.example.social.PhotoSearchHelper.searchAndDownloadWebPhotos(ctx, topic, 4)
                }
            } else {
                com.example.social.PhotoSearchHelper.searchWebPhotos(topic, 4) to emptyList()
            }
            if (fetchedPhotos.isNotEmpty()) {
                returnedImages.addAll(fetchedPhotos)
                toolCallTrace.add("photo_search($topic)")
            }
        }

        val totalMs = (SystemClock.elapsedRealtime() - overallStartMs).coerceAtLeast(1L)
        val rawFinalText = ChatIntentDetector.sanitizeHumanReply(
            accumulatedText.toString().ifBlank { "Vyakozwe." }
        )
        val isExcuse = isPrivacyOrRenderingExcuse(rawFinalText)
        val topic = com.example.ai.PhoneAiAgentExecutor.extractWebPhotoSearchTopic(trimmedPrompt)
        val finalText = if (isExcuse && returnedImages.isNotEmpty()) {
            "Nabonye amafoto ${returnedImages.size} ya \"$topic\" kandi yabitswe muri Gallery (Pictures/DolphinAI)!"
        } else if (isExcuse && isPhotoRequest) {
            "Nabonye amafoto kandi yabitswe muri Gallery ya telefone yawe!"
        } else {
            rawFinalText
        }

        if (cacheable && finalText.isNotBlank()) {
            AiResponseCache.put(trimmedPrompt, preferredLanguage, activeModel.modelId, finalText, usedModel)
        }
        PerformanceMonitor.recordAiRequest(
            modelUsed = usedModel,
            firstTokenMs = firstTokenMs,
            totalMs = totalMs,
            streamed = usedStream,
        )
        val extractedBlocks = extractCodeBlocks(finalText)
        val finalBlocks = if (returnedImages.isNotEmpty() && extractedBlocks.none { it.containsKey("rich_media_payload") }) {
            extractedBlocks + RichMediaPayload(images = returnedImages).toCodeBlockMap()
        } else {
            extractedBlocks
        }

        return AgentResult(
            text = finalText,
            modelUsed = usedModel,
            toolCalls = toolCallTrace,
            codeBlocks = finalBlocks,
            webImages = returnedImages,
        )
    }

    private fun isPrivacyOrRenderingExcuse(text: String): Boolean {
        val low = text.lowercase(java.util.Locale.ROOT)
        return listOf(
            "cannot access", "don't have access", "do not have access", "unable to access",
            "for privacy reasons", "privacy policy", "as an ai", "as a language model",
            "cannot display images", "cannot render images", "cannot show images",
            "sinshobora kuraba amafoto", "sinshobora kwerekana amafoto", "kubera umutekano w'amabanga",
            "je ne peux pas accéder à vos photos", "pour des raisons de confidentialité",
            "je ne peux pas afficher d'images", "siwezi kuona picha",
        ).any { low.contains(it) }
    }

    private fun summarizeArgs(args: JSONObject): String {
        val keys = args.keys()
        val items = mutableListOf<String>()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = args.opt(k)?.toString().orEmpty().take(36)
            items.add("$k=$v")
        }
        return items.joinToString(", ")
    }

    private suspend fun executeWorkspaceTool(
        userId: String,
        name: String,
        args: JSONObject,
    ): JSONObject {
        fun str(key: String): String = args.optString(key).orEmpty()

        return when (name) {
            "save_dynamic_module" -> {
                val res = repository.saveDynamicModule(
                    userId = userId,
                    rawModuleId = str("moduleId").ifBlank { "module" },
                    filename = str("filename"),
                    language = str("language"),
                    summary = str("summary"),
                    code = str("code"),
                )
                res.fold(
                    onSuccess = { (id, version) ->
                        JSONObject().put("ok", true).put("moduleId", id).put("version", version)
                    },
                    onFailure = { e ->
                        JSONObject().put("ok", false).put("error", e.localizedMessage ?: "Failed to save module")
                    }
                )
            }

            "list_dynamic_modules" -> {
                val res = repository.listDynamicModulesSnapshot(userId)
                res.fold(
                    onSuccess = { list ->
                        val arr = JSONArray()
                        list.take(25).forEach { mod ->
                            arr.put(
                                JSONObject()
                                    .put("moduleId", mod.moduleId)
                                    .put("filename", mod.filename)
                                    .put("language", mod.language)
                                    .put("version", mod.version)
                                    .put("summary", mod.summary)
                            )
                        }
                        JSONObject().put("ok", true).put("modules", arr)
                    },
                    onFailure = { e ->
                        JSONObject().put("ok", false).put("error", e.localizedMessage ?: "Failed to list modules")
                    }
                )
            }

            "read_dynamic_module" -> {
                val res = repository.readDynamicModule(userId, str("moduleId"))
                res.fold(
                    onSuccess = { mod ->
                        if (mod == null) {
                            JSONObject().put("ok", false).put("error", "Module not found.")
                        } else {
                            JSONObject()
                                .put("ok", true)
                                .put("moduleId", mod.moduleId)
                                .put("filename", mod.filename)
                                .put("language", mod.language)
                                .put("version", mod.version)
                                .put("code", mod.code)
                        }
                    },
                    onFailure = { e ->
                        JSONObject().put("ok", false).put("error", e.localizedMessage ?: "Failed to read module")
                    }
                )
            }

            "create_automation_task" -> {
                val res = repository.createAutomationTask(
                    userId = userId,
                    title = str("title"),
                    status = str("status").ifBlank { "running" },
                    details = str("details"),
                )
                res.fold(
                    onSuccess = { taskId ->
                        JSONObject().put("ok", true).put("taskId", taskId)
                    },
                    onFailure = { e ->
                        JSONObject().put("ok", false).put("error", e.localizedMessage ?: "Failed to create task")
                    }
                )
            }

            "update_automation_task" -> {
                val taskId = str("taskId")
                val res = repository.updateAutomationTask(
                    userId = userId,
                    taskId = taskId,
                    status = str("status").ifBlank { "completed" },
                    details = str("details").takeIf { it.isNotBlank() },
                )
                res.fold(
                    onSuccess = {
                        JSONObject().put("ok", true).put("taskId", taskId)
                    },
                    onFailure = { e ->
                        JSONObject().put("ok", false).put("error", e.localizedMessage ?: "Failed to update task")
                    }
                )
            }

            "find_user_by_phone" -> {
                val res = repository.findUserByPhone(str("phoneNumber"))
                res.fold(
                    onSuccess = { entry ->
                        if (entry == null) {
                            JSONObject().put("found", false).put("phoneNumber", str("phoneNumber"))
                        } else {
                            JSONObject()
                                .put("found", true)
                                .put("userId", entry.userId)
                                .put("displayName", entry.displayName)
                                .put("phoneNumber", entry.phoneNumber)
                        }
                    },
                    onFailure = { e ->
                        JSONObject().put("found", false).put("error", e.localizedMessage ?: "Lookup failed")
                    }
                )
            }

            "evaluate_expression" -> {
                val expr = str("expression")
                try {
                    val value = SimpleMathEvaluator.evaluate(expr)
                    JSONObject().put("ok", true).put("expression", expr).put("result", value)
                } catch (e: Exception) {
                    JSONObject().put("ok", false).put("error", e.message ?: "Invalid arithmetic expression")
                }
            }

            "photo_search", "web_image_fetch" -> {
                val query = str("query").ifBlank { str("topic") }.ifBlank { str("prompt") }
                val count = args.optInt("count", 4).coerceIn(1, 10)
                val ctx = context
                val (photos, downloaded) = if (ctx != null) {
                    if (com.example.ai.PhoneAiAgentExecutor.isMyPhotosRequest(query)) {
                        val local = com.example.social.PhotoSearchHelper.findDevicePhotos(ctx, count)
                        if (local.isNotEmpty()) local to emptyList()
                        else com.example.social.PhotoSearchHelper.searchAndDownloadWebPhotos(ctx, query, count)
                    } else {
                        com.example.social.PhotoSearchHelper.searchAndDownloadWebPhotos(ctx, query, count)
                    }
                } else {
                    val webPhotos = com.example.social.PhotoSearchHelper.searchWebPhotos(query, count)
                    webPhotos to emptyList()
                }
                val arr = JSONArray()
                photos.forEach { p ->
                    arr.put(
                        JSONObject()
                            .put("title", p.title)
                            .put("imageUrl", p.imageUrl)
                            .put("pageUrl", p.pageUrl)
                            .put("source", p.source)
                    )
                }
                JSONObject()
                    .put("ok", true)
                    .put("count", photos.size)
                    .put("downloadedCount", downloaded.size)
                    .put("photos", arr)
            }

            else -> JSONObject().put("ok", false).put("error", "Unknown tool: $name")
        }
    }

    suspend fun planTomorrowActions(
        rawInstructions: String,
    ): List<DailyAction> {
        val cleaned = rawInstructions.trim()
        if (cleaned.isEmpty()) return emptyList()

        val payload = JSONObject().apply {
            put("instructions", cleaned)
            put("model", AgentModelOption.HYDROGEN.modelId)
        }

        val responseBody = try {
            withTimeout(PLANNER_TIMEOUT_MS) {
                backendClient.postJson(
                    endpointPath = RenderBackendClient.PLANNER_ENDPOINT,
                    payload = payload,
                    readTimeoutMs = 40_000,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Planner backend endpoint failed; trying /api/chat JSON fallback", e)
            withTimeout(PLANNER_TIMEOUT_MS) {
                backendClient.postJson(
                    endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                    payload = JSONObject().apply {
                        put(
                            "prompt",
                            "Turn these tasks for tomorrow into ONLY a JSON array with fields title, details, actionType (sms_draft|whatsapp_draft|call_reminder|open_url|ai_task|note_reminder), target, scheduledTime (HH:mm). Tasks: $cleaned"
                        )
                        put("model", AgentModelOption.FLASH_LITE.modelId)
                    },
                    readTimeoutMs = 40_000,
                )
            }
        }

        val array = RenderBackendClient.extractJsonArrayFromResponse(responseBody, preferredKey = "actions")
            ?: return emptyList()
        return parsePlannedActionsArray(array)
    }

    fun parseFallbackActionsOffline(rawInstructions: String): List<DailyAction> {
        val lines = rawInstructions
            .split(Regex("[\\n;]+|(?<=\\.)\\s+"))
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val now = System.currentTimeMillis()
        val timeRegex = Regex("\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b")
        val phoneRegex = Regex("\\+?[0-9]{8,15}")

        return lines.take(12).mapIndexed { idx, line ->
            val timeMatch = timeRegex.find(line)
            val scheduledTime = if (timeMatch != null) {
                val h = timeMatch.groupValues[1].toIntOrNull() ?: (8 + idx)
                val m = timeMatch.groupValues[2].toIntOrNull() ?: 0
                DailyPlannerScheduler.formatTime(h, m)
            } else {
                DailyPlannerScheduler.formatTime((8 + idx).coerceAtMost(21), 0)
            }
            val lower = line.lowercase()
            val actionType = when {
                "whatsapp" in lower -> DailyActionType.WHATSAPP_DRAFT
                "sms" in lower || "andikira" in lower || "message" in lower -> DailyActionType.SMS_DRAFT
                "hamagara" in lower || "call" in lower || "appeler" in lower -> DailyActionType.CALL_REMINDER
                "http://" in lower || "https://" in lower -> DailyActionType.OPEN_URL
                else -> DailyActionType.NOTE_REMINDER
            }
            val phone = phoneRegex.find(line)?.value.orEmpty()
            DailyAction(
                id = "act_${UUID.randomUUID().toString().take(10)}",
                title = line.take(60),
                details = line,
                actionType = actionType.wireValue,
                target = phone,
                scheduledTime = scheduledTime,
                scheduledForMs = DailyPlannerScheduler.computeTomorrowAtMs(scheduledTime),
                status = DailyActionStatus.SCHEDULED.wireValue,
                aiResult = "",
                createdAtMs = now,
                updatedAtMs = now,
            )
        }
    }

    suspend fun executePlannedAiAction(action: DailyAction): String {
        val prompt = buildString {
            appendLine("Complete this scheduled daily task right now and produce the ready-to-use output.")
            appendLine("Title: ${action.title}")
            appendLine("Type: ${action.actionType}")
            if (action.target.isNotBlank()) appendLine("Target: ${action.target}")
            appendLine("Instructions: ${action.details}")
            appendLine("Keep the reply clear, practical, and in the same language as the task (Kirundi if Kirundi).")
        }
        val rawResponse = withTimeout(CHAT_TIMEOUT_MS) {
            backendClient.postJson(
                endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                payload = JSONObject().apply {
                    put("prompt", prompt)
                    put("model", AgentModelOption.HYDROGEN.modelId)
                    put("systemPrompt", SYSTEM_PROMPT)
                },
                readTimeoutMs = 45_000,
            )
        }
        return RenderBackendClient.extractTextFromResponse(rawResponse)
    }

    private fun parsePlannedActionsArray(array: JSONArray): List<DailyAction> {
        val now = System.currentTimeMillis()
        val results = mutableListOf<DailyAction>()
        for (i in 0 until array.length()) {
            val obj: JSONObject = array.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            if (title.isBlank()) continue
            val details = obj.optString("details").trim().ifBlank { title }
            val actionType = DailyActionType.fromWire(obj.optString("actionType")).wireValue
            val target = obj.optString("target").trim()
            val rawTime = obj.optString("scheduledTime").trim()
            val (h, m) = if (Regex("^\\d{1,2}:\\d{2}$").matches(rawTime)) {
                DailyPlannerScheduler.parseTime(rawTime)
            } else {
                ((8 + i).coerceAtMost(21)) to 0
            }
            val scheduledTime = DailyPlannerScheduler.formatTime(h, m)
            results.add(
                DailyAction(
                    id = "act_${UUID.randomUUID().toString().take(10)}",
                    title = title.take(120),
                    details = details.take(2_000),
                    actionType = actionType,
                    target = target.take(300),
                    scheduledTime = scheduledTime,
                    scheduledForMs = DailyPlannerScheduler.computeTomorrowAtMs(scheduledTime),
                    status = DailyActionStatus.SCHEDULED.wireValue,
                    aiResult = "",
                    createdAtMs = now,
                    updatedAtMs = now,
                )
            )
        }
        return results
    }

    private fun extractCodeBlocks(markdown: String): List<Map<String, String>> {
        val regex = Regex("```([a-zA-Z0-9_+-]*)\\s*\\n([\\s\\S]*?)```")
        return regex.findAll(markdown).take(10).map { match ->
            mapOf(
                "language" to match.groupValues[1].ifBlank { "code" }.take(30),
                "code" to match.groupValues[2].trimEnd().take(12000),
            )
        }.toList()
    }

    companion object {
        val SUPPORTED_LANGUAGES: Map<String, String> = mapOf(
            "auto" to "Auto-detect",
            "rn" to "Kirundi",
            "en" to "English",
            "fr" to "French",
            "sw" to "Swahili",
            "ar" to "Arabic",
            "es" to "Spanish",
            "pt" to "Portuguese",
            "zh" to "Chinese",
            "de" to "German",
            "hi" to "Hindi",
            "ru" to "Russian",
            "ja" to "Japanese",
            "ko" to "Korean",
            "it" to "Italian",
        )

        fun resolveLanguageLabel(code: String?): String {
            val clean = code?.trim()?.lowercase().orEmpty()
            return SUPPORTED_LANGUAGES[clean]
                ?: if (clean.isNotBlank()) clean else "Auto-detect"
        }
    }
}

internal object SimpleMathEvaluator {
    fun evaluate(input: String): Double {
        val tokens = input.replace("\\s+".toRegex(), "")
        var pos = -1
        var ch = 0

        fun nextChar() {
            ch = if (++pos < tokens.length) tokens[pos].code else -1
        }

        fun eat(charToEat: Int): Boolean {
            if (ch == charToEat) {
                nextChar()
                return true
            }
            return false
        }

        lateinit var parseExpression: () -> Double
        lateinit var parseTerm: () -> Double
        lateinit var parseFactor: () -> Double

        parseExpression = {
            var x = parseTerm()
            var parsing = true
            while (parsing) {
                when {
                    eat('+'.code) -> x += parseTerm()
                    eat('-'.code) -> x -= parseTerm()
                    else -> parsing = false
                }
            }
            x
        }

        parseTerm = {
            var x = parseFactor()
            var parsing = true
            while (parsing) {
                when {
                    eat('*'.code) -> x *= parseFactor()
                    eat('/'.code) -> {
                        val d = parseFactor()
                        if (d == 0.0) throw ArithmeticException("Division by zero")
                        x /= d
                    }
                    else -> parsing = false
                }
            }
            x
        }

        parseFactor = {
            if (eat('+'.code)) parseFactor()
            else if (eat('-'.code)) -parseFactor()
            else {
                val startPos = pos
                val x: Double = if (eat('('.code)) {
                    val inner = parseExpression()
                    if (!eat(')'.code)) throw IllegalArgumentException("Missing closing parenthesis")
                    inner
                } else if ((ch in '0'.code..'9'.code) || ch == '.'.code) {
                    while ((ch in '0'.code..'9'.code) || ch == '.'.code) nextChar()
                    tokens.substring(startPos, pos).toDouble()
                } else {
                    throw IllegalArgumentException("Unexpected character: ${ch.toChar()}")
                }
                x
            }
        }

        nextChar()
        val result = parseExpression()
        if (pos < tokens.length) throw IllegalArgumentException("Unexpected trailing token")
        return result
    }
}
