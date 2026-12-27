package com.example.data

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class AgentModelOption(
    val modelId: String,
    val label: String,
    val subtitle: String,
) {
    HYDROGEN(
        modelId = "gemini-4-hydrogen",
        label = "Gemini 4 Hydrogen",
        subtitle = "Default · Fast & Smart",
    ),
    FLASH(
        modelId = "gemini-3.8-flash",
        label = "Gemini 3.8 Flash",
        subtitle = "Deep Architecture",
    ),
    FLASH_LITE(
        modelId = "gemini-3.5-flash-lite",
        label = "Gemini 3.5 Flash-Lite",
        subtitle = "Ultra-Fast",
    );

    companion object {
        fun fromId(id: String): AgentModelOption =
            entries.firstOrNull { it.modelId == id } ?: HYDROGEN
    }
}

enum class TaskStatus(val wireValue: String, val label: String) {
    QUEUED("queued", "Queued"),
    RUNNING("running", "Running"),
    COMPLETED("completed", "Completed"),
    FAILED("failed", "Failed");

    companion object {
        fun fromWire(raw: String?): TaskStatus =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: QUEUED
    }
}

data class UserProfile(
    val id: String = "local_owner",
    val uid: String = "local_owner",
    val displayName: String = "Heaven Architect",
    val phoneNumber: String = "",
)

data class PhoneDirectoryEntry(
    val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val phoneNumber: String = "",
)

data class AiConversation(
    val id: String = "",
    val title: String = "",
    val lastMessage: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

data class AiMessage(
    val id: String = "",
    val conversationId: String = "",
    val role: String = "user",
    val text: String = "",
    val model: String = "",
    val status: String = "sent",
    val toolCalls: List<String> = emptyList(),
    val codeBlocks: List<Map<String, String>> = emptyList(),
    val mediaPath: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

data class CodeModule(
    val id: String = "",
    val moduleId: String = "",
    val filename: String = "",
    val language: String = "kotlin",
    val summary: String = "",
    val code: String = "",
    val version: Long = 1L,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

data class AutomationTask(
    val id: String = "",
    val title: String = "",
    val status: String = "queued",
    val details: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

data class DirectChat(
    val id: String = "",
    val peerName: String = "",
    val peerPhone: String = "",
    val lastMessage: String = "",
    val updatedAtMs: Long = 0L,
)

data class DirectMessage(
    val id: String = "",
    val chatId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val text: String = "",
    val createdAtMs: Long = 0L,
)

enum class DailyActionType(val wireValue: String, val label: String) {
    AI_TASK("ai_task", "AI Task"),
    SMS_DRAFT("sms_draft", "SMS Draft"),
    WHATSAPP_DRAFT("whatsapp_draft", "WhatsApp Draft"),
    CALL_REMINDER("call_reminder", "Call"),
    NOTE_REMINDER("note_reminder", "Reminder"),
    OPEN_URL("open_url", "Open Link");

    companion object {
        fun fromWire(raw: String?): DailyActionType =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: AI_TASK
    }
}

enum class DailyActionStatus(val wireValue: String, val label: String) {
    SCHEDULED("scheduled", "Scheduled"),
    RUNNING("running", "Running"),
    READY("ready", "Ready"),
    COMPLETED("completed", "Done"),
    FAILED("failed", "Failed");

    companion object {
        fun fromWire(raw: String?): DailyActionStatus =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: SCHEDULED
    }
}

data class DailyAction(
    val id: String = "",
    val title: String = "",
    val details: String = "",
    val actionType: String = DailyActionType.AI_TASK.wireValue,
    val target: String = "",
    val scheduledTime: String = "08:00",
    val scheduledForMs: Long = 0L,
    val status: String = DailyActionStatus.SCHEDULED.wireValue,
    val aiResult: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

data class PlannerPreferences(
    val eveningEnabled: Boolean = true,
    val eveningHour: Int = 20,
    val eveningMinute: Int = 0,
    val morningEnabled: Boolean = true,
    val morningHour: Int = 7,
    val morningMinute: Int = 30,
)

enum class StoryProjectStatus(val wireValue: String, val label: String) {
    SCRIPTING("scripting", "Writing script"),
    GENERATING_FRAMES("generating_frames", "Generating scenes"),
    RENDERING_MP4("rendering_mp4", "Rendering MP4"),
    READY("ready", "MP4 Ready"),
    FAILED("failed", "Failed");

    companion object {
        fun fromWire(raw: String?): StoryProjectStatus =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: SCRIPTING
    }
}

data class StoryScene(
    val sceneNumber: Int = 1,
    val title: String = "",
    val narration: String = "",
    val cameraDirection: String = "",
    val visualPrompt: String = "",
    val imagePath: String = "",
    val speaker: String = "",
    val location: String = "",
    val emotion: String = "calm",
)

data class StoryProject(
    val id: String = "",
    val title: String = "",
    val storyPrompt: String = "",
    val style: String = "Hollywood Realistic",
    val caption: String = "",
    val hashtags: String = "",
    val scenes: List<StoryScene> = emptyList(),
    val videoPath: String = "",
    val videoUri: String = "",
    val status: String = StoryProjectStatus.READY.wireValue,
    val likesCount: Int = 0,
    val viewsCount: Int = 0,
    val socialNotes: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)


