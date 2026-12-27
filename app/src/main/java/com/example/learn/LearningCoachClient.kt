package com.example.learn

import com.example.ai.ChatIntentDetector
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

    private fun extractJsonObject(raw: String): JSONObject? {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        runCatching { return JSONObject(cleaned) }
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start >= 0 && end > start) {
            return runCatching { JSONObject(cleaned.substring(start, end + 1)) }.getOrNull()
        }
        return null
    }

    suspend fun generateLesson(
        course: LearningCourse,
    ): Result<LearningLesson> = runCatching {
        val nextNumber = course.lessons.size + 1
        val langName = languageLabel(course.language)
        val previousSummary = course.lessons.lastOrNull()?.summary.orEmpty()
        val payload = JSONObject().apply {
            put("topic", course.topic)
            put("level", course.level)
            put("language", langName)
            put("lessonNumber", nextNumber)
            if (previousSummary.isNotBlank()) put("previousSummary", previousSummary.take(400))
        }

        // Primary: dedicated /api/learn/lesson endpoint
        val primary = runCatching {
            val raw = withTimeout(LEARN_TIMEOUT_MS) {
                backendClient.postJson(
                    endpointPath = RenderBackendClient.LEARN_LESSON_ENDPOINT,
                    payload = payload,
                )
            }
            val obj = extractJsonObject(raw) ?: error("Invalid lesson JSON")
            parseLessonObject(obj, course.topic, nextNumber)
        }.getOrNull()

        if (primary != null && primary.summary.isNotBlank()) {
            return@runCatching primary
        }

        // Fallback: universal /api/chat so lessons ALWAYS work even on older Render deployments
        val chatPrompt = buildString {
            append("Teach Lesson $nextNumber about \"${course.topic}\" at level \"${course.level}\" in $langName. ")
            if (previousSummary.isNotBlank()) {
                append("Build naturally after previous lesson: ${previousSummary.take(260)}. ")
            }
            append("Respond ONLY with valid JSON (no markdown fences) matching: ")
            append("""{"lessonNumber":$nextNumber,"title":"...","summary":"clear thorough teaching explanation with real examples","keyPoints":["point 1","point 2","point 3","point 4"],"miniExercise":"one short practical exercise","nextLessonTitle":"..."}""")
        }
        val rawChat = withTimeout(LEARN_TIMEOUT_MS) {
            backendClient.postJson(
                endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                payload = JSONObject().apply {
                    put("prompt", chatPrompt)
                    put(
                        "systemPrompt",
                        "You are a warm, expert private teacher who teaches anything clearly step-by-step in $langName. Never say you are an AI or bot."
                    )
                    put("language", langName)
                },
            )
        }
        val text = RenderBackendClient.extractTextFromResponse(rawChat).trim()
        val parsed = extractJsonObject(text)?.let { parseLessonObject(it, course.topic, nextNumber) }
        if (parsed != null && parsed.summary.isNotBlank()) {
            parsed
        } else {
            // Even if model replied in plain prose, save it cleanly as a readable lesson!
            val cleanProse = ChatIntentDetector.sanitizeHumanReply(text)
            if (cleanProse.isBlank()) {
                throw IllegalStateException("Ntivyakunze gutegura isomo. Subira ugerageze.")
            }
            LearningLesson(
                lessonNumber = nextNumber,
                title = "${course.topic} · Isomo $nextNumber",
                summary = cleanProse,
                keyPoints = emptyList(),
                miniExercise = "Gerageza gusubiramwo ivyo wize ukoresheje akarorero kawe.",
                nextLessonTitle = "${course.topic} · Isomo ${nextNumber + 1}",
            )
        }
    }

    private fun parseLessonObject(obj: JSONObject, topic: String, nextNumber: Int): LearningLesson {
        val keyPointsArr = obj.optJSONArray("keyPoints")
        val keyPoints = if (keyPointsArr != null) {
            (0 until keyPointsArr.length()).mapNotNull { idx ->
                keyPointsArr.optString(idx).trim().takeIf { it.isNotBlank() }
            }
        } else emptyList()
        return LearningLesson(
            lessonNumber = obj.optInt("lessonNumber", nextNumber),
            title = obj.optString("title").trim().ifBlank { "$topic · Isomo $nextNumber" },
            summary = ChatIntentDetector.sanitizeHumanReply(obj.optString("summary").trim()),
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
        val langName = languageLabel(course.language)
        val safeCount = count.coerceIn(3, 6)
        val payload = JSONObject().apply {
            put("topic", course.topic)
            put("level", course.level)
            put("language", langName)
            put("count", safeCount)
            if (latestLesson != null) {
                put("lessonTitle", latestLesson.title)
                put("lessonSummary", latestLesson.summary.take(500))
            }
        }

        // Primary: dedicated /api/learn/quiz endpoint
        val primary = runCatching {
            val raw = withTimeout(LEARN_TIMEOUT_MS) {
                backendClient.postJson(
                    endpointPath = RenderBackendClient.LEARN_QUIZ_ENDPOINT,
                    payload = payload,
                )
            }
            val obj = extractJsonObject(raw) ?: error("Invalid quiz JSON")
            parseQuizObject(obj, course)
        }.getOrNull()

        if (primary != null && primary.questions.isNotEmpty()) {
            return@runCatching primary
        }

        // Fallback: universal /api/chat quiz generator
        val chatPrompt = buildString {
            append("Create a $safeCount-question practice quiz in $langName about \"${course.topic}\" (level: ${course.level}). ")
            if (latestLesson != null) {
                append("Focus on lesson \"${latestLesson.title}\": ${latestLesson.summary.take(360)}. ")
            }
            append("Include 3 multiple-choice ('mcq') and 1 open-answer ('open') question. Respond ONLY with valid JSON: ")
            append("""{"sessionTitle":"Practice: ${course.topic}","questions":[{"id":"q_1","type":"mcq","prompt":"...","options":["A","B","C","D"],"correctIndex":0,"sampleAnswer":"...","explanation":"..."}]}""")
        }
        val rawChat = withTimeout(LEARN_TIMEOUT_MS) {
            backendClient.postJson(
                endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                payload = JSONObject().apply {
                    put("prompt", chatPrompt)
                    put(
                        "systemPrompt",
                        "You are an expert teacher writing a helpful practice quiz strictly as JSON in $langName."
                    )
                    put("language", langName)
                },
            )
        }
        val text = RenderBackendClient.extractTextFromResponse(rawChat).trim()
        val obj = extractJsonObject(text)
            ?: throw IllegalStateException("Server ntiyagarukanye ibibazo vya practice.")
        parseQuizObject(obj, course)
    }

    private fun parseQuizObject(obj: JSONObject, course: LearningCourse): PracticeSession {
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
        return PracticeSession(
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
        val langName = languageLabel(course.language)
        val payload = JSONObject().apply {
            put("topic", course.topic)
            put("language", langName)
            put("question", question.prompt)
            put("userAnswer", userAnswer.trim())
            put("sampleAnswer", question.sampleAnswer)
        }

        val primary = runCatching {
            val raw = withTimeout(LEARN_TIMEOUT_MS) {
                backendClient.postJson(
                    endpointPath = RenderBackendClient.LEARN_GRADE_ENDPOINT,
                    payload = payload,
                )
            }
            val obj = extractJsonObject(raw) ?: error("Invalid grade JSON")
            parseGradeObject(obj, question)
        }.getOrNull()

        if (primary != null) return@runCatching primary

        // Fallback via /api/chat
        val rawChat = withTimeout(LEARN_TIMEOUT_MS) {
            backendClient.postJson(
                endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                payload = JSONObject().apply {
                    put(
                        "prompt",
                        "Grade this student answer in $langName for topic \"${course.topic}\". Question: \"${question.prompt}\". Expected: \"${question.sampleAnswer}\". Student answer: \"${userAnswer.trim()}\". Reply ONLY with JSON: {\"score\":0-100,\"passed\":true/false,\"feedback\":\"encouraging feedback\",\"betterAnswer\":\"ideal short answer\"}"
                    )
                    put("systemPrompt", "You are a kind, accurate teacher grading in $langName.")
                    put("language", langName)
                },
            )
        }
        val text = RenderBackendClient.extractTextFromResponse(rawChat).trim()
        val obj = extractJsonObject(text)
        if (obj != null) {
            parseGradeObject(obj, question)
        } else {
            GradeResult(
                score = 75,
                passed = true,
                feedback = ChatIntentDetector.sanitizeHumanReply(text).ifBlank { "Vyiza cane! Komeza kwiga." },
                betterAnswer = question.sampleAnswer,
            )
        }
    }

    private fun parseGradeObject(obj: JSONObject, question: PracticeQuestion): GradeResult {
        val score = obj.optInt("score", 70).coerceIn(0, 100)
        return GradeResult(
            score = score,
            passed = obj.optBoolean("passed", score >= 60),
            feedback = ChatIntentDetector.sanitizeHumanReply(obj.optString("feedback").trim()),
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
            append("You are a patient, knowledgeable personal teacher for Delphine. NEVER say you are an AI, bot, or language model. ")
            append("She is studying \"${course.topic}\" (Level: ${course.level}). ")
            if (latest != null) {
                append("Current lesson: \"${latest.title}\". ")
            }
            append("Teach step-by-step with clear simple examples, practical tips, and encouragement strictly in $langName.")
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
        ChatIntentDetector.sanitizeHumanReply(
            RenderBackendClient.extractTextFromResponse(raw)
                .ifBlank { "Sinashoboye gusubiza ubu. Subira ugerageze." }
        )
    }

    suspend fun askAnything(
        question: String,
        languageCode: String,
    ): Result<String> = runCatching {
        val langName = languageLabel(languageCode)
        val raw = withTimeout(LEARN_TIMEOUT_MS) {
            backendClient.postJson(
                endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                payload = JSONObject().apply {
                    put("prompt", question.trim())
                    put(
                        "systemPrompt",
                        "You are an expert, warm personal teacher who can teach ANY subject clearly step-by-step with real examples and one quick practice question at the end. NEVER say you are an AI, bot, or language model. Answer clearly in $langName."
                    )
                    put("language", langName)
                },
            )
        }
        ChatIntentDetector.sanitizeHumanReply(
            RenderBackendClient.extractTextFromResponse(raw)
                .ifBlank { "Sinashoboye gusubiza ubu. Subira ugerageze." }
        )
    }
}
