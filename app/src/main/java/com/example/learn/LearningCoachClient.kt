package com.example.learn

import com.example.ai.RenderBackendClient
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val LEARN_TIMEOUT_MS = 45_000L

class LearningCoachClient(
    private val backendClient: RenderBackendClient,
) {
    private fun languageLabel(code: String): String = when (code.lowercase()) {
        "fr" -> "French"
        "en" -> "English"
        "sw" -> "Swahili"
        else -> "Kirundi"
    }

    suspend fun generateLesson(
        course: LearningCourse,
    ): Result<LearningLesson> = runCatching {
        val nextNumber = course.lessons.size + 1
        val previousSummary = course.lessons.lastOrNull()?.summary.orEmpty()
        val payload = JSONObject().apply {
            put("topic", course.topic)
            put("level", course.level)
            put("language", languageLabel(course.language))
            put("lessonNumber", nextNumber)
            if (previousSummary.isNotBlank()) put("previousSummary", previousSummary.take(400))
        }

        val raw = withTimeout(LEARN_TIMEOUT_MS) {
            backendClient.postJson(
                endpointPath = RenderBackendClient.LEARN_LESSON_ENDPOINT,
                payload = payload,
            )
        }
        val obj = JSONObject(raw.trim())
        val keyPointsArr = obj.optJSONArray("keyPoints")
        val keyPoints = if (keyPointsArr != null) {
            (0 until keyPointsArr.length()).mapNotNull { idx ->
                keyPointsArr.optString(idx).trim().takeIf { it.isNotBlank() }
            }
        } else emptyList()

        LearningLesson(
            lessonNumber = obj.optInt("lessonNumber", nextNumber),
            title = obj.optString("title").trim().ifBlank { "${course.topic} · Isomo $nextNumber" },
            summary = obj.optString("summary").trim(),
            keyPoints = keyPoints,
            miniExercise = obj.optString("miniExercise").trim(),
            nextLessonTitle = obj.optString("nextLessonTitle").trim(),
        )
    }

    suspend fun generatePracticeQuiz(
        course: LearningCourse,
        count: Int = 4,
    ): Result<PracticeSession> = runCatching {
        val latestLesson = course.lessons.lastOrNull()
        val payload = JSONObject().apply {
            put("topic", course.topic)
            put("level", course.level)
            put("language", languageLabel(course.language))
            put("count", count.coerceIn(3, 6))
            if (latestLesson != null) {
                put("lessonTitle", latestLesson.title)
                put("lessonSummary", latestLesson.summary.take(500))
            }
        }

        val raw = withTimeout(LEARN_TIMEOUT_MS) {
            backendClient.postJson(
                endpointPath = RenderBackendClient.LEARN_QUIZ_ENDPOINT,
                payload = payload,
            )
        }
        val obj = JSONObject(raw.trim())
        val qArr = obj.optJSONArray("questions")
            ?: throw IllegalStateException("Server ntiyagarukanye ibibazo vya practice.")
        val questions = (0 until qArr.length()).mapNotNull { idx ->
            val q = qArr.optJSONObject(idx) ?: return@mapNotNull null
            val prompt = q.optString("prompt").trim()
            if (prompt.isBlank()) return@mapNotNull null
            val type = q.optString("type").trim().lowercase().ifBlank { "mcq" }
            val optsArr = q.optJSONArray("options")
            val options = if (optsArr != null) {
                (0 until optsArr.length()).mapNotNull { i -> optsArr.optString(i).trim().takeIf { it.isNotBlank() } }
            } else emptyList()
            val normalizedType = if (type == "mcq" && options.size >= 2) "mcq" else "open"
            PracticeQuestion(
                id = q.optString("id").ifBlank { "q_${idx + 1}" },
                type = normalizedType,
                prompt = prompt,
                options = options,
                correctIndex = q.optInt("correctIndex", 0).coerceIn(0, (options.size - 1).coerceAtLeast(0)),
                sampleAnswer = q.optString("sampleAnswer").trim(),
                explanation = q.optString("explanation").trim(),
            )
        }
        if (questions.isEmpty()) {
            throw IllegalStateException("Nta bibazo vya practice vyabonetse. Subira ugerageze.")
        }
        PracticeSession(
            sessionTitle = obj.optString("sessionTitle").trim().ifBlank { "Practice: ${course.topic}" },
            courseId = course.id,
            topic = course.topic,
            language = course.language,
            questions = questions,
        )
    }

    suspend fun gradeOpenAnswer(
        course: LearningCourse,
        question: PracticeQuestion,
        userAnswer: String,
    ): Result<GradeResult> = runCatching {
        val payload = JSONObject().apply {
            put("topic", course.topic)
            put("language", languageLabel(course.language))
            put("question", question.prompt)
            put("userAnswer", userAnswer.trim())
            put("sampleAnswer", question.sampleAnswer)
        }

        val raw = withTimeout(LEARN_TIMEOUT_MS) {
            backendClient.postJson(
                endpointPath = RenderBackendClient.LEARN_GRADE_ENDPOINT,
                payload = payload,
            )
        }
        val obj = JSONObject(raw.trim())
        val score = obj.optInt("score", 70).coerceIn(0, 100)
        GradeResult(
            score = score,
            passed = obj.optBoolean("passed", score >= 60),
            feedback = obj.optString("feedback").trim(),
            betterAnswer = obj.optString("betterAnswer").trim().ifBlank { question.sampleAnswer },
        )
    }

    suspend fun askTutor(
        course: LearningCourse,
        question: String,
    ): Result<String> = runCatching {
        val langName = languageLabel(course.language)
        val latest = course.lessons.lastOrNull()
        val systemPrompt = buildString {
            append("You are Dolphin AI, a patient personal teacher for Delphine. ")
            append("She is studying \"${course.topic}\" (Level: ${course.level}). ")
            if (latest != null) {
                append("Current lesson: \"${latest.title}\". ")
            }
            append("Explain clearly with simple examples strictly in $langName.")
        }
        val raw = withTimeout(LEARN_TIMEOUT_MS) {
            backendClient.postJson(
                endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                payload = JSONObject().apply {
                    put("prompt", question.trim())
                    put("systemPrompt", systemPrompt)
                    put("language", langName)
                },
            )
        }
        RenderBackendClient.extractTextFromResponse(raw)
            .ifBlank { "Dolphin AI ntiyashoboye gusubiza ubu. Subira ugerageze." }
    }
}
