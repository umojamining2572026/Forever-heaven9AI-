package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AgentTaskPlan
import com.example.ai.AgentTaskRunner
import com.example.ai.AgentTaskStatus
import com.example.ai.AiModelRouter
import com.example.ai.ForeverHeavenAgent
import com.example.ai.RoutingTier
import com.example.ai.SimpleMathEvaluator
import com.example.auth.IntruderGuardStore
import com.example.data.AgentModelOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DolphinCoreUpgradeTest {

    @Test
    fun `agent task status enum exposes exact five lifecycle states`() {
        val values = AgentTaskStatus.entries.map { it.wireValue }.toSet()
        assertEquals(
            setOf("pending", "in_progress", "completed", "failed", "requires_authorization"),
            values,
        )
    }

    @Test
    fun `multilingual task decomposition gates sensitive actions`() {
        val steps = AgentTaskRunner.decomposeGoalLocally(
            "Search news in Kirundi then publish to all social media accounts; send money to supplier"
        )
        assertEquals(3, steps.size)
        assertEquals(AgentTaskStatus.PENDING, steps[0].status)
        assertFalse(steps[0].requiresAuthorization)
        assertEquals("web_research", steps[0].service)

        assertEquals(AgentTaskStatus.REQUIRES_AUTHORIZATION, steps[1].status)
        assertTrue(steps[1].requiresAuthorization)
        assertEquals("social_media_agent", steps[1].service)

        assertEquals(AgentTaskStatus.REQUIRES_AUTHORIZATION, steps[2].status)
        assertTrue(steps[2].requiresAuthorization)
    }

    @Test
    fun `truthful verification report never fabricates success`() {
        val steps = AgentTaskRunner.decomposeGoalLocally("Search latest news then delete all logs")
        val initialPlan = AgentTaskPlan(
            goal = "Search latest news then delete all logs",
            steps = steps,
            overallStatus = AgentTaskRunner.computeOverallStatus(steps),
        )
        val afterFirstDone = AgentTaskRunner.updateStepStatus(
            plan = initialPlan,
            stepId = steps[0].id,
            newStatus = AgentTaskStatus.COMPLETED,
            resultSummary = "Fetched 5 headlines",
        )
        val report = AgentTaskRunner.buildTruthfulReport(afterFirstDone)
        assertEquals(AgentTaskStatus.REQUIRES_AUTHORIZATION, report.overallStatus)
        assertEquals(1, report.succeeded.size)
        assertEquals(0, report.failed.size)
        assertEquals(1, report.remainsUnfinished.size)
        assertTrue(report.toFormattedSummary().contains("Requires authorization"))
    }

    @Test
    fun `plan persistence round trips through shared preferences`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AgentTaskRunner.clearPlans(context)
        val plan = AgentTaskPlan(
            goal = "Open settings then search news",
            language = "en",
            steps = AgentTaskRunner.decomposeGoalLocally("Open settings then search news"),
            overallStatus = AgentTaskStatus.PENDING,
        )
        AgentTaskRunner.savePlan(context, plan)
        val loaded = AgentTaskRunner.loadPlans(context)
        assertEquals(1, loaded.size)
        assertEquals(plan.id, loaded[0].id)
        assertEquals(2, loaded[0].steps.size)
    }

    @Test
    fun `model router supports multilingual greetings and deep reasoning`() {
        val greeting = AiModelRouter.route(
            prompt = "你好",
            preferredModel = AgentModelOption.HYDROGEN,
            autoRoutingEnabled = true,
        )
        assertEquals(RoutingTier.FAST, greeting.tier)

        val deepArabic = AiModelRouter.route(
            prompt = "تحليل خطة العمل",
            preferredModel = AgentModelOption.FLASH_LITE,
            autoRoutingEnabled = true,
        )
        assertEquals(RoutingTier.DEEP, deepArabic.tier)
        assertTrue(deepArabic.reasoningMode)

        val deepKirundi = AiModelRouter.route(
            prompt = "Sobanura umugambi w'ubucuruzi",
            preferredModel = AgentModelOption.FLASH_LITE,
            autoRoutingEnabled = true,
        )
        assertEquals(RoutingTier.DEEP, deepKirundi.tier)

        assertTrue(AiModelRouter.isSensitivePrompt("Siba amakuru yose"))
        assertFalse(AiModelRouter.isSensitivePrompt("What is the weather in Bujumbura?"))
    }

    @Test
    fun `supported languages cover 14 world languages plus auto detect`() {
        assertTrue(ForeverHeavenAgent.SUPPORTED_LANGUAGES.size >= 15)
        assertEquals("Auto-detect", ForeverHeavenAgent.resolveLanguageLabel("auto"))
        assertEquals("Kirundi", ForeverHeavenAgent.resolveLanguageLabel("rn"))
        assertEquals("Arabic", ForeverHeavenAgent.resolveLanguageLabel("ar"))
        assertEquals("Chinese", ForeverHeavenAgent.resolveLanguageLabel("zh"))
        assertEquals("Swahili", ForeverHeavenAgent.resolveLanguageLabel("sw"))
    }

    @Test
    fun `simple math evaluator handles precedence and rejects divide by zero`() {
        assertEquals(14.0, SimpleMathEvaluator.evaluate("2 + 3 * 4"), 0.0001)
        assertEquals(20.0, SimpleMathEvaluator.evaluate("(2 + 3) * 4"), 0.0001)
        var threw = false
        try {
            SimpleMathEvaluator.evaluate("10 / 0")
        } catch (_: ArithmeticException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun `anti theft settings persist and sms draft intent validates phone`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        IntruderGuardStore.setAntiTheftModeEnabled(context, true)
        IntruderGuardStore.setAntiTheftAlarmEnabled(context, true)
        IntruderGuardStore.setAntiTheftThreshold(context, 3)
        IntruderGuardStore.setEmergencyContactPhone(context, "+257 79 000 111")

        assertTrue(IntruderGuardStore.isAntiTheftModeEnabled(context))
        assertTrue(IntruderGuardStore.isAntiTheftAlarmEnabled(context))
        assertEquals(3, IntruderGuardStore.getAntiTheftThreshold(context))
        assertEquals("+25779000111", IntruderGuardStore.getEmergencyContactPhone(context))

        val smsIntent = IntruderGuardStore.buildEmergencySmsIntent(context, "+25779000111", 3)
        assertNotNull(smsIntent)
        assertEquals("smsto:+25779000111", smsIntent?.data.toString())
        assertNull(IntruderGuardStore.buildEmergencySmsIntent(context, "   ", 1))
    }

    @Test
    fun `visual search query extracts clean subject from kirundi history prompts`() {
        val q1 = com.example.ai.ChatIntentDetector.extractVisualSearchQuery("Mbwira amateka ya Burundi hamwe namafoto")
        assertEquals("Burundi", q1)
        val q2 = com.example.ai.ChatIntentDetector.extractVisualSearchQuery("Inkuru y'ubuzima bwa Nelson Mandela")
        assertEquals("Nelson Mandela", q2)
        val q3 = com.example.ai.ChatIntentDetector.extractVisualSearchQuery("Histoire de l'Empire Romain avec photos")
        assertTrue(q3?.contains("Empire Romain", ignoreCase = true) == true)
    }
}
