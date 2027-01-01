package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AgentClarifierAndLearner
import com.example.ai.AgentExecutionPhase
import com.example.ai.AgentTaskPlan
import com.example.ai.AgentTaskPriority
import com.example.ai.AgentTaskRunner
import com.example.ai.AgentTaskStatus
import com.example.ai.AutonomousTaskManager
import com.example.ai.StepExecutionOutcome
import com.example.auth.IntruderGuardStore
import com.example.data.DolphinMemoryStore
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutonomousAgentUpgradeTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AgentTaskRunner.clearPlans(context)
        DolphinMemoryStore.clearAll(context)
        IntruderGuardStore.setEmergencyStopActive(context, false)
        AutonomousTaskManager.refreshFromDisk(context)
    }

    @After
    fun tearDown() {
        AutonomousTaskManager.cancelAllActiveTasks(context)
        AgentTaskRunner.clearPlans(context)
        IntruderGuardStore.setEmergencyStopActive(context, false)
        DolphinMemoryStore.clearAll(context)
    }

    @Test
    fun `clarifier detects vague standalone and ambiguous commands across en rn fr`() {
        val vagueEn = AgentClarifierAndLearner.analyzeClarificationNeed("do it", preferredLanguage = "en")
        assertNotNull(vagueEn)
        assertTrue(vagueEn!!.suggestedReplies.isNotEmpty())

        val vagueMsgRn = AgentClarifierAndLearner.analyzeClarificationNeed("rungika ubutumwa", preferredLanguage = "rn")
        assertNotNull(vagueMsgRn)

        val vagueEmailFr = AgentClarifierAndLearner.analyzeClarificationNeed("envoyer un email", preferredLanguage = "fr")
        assertNotNull(vagueEmailFr)

        val clearCommand = AgentClarifierAndLearner.analyzeClarificationNeed(
            "Check battery status and latest news today",
            preferredLanguage = "en",
        )
        assertNull(clearCommand)
    }

    @Test
    fun `clarifier persists explicit owner rules and tracks tool reliability telemetry`() {
        AgentClarifierAndLearner.capturePersistentInstructionIfPresent(
            context,
            "Always summarize reports concisely in French bullet points.",
        )
        val memories = DolphinMemoryStore.getAll(context)
        assertTrue(memories.any { it.category == "Instruction" && it.content.contains("French bullet points") })

        AgentClarifierAndLearner.recordToolOutcome(context, "web_research", success = true)
        AgentClarifierAndLearner.recordToolOutcome(context, "web_research", success = true)
        AgentClarifierAndLearner.recordToolOutcome(context, "web_research", success = false, recoveryHint = "Retried on 503")

        val stats = AgentClarifierAndLearner.getAllToolStats(context)["web_research"]
        assertNotNull(stats)
        assertEquals(2, stats!!.successes)
        assertEquals(1, stats.failures)
        assertEquals(66, stats.successRatePercent)
        assertTrue(AgentClarifierAndLearner.buildLearnedAdaptationNote(context, "web_research").contains("66%"))
    }

    @Test
    fun `task plan preserves seven execution phases and priority metadata`() {
        val phaseNames = AgentExecutionPhase.entries.map { it.displayLabel }.toSet()
        assertEquals(
            setOf("Waiting", "Planning", "Executing", "Verifying", "Completed", "Failed", "Cancelled"),
            phaseNames,
        )

        val plan = AutonomousTaskManager.createQueuedPlan(
            context = context,
            goal = "Analyze gold quartz sample then prepare summary",
            language = "en",
            priority = AgentTaskPriority.URGENT,
        )
        val reloaded = AgentTaskRunner.loadPlans(context).first { it.id == plan.id }
        assertEquals(AgentExecutionPhase.WAITING, reloaded.phase)
        assertEquals(AgentTaskPriority.URGENT, reloaded.priority)
    }

    @Test
    fun `autonomous manager prevents duplicates and auto retries recoverable errors`() = runBlocking {
        var callCount = 0
        val launch1 = AutonomousTaskManager.launchAutonomousExecution(
            context = context,
            goal = "Calculate 45 * 2 and record workspace note",
            language = "en",
            priority = AgentTaskPriority.HIGH,
            isOnline = true,
            stepExecutor = { _, _, _, _ ->
                callCount++
                if (callCount == 1) {
                    throw IOException("Temporary 503 timeout")
                }
                StepExecutionOutcome(succeeded = true, verified = true, summary = "90 verified")
            },
        )
        assertTrue(launch1.isSuccess)
        val createdPlan = launch1.getOrThrow()

        // Duplicate while active must be rejected
        assertTrue(AutonomousTaskManager.hasActiveDuplicate(context, "Calculate 45 * 2 and record workspace note"))

        // Wait briefly for coroutine execution + single 450ms retry
        var settled: AgentTaskPlan? = null
        repeat(25) {
            delay(100L)
            settled = AgentTaskRunner.loadPlans(context).firstOrNull { it.id == createdPlan.id }
            if (settled?.phase == AgentExecutionPhase.COMPLETED) return@repeat
        }

        assertNotNull(settled)
        assertEquals(AgentExecutionPhase.COMPLETED, settled!!.phase)
        assertTrue(callCount >= 2)
    }

    @Test
    fun `autonomous manager gates confirm required email step until owner approves or denies`() = runBlocking {
        val result = AutonomousTaskManager.launchAutonomousExecution(
            context = context,
            goal = "Email alice@example.com about shipping update",
            language = "en",
            priority = AgentTaskPriority.NORMAL,
            isOnline = true,
            stepExecutor = { _, _, _, _ -> StepExecutionOutcome(succeeded = true, summary = "Draft opened") },
        )
        assertTrue(result.isSuccess)
        val plan = result.getOrThrow()

        repeat(20) {
            delay(60L)
            if (AutonomousTaskManager.pendingConfirmation.value?.planId == plan.id) return@repeat
        }
        assertNotNull(AutonomousTaskManager.pendingConfirmation.value)

        // Deny cancels step cleanly without marking completed
        AutonomousTaskManager.confirmPendingAuthorization(context, approved = false)
        assertNull(AutonomousTaskManager.pendingConfirmation.value)
        val afterDeny = AgentTaskRunner.loadPlans(context).first { it.id == plan.id }
        assertEquals(AgentExecutionPhase.CANCELLED, afterDeny.phase)
    }

    @Test
    fun `emergency stop blocks autonomous task execution`() = runBlocking {
        IntruderGuardStore.setEmergencyStopActive(context, true)
        val res = AutonomousTaskManager.launchAutonomousExecution(
            context = context,
            goal = "Check battery and open settings",
            language = "en",
            isOnline = true,
            stepExecutor = { _, _, _, _ -> StepExecutionOutcome(succeeded = true, summary = "Done") },
        )
        assertTrue(res.isSuccess)
        val plan = res.getOrThrow()

        repeat(15) {
            delay(50L)
            val current = AgentTaskRunner.loadPlans(context).firstOrNull { it.id == plan.id }
            if (current?.phase == AgentExecutionPhase.FAILED) return@repeat
        }
        val failed = AgentTaskRunner.loadPlans(context).first { it.id == plan.id }
        assertEquals(AgentExecutionPhase.FAILED, failed.phase)
    }

    @Test
    fun `memory store supports instructions, task results, search, resume lookup, and deletion`() {
        DolphinMemoryStore.recordUserInstruction(context, "Always keep Burundi market prices in BIF")
        DolphinMemoryStore.recordTaskResult(context, "Export October Mineral Report", "Completed", "Saved 3 pages")
        DolphinMemoryStore.recordLearnedRule(context, "Retry Render timeouts once before offline fallback")

        // Reject secret patterns
        val rejectedSecret = DolphinMemoryStore.add(context, "Preference", "sk-1234567890abcdefghijklmnop")
        assertTrue(rejectedSecret.isFailure)

        val searched = DolphinMemoryStore.search(context, "Mineral")
        assertTrue(searched.any { it.category == "TaskResult" })

        val resumable = DolphinMemoryStore.findResumableContext(context, "Mineral Report")
        assertTrue(resumable.isNotEmpty())

        val instructionItem = DolphinMemoryStore.getAll(context).first { it.category == "Instruction" }
        DolphinMemoryStore.delete(context, instructionItem.id)
        assertFalse(DolphinMemoryStore.getAll(context).any { it.id == instructionItem.id })
    }
}
