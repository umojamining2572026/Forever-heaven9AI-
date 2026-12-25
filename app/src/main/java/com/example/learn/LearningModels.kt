package com.example.learn

enum class LearningLevel(val wireValue: String, val label: String) {
    BEGINNER("Beginner", "Intango"),
    INTERMEDIATE("Intermediate", "Hagati"),
    ADVANCED("Advanced", "Hejuru");

    companion object {
        fun fromWire(raw: String): LearningLevel =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: BEGINNER
    }
}

data class LearningLesson(
    val lessonNumber: Int,
    val title: String,
    val summary: String,
    val keyPoints: List<String> = emptyList(),
    val miniExercise: String = "",
    val nextLessonTitle: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class LearningCourse(
    val id: String,
    val topic: String,
    val level: String = LearningLevel.BEGINNER.wireValue,
    val language: String = "rn",
    val lessons: List<LearningLesson> = emptyList(),
    val practiceCount: Int = 0,
    val lastScorePercent: Int = -1,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

data class PracticeQuestion(
    val id: String,
    val type: String, // "mcq" or "open"
    val prompt: String,
    val options: List<String> = emptyList(),
    val correctIndex: Int = 0,
    val sampleAnswer: String = "",
    val explanation: String = "",
)

data class PracticeSession(
    val sessionTitle: String,
    val courseId: String,
    val topic: String,
    val language: String,
    val questions: List<PracticeQuestion>,
)

data class GradeResult(
    val score: Int,
    val passed: Boolean,
    val feedback: String,
    val betterAnswer: String,
)

data class PracticeLogEntry(
    val id: String,
    val courseTitle: String,
    val scorePercent: Int,
    val xpEarned: Int,
    val timestampMs: Long,
)

data class LearningReminderPrefs(
    val enabled: Boolean = true,
    val hour: Int = 18,
    val minute: Int = 0,
)

data class LearningState(
    val courses: List<LearningCourse> = emptyList(),
    val activeCourseId: String? = null,
    val streakDays: Int = 0,
    val lastPracticeDayKey: String = "",
    val totalXp: Int = 0,
    val totalSessions: Int = 0,
    val reminder: LearningReminderPrefs = LearningReminderPrefs(),
    val recentHistory: List<PracticeLogEntry> = emptyList(),
)
