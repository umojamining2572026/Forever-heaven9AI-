package com.example.agent

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.ai.AgentTaskPlan
import com.example.ai.AgentTaskRunner
import com.example.ai.AgentTaskStatus
import com.example.ai.AgentTaskStep
import com.example.ai.BackendNotConfiguredException
import com.example.ai.RenderBackendClient
import com.example.auth.IntruderGuardStore
import com.example.data.AppSettingsStore
import com.example.planner.AppCommandLauncher
import com.example.planner.PhoneSettingsController
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class AutonomousScreenRunResult(
    val completed: Boolean,
    val stoppedByUser: Boolean,
    val needsConfirmation: Boolean,
    val summary: String,
    val stepsTaken: List<String>,
    val executionTimeMs: Long,
)

/**
 * Multi-step hands-free Observe -> Decide -> Tap/Type/Scroll -> Verify loop.
 * Uses [DolphinAccessibilityService] to inspect the real visible screen (skipping Dolphin's
 * own floating card), asks the AI brain for the next exact button/control to press, executes it,
 * waits for the screen to settle, and repeats safely until DONE, CONFIRM, STOP, or maxSteps.
 */
object DolphinAutonomousLoop {

    const val DEFAULT_MAX_STEPS = 12

    suspend fun runGoal(
        context: Context,
        goal: String,
        settingsStore: AppSettingsStore,
        backendClient: RenderBackendClient,
        languageDirective: String,
        initialAction: PlannedScreenAction? = null,
        initialNote: String = "",
        maxSteps: Int = DEFAULT_MAX_STEPS,
        isCancelled: () -> Boolean,
        onProgress: (stepIndex: Int, maxSteps: Int, statusText: String) -> Unit,
    ): AutonomousScreenRunResult {
        val startedMs = System.currentTimeMillis()
        val stepsLog = mutableListOf<String>()
        val taskSteps = mutableListOf<AgentTaskStep>()
        var lastActionSignature = ""
        var lastScreenHash = ""
        var sameStateRepeats = 0
        var stoppedByUser = false
        var needsConfirm = false
        var completed = false
        var finalSummary = ""

        val openAppHandler: (String) -> Pair<Boolean, String> = { appName ->
            val opened = runCatching {
                when (appName.trim().lowercase()) {
                    "settings", "parametres", "mipangilio" -> {
                        context.startActivity(
                            Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                        true
                    }
                    else -> AppCommandLauncher.openAppByName(context, appName) != null
                }
            }.getOrDefault(false)
            opened to if (opened) "Nafunguye $appName." else "Sinabonye app yitwa \"$appName\"."
        }

        val deviceActionHandler: (PlannedScreenAction) -> Pair<Boolean, String> = { act ->
            when (act) {
                is PlannedScreenAction.OpenSetting -> {
                    val res = PhoneSettingsController.openSettingByKey(context, act.settingKey)
                    res.handled to res.replyText
                }
                is PlannedScreenAction.Torch -> {
                    val res = PhoneSettingsController.setTorchDirect(context, act.state)
                    res.handled to res.replyText
                }
                is PlannedScreenAction.Volume -> {
                    val res = PhoneSettingsController.setVolumeDirect(context, act.arg)
                    res.handled to res.replyText
                }
                is PlannedScreenAction.Brightness -> {
                    val res = PhoneSettingsController.setBrightnessDirect(context, act.arg)
                    res.handled to res.replyText
                }
                is PlannedScreenAction.SetAlarm -> {
                    val res = PhoneSettingsController.setAlarmDirect(context, act.spec)
                    res.handled to res.replyText
                }
                is PlannedScreenAction.SetTimer -> {
                    val res = PhoneSettingsController.setTimerDirect(context, act.minutes)
                    res.handled to res.replyText
                }
                is PlannedScreenAction.OpenUrl -> {
                    val ok = runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(act.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                        true
                    }.getOrDefault(false)
                    ok to if (ok) "Nafunguye ${act.url.take(60)}." else "Sinashoboye gufungura link."
                }
                is PlannedScreenAction.Dial -> {
                    val sanitized = act.phoneNumber.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
                    val ok = sanitized.isNotBlank() && runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_DIAL, Uri.parse("tel:$sanitized")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                        true
                    }.getOrDefault(false)
                    ok to if (ok) "Nafunguye guhamagara $sanitized (fyonda guhamagara kugira wemeze)." else "Sinashoboye gufungura Dialer."
                }
                is PlannedScreenAction.Sms -> {
                    val sanitized = act.phoneNumber.filter { it.isDigit() || it == '+' }
                    val ok = sanitized.isNotBlank() && runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$sanitized")).apply {
                                putExtra("sms_body", act.body)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        )
                        true
                    }.getOrDefault(false)
                    ok to if (ok) "Nafunguye SMS kuri $sanitized nashizemwo ubutumwa (emera kohereza)." else "Sinashoboye gufungura SMS."
                }
                else -> false to "Igikorwa ntikishoboye gukorwa."
            }
        }

        // Execute the first planned action immediately if the caller already computed one.
        var stepNum = 0
        if (initialAction != null) {
            stepNum = 1
            if (initialAction is PlannedScreenAction.Click && DolphinScreenAgent.isDangerousActionLabel(initialAction.label)) {
                needsConfirm = true
                finalSummary = "Ndayihagaritse kugira wemeze: \"${initialAction.label}\" ishobora gutuma hoherezwa amafaranga canke hasibwa ibintu."
            } else if (initialAction is PlannedScreenAction.LongClick && DolphinScreenAgent.isDangerousActionLabel(initialAction.label)) {
                needsConfirm = true
                finalSummary = "Ndayihagaritse kugira wemeze: \"${initialAction.label}\" ishobora kuba ijyanye n'amafaranga canke gusiba ibintu."
            } else if (initialAction is PlannedScreenAction.NeedConfirm) {
                needsConfirm = true
                finalSummary = initialAction.question
            } else if (initialAction is PlannedScreenAction.Done) {
                completed = true
                finalSummary = initialAction.summary.ifBlank { initialNote.ifBlank { "Igikorwa carangiye neza." } }
            } else {
                val (ok, note) = DolphinScreenAgent.executePlannedAction(initialAction, openAppHandler, deviceActionHandler)
                val logLine = "Step 1: $note (${if (ok) "OK" else "FAILED"})"
                stepsLog.add(logLine)
                taskSteps.add(
                    AgentTaskStep(
                        order = 1,
                        title = note.take(90),
                        service = "screen_agent",
                        status = if (ok) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                        resultSummary = initialNote.take(160),
                    )
                )
                lastActionSignature = actionSignature(initialAction)
                onProgress(1, maxSteps, "🤖 [1/$maxSteps] $note")
                delay(settleDelayMs(initialAction))
            }
        }

        while (!completed && !needsConfirm && stepNum < maxSteps) {
            if (isCancelled() || IntruderGuardStore.isEmergencyStopActive(context)) {
                stoppedByUser = true
                finalSummary = "Nahagaritse ibikorwa vyo gufyonda nk'uko ubisavye."
                break
            }
            if (!DolphinAccessibilityService.isRunning()) {
                finalSummary = "Dolphin Eyes & Hands (Accessibility) yavuyeko. Yicane muri Settings kugira mbandanye."
                break
            }

            stepNum += 1
            var snapshot = DolphinAccessibilityService.readVisibleScreen()
            if (snapshot == null) {
                delay(450L)
                snapshot = DolphinAccessibilityService.readVisibleScreen()
            }
            if (snapshot == null) {
                finalSummary = "Sinashoboye gusoma ekrani ubu. Subira ugerageze."
                break
            }

            val currentHash = DolphinScreenAgent.screenFingerprint(snapshot)
            val prompt = DolphinScreenAgent.buildAutonomousStepPrompt(
                goal = goal,
                snapshot = snapshot,
                stepNumber = stepNum,
                maxSteps = maxSteps,
                previousSteps = stepsLog,
                languageDirective = languageDirective,
            )

            onProgress(stepNum, maxSteps, "🤖 [$stepNum/$maxSteps] Ndiriko ndasoma ekrani...")

            val rawReply = try {
                val raw = withContext(Dispatchers.IO) {
                    backendClient.postJson(
                        endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                        payload = JSONObject().apply {
                            put("prompt", prompt)
                            put("model", settingsStore.current().defaultAiModelId)
                            put("isAutoReply", false)
                            put(
                                "systemPrompt",
                                "You are a fast, precise, safety-conscious hands-free Android UI agent. Always inspect the visible screen controls and emit exactly ONE [ACTION:...] tag at the end."
                            )
                        },
                        readTimeoutMs = 16_000,
                    )
                }
                RenderBackendClient.extractTextFromResponse(raw).trim()
            } catch (_: BackendNotConfiguredException) {
                finalSummary = "Andika link ya server muri Settings → Render Backend URL kugira AI isome ekrani kandi ifyonde kumabuto ubwayo."
                break
            } catch (err: Exception) {
                finalSummary = if (stepsLog.isNotEmpty()) {
                    "Nahagaritse ku ntambwe $stepNum kuko internet/server itarasubiza. Ivyo nakoze:\n${stepsLog.joinToString("\n")}"
                } else {
                    "Sinashoboye guhuza na AI server ngo nkoreshe ekrani: ${err.localizedMessage ?: "suzuma internet"}."
                }
                break
            }

            if (isCancelled() || IntruderGuardStore.isEmergencyStopActive(context)) {
                stoppedByUser = true
                finalSummary = "Nahagaritse ibikorwa vyo gufyonda nk'uko ubisavye."
                break
            }

            val action = DolphinScreenAgent.extractScreenAction(rawReply)
            val spokenNote = DolphinScreenAgent.stripActionTags(rawReply)

            if (action == null) {
                completed = true
                finalSummary = spokenNote.ifBlank { "Narabonye ekrani — ntihari ikindi gikorwa cisubiyemwo." }
                break
            }

            when (action) {
                is PlannedScreenAction.Done -> {
                    completed = true
                    finalSummary = action.summary.ifBlank { spokenNote.ifBlank { "Igikorwa carangiye neza." } }
                    taskSteps.add(
                        AgentTaskStep(
                            order = stepNum,
                            title = finalSummary.take(80),
                            service = "screen_agent",
                            status = AgentTaskStatus.COMPLETED,
                            resultSummary = "Verified on screen",
                        )
                    )
                    break
                }
                is PlannedScreenAction.NeedConfirm -> {
                    needsConfirm = true
                    finalSummary = action.question.ifBlank { spokenNote }
                    taskSteps.add(
                        AgentTaskStep(
                            order = stepNum,
                            title = "Waiting for confirmation",
                            service = "screen_agent",
                            status = AgentTaskStatus.REQUIRES_AUTHORIZATION,
                            requiresAuthorization = true,
                            resultSummary = finalSummary.take(160),
                        )
                    )
                    break
                }
                else -> Unit
            }

            val isDangerousTarget = when (action) {
                is PlannedScreenAction.Click -> DolphinScreenAgent.isDangerousActionLabel(action.label)
                is PlannedScreenAction.LongClick -> DolphinScreenAgent.isDangerousActionLabel(action.label)
                else -> false
            }
            if (isDangerousTarget) {
                val dangerousLbl = when (action) {
                    is PlannedScreenAction.Click -> action.label
                    is PlannedScreenAction.LongClick -> action.label
                    else -> ""
                }
                needsConfirm = true
                finalSummary = "Ndayihagaritse kugira wemeze: buto \"$dangerousLbl\" ishobora kuba ijyanye n'amafaranga canke gusiba ibintu."
                taskSteps.add(
                    AgentTaskStep(
                        order = stepNum,
                        title = "Confirm: $dangerousLbl".take(80),
                        service = "screen_agent",
                        status = AgentTaskStatus.REQUIRES_AUTHORIZATION,
                        requiresAuthorization = true,
                        resultSummary = finalSummary.take(160),
                    )
                )
                break
            }

            val sig = actionSignature(action)
            if (sig == lastActionSignature && currentHash == lastScreenHash) {
                sameStateRepeats += 1
                if (sameStateRepeats >= 1) {
                    finalSummary = "Nahagaritse kuko ekrani itahindutse nyuma yo kugerageza \"$sig\".\n${stepsLog.lastOrNull().orEmpty()}".trim()
                    break
                }
            } else {
                sameStateRepeats = 0
            }

            val (ok, actionNote) = DolphinScreenAgent.executePlannedAction(action, openAppHandler, deviceActionHandler)
            stepsLog.add("Step $stepNum: $actionNote (${if (ok) "OK" else "FAILED"})")
            taskSteps.add(
                AgentTaskStep(
                    order = stepNum,
                    title = actionNote.take(90),
                    service = "screen_agent",
                    status = if (ok) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                    resultSummary = spokenNote.take(160),
                )
            )
            onProgress(stepNum, maxSteps, "🤖 [$stepNum/$maxSteps] $actionNote")

            lastActionSignature = sig
            lastScreenHash = currentHash
            delay(settleDelayMs(action))
        }

        if (finalSummary.isBlank()) {
            finalSummary = buildString {
                if (completed) append("Byakozwe neza!")
                else append("Nageze ku ntambwe ntarengwa ($maxSteps/$maxSteps).")
                if (stepsLog.isNotEmpty()) {
                    append("\n")
                    append(stepsLog.takeLast(5).joinToString("\n"))
                }
            }
        }

        val elapsedMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(0L)
        val overallStatus = when {
            completed -> AgentTaskStatus.COMPLETED
            needsConfirm -> AgentTaskStatus.REQUIRES_AUTHORIZATION
            stoppedByUser -> AgentTaskStatus.CANCELLED
            else -> AgentTaskStatus.FAILED
        }
        runCatching {
            AgentTaskRunner.savePlan(
                context,
                AgentTaskPlan(
                    id = "screen_${UUID.randomUUID().toString().take(8)}",
                    goal = goal.take(120),
                    overallStatus = overallStatus,
                    steps = if (taskSteps.isNotEmpty()) taskSteps else listOf(
                        AgentTaskStep(
                            order = 1,
                            title = finalSummary.take(80),
                            service = "screen_agent",
                            status = overallStatus,
                            requiresAuthorization = needsConfirm,
                            resultSummary = finalSummary.take(160),
                        )
                    ),
                    plannerSource = "autonomous_screen_agent",
                    executionTimeMs = elapsedMs,
                    updatedAtMs = System.currentTimeMillis(),
                ),
            )
        }

        return AutonomousScreenRunResult(
            completed = completed,
            stoppedByUser = stoppedByUser,
            needsConfirmation = needsConfirm,
            summary = finalSummary,
            stepsTaken = stepsLog,
            executionTimeMs = elapsedMs,
        )
    }

    private fun actionSignature(action: PlannedScreenAction): String = when (action) {
        is PlannedScreenAction.Click -> "CLICK:${action.label.lowercase().trim()}"
        is PlannedScreenAction.LongClick -> "LONG_CLICK:${action.label.lowercase().trim()}"
        is PlannedScreenAction.TypeText -> "TYPE:${action.text.take(40).lowercase().trim()}"
        PlannedScreenAction.Submit -> "SUBMIT"
        is PlannedScreenAction.OpenApp -> "OPEN_APP:${action.appName.lowercase().trim()}"
        is PlannedScreenAction.OpenSetting -> "OPEN_SETTING:${action.settingKey.lowercase().trim()}"
        PlannedScreenAction.QuickSettings -> "QUICK_SETTINGS"
        is PlannedScreenAction.Swipe -> "SWIPE:${action.direction.lowercase().trim()}"
        PlannedScreenAction.ScrollDown -> "SCROLL_DOWN"
        PlannedScreenAction.ScrollUp -> "SCROLL_UP"
        PlannedScreenAction.Back -> "BACK"
        PlannedScreenAction.Home -> "HOME"
        PlannedScreenAction.Notifications -> "NOTIFICATIONS"
        PlannedScreenAction.Recents -> "RECENTS"
        is PlannedScreenAction.Torch -> "TORCH:${action.state}"
        is PlannedScreenAction.Volume -> "VOLUME:${action.arg}"
        is PlannedScreenAction.Brightness -> "BRIGHTNESS:${action.arg}"
        is PlannedScreenAction.OpenUrl -> "OPEN_URL:${action.url.take(40)}"
        is PlannedScreenAction.Dial -> "DIAL:${action.phoneNumber}"
        is PlannedScreenAction.Sms -> "SMS:${action.phoneNumber}"
        is PlannedScreenAction.SetAlarm -> "ALARM:${action.spec}"
        is PlannedScreenAction.SetTimer -> "TIMER:${action.minutes}"
        is PlannedScreenAction.Wait -> "WAIT"
        is PlannedScreenAction.NeedConfirm -> "CONFIRM"
        is PlannedScreenAction.Done -> "DONE"
    }

    private fun settleDelayMs(action: PlannedScreenAction): Long = when (action) {
        is PlannedScreenAction.OpenApp -> 1_450L
        is PlannedScreenAction.OpenSetting, is PlannedScreenAction.OpenUrl -> 1_250L
        PlannedScreenAction.QuickSettings -> 900L
        is PlannedScreenAction.Click, is PlannedScreenAction.LongClick -> 1_000L
        is PlannedScreenAction.Wait -> 1_200L
        is PlannedScreenAction.TypeText, PlannedScreenAction.Submit -> 700L
        is PlannedScreenAction.Swipe, PlannedScreenAction.ScrollDown, PlannedScreenAction.ScrollUp -> 750L
        PlannedScreenAction.Back, PlannedScreenAction.Home, PlannedScreenAction.Notifications, PlannedScreenAction.Recents -> 900L
        else -> 400L
    }
}
