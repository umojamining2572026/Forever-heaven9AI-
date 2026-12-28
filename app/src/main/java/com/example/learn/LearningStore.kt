package com.example.learn

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class LearningStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<LearningState> = _state.asStateFlow()

    fun current(): LearningState = _state.value

    fun addCourse(topic: String, level: LearningLevel, language: String): LearningCourse {
        val cleaned = topic.trim()
        val existing = _state.value.courses.firstOrNull {
            it.topic.equals(cleaned, ignoreCase = true)
        }
        if (existing != null) {
            val updatedCourse = existing.copy(
                level = level.wireValue,
                language = language,
                lessons = if (existing.lessons.size <= 1) {
                    val starter = StarterCurriculumLibrary.buildDefaultLessons(cleaned, language)
                    if (existing.lessons.isEmpty()) starter else (existing.lessons + starter.drop(1)).mapIndexed { idx, l ->
                        l.copy(lessonNumber = idx + 1)
                    }
                } else existing.lessons,
                spellingWords = existing.spellingWords.ifEmpty {
                    StarterCurriculumLibrary.buildDefaultSpellingWords(language)
                },
                updatedAtMs = System.currentTimeMillis(),
            )
            val updatedList = listOf(updatedCourse) + _state.value.courses.filterNot { it.id == existing.id }
            updateState(_state.value.copy(courses = updatedList, activeCourseId = updatedCourse.id))
            return updatedCourse
        }

        // Start every new course with a FULL 5-lesson starter pack + spelling words so the user never sees only 1 lesson!
        val course = LearningCourse(
            id = "crs_${UUID.randomUUID().toString().take(10)}",
            topic = cleaned,
            level = level.wireValue,
            language = language,
            lessons = StarterCurriculumLibrary.buildDefaultLessons(cleaned, language),
            spellingWords = StarterCurriculumLibrary.buildDefaultSpellingWords(language),
        )
        val updated = _state.value.copy(
            courses = listOf(course) + _state.value.courses,
            activeCourseId = course.id,
        )
        updateState(updated)
        return course
    }

    fun selectCourse(courseId: String) {
        if (_state.value.courses.any { it.id == courseId }) {
            updateState(_state.value.copy(activeCourseId = courseId))
        }
    }

    fun deleteCourse(courseId: String) {
        val remaining = _state.value.courses.filterNot { it.id == courseId }
        val nextActive = if (_state.value.activeCourseId == courseId) {
            remaining.firstOrNull()?.id
        } else {
            _state.value.activeCourseId
        }
        updateState(_state.value.copy(courses = remaining, activeCourseId = nextActive))
    }

    fun appendLesson(courseId: String, lesson: LearningLesson) {
        appendLessons(courseId, listOf(lesson))
    }

    /**
     * Appends one or more lessons while guaranteeing strictly unique sequential lessonNumber values.
     */
    fun appendLessons(courseId: String, newLessons: List<LearningLesson>) {
        if (newLessons.isEmpty()) return
        val now = System.currentTimeMillis()
        val updatedCourses = _state.value.courses.map { course ->
            if (course.id == courseId) {
                var nextNum = (course.lessons.maxOfOrNull { it.lessonNumber } ?: 0) + 1
                val normalized = newLessons.map { lesson ->
                    val assigned = lesson.copy(lessonNumber = nextNum)
                    nextNum += 1
                    assigned
                }
                val nextLessons = (course.lessons + normalized).takeLast(60)
                course.copy(lessons = nextLessons, updatedAtMs = now)
            } else {
                course
            }
        }
        updateState(_state.value.copy(courses = updatedCourses))
    }

    fun addSpellingWords(courseId: String, words: List<SpellingWord>) {
        if (words.isEmpty()) return
        val updatedCourses = _state.value.courses.map { course ->
            if (course.id == courseId) {
                val merged = (words + course.spellingWords)
                    .distinctBy { it.word.trim().lowercase(Locale.ROOT) }
                    .take(40)
                course.copy(spellingWords = merged, updatedAtMs = System.currentTimeMillis())
            } else course
        }
        updateState(_state.value.copy(courses = updatedCourses))
    }

    fun startOrResumeTwoHourTimer() {
        val current = _state.value
        val remaining = current.practicePausedRemainingMs
            .takeIf { it > 1_000L }
            ?: LearningState.TWO_HOURS_MS
        updateState(
            current.copy(
                practiceTimerRunning = true,
                practiceTimerEndMs = System.currentTimeMillis() + remaining,
                practicePausedRemainingMs = remaining,
            )
        )
    }

    fun pauseTwoHourTimer() {
        val current = _state.value
        if (!current.practiceTimerRunning) return
        val remaining = (current.practiceTimerEndMs - System.currentTimeMillis()).coerceAtLeast(0L)
        updateState(
            current.copy(
                practiceTimerRunning = false,
                practiceTimerEndMs = 0L,
                practicePausedRemainingMs = remaining,
            )
        )
    }

    fun resetTwoHourTimer() {
        val current = _state.value
        updateState(
            current.copy(
                practiceTimerRunning = false,
                practiceTimerEndMs = 0L,
                practicePausedRemainingMs = LearningState.TWO_HOURS_MS,
            )
        )
    }

    fun recordSpellingCompletion(courseId: String, correct: Boolean): Int {
        val xp = if (correct) 10 else 2
        val current = _state.value
        val today = todayKey()
        val yesterday = yesterdayKey()
        val newStreak = when (current.lastPracticeDayKey) {
            today -> current.streakDays.coerceAtLeast(1)
            yesterday -> current.streakDays + 1
            else -> 1
        }
        updateState(
            current.copy(
                totalXp = current.totalXp + xp,
                streakDays = newStreak,
                lastPracticeDayKey = today,
            )
        )
        return xp
    }

    fun recordPracticeCompletion(courseId: String, scorePercent: Int): Int {
        val clamped = scorePercent.coerceIn(0, 100)
        val xpEarned = 20 + (clamped / 5)
        val today = todayKey()
        val yesterday = yesterdayKey()
        val current = _state.value

        val newStreak = when (current.lastPracticeDayKey) {
            today -> current.streakDays.coerceAtLeast(1)
            yesterday -> current.streakDays + 1
            else -> 1
        }

        val now = System.currentTimeMillis()
        var courseTitle = ""
        val updatedCourses = current.courses.map { course ->
            if (course.id == courseId) {
                courseTitle = course.topic
                course.copy(
                    practiceCount = course.practiceCount + 1,
                    lastScorePercent = clamped,
                    updatedAtMs = now,
                )
            } else {
                course
            }
        }

        val entry = PracticeLogEntry(
            id = "prc_${UUID.randomUUID().toString().take(8)}",
            courseTitle = courseTitle.ifBlank { "Practice" },
            scorePercent = clamped,
            xpEarned = xpEarned,
            timestampMs = now,
        )

        updateState(
            current.copy(
                courses = updatedCourses,
                streakDays = newStreak,
                lastPracticeDayKey = today,
                totalXp = current.totalXp + xpEarned,
                totalSessions = current.totalSessions + 1,
                recentHistory = (listOf(entry) + current.recentHistory).take(25),
            )
        )
        return xpEarned
    }

    fun updateReminder(reminder: LearningReminderPrefs) {
        val normalized = reminder.copy(
            hour = reminder.hour.coerceIn(0, 23),
            minute = reminder.minute.coerceIn(0, 59),
        )
        updateState(_state.value.copy(reminder = normalized))
    }

    private fun updateState(next: LearningState) {
        _state.value = next
        save(next)
    }

    private fun load(): LearningState {
        val raw = prefs.getString(KEY_STATE, null) ?: return LearningState()
        return runCatching {
            val obj = JSONObject(raw)
            val coursesArr = obj.optJSONArray("courses") ?: JSONArray()
            val courses = (0 until coursesArr.length()).mapNotNull { i ->
                val c = coursesArr.optJSONObject(i) ?: return@mapNotNull null
                val lang = c.optString("language", "rn")
                val lessonsArr = c.optJSONArray("lessons") ?: JSONArray()
                val lessons = (0 until lessonsArr.length()).mapNotNull { j ->
                    val l = lessonsArr.optJSONObject(j) ?: return@mapNotNull null
                    val ptsArr = l.optJSONArray("keyPoints") ?: JSONArray()
                    val pts = (0 until ptsArr.length()).mapNotNull { k ->
                        ptsArr.optString(k).takeIf { it.isNotBlank() }
                    }
                    LearningLesson(
                        lessonNumber = j + 1,
                        title = l.optString("title"),
                        summary = l.optString("summary"),
                        keyPoints = pts,
                        miniExercise = l.optString("miniExercise"),
                        nextLessonTitle = l.optString("nextLessonTitle"),
                        createdAtMs = l.optLong("createdAtMs"),
                    )
                }
                val spellArr = c.optJSONArray("spellingWords") ?: JSONArray()
                val spellingWords = (0 until spellArr.length()).mapNotNull { j ->
                    val s = spellArr.optJSONObject(j) ?: return@mapNotNull null
                    val w = s.optString("word").trim()
                    if (w.isBlank()) null else SpellingWord(
                        word = w,
                        meaningKirundi = s.optString("meaningKirundi"),
                        syllables = s.optString("syllables").ifBlank { w },
                        exampleSentence = s.optString("exampleSentence"),
                        language = s.optString("language", lang),
                    )
                }.ifEmpty { StarterCurriculumLibrary.buildDefaultSpellingWords(lang) }
                LearningCourse(
                    id = c.optString("id"),
                    topic = c.optString("topic"),
                    level = c.optString("level", LearningLevel.BEGINNER.wireValue),
                    language = lang,
                    lessons = lessons,
                    spellingWords = spellingWords,
                    practiceCount = c.optInt("practiceCount", 0),
                    lastScorePercent = c.optInt("lastScorePercent", -1),
                    createdAtMs = c.optLong("createdAtMs"),
                    updatedAtMs = c.optLong("updatedAtMs"),
                )
            }
            val histArr = obj.optJSONArray("recentHistory") ?: JSONArray()
            val history = (0 until histArr.length()).mapNotNull { i ->
                val h = histArr.optJSONObject(i) ?: return@mapNotNull null
                PracticeLogEntry(
                    id = h.optString("id"),
                    courseTitle = h.optString("courseTitle"),
                    scorePercent = h.optInt("scorePercent"),
                    xpEarned = h.optInt("xpEarned"),
                    timestampMs = h.optLong("timestampMs"),
                )
            }
            val remObj = obj.optJSONObject("reminder")
            val reminder = LearningReminderPrefs(
                enabled = remObj?.optBoolean("enabled", true) ?: true,
                hour = (remObj?.optInt("hour", 18) ?: 18).coerceIn(0, 23),
                minute = (remObj?.optInt("minute", 0) ?: 0).coerceIn(0, 59),
            )
            val savedRunning = obj.optBoolean("practiceTimerRunning", false)
            val savedEndMs = obj.optLong("practiceTimerEndMs", 0L)
            val savedRemaining = obj.optLong("practicePausedRemainingMs", LearningState.TWO_HOURS_MS)
                .coerceIn(0L, LearningState.TWO_HOURS_MS)
            val stillRunning = savedRunning && savedEndMs > System.currentTimeMillis()
            LearningState(
                courses = courses,
                activeCourseId = obj.optString("activeCourseId").takeIf { it.isNotBlank() }
                    ?: courses.firstOrNull()?.id,
                streakDays = obj.optInt("streakDays", 0),
                lastPracticeDayKey = obj.optString("lastPracticeDayKey"),
                totalXp = obj.optInt("totalXp", 0),
                totalSessions = obj.optInt("totalSessions", 0),
                reminder = reminder,
                recentHistory = history,
                practiceTimerEndMs = if (stillRunning) savedEndMs else 0L,
                practicePausedRemainingMs = if (savedRunning && !stillRunning) 0L else savedRemaining,
                practiceTimerRunning = stillRunning,
            )
        }.getOrElse { LearningState() }
    }

    private fun save(state: LearningState) {
        val coursesArr = JSONArray()
        state.courses.forEach { c ->
            val lessonsArr = JSONArray()
            c.lessons.forEach { l ->
                lessonsArr.put(
                    JSONObject()
                        .put("lessonNumber", l.lessonNumber)
                        .put("title", l.title)
                        .put("summary", l.summary)
                        .put("keyPoints", JSONArray(l.keyPoints))
                        .put("miniExercise", l.miniExercise)
                        .put("nextLessonTitle", l.nextLessonTitle)
                        .put("createdAtMs", l.createdAtMs)
                )
            }
            val spellArr = JSONArray()
            c.spellingWords.forEach { s ->
                spellArr.put(
                    JSONObject()
                        .put("word", s.word)
                        .put("meaningKirundi", s.meaningKirundi)
                        .put("syllables", s.syllables)
                        .put("exampleSentence", s.exampleSentence)
                        .put("language", s.language)
                )
            }
            coursesArr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("topic", c.topic)
                    .put("level", c.level)
                    .put("language", c.language)
                    .put("lessons", lessonsArr)
                    .put("spellingWords", spellArr)
                    .put("practiceCount", c.practiceCount)
                    .put("lastScorePercent", c.lastScorePercent)
                    .put("createdAtMs", c.createdAtMs)
                    .put("updatedAtMs", c.updatedAtMs)
            )
        }
        val histArr = JSONArray()
        state.recentHistory.forEach { h ->
            histArr.put(
                JSONObject()
                    .put("id", h.id)
                    .put("courseTitle", h.courseTitle)
                    .put("scorePercent", h.scorePercent)
                    .put("xpEarned", h.xpEarned)
                    .put("timestampMs", h.timestampMs)
            )
        }
        val root = JSONObject()
            .put("courses", coursesArr)
            .put("activeCourseId", state.activeCourseId.orEmpty())
            .put("streakDays", state.streakDays)
            .put("lastPracticeDayKey", state.lastPracticeDayKey)
            .put("totalXp", state.totalXp)
            .put("totalSessions", state.totalSessions)
            .put(
                "reminder",
                JSONObject()
                    .put("enabled", state.reminder.enabled)
                    .put("hour", state.reminder.hour)
                    .put("minute", state.reminder.minute)
            )
            .put("recentHistory", histArr)
            .put("practiceTimerEndMs", state.practiceTimerEndMs)
            .put("practicePausedRemainingMs", state.practicePausedRemainingMs)
            .put("practiceTimerRunning", state.practiceTimerRunning)
        prefs.edit().putString(KEY_STATE, root.toString()).apply()
    }

    private fun todayKey(): String = dayFormat().format(Date())

    private fun yesterdayKey(): String {
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        return dayFormat().format(cal.time)
    }

    private fun dayFormat() = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    companion object {
        private const val PREFS_NAME = "dolphin_learning_store"
        private const val KEY_STATE = "learning_state_json"
    }
}
