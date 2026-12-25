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
                updatedAtMs = System.currentTimeMillis(),
            )
            val updatedList = listOf(updatedCourse) + _state.value.courses.filterNot { it.id == existing.id }
            updateState(_state.value.copy(courses = updatedList, activeCourseId = updatedCourse.id))
            return updatedCourse
        }

        val course = LearningCourse(
            id = "crs_${UUID.randomUUID().toString().take(10)}",
            topic = cleaned,
            level = level.wireValue,
            language = language,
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
        val now = System.currentTimeMillis()
        val updatedCourses = _state.value.courses.map { course ->
            if (course.id == courseId) {
                val nextLessons = (course.lessons + lesson).takeLast(30)
                course.copy(lessons = nextLessons, updatedAtMs = now)
            } else {
                course
            }
        }
        updateState(_state.value.copy(courses = updatedCourses))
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
                val lessonsArr = c.optJSONArray("lessons") ?: JSONArray()
                val lessons = (0 until lessonsArr.length()).mapNotNull { j ->
                    val l = lessonsArr.optJSONObject(j) ?: return@mapNotNull null
                    val ptsArr = l.optJSONArray("keyPoints") ?: JSONArray()
                    val pts = (0 until ptsArr.length()).mapNotNull { k ->
                        ptsArr.optString(k).takeIf { it.isNotBlank() }
                    }
                    LearningLesson(
                        lessonNumber = l.optInt("lessonNumber", j + 1),
                        title = l.optString("title"),
                        summary = l.optString("summary"),
                        keyPoints = pts,
                        miniExercise = l.optString("miniExercise"),
                        nextLessonTitle = l.optString("nextLessonTitle"),
                        createdAtMs = l.optLong("createdAtMs"),
                    )
                }
                LearningCourse(
                    id = c.optString("id"),
                    topic = c.optString("topic"),
                    level = c.optString("level", LearningLevel.BEGINNER.wireValue),
                    language = c.optString("language", "rn"),
                    lessons = lessons,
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
            coursesArr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("topic", c.topic)
                    .put("level", c.level)
                    .put("language", c.language)
                    .put("lessons", lessonsArr)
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
