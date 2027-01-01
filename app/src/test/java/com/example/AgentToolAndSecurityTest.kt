package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.agent.DolphinAccessibilityService
import com.example.ai.AgentToolId
import com.example.ai.AgentToolRegistry
import com.example.audio.DolphinVoiceEngine
import com.example.auth.AgentExecutionLogStore
import com.example.auth.SafeFileValidator
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AgentToolAndSecurityTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AgentExecutionLogStore.clearAll(context)
    }

    @After
    fun tearDown() {
        AgentExecutionLogStore.clearAll(context)
    }

    @Test
    fun `tool registry exposes 14 modular tools and reports offline or missing backend honestly`() {
        assertEquals(14, AgentToolRegistry.descriptors.size)

        val offlineWeb = AgentToolRegistry.checkAvailability(
            context = context,
            toolId = AgentToolId.WEB_RESEARCH,
            isOnline = false,
            renderUrl = "https://example.onrender.com",
        )
        assertFalse(offlineWeb.connected)

        val missingBackend = AgentToolRegistry.checkAvailability(
            context = context,
            toolId = AgentToolId.IMAGE_GENERATION,
            isOnline = true,
            renderUrl = "",
        )
        assertFalse(missingBackend.connected)

        val localDocs = AgentToolRegistry.checkAvailability(
            context = context,
            toolId = AgentToolId.PDF_PROCESSOR,
            isOnline = false,
            renderUrl = "",
        )
        assertTrue(localDocs.connected)
    }

    @Test
    fun `tool selector routes step prompts accurately across modalities`() {
        assertEquals(AgentToolId.MINERAL_ANALYSIS, AgentToolRegistry.selectToolForStep("Inspect this gold quartz stone", hasImageAttachment = true))
        assertEquals(AgentToolId.SCREEN_CONTROL, AgentToolRegistry.selectToolForStep("Take a screenshot right now"))
        assertEquals(AgentToolId.CALENDAR_REMINDER, AgentToolRegistry.selectToolForStep("Schedule meeting tomorrow in calendar"))
        assertEquals(AgentToolId.EMAIL_OPERATIONS, AgentToolRegistry.selectToolForStep("Prepare email to team@example.com"))
        assertEquals(AgentToolId.PDF_PROCESSOR, AgentToolRegistry.selectToolForStep("Export PDF report of inventory"))
    }

    @Test
    fun `safe file validator blocks dangerous executables and sandboxes valid files`() {
        assertTrue(SafeFileValidator.validateFileName("payload.apk").isFailure)
        assertTrue(SafeFileValidator.validateFileName("script.sh").isFailure)
        assertTrue(SafeFileValidator.validateFileName("code.dex").isFailure)

        val sanitized = SafeFileValidator.validateFileName("../../my unsafe report (2027).pdf").getOrThrow()
        assertFalse(sanitized.contains(".."))
        assertFalse(sanitized.contains("/"))

        val srcFile = File(context.cacheDir, "sample_report.txt").apply {
            writeText("DOLPHIN AI 10 sample validated upload payload")
        }
        val uri = Uri.fromFile(srcFile)
        val result = SafeFileValidator.validateAndCopyToSandbox(context, uri)
        assertTrue(result.isSuccess)
        val safeCopy = result.getOrThrow().safeFile
        assertTrue(safeCopy.exists())
        assertTrue(safeCopy.parentFile?.name == "safe_uploads")
        safeCopy.delete()
        srcFile.delete()
    }

    @Test
    fun `execution audit log persists and filters by task id`() {
        AgentExecutionLogStore.append(
            context = context,
            taskId = "task_alpha",
            stepTitle = "Open calendar reminder",
            toolId = "calendar_reminder",
            permissionState = "zero_permission_intent",
            confirmationState = "auto_draft",
            outcome = "opened_composer",
            detail = "Opened Android Calendar",
        )
        AgentExecutionLogStore.append(
            context = context,
            taskId = "task_beta",
            stepTitle = "Send email draft",
            toolId = "email_operations",
            permissionState = "granted",
            confirmationState = "denied_by_user",
            outcome = "cancelled",
            detail = "User denied",
        )

        val all = AgentExecutionLogStore.loadAll(context)
        assertEquals(2, all.size)
        val alphaOnly = AgentExecutionLogStore.loadForTask(context, "task_alpha")
        assertEquals(1, alphaOnly.size)
        assertEquals("calendar_reminder", alphaOnly.first().toolId)
        assertTrue(AgentExecutionLogStore.exportAsPrettyText(context).contains("task_alpha").not())
        assertTrue(AgentExecutionLogStore.exportAsPrettyText(context).contains("Open calendar reminder"))
    }

    @Test
    fun `voice engine detects french language and multilingual cancellation commands`() {
        assertTrue(DolphinVoiceEngine.isMostlyFrench("Bonjour, merci de préparer le rapport du projet."))
        assertFalse(DolphinVoiceEngine.isMostlyFrench("Mwaramutse, amakuru y'uyu munsi ni ayahe?"))

        assertTrue(DolphinVoiceEngine.isVoiceCancellationCommand("stop"))
        assertTrue(DolphinVoiceEngine.isVoiceCancellationCommand("hagarika"))
        assertTrue(DolphinVoiceEngine.isVoiceCancellationCommand("annule la tâche"))
        assertFalse(DolphinVoiceEngine.isVoiceCancellationCommand("Open WhatsApp and check notifications"))
    }

    @Test
    fun `accessibility parser recognizes authorized screenshot commands`() {
        val cmd1 = DolphinAccessibilityService.parseEyesOrHandsAction("Take a screenshot of this screen")
        assertNotNull(cmd1)
        assertTrue(cmd1 is DolphinAccessibilityService.Companion.EyesHandsCommand.TakeScreenshot)

        val cmd2 = DolphinAccessibilityService.parseEyesOrHandsAction("Fata ifoto ya ekrani")
        assertTrue(cmd2 is DolphinAccessibilityService.Companion.EyesHandsCommand.TakeScreenshot)
    }
}
