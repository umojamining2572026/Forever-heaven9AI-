package com.example.ai

import android.content.Context
import com.example.auth.AgentExecutionLogStore
import com.example.auth.IntruderGuardStore
import com.example.data.DolphinMemoryStore
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PendingConfirmationRequest(
    val planId: String,
    val stepId: String,
    val goal: String,
    val stepTitle: String,
    val toolId: AgentToolId,
    val reason: String,
)

data class StepExecutionOutcome(
    val succeeded: Boolean,
    val verified: Boolean = succeeded,
    val summary: String = "",
    val errorDetail: String = "",
    val recoverable: Boolean = false,
)

/**
 * Concurrent, priority-aware Autonomous Task Manager for DOLPHIN AI 10.
 * Manages multi-task queues, explicit phase tracking (Waiting -> Planning -> Executing -> Verifying),
 * duplicate prevention, recoverable retry recovery, human-in-the-loop confirmations,
 * checkpoint resumption, and instant interruption/cancellation.
 */
object AutonomousTaskManager {
    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _plans = MutableStateFlow<List<AgentTaskPlan>>(emptyList())
    val plans: StateFlow<List<AgentTaskPlan>> = _plans.asStateFlow()

    private val _activePlan = MutableStateFlow<AgentTaskPlan?>(null)
    val activePlan: StateFlow<AgentTaskPlan?> = _activePlan.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingConfirmationRequest?>(null)
    val pendingConfirmation: StateFlow<PendingConfirmationRequest?> = _pendingConfirmation.asStateFlow()

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val pendingConfirmCallbacks = ConcurrentHashMap<String, suspend (Boolean) -> Unit>()
    private val recentDedupTimestamps = ConcurrentHashMap<String, Long>()
    private val cancellationFlags = ConcurrentHashMap<String, Boolean>()

    fun refreshFromDisk(context: Context) {
        val loaded = AgentTaskRunner.loadPlans(context)
            .sortedWith(compareByDescending<AgentTaskPlan> { it.phase.isActive }.thenByDescending { it.priority.weight }.thenByDescending { it.updatedAtMs })
        _plans.value = loaded
        _activePlan.value = loaded.firstOrNull { it.phase.isActive }
    }

    fun setLiveBannerPlan(plan: AgentTaskPlan?) {
        _activePlan.value = plan
    }

    fun computeDedupKey(goal: String): String =
        goal.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").take(120)

    fun hasActiveDuplicate(context: Context, goal: String, dedupWindowMs: Long = 8_000L): Boolean {
        val key = computeDedupKey(goal)
        if (key.isBlank()) return false
        val inMemory = _plans.value.any {
            it.dedupKey == key && (it.phase.isActive || it.overallStatus == AgentTaskStatus.IN_PROGRESS)
        }
        if (inMemory) return true

        val lastRun = recentDedupTimestamps[key] ?: 0L
        return (System.currentTimeMillis() - lastRun) < dedupWindowMs && activeJobs.values.any { it.isActive }
    }

    fun createQueuedPlan(
        context: Context,
        goal: String,
        language: String = "auto",
        priority: AgentTaskPriority = AgentTaskPriority.NORMAL,
        scheduledForMs: Long = 0L,
    ): AgentTaskPlan {
        val cleanGoal = goal.trim()
        val dedup = computeDedupKey(cleanGoal)
        recentDedupTimestamps[dedup] = System.currentTimeMillis()
        val steps = AgentTaskRunner.decomposeGoalLocally(cleanGoal)
        val plan = AgentTaskPlan(
            goal = cleanGoal,
            language = language,
            overallStatus = AgentTaskStatus.PENDING,
            steps = steps,
            plannerSource = "autonomous_manager",
            phase = AgentExecutionPhase.WAITING,
            priority = priority,
            phaseDetail = "Mu murongo (${priority.label})",
            dedupKey = dedup,
            scheduledForMs = scheduledForMs,
        )
        persistAndBroadcast(context, plan)
        return plan
    }

    fun transitionPhase(
        context: Context,
        planId: String,
        phase: AgentExecutionPhase,
        detail: String = "",
        overallStatus: AgentTaskStatus? = null,
        checkpointIndex: Int? = null,
    ): AgentTaskPlan? {
        val existing = _plans.value.firstOrNull { it.id == planId }
            ?: AgentTaskRunner.loadPlans(context).firstOrNull { it.id == planId }
            ?: return null
        val updated = existing.copy(
            phase = phase,
            phaseDetail = detail.ifBlank { phase.displayLabel },
            overallStatus = overallStatus ?: when (phase) {
                AgentExecutionPhase.WAITING -> AgentTaskStatus.PENDING
                AgentExecutionPhase.PLANNING, AgentExecutionPhase.EXECUTING, AgentExecutionPhase.VERIFYING -> AgentTaskStatus.IN_PROGRESS
                AgentExecutionPhase.COMPLETED -> AgentTaskStatus.COMPLETED
                AgentExecutionPhase.FAILED -> AgentTaskStatus.FAILED
                AgentExecutionPhase.CANCELLED -> AgentTaskStatus.CANCELLED
            },
            checkpointIndex = checkpointIndex ?: existing.checkpointIndex,
            updatedAtMs = System.currentTimeMillis(),
        )
        persistAndBroadcast(context, updated)
        return updated
    }

    fun launchAutonomousExecution(
        context: Context,
        goal: String,
        language: String = "auto",
        priority: AgentTaskPriority = AgentTaskPriority.NORMAL,
        backendClient: RenderBackendClient? = null,
        isOnline: Boolean = true,
        allowDuplicate: Boolean = false,
        stepExecutor: suspend (plan: AgentTaskPlan, step: AgentTaskStep, toolId: AgentToolId, attempt: Int) -> StepExecutionOutcome,
    ): Result<AgentTaskPlan> {
        if (!allowDuplicate && hasActiveDuplicate(context, goal)) {
            return Result.failure(IllegalStateException("Iki gikorwa gisanzwe kiriko kirakorwa canke kiri mu murongo."))
        }

        var workingPlan = createQueuedPlan(context, goal, language, priority)
        cancellationFlags[workingPlan.id] = false

        val job = managerScope.launch {
            val startedAt = System.currentTimeMillis()
            try {
                if (IntruderGuardStore.isEmergencyStopActive(context)) {
                    AgentExecutionLogStore.append(
                        context = context,
                        taskId = workingPlan.id,
                        stepTitle = workingPlan.goal,
                        toolId = "security_guard",
                        permissionState = "emergency_stop_active",
                        confirmationState = "blocked",
                        outcome = "blocked",
                        detail = "Blocked by Emergency Stop before execution",
                    )
                    transitionPhase(
                        context,
                        workingPlan.id,
                        AgentExecutionPhase.FAILED,
                        detail = "Emergency Stop irafunguye.",
                        overallStatus = AgentTaskStatus.FAILED,
                    )
                    return@launch
                }

                // 1. PLANNING PHASE
                workingPlan = transitionPhase(
                    context,
                    workingPlan.id,
                    AgentExecutionPhase.PLANNING,
                    detail = "Irimo gutegura intambwe n'ibikoresho...",
                ) ?: workingPlan

                val planned = AgentTaskRunner.planGoal(goal, language, backendClient)
                workingPlan = workingPlan.copy(
                    steps = planned.steps.ifEmpty { workingPlan.steps },
                    plannerSource = planned.plannerSource,
                    updatedAtMs = System.currentTimeMillis(),
                )
                persistAndBroadcast(context, workingPlan)

                // Check scheduled delay if configured
                val delayMs = (workingPlan.scheduledForMs - System.currentTimeMillis()).coerceAtLeast(0L)
                if (delayMs > 0L) {
                    transitionPhase(
                        context,
                        workingPlan.id,
                        AgentExecutionPhase.WAITING,
                        detail = "Rindira igihe categekanijwe...",
                        overallStatus = AgentTaskStatus.PENDING,
                    )
                    delay(delayMs.coerceAtMost(300_000L))
                }

                // 2. EXECUTING PHASE (Step by Step with Checkpointing & Recovery)
                val renderUrl = backendClient?.activeBaseUrl().orEmpty()
                for (idx in workingPlan.checkpointIndex until workingPlan.steps.size) {
                    if (isCancelled(workingPlan.id)) {
                        finalizeCancelled(context, workingPlan, idx, startedAt)
                        return@launch
                    }

                    val step = workingPlan.steps[idx]
                    if (step.status == AgentTaskStatus.COMPLETED) continue

                    val toolId = AgentToolRegistry.selectToolForStep(step.title)
                    val availability = AgentToolRegistry.checkAvailability(context, toolId, isOnline, renderUrl)
                    val desc = availability.descriptor

                    if (!availability.connected) {
                        AgentExecutionLogStore.append(
                            context = context,
                            taskId = workingPlan.id,
                            stepTitle = step.title,
                            toolId = toolId.wireId,
                            permissionState = availability.missingPermissions.joinToString().ifBlank { "precondition_unmet" },
                            confirmationState = "not_reached",
                            outcome = "blocked",
                            detail = availability.reason,
                        )
                        workingPlan = AgentTaskRunner.updateStepStatus(
                            workingPlan,
                            step.id,
                            AgentTaskStatus.FAILED,
                            errorDetail = availability.reason,
                        )
                        AgentClarifierAndLearner.recordToolOutcome(context, toolId.wireId, success = false, recoveryHint = availability.reason)
                        persistAndBroadcast(context, workingPlan)
                        continue
                    }

                    // Gate destructive / message-sending / publishing actions BEFORE execution
                    if (step.requiresAuthorization || desc.riskLevel == ToolRiskLevel.CONFIRM_REQUIRED) {
                        AgentExecutionLogStore.append(
                            context = context,
                            taskId = workingPlan.id,
                            stepTitle = step.title,
                            toolId = toolId.wireId,
                            permissionState = "granted",
                            confirmationState = "awaiting_user",
                            outcome = "paused_for_confirmation",
                            detail = "Sensitive step requires explicit owner confirmation",
                        )
                        workingPlan = AgentTaskRunner.updateStepStatus(
                            workingPlan.copy(checkpointIndex = idx),
                            step.id,
                            AgentTaskStatus.REQUIRES_AUTHORIZATION,
                            resultSummary = "Rindira kwemezwa n'uwukoresha terefone.",
                        )
                        workingPlan = transitionPhase(
                            context,
                            workingPlan.id,
                            AgentExecutionPhase.WAITING,
                            detail = "Rindira wemeze: ${step.title.take(48)}",
                            overallStatus = AgentTaskStatus.REQUIRES_AUTHORIZATION,
                            checkpointIndex = idx,
                        ) ?: workingPlan

                        _pendingConfirmation.value = PendingConfirmationRequest(
                            planId = workingPlan.id,
                            stepId = step.id,
                            goal = workingPlan.goal,
                            stepTitle = step.title,
                            toolId = toolId,
                            reason = "Iki gikorwa kirashobora kurungika ubutumwa, gutangaza canke guhindura amakuru.",
                        )
                        return@launch
                    }

                    workingPlan = transitionPhase(
                        context,
                        workingPlan.id,
                        AgentExecutionPhase.EXECUTING,
                        detail = "Intambwe ${step.order}/${workingPlan.steps.size}: ${step.title.take(42)}",
                        checkpointIndex = idx,
                    ) ?: workingPlan

                    var attempt = 1
                    var finalOutcome: StepExecutionOutcome? = null
                    while (attempt <= 2 && !isCancelled(workingPlan.id)) {
                        val res = runCatching {
                            stepExecutor(workingPlan, step, toolId, attempt)
                        }.getOrElse { err ->
                            StepExecutionOutcome(
                                succeeded = false,
                                verified = false,
                                errorDetail = err.localizedMessage ?: "Execution error",
                                recoverable = isRecoverableThrowable(err),
                            )
                        }
                        finalOutcome = res
                        if (res.succeeded || !res.recoverable || attempt == 2) break
                        delay(450L * attempt)
                        attempt++
                    }

                    if (isCancelled(workingPlan.id)) {
                        finalizeCancelled(context, workingPlan, idx, startedAt)
                        return@launch
                    }

                    val outcome = finalOutcome ?: StepExecutionOutcome(succeeded = false, errorDetail = "No outcome")
                    AgentClarifierAndLearner.recordToolOutcome(
                        context = context,
                        toolId = toolId.wireId,
                        success = outcome.succeeded && outcome.verified,
                        recoveryHint = if (attempt > 1 && outcome.succeeded) "Recovered after retry #$attempt" else outcome.errorDetail,
                    )
                    AgentExecutionLogStore.append(
                        context = context,
                        taskId = workingPlan.id,
                        stepTitle = step.title,
                        toolId = toolId.wireId,
                        permissionState = "granted",
                        confirmationState = "safe_auto",
                        outcome = if (outcome.succeeded && outcome.verified) "completed" else "failed",
                        detail = outcome.summary.ifBlank { outcome.errorDetail },
                    )
                    workingPlan = AgentTaskRunner.updateStepStatus(
                        workingPlan.copy(attempts = workingPlan.attempts + attempt, checkpointIndex = idx + 1),
                        step.id,
                        if (outcome.succeeded && outcome.verified) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                        resultSummary = outcome.summary,
                        errorDetail = outcome.errorDetail,
                    )
                    persistAndBroadcast(context, workingPlan)
                }

                // 3. VERIFYING PHASE
                workingPlan = transitionPhase(
                    context,
                    workingPlan.id,
                    AgentExecutionPhase.VERIFYING,
                    detail = "Irimo kugenzura ko ibikorwa vyagenze neza...",
                ) ?: workingPlan

                val finalReport = AgentTaskRunner.buildTruthfulReport(workingPlan)
                val finalPhase = when (finalReport.overallStatus) {
                    AgentTaskStatus.COMPLETED -> AgentExecutionPhase.COMPLETED
                    AgentTaskStatus.CANCELLED -> AgentExecutionPhase.CANCELLED
                    AgentTaskStatus.REQUIRES_AUTHORIZATION -> AgentExecutionPhase.WAITING
                    else -> AgentExecutionPhase.FAILED
                }
                val finishedPlan = workingPlan.copy(
                    overallStatus = finalReport.overallStatus,
                    phase = finalPhase,
                    phaseDetail = finalPhase.displayLabel,
                    executionTimeMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L),
                    updatedAtMs = System.currentTimeMillis(),
                )
                persistAndBroadcast(context, finishedPlan)
                DolphinMemoryStore.recordTaskResult(
                    context = context,
                    goal = finishedPlan.goal,
                    statusLabel = finalPhase.displayLabel,
                    summary = finalReport.toFormattedSummary().take(200),
                )
            } catch (_: CancellationException) {
                finalizeCancelled(context, workingPlan, workingPlan.checkpointIndex, startedAt)
            } finally {
                activeJobs.remove(workingPlan.id)
                cancellationFlags.remove(workingPlan.id)
            }
        }
        activeJobs[workingPlan.id] = job
        return Result.success(workingPlan)
    }

    fun confirmPendingAuthorization(
        context: Context,
        approved: Boolean,
        stepExecutor: (suspend (AgentTaskPlan, AgentTaskStep, AgentToolId, Int) -> StepExecutionOutcome)? = null,
    ) {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null

        val existing = _plans.value.firstOrNull { it.id == pending.planId }
            ?: AgentTaskRunner.loadPlans(context).firstOrNull { it.id == pending.planId }
            ?: return

        if (!approved) {
            AgentExecutionLogStore.append(
                context = context,
                taskId = existing.id,
                stepTitle = pending.stepTitle,
                toolId = pending.toolId.wireId,
                permissionState = "granted",
                confirmationState = "denied_by_user",
                outcome = "cancelled",
                detail = "User denied sensitive action",
            )
            val denied = AgentTaskRunner.updateStepStatus(
                existing,
                pending.stepId,
                AgentTaskStatus.CANCELLED,
                errorDetail = "Uwukoresha yanze ko iki gikorwa gikorwa.",
            ).copy(phase = AgentExecutionPhase.CANCELLED, phaseDetail = "Cancelled by user")
            persistAndBroadcast(context, denied)
            return
        }

        AgentExecutionLogStore.append(
            context = context,
            taskId = existing.id,
            stepTitle = pending.stepTitle,
            toolId = pending.toolId.wireId,
            permissionState = "granted",
            confirmationState = "approved_by_user",
            outcome = "authorized",
            detail = "Owner approved step execution",
        )

        val approvedStep = existing.steps.firstOrNull { it.id == pending.stepId }
        if (approvedStep != null && stepExecutor != null) {
            managerScope.launch {
                val started = System.currentTimeMillis()
                var plan = transitionPhase(context, existing.id, AgentExecutionPhase.EXECUTING, detail = "Gushira mu ngiro: ${approvedStep.title.take(40)}") ?: existing
                val outcome = runCatching {
                    stepExecutor(plan, approvedStep, pending.toolId, 1)
                }.getOrElse { err ->
                    StepExecutionOutcome(succeeded = false, errorDetail = err.localizedMessage ?: "Failed")
                }
                plan = AgentTaskRunner.updateStepStatus(
                    plan,
                    approvedStep.id,
                    if (outcome.succeeded && outcome.verified) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                    resultSummary = outcome.summary,
                    errorDetail = outcome.errorDetail,
                )
                val finalPhase = if (outcome.succeeded && outcome.verified) AgentExecutionPhase.COMPLETED else AgentExecutionPhase.FAILED
                val updated = plan.copy(
                    overallStatus = AgentTaskRunner.computeOverallStatus(plan.steps),
                    phase = finalPhase,
                    phaseDetail = finalPhase.displayLabel,
                    executionTimeMs = plan.executionTimeMs + (System.currentTimeMillis() - started).coerceAtLeast(1L),
                )
                persistAndBroadcast(context, updated)
            }
        } else {
            val updated = AgentTaskRunner.updateStepStatus(
                existing,
                pending.stepId,
                AgentTaskStatus.COMPLETED,
                resultSummary = "Approved by owner",
            ).copy(phase = AgentExecutionPhase.COMPLETED, phaseDetail = "Completed")
            persistAndBroadcast(context, updated)
        }
    }

    fun cancelTask(context: Context, planId: String, reason: String = "Yahagaritswe n'uwukoresha"): AgentTaskPlan? {
        cancellationFlags[planId] = true
        activeJobs[planId]?.cancel()
        if (_pendingConfirmation.value?.planId == planId) {
            _pendingConfirmation.value = null
        }
        val current = _plans.value.firstOrNull { it.id == planId }
            ?: AgentTaskRunner.loadPlans(context).firstOrNull { it.id == planId }
            ?: return null
        val updated = AgentTaskRunner.updatePlanStatus(context, planId, AgentTaskStatus.CANCELLED)
            .firstOrNull { it.id == planId }
            ?.copy(phase = AgentExecutionPhase.CANCELLED, phaseDetail = reason)
            ?: current.copy(overallStatus = AgentTaskStatus.CANCELLED, phase = AgentExecutionPhase.CANCELLED, phaseDetail = reason)
        persistAndBroadcast(context, updated)
        AgentExecutionLogStore.append(
            context = context,
            taskId = planId,
            stepTitle = updated.goal,
            toolId = "task_manager",
            permissionState = "n/a",
            confirmationState = "cancelled",
            outcome = "cancelled",
            detail = reason,
        )
        return updated
    }

    fun cancelAllActiveTasks(context: Context, reason: String = "Cancelled by voice or stop control"): Int {
        val activeIds = (_plans.value.filter { it.phase.isActive || it.overallStatus == AgentTaskStatus.IN_PROGRESS }.map { it.id } + activeJobs.keys).distinct()
        activeIds.forEach { cancelTask(context, it, reason) }
        return activeIds.size
    }

    fun hasActiveTasks(): Boolean =
        activeJobs.values.any { it.isActive } || _plans.value.any { it.phase.isActive }

    fun markScheduledPlan(context: Context, goal: String, triggerAtMs: Long, priority: AgentTaskPriority = AgentTaskPriority.HIGH): AgentTaskPlan =
        createQueuedPlan(context, goal, priority = priority, scheduledForMs = triggerAtMs)

    fun isCancelled(planId: String): Boolean = cancellationFlags[planId] == true

    fun isRecoverableThrowable(err: Throwable): Boolean =
        err is IOException ||
            err is SocketTimeoutException ||
            err is UnknownHostException ||
            err.message.orEmpty().lowercase(Locale.ROOT).let {
                "timeout" in it || "temporar" in it || "429" in it || "503" in it || "connection" in it
            }

    private fun finalizeCancelled(context: Context, plan: AgentTaskPlan, checkpointIdx: Int, startedAtMs: Long) {
        val cancelled = plan.copy(
            overallStatus = AgentTaskStatus.CANCELLED,
            phase = AgentExecutionPhase.CANCELLED,
            phaseDetail = "Yahagaritswe ku ntambwe ${checkpointIdx + 1}",
            checkpointIndex = checkpointIdx,
            executionTimeMs = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(1L),
            updatedAtMs = System.currentTimeMillis(),
        )
        persistAndBroadcast(context, cancelled)
    }

    private fun persistAndBroadcast(context: Context, plan: AgentTaskPlan) {
        AgentTaskRunner.savePlan(context, plan)
        refreshFromDisk(context)
    }
}
