package com.example.ai

import android.content.Context
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * Exact 5-state execution lifecycle for every autonomous Dolphin AI task.
 */
enum class AgentTaskStatus(val wireValue: String, val displayLabel: String) {
    PENDING("pending", "Pending"),
    IN_PROGRESS("in_progress", "In progress"),
    PAUSED("paused", "Paused"),
    CANCELLED("cancelled", "Cancelled"),
    COMPLETED("completed", "Completed"),
    FAILED("failed", "Failed"),
    REQUIRES_AUTHORIZATION("requires_authorization", "Waiting for permission");

    companion object {
        fun fromWire(raw: String?): AgentTaskStatus = when (raw?.trim()?.lowercase(Locale.ROOT)) {
            "in_progress", "running" -> IN_PROGRESS
            "paused" -> PAUSED
            "cancelled", "canceled" -> CANCELLED
            "completed", "done", "succeeded" -> COMPLETED
            "failed", "error" -> FAILED
            "requires_authorization", "awaiting_approval", "needs_approval", "waiting_for_permission" -> REQUIRES_AUTHORIZATION
            else -> PENDING
        }
    }
}

data class AgentTaskStep(
    val id: String = "step_${UUID.randomUUID().toString().take(8)}",
    val order: Int,
    val title: String,
    val service: String = "local_agent",
    val status: AgentTaskStatus = AgentTaskStatus.PENDING,
    val requiresAuthorization: Boolean = false,
    val resultSummary: String = "",
    val errorDetail: String = "",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("order", order)
        put("title", title)
        put("service", service)
        put("status", status.wireValue)
        put("requiresAuthorization", requiresAuthorization)
        put("resultSummary", resultSummary)
        put("errorDetail", errorDetail)
    }

    companion object {
        fun fromJson(obj: JSONObject, fallbackOrder: Int): AgentTaskStep {
            val reqAuth = obj.optBoolean("requiresAuthorization", false)
            val status = AgentTaskStatus.fromWire(obj.optString("status")).let { parsed ->
                if (reqAuth && parsed == AgentTaskStatus.PENDING) AgentTaskStatus.REQUIRES_AUTHORIZATION else parsed
            }
            return AgentTaskStep(
                id = obj.optString("id").ifBlank { "step_${UUID.randomUUID().toString().take(8)}" },
                order = obj.optInt("order", fallbackOrder),
                title = obj.optString("title").trim().ifBlank { "Task step $fallbackOrder" },
                service = obj.optString("service").trim().ifBlank { "local_agent" },
                status = status,
                requiresAuthorization = reqAuth,
                resultSummary = obj.optString("resultSummary").trim(),
                errorDetail = obj.optString("errorDetail").trim(),
            )
        }
    }
}

enum class AgentExecutionPhase(val wireValue: String, val displayLabel: String) {
    WAITING("waiting", "Waiting"),
    PLANNING("planning", "Planning"),
    EXECUTING("executing", "Executing"),
    VERIFYING("verifying", "Verifying"),
    COMPLETED("completed", "Completed"),
    FAILED("failed", "Failed"),
    CANCELLED("cancelled", "Cancelled");

    val isActive: Boolean
        get() = this == WAITING || this == PLANNING || this == EXECUTING || this == VERIFYING

    companion object {
        fun fromWire(raw: String?, fallbackStatus: AgentTaskStatus): AgentExecutionPhase =
            when (raw?.trim()?.lowercase(Locale.ROOT)) {
                "waiting" -> WAITING
                "planning" -> PLANNING
                "executing" -> EXECUTING
                "verifying" -> VERIFYING
                "completed" -> COMPLETED
                "failed" -> FAILED
                "cancelled", "canceled" -> CANCELLED
                else -> when (fallbackStatus) {
                    AgentTaskStatus.PENDING, AgentTaskStatus.PAUSED, AgentTaskStatus.REQUIRES_AUTHORIZATION -> WAITING
                    AgentTaskStatus.IN_PROGRESS -> EXECUTING
                    AgentTaskStatus.COMPLETED -> COMPLETED
                    AgentTaskStatus.FAILED -> FAILED
                    AgentTaskStatus.CANCELLED -> CANCELLED
                }
            }
    }
}

enum class AgentTaskPriority(val weight: Int, val label: String) {
    URGENT(3, "Urgent"),
    HIGH(2, "High"),
    NORMAL(1, "Normal"),
    LOW(0, "Low");

    companion object {
        fun fromWire(raw: String?): AgentTaskPriority = when (raw?.trim()?.lowercase(Locale.ROOT)) {
            "urgent" -> URGENT
            "high" -> HIGH
            "low" -> LOW
            else -> NORMAL
        }
    }
}

data class AgentTaskPlan(
    val id: String = "plan_${UUID.randomUUID().toString().take(10)}",
    val taskNumber: Int = 0,
    val goal: String,
    val language: String = "auto",
    val overallStatus: AgentTaskStatus = AgentTaskStatus.PENDING,
    val steps: List<AgentTaskStep>,
    val plannerSource: String = "local",
    val executionTimeMs: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val phase: AgentExecutionPhase = AgentExecutionPhase.fromWire(null, overallStatus),
    val priority: AgentTaskPriority = AgentTaskPriority.NORMAL,
    val phaseDetail: String = "",
    val dedupKey: String = "",
    val checkpointIndex: Int = 0,
    val attempts: Int = 0,
    val scheduledForMs: Long = 0L,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("taskNumber", taskNumber)
        put("goal", goal)
        put("language", language)
        put("overallStatus", overallStatus.wireValue)
        put("plannerSource", plannerSource)
        put("executionTimeMs", executionTimeMs)
        put("createdAtMs", createdAtMs)
        put("updatedAtMs", updatedAtMs)
        put("phase", phase.wireValue)
        put("priority", priority.name)
        put("phaseDetail", phaseDetail)
        put("dedupKey", dedupKey)
        put("checkpointIndex", checkpointIndex)
        put("attempts", attempts)
        put("scheduledForMs", scheduledForMs)
        put("steps", JSONArray().apply { steps.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(obj: JSONObject): AgentTaskPlan {
            val arr = obj.optJSONArray("steps")
            val parsedSteps = if (arr != null) {
                (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let { AgentTaskStep.fromJson(it, i + 1) }
                }
            } else {
                emptyList()
            }
            val status = AgentTaskStatus.fromWire(obj.optString("overallStatus"))
            val phase = AgentExecutionPhase.fromWire(obj.optString("phase").takeIf { it.isNotBlank() }, status)
            return AgentTaskPlan(
                id = obj.optString("id").ifBlank { "plan_${UUID.randomUUID().toString().take(10)}" },
                taskNumber = obj.optInt("taskNumber", 0),
                goal = obj.optString("goal").trim(),
                language = obj.optString("language", "auto"),
                overallStatus = status,
                steps = parsedSteps,
                plannerSource = obj.optString("plannerSource", "local"),
                executionTimeMs = obj.optLong("executionTimeMs", 0L).coerceAtLeast(0L),
                createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis()),
                phase = phase,
                priority = AgentTaskPriority.fromWire(obj.optString("priority")),
                phaseDetail = obj.optString("phaseDetail"),
                dedupKey = obj.optString("dedupKey"),
                checkpointIndex = obj.optInt("checkpointIndex", 0).coerceAtLeast(0),
                attempts = obj.optInt("attempts", 0).coerceAtLeast(0),
                scheduledForMs = obj.optLong("scheduledForMs", 0L).coerceAtLeast(0L),
            )
        }
    }
}

data class AgentVerificationReport(
    val planId: String,
    val overallStatus: AgentTaskStatus,
    val whatWasDone: List<String>,
    val servicesUsed: List<String>,
    val succeeded: List<String>,
    val failed: List<String>,
    val remainsUnfinished: List<String>,
) {
    fun toFormattedSummary(): String = buildString {
        appendLine("Status: ${overallStatus.displayLabel}")
        if (servicesUsed.isNotEmpty()) {
            appendLine("Services used: ${servicesUsed.joinToString(", ")}")
        }
        appendLine("Succeeded (${succeeded.size}): ${if (succeeded.isEmpty()) "None yet" else succeeded.joinToString("; ")}")
        if (failed.isNotEmpty()) {
            appendLine("Failed (${failed.size}): ${failed.joinToString("; ")}")
        }
        if (remainsUnfinished.isNotEmpty()) {
            appendLine("Unfinished / Awaiting auth (${remainsUnfinished.size}): ${remainsUnfinished.joinToString("; ")}")
        }
        if (whatWasDone.isNotEmpty()) {
            appendLine("Details: ${whatWasDone.joinToString(" | ")}")
        }
    }.trim()
}

/**
 * Autonomous task planner, authorization gate, persistence layer, and truthful reporter.
 * Never fabricates completion for unverified steps or bypasses approval for sensitive actions.
 */
object AgentTaskRunner {
    private const val PREFS_NAME = "dolphin_agent_tasks"
    private const val KEY_PLANS_JSON = "saved_plans_json"
    private const val MAX_SAVED_PLANS = 25

    private val SENSITIVE_KEYWORDS = listOf(
        // Financial & transactions
        "pay", "payment", "transfer", "send money", "bank", "wire", "purchase", "buy", "checkout",
        "amafaranga", "ishura", "kuriha", "kohereza amafaranga", "payer", "virement", "argent", "acheter",
        "malipo", "pesa", "tuma pesa", "pago", "pagar", "dinero", "zahlung", "geld", "دفع", "مال", "付款",
        // Deletion & destructive actions
        "delete", "erase", "wipe", "remove account", "factory reset", "format",
        "siba", "kuraho", "hanagura vyose", "supprimer", "effacer", "futa", "eliminar", "borrar", "löschen", "حذف", "删除",
        // Publishing & broadcasting
        "publish", "post to all", "broadcast", "upload video", "upload photo", "mass message", "send to everyone",
        "tangaza", "sohora", "publier", "poster", "partager partout", "chapisha", "tuma kwa wote",
        "publicar", "veröffentlichen", "نشر", "发布",
        // Credentials & security
        "password", "pin code", "otp", "secret key", "api key", "private key", "disable security",
        "ijambo ryibanga", "mot de passe", "nywila", "contraseña", "passwort", "كلمة المرور", "密码",
    )

    private val SPLIT_REGEX = Regex("\\s*(?:\\n|;|\\band\\s+then\\b|\\bthen\\b|\\bhanyuma\\b|\\bhama\\b|\\bpuis\\b|\\bensuite\\b|\\bkisha\\b)\\s*", RegexOption.IGNORE_CASE)

    fun isSensitiveAction(text: String): Boolean {
        val low = text.lowercase(Locale.ROOT)
        return SENSITIVE_KEYWORDS.any { low.contains(it) }
    }

    fun isSensitiveCustomerRequest(text: String): Boolean {
        val low = text.lowercase(Locale.ROOT)
        val sensitiveCustomerKeywords = listOf(
            "refund", "remboursement", "kutwishura", "subira amafaranga",
            "discount", "gabanya igiciro", "remise", "rabat", "cheaper",
            "password", "pin", "otp", "secret", "ijambo ryibanga", "mot de passe",
            "account details", "bank account", "credit card", "amafaranga",
        )
        return sensitiveCustomerKeywords.any { low.contains(it) } || isSensitiveAction(text)
    }

    fun inferServiceForStep(stepText: String): String {
        val low = stepText.lowercase(Locale.ROOT)
        return when {
            "facebook" in low || "instagram" in low || "youtube" in low || "tiktok" in low || "publish" in low || "tangaza" in low -> "social_media_agent"
            "whatsapp" in low || "messenger" in low || "sms" in low || "message" in low || "andikira" in low -> "messaging_agent"
            "search" in low || "news" in low || "web" in low || "amakuru" in low || "http" in low -> "web_research"
            "alarm" in low || "remind" in low || "call" in low || "setting" in low || "open" in low || "fungura" in low -> "android_device_api"
            "photo" in low || "video" in low || "image" in low || "camera" in low || "ifoto" in low -> "media_pipeline"
            else -> "local_agent"
        }
    }

    fun decomposeGoalLocally(goal: String): List<AgentTaskStep> {
        val cleaned = goal.trim()
        if (cleaned.isEmpty()) return emptyList()
        val parts = cleaned.split(SPLIT_REGEX)
            .map { it.trim().removePrefix("-").removePrefix("*").trim() }
            .filter { it.isNotBlank() }
            .ifEmpty { listOf(cleaned) }

        return parts.take(10).mapIndexed { index, rawStep ->
            val sensitive = isSensitiveAction(rawStep)
            AgentTaskStep(
                order = index + 1,
                title = rawStep.take(180),
                service = inferServiceForStep(rawStep),
                status = if (sensitive) AgentTaskStatus.REQUIRES_AUTHORIZATION else AgentTaskStatus.PENDING,
                requiresAuthorization = sensitive,
            )
        }
    }

    suspend fun planGoal(
        goal: String,
        language: String = "auto",
        backendClient: RenderBackendClient? = null,
    ): AgentTaskPlan {
        val cleaned = goal.trim()
        if (cleaned.isEmpty()) {
            return AgentTaskPlan(
                goal = "",
                language = language,
                overallStatus = AgentTaskStatus.FAILED,
                steps = emptyList(),
                plannerSource = "local",
            )
        }

        val remotePlan = backendClient?.let { client ->
            runCatching {
                val raw = client.postJson(
                    endpointPath = "/api/agent/plan",
                    payload = JSONObject().apply {
                        put("goal", cleaned)
                        put("language", language)
                    },
                    readTimeoutMs = 20_000,
                )
                val obj = JSONObject(raw)
                val arr = obj.optJSONArray("steps") ?: return@let null
                val steps = (0 until arr.length()).mapNotNull { i ->
                    val s = arr.optJSONObject(i) ?: return@mapNotNull null
                    val parsed = AgentTaskStep.fromJson(s, i + 1)
                    // Enforce local safety gating even if the remote model missed a sensitive action
                    val mustGate = parsed.requiresAuthorization || isSensitiveAction(parsed.title)
                    parsed.copy(
                        requiresAuthorization = mustGate,
                        status = if (mustGate && parsed.status == AgentTaskStatus.PENDING) {
                            AgentTaskStatus.REQUIRES_AUTHORIZATION
                        } else {
                            parsed.status
                        },
                    )
                }
                if (steps.isEmpty()) null else AgentTaskPlan(
                    goal = cleaned,
                    language = language,
                    overallStatus = computeOverallStatus(steps),
                    steps = steps,
                    plannerSource = obj.optString("source", "backend"),
                )
            }.getOrNull()
        }

        if (remotePlan != null) return remotePlan

        val localSteps = decomposeGoalLocally(cleaned)
        return AgentTaskPlan(
            goal = cleaned,
            language = language,
            overallStatus = computeOverallStatus(localSteps),
            steps = localSteps,
            plannerSource = "local_fallback",
        )
    }

    fun updateStepStatus(
        plan: AgentTaskPlan,
        stepId: String,
        newStatus: AgentTaskStatus,
        resultSummary: String = "",
        errorDetail: String = "",
    ): AgentTaskPlan {
        val updatedSteps = plan.steps.map { step ->
            if (step.id == stepId) {
                step.copy(
                    status = newStatus,
                    resultSummary = resultSummary.ifBlank { step.resultSummary },
                    errorDetail = errorDetail.ifBlank { step.errorDetail },
                )
            } else {
                step
            }
        }
        return plan.copy(
            steps = updatedSteps,
            overallStatus = computeOverallStatus(updatedSteps),
            updatedAtMs = System.currentTimeMillis(),
        )
    }

    fun computeOverallStatus(steps: List<AgentTaskStep>): AgentTaskStatus {
        if (steps.isEmpty()) return AgentTaskStatus.FAILED
        return when {
            steps.any { it.status == AgentTaskStatus.IN_PROGRESS } -> AgentTaskStatus.IN_PROGRESS
            steps.all { it.status == AgentTaskStatus.COMPLETED } -> AgentTaskStatus.COMPLETED
            steps.any { it.status == AgentTaskStatus.CANCELLED } &&
                steps.none { it.status == AgentTaskStatus.PENDING || it.status == AgentTaskStatus.IN_PROGRESS } ->
                AgentTaskStatus.CANCELLED
            steps.any { it.status == AgentTaskStatus.PAUSED } -> AgentTaskStatus.PAUSED
            steps.any { it.status == AgentTaskStatus.FAILED } &&
                steps.none { it.status == AgentTaskStatus.PENDING || it.status == AgentTaskStatus.REQUIRES_AUTHORIZATION } ->
                AgentTaskStatus.FAILED
            steps.any { it.status == AgentTaskStatus.REQUIRES_AUTHORIZATION } -> AgentTaskStatus.REQUIRES_AUTHORIZATION
            steps.any { it.status == AgentTaskStatus.FAILED } -> AgentTaskStatus.FAILED
            else -> AgentTaskStatus.PENDING
        }
    }

    fun buildTruthfulReport(plan: AgentTaskPlan): AgentVerificationReport {
        val succeeded = plan.steps.filter { it.status == AgentTaskStatus.COMPLETED }.map { it.title }
        val failed = plan.steps.filter { it.status == AgentTaskStatus.FAILED }.map { step ->
            if (step.errorDetail.isNotBlank()) "${step.title} (${step.errorDetail})" else step.title
        }
        val unfinished = plan.steps.filter {
            it.status == AgentTaskStatus.PENDING ||
                it.status == AgentTaskStatus.IN_PROGRESS ||
                it.status == AgentTaskStatus.REQUIRES_AUTHORIZATION
        }.map { step ->
            "${step.title} [${step.status.displayLabel}]"
        }
        val whatWasDone = plan.steps
            .filter { it.resultSummary.isNotBlank() || it.errorDetail.isNotBlank() }
            .map { step ->
                val detail = step.resultSummary.ifBlank { step.errorDetail }
                "${step.order}. ${step.status.displayLabel}: $detail"
            }
        val services = plan.steps.map { it.service }.distinct()

        return AgentVerificationReport(
            planId = plan.id,
            overallStatus = computeOverallStatus(plan.steps),
            whatWasDone = whatWasDone,
            servicesUsed = services,
            succeeded = succeeded,
            failed = failed,
            remainsUnfinished = unfinished,
        )
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun savePlan(context: Context, plan: AgentTaskPlan) {
        val current = loadPlans(context).toMutableList()
        val idx = current.indexOfFirst { it.id == plan.id }
        val numberedPlan = if (plan.taskNumber > 0) {
            plan
        } else {
            val nextNum = (prefs(context).getInt("next_task_number", 0) + 1)
            prefs(context).edit().putInt("next_task_number", nextNum).apply()
            plan.copy(taskNumber = nextNum)
        }
        if (idx >= 0) {
            current[idx] = numberedPlan
        } else {
            current.add(0, numberedPlan)
        }
        persistPlans(context, current)
    }

    fun updatePlanStatus(context: Context, planId: String, newStatus: AgentTaskStatus): List<AgentTaskPlan> {
        val current = loadPlans(context).map { plan ->
            if (plan.id != planId) return@map plan
            val updatedSteps = plan.steps.map { step ->
                when (newStatus) {
                    AgentTaskStatus.PAUSED -> if (step.status == AgentTaskStatus.PENDING || step.status == AgentTaskStatus.IN_PROGRESS) {
                        step.copy(status = AgentTaskStatus.PAUSED)
                    } else step
                    AgentTaskStatus.PENDING -> if (step.status == AgentTaskStatus.PAUSED) {
                        step.copy(status = AgentTaskStatus.PENDING)
                    } else step
                    AgentTaskStatus.CANCELLED -> if (step.status != AgentTaskStatus.COMPLETED) {
                        step.copy(status = AgentTaskStatus.CANCELLED)
                    } else step
                    else -> step
                }
            }
            plan.copy(
                overallStatus = newStatus,
                steps = updatedSteps,
                updatedAtMs = System.currentTimeMillis(),
            )
        }
        persistPlans(context, current)
        return current
    }

    fun deletePlan(context: Context, planId: String): List<AgentTaskPlan> {
        val updated = loadPlans(context).filterNot { it.id == planId }
        persistPlans(context, updated)
        return updated
    }

    private fun persistPlans(context: Context, list: List<AgentTaskPlan>) {
        val arr = JSONArray()
        list.take(MAX_SAVED_PLANS).forEach { arr.put(it.toJson()) }
        prefs(context).edit().putString(KEY_PLANS_JSON, arr.toString()).apply()
    }

    fun loadPlans(context: Context): List<AgentTaskPlan> {
        val raw = prefs(context).getString(KEY_PLANS_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { AgentTaskPlan.fromJson(it) }
            }
        }.getOrDefault(emptyList())
    }

    fun clearPlans(context: Context) {
        prefs(context).edit().remove(KEY_PLANS_JSON).apply()
    }
}
