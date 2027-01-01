package com.example.ai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.example.agent.DolphinAccessibilityService
import com.example.auth.AgentExecutionLogStore
import com.example.auth.IntruderGuardStore
import com.example.data.DolphinMemoryStore
import java.util.Locale

enum class AgentToolId(
    val wireId: String,
    val title: String,
    val category: String,
) {
    WEB_RESEARCH("web_research", "Web Research & News", "Knowledge"),
    FILE_MANAGER("file_manager", "File Manager & Safe Sandbox", "Files"),
    IMAGE_ANALYSIS("image_analysis", "Vision & Photo Analysis", "Vision"),
    IMAGE_GENERATION("image_generation", "AI Image Generation", "Creative"),
    DOCUMENT_CREATOR("document_creator", "Document & Report Creator", "Docs"),
    PDF_PROCESSOR("pdf_processor", "PDF & Word Processor", "Docs"),
    CALENDAR_REMINDER("calendar_reminder", "Calendar & Reminders", "Planner"),
    EMAIL_OPERATIONS("email_operations", "Email Composer (Confirmed)", "Comms"),
    PHONE_FUNCTIONS("phone_functions", "Phone Functions & Settings", "Device"),
    APP_NAVIGATION("app_navigation", "App Launcher & Navigation", "Device"),
    CAMERA_MIC("camera_mic", "Camera & Microphone", "Hardware"),
    MINERAL_ANALYSIS("mineral_analysis", "Mineral & Stone Lab", "Specialty"),
    PRODUCTIVITY_TOOLS("productivity_tools", "Productivity, Notes & Calc", "Productivity"),
    SCREEN_CONTROL("screen_control", "Screen Control & Screenshot", "Automation"),
}

enum class ToolRiskLevel(val label: String) {
    READ_ONLY("Read-only"),
    DEVICE_SAFE("Device safe"),
    CONFIRM_REQUIRED("Requires confirmation"),
}

data class AgentToolDescriptor(
    val id: AgentToolId,
    val requiredPermissions: List<String> = emptyList(),
    val requiresAccessibility: Boolean = false,
    val requiresOnline: Boolean = false,
    val requiresRenderBackend: Boolean = false,
    val riskLevel: ToolRiskLevel = ToolRiskLevel.DEVICE_SAFE,
    val description: String,
)

data class ToolAvailabilityStatus(
    val descriptor: AgentToolDescriptor,
    val connected: Boolean,
    val reason: String,
    val missingPermissions: List<String>,
)

/**
 * Unified modular tool registry for DOLPHIN AI 10.
 * Enforces explicit permission checks, honest disconnected status reporting,
 * and security audit logging before/after tool invocations.
 */
object AgentToolRegistry {
    val descriptors: List<AgentToolDescriptor> = listOf(
        AgentToolDescriptor(
            id = AgentToolId.WEB_RESEARCH,
            requiresOnline = true,
            riskLevel = ToolRiskLevel.READ_ONLY,
            description = "Searches live global/Burundi news feeds & web sources.",
        ),
        AgentToolDescriptor(
            id = AgentToolId.FILE_MANAGER,
            riskLevel = ToolRiskLevel.DEVICE_SAFE,
            description = "Validates, sandboxes, and inspects uploaded docs & exports.",
        ),
        AgentToolDescriptor(
            id = AgentToolId.IMAGE_ANALYSIS,
            requiresOnline = true,
            requiresRenderBackend = true,
            riskLevel = ToolRiskLevel.READ_ONLY,
            description = "Multimodal vision analysis of attached images.",
        ),
        AgentToolDescriptor(
            id = AgentToolId.IMAGE_GENERATION,
            requiresOnline = true,
            requiresRenderBackend = true,
            riskLevel = ToolRiskLevel.DEVICE_SAFE,
            description = "Generates or edits images via configured AI image pipeline.",
        ),
        AgentToolDescriptor(
            id = AgentToolId.DOCUMENT_CREATOR,
            riskLevel = ToolRiskLevel.DEVICE_SAFE,
            description = "Builds structured notes, reports, and business drafts locally.",
        ),
        AgentToolDescriptor(
            id = AgentToolId.PDF_PROCESSOR,
            riskLevel = ToolRiskLevel.DEVICE_SAFE,
            description = "Extracts DOCX/text & exports printable multi-page PDF reports.",
        ),
        AgentToolDescriptor(
            id = AgentToolId.CALENDAR_REMINDER,
            riskLevel = ToolRiskLevel.DEVICE_SAFE,
            description = "Opens system Calendar event draft (zero extra permission) & schedules tasks.",
        ),
        AgentToolDescriptor(
            id = AgentToolId.EMAIL_OPERATIONS,
            riskLevel = ToolRiskLevel.CONFIRM_REQUIRED,
            description = "Prepares verified mailto: email drafts for user send confirmation.",
        ),
        AgentToolDescriptor(
            id = AgentToolId.PHONE_FUNCTIONS,
            riskLevel = ToolRiskLevel.DEVICE_SAFE,
            description = "Checks battery, storage, RAM, Wi-Fi/Bluetooth settings, or calls.",
        ),
        AgentToolDescriptor(
            id = AgentToolId.APP_NAVIGATION,
            riskLevel = ToolRiskLevel.DEVICE_SAFE,
            description = "Opens installed apps and navigates between workspace screens.",
        ),
        AgentToolDescriptor(
            id = AgentToolId.CAMERA_MIC,
            requiredPermissions = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO),
            riskLevel = ToolRiskLevel.DEVICE_SAFE,
            description = "Uses camera or voice recorder only when runtime permission is granted.",
        ),
        AgentToolDescriptor(
            id = AgentToolId.MINERAL_ANALYSIS,
            requiresOnline = true,
            requiresRenderBackend = true,
            riskLevel = ToolRiskLevel.READ_ONLY,
            description = "Identifies stones, gems, and minerals from photos.",
        ),
        AgentToolDescriptor(
            id = AgentToolId.PRODUCTIVITY_TOOLS,
            riskLevel = ToolRiskLevel.DEVICE_SAFE,
            description = "Manages checklists, memories, notes, and quick calculations.",
        ),
        AgentToolDescriptor(
            id = AgentToolId.SCREEN_CONTROL,
            requiresAccessibility = true,
            riskLevel = ToolRiskLevel.CONFIRM_REQUIRED,
            description = "Authorized UI reading, clicks, scrolling, typing, and screenshots.",
        ),
    )

    fun descriptorFor(toolId: AgentToolId): AgentToolDescriptor =
        descriptors.first { it.id == toolId }

    fun checkAvailability(
        context: Context,
        toolId: AgentToolId,
        isOnline: Boolean,
        renderUrl: String,
    ): ToolAvailabilityStatus {
        val desc = descriptorFor(toolId)
        val missingPerms = desc.requiredPermissions.filter { perm ->
            ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
        }

        val hasAccessibility = !desc.requiresAccessibility || DolphinAccessibilityService.isRunning()
        val onlineOk = !desc.requiresOnline || isOnline
        val backendOk = !desc.requiresRenderBackend || renderUrl.startsWith("https://")
        val emergencyBlocked = IntruderGuardStore.isEmergencyStopActive(context) &&
            (toolId == AgentToolId.SCREEN_CONTROL || desc.riskLevel == ToolRiskLevel.CONFIRM_REQUIRED)

        val connected = missingPerms.isEmpty() && hasAccessibility && onlineOk && backendOk && !emergencyBlocked
        val reason = when {
            emergencyBlocked -> "Emergency Stop irafunguye: igikorwa gikomeye cahagaritswe."
            missingPerms.isNotEmpty() -> "Uruhusha rurabura: ${missingPerms.joinToString { it.substringAfterLast('.') }}"
            !hasAccessibility -> "Dolphin Accessibility Service ntirafungurwa muri Settings."
            !onlineOk -> "Nta internet iriho ubu."
            !backendOk -> "Render Backend URL nta yishizweho muri Settings."
            else -> "Connected & ready"
        }

        return ToolAvailabilityStatus(
            descriptor = desc,
            connected = connected,
            reason = reason,
            missingPermissions = missingPerms,
        )
    }

    fun inspectAllTools(
        context: Context,
        isOnline: Boolean,
        renderUrl: String,
    ): List<ToolAvailabilityStatus> = descriptors.map { d ->
        checkAvailability(context, d.id, isOnline, renderUrl)
    }

    /**
     * Automatically selects the most accurate tool for a goal or decomposed step.
     */
    fun selectToolForStep(text: String, hasImageAttachment: Boolean = false): AgentToolId {
        val low = text.lowercase(Locale.ROOT)
        return when {
            hasImageAttachment && (listOf("ibuye", "stone", "mineral", "gem", "gold", "coltan", "rock").any { it in low }) ->
                AgentToolId.MINERAL_ANALYSIS
            hasImageAttachment ->
                AgentToolId.IMAGE_ANALYSIS
            listOf("screenshot", "capture screen", "fata ifoto ya ekrani", "click", "scroll", "tap", "type in", "screen").any { it in low } ->
                AgentToolId.SCREEN_CONTROL
            listOf("pdf", "docx", "word").any { it in low } ->
                AgentToolId.PDF_PROCESSOR
            listOf("report", "document", "contract", "letter", "raporo", "ikete", "summary").any { it in low } ->
                AgentToolId.DOCUMENT_CREATOR
            listOf("generate image", "create photo", "draw", "kora ifoto", "nkorera ifoto", "shushanya").any { it in low } ->
                AgentToolId.IMAGE_GENERATION
            listOf("calendar", "schedule", "appointment", "remind", "meeting", "inama", "gahunda", "rappel", "agenda").any { it in low } ->
                AgentToolId.CALENDAR_REMINDER
            listOf("email", "mail", "gmail", "courriel", "mailto").any { it in low } ->
                AgentToolId.EMAIL_OPERATIONS
            listOf("mineral", "stone", "ibuye", "gemstone", "amabuye").any { it in low } ->
                AgentToolId.MINERAL_ANALYSIS
            listOf("camera", "microphone", "record audio", "kamera", "ijwi").any { it in low } ->
                AgentToolId.CAMERA_MIC
            listOf("file", "upload", "folder", "sandbox", "dosiye").any { it in low } ->
                AgentToolId.FILE_MANAGER
            listOf("news", "search", "research", "amakuru", "weather", "web", "google", "actualité").any { it in low } ->
                AgentToolId.WEB_RESEARCH
            listOf("open app", "launch", "fungura ", "navigate", "youtube", "whatsapp", "facebook").any { it in low } ->
                AgentToolId.APP_NAVIGATION
            listOf("battery", "storage", "ram", "wifi", "bluetooth", "flashlight", "alarm", "call", "setting", "terefone").any { it in low } ->
                AgentToolId.PHONE_FUNCTIONS
            else ->
                AgentToolId.PRODUCTIVITY_TOOLS
        }
    }

    /**
     * Zero-permission Android Calendar draft launcher (strictly compliant with Google Play Policy).
     */
    fun openCalendarEventDraft(
        context: Context,
        title: String,
        description: String = "",
        taskId: String = "direct",
    ): Result<String> = runCatching {
        val cleanTitle = title.trim().ifBlank { "Dolphin Reminder" }.take(120)
        val startMs = System.currentTimeMillis() + 60L * 60L * 1000L
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, cleanTitle)
            if (description.isNotBlank()) {
                putExtra(CalendarContract.Events.DESCRIPTION, description.take(300))
            }
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startMs + 30L * 60L * 1000L)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pm = context.packageManager
        val resolved = intent.resolveActivity(pm) != null
        require(resolved) { "Nta porogaramu ya Calendar yabonetse kuri iyi terefone." }
        context.startActivity(intent)
        DolphinMemoryStore.recordTaskResult(context, cleanTitle, "Calendar Draft Opened", cleanTitle)
        AgentExecutionLogStore.append(
            context = context,
            taskId = taskId,
            stepTitle = "Calendar draft: $cleanTitle",
            toolId = AgentToolId.CALENDAR_REMINDER.wireId,
            permissionState = "zero_permission_intent",
            confirmationState = "auto_draft",
            outcome = "opened_composer",
            detail = "Opened Android Calendar draft with title '$cleanTitle'",
        )
        "Gahunda '$cleanTitle' yafunguwe muri Calendar yawe kugira uyemeze."
    }

    /**
     * Zero-permission email composer draft (`mailto:`). Never claims an email was silently sent.
     */
    fun openEmailComposerDraft(
        context: Context,
        recipientEmail: String,
        subject: String,
        body: String,
        taskId: String = "direct",
    ): Result<String> = runCatching {
        val cleanTo = recipientEmail.trim()
        require(cleanTo.contains("@")) { "Aderese ya email '$cleanTo' ntiyuzuye." }
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:${Uri.encode(cleanTo)}")
            putExtra(Intent.EXTRA_SUBJECT, subject.ifBlank { "DOLPHIN AI 10" }.take(120))
            putExtra(Intent.EXTRA_TEXT, body.take(2000))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val resolved = intent.resolveActivity(context.packageManager) != null
        require(resolved) { "Nta porogaramu ya Email yabonetse kuri iyi terefone." }
        context.startActivity(intent)
        AgentExecutionLogStore.append(
            context = context,
            taskId = taskId,
            stepTitle = "Email draft to $cleanTo",
            toolId = AgentToolId.EMAIL_OPERATIONS.wireId,
            permissionState = "zero_permission_intent",
            confirmationState = "confirmed",
            outcome = "opened_composer",
            detail = "Opened email app composer addressed to $cleanTo",
        )
        "Ifishi ya email kuri $cleanTo yafunguwe muri app ya Email. Fyonda Send wemeze."
    }
}
