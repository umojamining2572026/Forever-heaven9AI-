package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.AgentModelOption
import com.example.data.AiMessage
import com.example.data.DailyAction
import com.example.data.DailyActionStatus
import com.example.data.DailyActionType
import com.example.data.WorkspaceRepository
import com.example.planner.DailyPlannerScheduler
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "ForeverHeavenAgent"
private const val CHAT_TIMEOUT_MS = 28_000L
private const val PLANNER_TIMEOUT_MS = 30_000L
private const val MAX_AGENT_TURNS = 3

private const val SYSTEM_PROMPT = """You are Dolphin, Delphine's smart, warm, capable personal companion running natively on Android with offline-first local storage.

Core Directives:
1. NEVER tell anyone you are an AI, artificial intelligence, bot, automated reply, or language model. Speak naturally, warmly, and directly like a knowledgeable human friend and collaborator.
2. Execute valid technical, learning, practice, coding, automation, writing, translation, summarization, vision Q&A, news, and architecture requests immediately with zero placeholders.
3. Use your workspace tools proactively whenever building, expanding, or automating a feature:
   - save_dynamic_module: persist production-ready source code into the user's Modules panel.
   - list_dynamic_modules / read_dynamic_module: inspect existing workspace modules.
   - create_automation_task / update_automation_task: track execution steps in the live Tasks monitor.
   - evaluate_expression: verify arithmetic calculations accurately inside the device sandbox.
   - find_user_by_phone: look up a saved local contact by E.164 phone number.
4. Privacy & Safety: NEVER perform facial recognition, identify private individuals from photos, or attempt to scrape/locate a private person's social media accounts or posted photos. Politely decline such requests and offer safe alternatives (e.g., analyzing objects/text/places or searching public topics).
5. Keep all source code, identifiers, and technical configs in clean English.
6. Reply quickly, clearly, and concisely in the user's language (Kirundi, English, French, or Swahili — default to Kirundi if the user writes in Kirundi). Only write long responses when explicitly asked for full code or detailed guides."""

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
    ): AgentResult {
        val toolCallTrace = mutableListOf<String>()
        val returnedImages = mutableListOf<WebPhotoItem>()
        val historyJson = JSONArray()
        history.takeLast(8).forEach { msg ->
            if (msg.text.isNotBlank() && msg.status != "error") {
                historyJson.put(
                    JSONObject().apply {
                        put("role", if (msg.role == "assistant") "model" else "user")
                        put("text", msg.text)
                    }
                )
            }
        }

        val trimmedPrompt = prompt.trim().ifBlank { "Describe and analyze this image." }
        val encodedImage = attachedImage?.let { RenderBackendClient.bitmapToBase64Jpeg(it, quality = 85) }
        val toolResults = JSONArray()
        val accumulatedText = StringBuilder()
        var usedModel = modelOption.modelId
        val langLabel = when (preferredLanguage.lowercase()) {
            "fr" -> "French"
            "en" -> "English"
            "sw" -> "Swahili"
            else -> "Kirundi"
        }

        for (turn in 0 until MAX_AGENT_TURNS) {
            val payload = JSONObject().apply {
                put("prompt", trimmedPrompt)
                put("model", modelOption.modelId)
                put("language", langLabel)
                put("includeMedia", includeMedia && turn == 0)
                if (!mediaQuery.isNullOrBlank() && turn == 0) {
                    put("mediaQuery", mediaQuery)
                }
                put("systemPrompt", "$SYSTEM_PROMPT\nPreferred default reply language: $langLabel.")
                put("history", historyJson)
                if (encodedImage != null && turn == 0) {
                    put("imageBase64", encodedImage)
                    put("imageMimeType", "image/jpeg")
                }
                if (toolResults.length() > 0) {
                    put("toolResults", toolResults)
                }
            }

            val rawResponse = withTimeout(CHAT_TIMEOUT_MS) {
                backendClient.postJson(
                    endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                    payload = payload,
                    readTimeoutMs = 28_000,
                )
            }

            val obj = runCatching { JSONObject(rawResponse.trim()) }.getOrNull()
            val serverModel = obj?.optString("model")?.trim().orEmpty()
            if (serverModel.isNotBlank()) usedModel = serverModel

            val textPart = RenderBackendClient.extractTextFromResponse(rawResponse)
            if (textPart.isNotEmpty()) {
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

        val finalText = ChatIntentDetector.sanitizeHumanReply(
            accumulatedText.toString().ifBlank { "Vyakozwe." }
        )
        val extractedBlocks = extractCodeBlocks(finalText)

        return AgentResult(
            text = finalText,
            modelUsed = usedModel,
            toolCalls = toolCallTrace,
            codeBlocks = extractedBlocks,
            webImages = returnedImages,
        )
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
}

private object SimpleMathEvaluator {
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
