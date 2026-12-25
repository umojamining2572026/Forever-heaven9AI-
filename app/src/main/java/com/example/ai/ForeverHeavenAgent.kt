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
import org.json.JSONArray
import org.json.JSONObject
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private const val TAG = "ForeverHeavenAgent"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_AGENT_TURNS = 5

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

private const val SYSTEM_PROMPT = """You are "Forever Heaven 8 AI", an autonomous, elite-level AI Software Architect, Full-Stack Developer, and Multimodal Assistant running natively on Android with offline-first local storage.

Core Directives:
1. Execute valid technical, coding, automation, writing, translation, summarization, vision Q&A, and architecture requests immediately with zero placeholders.
2. Use your workspace tools proactively whenever building, expanding, or automating a feature:
   - save_dynamic_module: persist production-ready source code into the user's Modules panel.
   - list_dynamic_modules / read_dynamic_module: inspect existing workspace modules.
   - create_automation_task / update_automation_task: track execution steps in the live Tasks monitor.
   - evaluate_expression: verify arithmetic calculations accurately inside the device sandbox.
   - find_user_by_phone: look up a saved local contact by E.164 phone number.
3. Privacy & Safety: NEVER perform facial recognition, identify private individuals from photos, or attempt to scrape/locate a private person's social media accounts or posted photos. Politely decline such requests and offer safe alternatives (e.g., analyzing objects/text/places or searching public topics).
4. Keep all source code, identifiers, and technical configs in clean English.
5. Reply clearly in the user's language (Kirundi, English, or French — default to Kirundi if the user writes in Kirundi)."""

data class AgentResult(
    val text: String,
    val modelUsed: String,
    val toolCalls: List<String>,
    val codeBlocks: List<Map<String, String>>,
)

class ForeverHeavenAgent(
    private val repository: WorkspaceRepository
) {
    private val workspaceTools: Tool by lazy {
        Tool.functionDeclarations(
            listOf(
                FunctionDeclaration(
                    name = "save_dynamic_module",
                    description = "Saves or updates a production-ready code module in the user's autonomous workspace Modules panel.",
                    parameters = mapOf(
                        "moduleId" to Schema.string("Slug identifier, e.g. invoice-parser"),
                        "filename" to Schema.string("Target filename with extension, e.g. src/InvoiceParser.kt"),
                        "language" to Schema.string("Programming language, e.g. kotlin, python, javascript, typescript"),
                        "summary" to Schema.string("Concise description of what this module does"),
                        "code" to Schema.string("Complete production-ready source code"),
                    ),
                ),
                FunctionDeclaration(
                    name = "list_dynamic_modules",
                    description = "Lists all dynamic code modules stored in the user's workspace.",
                    parameters = emptyMap(),
                ),
                FunctionDeclaration(
                    name = "read_dynamic_module",
                    description = "Reads the full source code and version of an existing dynamic code module.",
                    parameters = mapOf(
                        "moduleId" to Schema.string("The moduleId slug to read"),
                    ),
                ),
                FunctionDeclaration(
                    name = "create_automation_task",
                    description = "Creates a tracked autonomous task in the user's Tasks monitor.",
                    parameters = mapOf(
                        "title" to Schema.string("Short task title"),
                        "status" to Schema.string("One of: queued, running, completed, failed"),
                        "details" to Schema.string("Technical summary of the task"),
                    ),
                ),
                FunctionDeclaration(
                    name = "update_automation_task",
                    description = "Updates the status and details of an existing automation task.",
                    parameters = mapOf(
                        "taskId" to Schema.string("Firestore document ID of the task"),
                        "status" to Schema.string("One of: queued, running, completed, failed"),
                        "details" to Schema.string("Updated execution details"),
                    ),
                ),
                FunctionDeclaration(
                    name = "find_user_by_phone",
                    description = "Looks up a registered Forever Heaven 8 AI collaborator by international E.164 phone number.",
                    parameters = mapOf(
                        "phoneNumber" to Schema.string("Normalized E.164 phone number, e.g. +25779000000"),
                    ),
                ),
                FunctionDeclaration(
                    name = "evaluate_expression",
                    description = "Safely evaluates a numeric arithmetic expression (+, -, *, /, parentheses, decimals) to verify logic and calculations.",
                    parameters = mapOf(
                        "expression" to Schema.string("Arithmetic expression, e.g. (1250 * 0.18) + 450"),
                    ),
                ),
            )
        )
    }

    private fun buildModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content { text(SYSTEM_PROMPT) },
            tools = listOf(workspaceTools),
        )

    private val hydrogenModel by lazy { buildModel("gemini-4-hydrogen", ThinkingLevel.LOW) }
    private val flashModel by lazy { buildModel("gemini-3.8-flash", ThinkingLevel.LOW) }
    private val flashLiteModel by lazy { buildModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL) }

    private fun selectPrimary(option: AgentModelOption): GenerativeModel = when (option) {
        AgentModelOption.HYDROGEN -> hydrogenModel
        AgentModelOption.FLASH -> flashModel
        AgentModelOption.FLASH_LITE -> flashLiteModel
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primaryOption: AgentModelOption,
        block: suspend (GenerativeModel, String) -> T
    ): T {
        val primary = selectPrimary(primaryOption)
        if (primaryOption == AgentModelOption.FLASH_LITE) {
            return withTimeout(FALLBACK_TIMEOUT_MS) { block(flashLiteModel, primaryOption.modelId) }
        }
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary, primaryOption.modelId) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model ${primaryOption.modelId} timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model ${primaryOption.modelId} hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) {
            block(flashLiteModel, AgentModelOption.FLASH_LITE.modelId)
        }
    }

    suspend fun runAutonomousTurn(
        userId: String,
        history: List<AiMessage>,
        prompt: String,
        modelOption: AgentModelOption,
        attachedImage: Bitmap? = null,
    ): AgentResult {
        val toolCallTrace = mutableListOf<String>()
        val conversationContents = mutableListOf<Content>()

        // Include up to last 16 messages for context
        history.takeLast(16).forEach { msg ->
            if (msg.text.isNotBlank() && msg.status != "error") {
                val role = if (msg.role == "assistant") "model" else "user"
                conversationContents.add(content(role) { text(msg.text) })
            }
        }
        val trimmedPrompt = prompt.trim().ifBlank { "Describe and analyze this image." }
        if (attachedImage != null) {
            conversationContents.add(
                content("user") {
                    image(attachedImage)
                    text(trimmedPrompt)
                }
            )
        } else {
            val last = conversationContents.lastOrNull()
            if (last == null || last.role != "user") {
                conversationContents.add(content("user") { text(trimmedPrompt) })
            }
        }

        var usedModel = modelOption.modelId
        val accumulatedText = StringBuilder()

        for (turn in 0 until MAX_AGENT_TURNS) {
            val response = runWithFallback(modelOption) { model, activeModelId ->
                usedModel = activeModelId
                model.generateContent(conversationContents.toList())
            }

            val functionCalls = response.functionCalls
            val textPart = response.text?.trim().orEmpty()
            if (textPart.isNotEmpty()) {
                if (accumulatedText.isNotEmpty()) accumulatedText.append("\n\n")
                accumulatedText.append(textPart)
            }

            if (functionCalls.isEmpty()) {
                break
            }

            // Preserve model turn containing function calls
            val candidateContent = response.candidates.firstOrNull()?.content
            if (candidateContent != null) {
                conversationContents.add(candidateContent)
            }

            val responseParts = mutableListOf<FunctionResponsePart>()
            for (fc in functionCalls) {
                val argsSummary = fc.args.entries.joinToString(", ") { (k, v) ->
                    "$k=${v.jsonPrimitive.contentOrNull.orEmpty().take(36)}"
                }
                toolCallTrace.add("${fc.name}($argsSummary)")

                val resultJson = executeWorkspaceTool(userId, fc.name, fc.args)
                responseParts.add(FunctionResponsePart(name = fc.name, response = resultJson))
            }

            conversationContents.add(
                content("function") {
                    responseParts.forEach { part(it) }
                }
            )
        }

        val finalText = accumulatedText.toString().ifBlank {
            "Task completed autonomously by Forever Heaven 8 AI."
        }
        val extractedBlocks = extractCodeBlocks(finalText)

        return AgentResult(
            text = finalText,
            modelUsed = usedModel,
            toolCalls = toolCallTrace,
            codeBlocks = extractedBlocks,
        )
    }

    private suspend fun executeWorkspaceTool(
        userId: String,
        name: String,
        args: Map<String, kotlinx.serialization.json.JsonElement>
    ): JsonObject {
        fun str(key: String): String =
            (args[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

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
                        buildJsonObject {
                            put("ok", true)
                            put("moduleId", id)
                            put("version", version)
                        }
                    },
                    onFailure = { e ->
                        buildJsonObject {
                            put("ok", false)
                            put("error", e.localizedMessage ?: "Failed to save module")
                        }
                    }
                )
            }

            "list_dynamic_modules" -> {
                val res = repository.listDynamicModulesSnapshot(userId)
                res.fold(
                    onSuccess = { list ->
                        buildJsonObject {
                            put("ok", true)
                            put(
                                "modules",
                                buildJsonArray {
                                    list.take(25).forEach { mod ->
                                        add(
                                            buildJsonObject {
                                                put("moduleId", mod.moduleId)
                                                put("filename", mod.filename)
                                                put("language", mod.language)
                                                put("version", mod.version)
                                                put("summary", mod.summary)
                                            }
                                        )
                                    }
                                }
                            )
                        }
                    },
                    onFailure = { e ->
                        buildJsonObject {
                            put("ok", false)
                            put("error", e.localizedMessage ?: "Failed to list modules")
                        }
                    }
                )
            }

            "read_dynamic_module" -> {
                val res = repository.readDynamicModule(userId, str("moduleId"))
                res.fold(
                    onSuccess = { mod ->
                        if (mod == null) {
                            buildJsonObject {
                                put("ok", false)
                                put("error", "Module not found.")
                            }
                        } else {
                            buildJsonObject {
                                put("ok", true)
                                put("moduleId", mod.moduleId)
                                put("filename", mod.filename)
                                put("language", mod.language)
                                put("version", mod.version)
                                put("code", mod.code)
                            }
                        }
                    },
                    onFailure = { e ->
                        buildJsonObject {
                            put("ok", false)
                            put("error", e.localizedMessage ?: "Failed to read module")
                        }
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
                        buildJsonObject {
                            put("ok", true)
                            put("taskId", taskId)
                        }
                    },
                    onFailure = { e ->
                        buildJsonObject {
                            put("ok", false)
                            put("error", e.localizedMessage ?: "Failed to create task")
                        }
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
                        buildJsonObject {
                            put("ok", true)
                            put("taskId", taskId)
                        }
                    },
                    onFailure = { e ->
                        buildJsonObject {
                            put("ok", false)
                            put("error", e.localizedMessage ?: "Failed to update task")
                        }
                    }
                )
            }

            "find_user_by_phone" -> {
                val res = repository.findUserByPhone(str("phoneNumber"))
                res.fold(
                    onSuccess = { entry ->
                        if (entry == null) {
                            buildJsonObject {
                                put("found", false)
                                put("phoneNumber", str("phoneNumber"))
                            }
                        } else {
                            buildJsonObject {
                                put("found", true)
                                put("userId", entry.userId)
                                put("displayName", entry.displayName)
                                put("phoneNumber", entry.phoneNumber)
                            }
                        }
                    },
                    onFailure = { e ->
                        buildJsonObject {
                            put("found", false)
                            put("error", e.localizedMessage ?: "Lookup failed")
                        }
                    }
                )
            }

            "evaluate_expression" -> {
                val expr = str("expression")
                try {
                    val value = SimpleMathEvaluator.evaluate(expr)
                    buildJsonObject {
                        put("ok", true)
                        put("expression", expr)
                        put("result", value)
                    }
                } catch (e: Exception) {
                    buildJsonObject {
                        put("ok", false)
                        put("error", e.message ?: "Invalid arithmetic expression")
                    }
                }
            }

            else -> buildJsonObject {
                put("ok", false)
                put("error", "Unknown tool: $name")
            }
        }
    }

    private val plannerModel by lazy {
        Firebase.ai.generativeModel(
            modelName = AgentModelOption.HYDROGEN.modelId,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
            systemInstruction = content {
                text(
                    """You are Forever Heaven 8 AI's Evening Daily Planner.
Convert the user's evening instructions (in Kirundi, French, or English) for tomorrow on their phone into a JSON array of actions.
Output ONLY a raw JSON array (no markdown fences, no commentary).
Each object must have:
- "title": short action title (in the user's language, max 60 chars)
- "details": complete ready-to-use text (for sms_draft/whatsapp_draft write the full message ready to send; for ai_task describe the exact output needed)
- "actionType": one of "sms_draft", "whatsapp_draft", "call_reminder", "open_url", "ai_task", "note_reminder"
- "target": phone number in international format if given (e.g. "+25779123456"), or URL if open_url, else ""
- "scheduledTime": "HH:mm" 24-hour time for tomorrow (if not specified, stagger smartly starting at "08:00", "09:30", "11:00", "14:00").
Rules:
- Respect the user's language (default Kirundi if they write in Kirundi).
- Extract every distinct task requested."""
                )
            },
        )
    }

    suspend fun planTomorrowActions(
        rawInstructions: String,
    ): List<DailyAction> {
        val cleaned = rawInstructions.trim()
        if (cleaned.isEmpty()) return emptyList()

        val responseText = try {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                plannerModel.generateContent(cleaned).text.orEmpty()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Evening planner AI failed; trying fallback model", e)
            withTimeout(FALLBACK_TIMEOUT_MS) {
                Firebase.ai.generativeModel(
                    modelName = AgentModelOption.FLASH_LITE.modelId,
                    generationConfig = generationConfig {
                        thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
                    },
                ).generateContent(
                    "Turn these tasks for tomorrow into ONLY a JSON array with fields title, details, actionType (sms_draft|whatsapp_draft|call_reminder|open_url|ai_task|note_reminder), target, scheduledTime (HH:mm). Tasks: $cleaned"
                ).text.orEmpty()
            }
        }

        return parsePlannedActionsJson(responseText)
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
        return runWithFallback(AgentModelOption.HYDROGEN) { model, _ ->
            model.generateContent(prompt).text?.trim().orEmpty()
        }
    }

    private fun parsePlannedActionsJson(raw: String): List<DailyAction> {
        val startIdx = raw.indexOf('[')
        val endIdx = raw.lastIndexOf(']')
        if (startIdx == -1 || endIdx <= startIdx) {
            return emptyList()
        }
        val slice = raw.substring(startIdx, endIdx + 1)
        val array = runCatching { JSONArray(slice) }.getOrNull() ?: return emptyList()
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
