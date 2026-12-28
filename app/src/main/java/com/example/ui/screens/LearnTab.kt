package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.speech.RecognizerIntent
import com.example.audio.DolphinVoiceEngine
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.learn.GradeResult
import com.example.learn.LearningCourse
import com.example.learn.LearningLevel
import com.example.learn.LearningReminderPrefs
import com.example.learn.LearningState
import com.example.learn.PracticeSession
import com.example.planner.DailyPlannerNotifications
import com.example.planner.DailyPlannerScheduler
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Emerald500
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire500
import com.example.ui.theme.Sapphire900
import java.util.Locale

private val SUGGESTED_TOPICS = listOf(
    "English Speaking",
    "Kiswahili",
    "Français",
    "Gukora Business",
    "Computer & Internet",
    "Mathematics",
    "Coding (Python)",
    "Health & First Aid",
    "History",
    "Cooking",
)

@Composable
fun LearnTab(
    learningState: LearningState,
    defaultLanguage: String,
    ttsSpeechRate: Float,
    ttsPitch: Float = 1.04f,
    voiceLanguageCode: String = "auto",
    voiceGenderPref: String = "female",
    voiceName: String = "",
    loadingLesson: Boolean,
    loadingQuiz: Boolean,
    gradingOpenAnswer: Boolean,
    askingTutor: Boolean,
    activePractice: PracticeSession?,
    lastOpenGrade: GradeResult?,
    lastAwardedXp: Int?,
    tutorReply: String?,
    onAddCourse: (topic: String, level: LearningLevel, language: String) -> Unit,
    onSelectCourse: (courseId: String) -> Unit,
    onDeleteCourse: (courseId: String) -> Unit,
    onGenerateNextLesson: (course: LearningCourse) -> Unit,
    onGenerateMultipleLessons: (course: LearningCourse) -> Unit = {},
    onGenerateSpellingWords: (course: LearningCourse) -> Unit = {},
    onRecordSpellingResult: (courseId: String, correct: Boolean) -> Unit = { _, _ -> },
    onStartTwoHourTimer: () -> Unit = {},
    onPauseTwoHourTimer: () -> Unit = {},
    onResetTwoHourTimer: () -> Unit = {},
    onStartPractice: (course: LearningCourse) -> Unit,
    onGradeOpenAnswer: (course: LearningCourse, questionIndex: Int, answerText: String) -> Unit,
    onClearOpenGrade: () -> Unit,
    onCompletePractice: (courseId: String, scorePercent: Int) -> Unit,
    onClosePractice: () -> Unit,
    onAskTutor: (course: LearningCourse, question: String) -> Unit,
    onAskAnything: (question: String, language: String) -> Unit = { _, _ -> },
    onUpdateReminder: (LearningReminderPrefs) -> Unit,
    onTestReminder: () -> Unit,
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var topicDraft by remember { mutableStateOf("") }
    var selectedLevel by remember { mutableStateOf(LearningLevel.BEGINNER) }
    var selectedLang by remember(defaultLanguage) { mutableStateOf(defaultLanguage) }
    var tutorQuestionDraft by remember { mutableStateOf("") }
    var quickAskDraft by remember { mutableStateOf("") }
    var voiceTarget by remember { mutableStateOf("topic") } // "topic" | "tutor" | "quick"
    var speakingLessonKey by remember { mutableStateOf<String?>(null) }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                when (voiceTarget) {
                    "tutor" -> tutorQuestionDraft = spoken
                    "quick" -> quickAskDraft = spoken
                    else -> topicDraft = spoken
                }
            }
        }
    }

    fun launchVoice(target: String) {
        voiceTarget = target
        val speechLang = when (selectedLang.lowercase(Locale.ROOT)) {
            "sw" -> "sw-KE"
            "fr" -> "fr-FR"
            "en" -> "en-US"
            else -> null
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
            if (speechLang != null) {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechLang)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, speechLang)
            }
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Vuga ico ushaka kwiga...")
        }
        runCatching { speechLauncher.launch(intent) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) onTestReminder()
    }

    val voiceEngine = remember(context) {
        DolphinVoiceEngine(context) { finishedKey ->
            if (speakingLessonKey == finishedKey) speakingLessonKey = null
        }
    }

    DisposableEffect(voiceEngine) {
        onDispose {
            voiceEngine.release()
        }
    }

    fun toggleSpeak(key: String, text: String, language: String = selectedLang) {
        if (speakingLessonKey == key) {
            voiceEngine.stop()
            speakingLessonKey = null
        } else {
            speakingLessonKey = key
            val started = voiceEngine.speak(
                rawText = text,
                utteranceId = key,
                preferredLanguage = language,
                speechRate = ttsSpeechRate,
                pitch = ttsPitch,
                voiceLanguageOverride = voiceLanguageCode,
                voiceGenderPref = voiceGenderPref,
                selectedVoiceName = voiceName,
            )
            if (!started) speakingLessonKey = null
        }
    }

    val activeCourse = learningState.courses.firstOrNull { it.id == learningState.activeCourseId }
        ?: learningState.courses.firstOrNull()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian950),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Hero Streak & Progress Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        brush = Brush.verticalGradient(listOf(Sapphire900, Obsidian850)),
                        shape = RoundedCornerShape(20.dp),
                    )
                    .border(1.dp, Cyan400.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                    .padding(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(Sapphire500.copy(alpha = 0.22f), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.School,
                                contentDescription = null,
                                tint = Cyan400,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "AI Y'Ivyigwa",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Andika canke uvuge ico ushaka kumenya cose — ndakwigisha intambwe ku yindi!",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LearnStatPill(
                            label = "Imisi",
                            value = "${learningState.streakDays}",
                            highlight = learningState.streakDays > 0,
                            modifier = Modifier.weight(1f),
                        )
                        LearnStatPill(
                            label = "Practice",
                            value = "${learningState.totalSessions}",
                            highlight = false,
                            modifier = Modifier.weight(1f),
                        )
                        LearnStatPill(
                            label = "XP",
                            value = "${learningState.totalXp}",
                            highlight = false,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // 2. Active Interactive Practice Session (if running!)
        if (activePractice != null && activeCourse != null) {
            item {
                LearnPracticeCard(
                    session = activePractice,
                    gradingOpenAnswer = gradingOpenAnswer,
                    lastOpenGrade = lastOpenGrade,
                    onGradeOpenAnswer = { idx, ans -> onGradeOpenAnswer(activeCourse, idx, ans) },
                    onClearOpenGrade = onClearOpenGrade,
                    onCompleteSession = { score -> onCompletePractice(activeCourse.id, score) },
                    onCloseSession = onClosePractice,
                    lastAwardedXp = lastAwardedXp,
                    speakingKey = speakingLessonKey,
                    onToggleSpeak = { key, text -> toggleSpeak(key, text, activeCourse.language) },
                )
            }
        }

        // 3. Add / Choose Any Subject in the World
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Ongeramwo Icirwa Gishasha",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    OutlinedTextField(
                        value = topicDraft,
                        onValueChange = { topicDraft = it },
                        label = { Text("Icirwa ushaka kwiga") },
                        placeholder = { Text("Urugero: English, Coding, Business, History...") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            val clean = topicDraft.trim()
                            if (clean.isNotBlank()) {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                onAddCourse(clean, selectedLevel, selectedLang)
                                topicDraft = ""
                            }
                        }),
                        trailingIcon = {
                            IconButton(
                                onClick = { launchVoice("topic") },
                                modifier = Modifier.testTag("learn_topic_voice_button"),
                            ) {
                                Icon(Icons.Rounded.Mic, contentDescription = "Vuga icirwa", tint = Sapphire400)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("learn_topic_input"),
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SUGGESTED_TOPICS.forEach { sample ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Obsidian800,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(999.dp))
                                    .clickable { topicDraft = sample },
                            ) {
                                Text(
                                    text = sample,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Cyan400,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LearningLevel.entries.forEach { level ->
                            val selected = selectedLevel == level
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) Sapphire900 else Obsidian800,
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .border(
                                        1.dp,
                                        if (selected) Cyan400 else MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable { selectedLevel = level },
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = level.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) Cyan400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("rn" to "RN", "en" to "EN", "fr" to "FR", "sw" to "SW").forEach { (code, label) ->
                            val selected = selectedLang == code
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) Sapphire900 else Obsidian800,
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .border(
                                        1.dp,
                                        if (selected) Sapphire400 else MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable { selectedLang = code },
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) Sapphire400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            val clean = topicDraft.trim()
                            if (clean.isNotBlank()) {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                onAddCourse(clean, selectedLevel, selectedLang)
                                topicDraft = ""
                            }
                        },
                        enabled = topicDraft.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Emerald500,
                            contentColor = Obsidian950,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("add_course_button"),
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Tangira Icirwa")
                    }
                }
            }
        }

        // 4. Saved Courses Switcher & Active Course Workspace
        if (learningState.courses.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    learningState.courses.forEach { course ->
                        val selected = course.id == activeCourse?.id
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) Sapphire900 else Obsidian850,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .border(
                                    1.dp,
                                    if (selected) Cyan400 else MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(12.dp),
                                )
                                .clickable { onSelectCourse(course.id) }
                                .testTag("course_chip_${course.id}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = course.topic,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) Cyan400 else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                                Text(
                                    text = "${course.lessons.size}L",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (activeCourse != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Obsidian850,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Sapphire400.copy(alpha = 0.45f), RoundedCornerShape(18.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeCourse.topic,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Cyan400,
                                )
                                val scoreTxt = if (activeCourse.lastScorePercent >= 0) {
                                    " · Amanota aheruka: ${activeCourse.lastScorePercent}%"
                                } else ""
                                Text(
                                    text = "${LearningLevel.fromWire(activeCourse.level).label} · ${activeCourse.lessons.size} amasomo$scoreTxt",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = { onDeleteCourse(activeCourse.id) },
                                modifier = Modifier.testTag("delete_course_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Siba icirwa",
                                    tint = Rose400,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { onGenerateNextLesson(activeCourse) },
                                enabled = !loadingLesson && !loadingQuiz,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Sapphire400,
                                    contentColor = Obsidian950,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("generate_lesson_button"),
                            ) {
                                if (loadingLesson) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = Obsidian950,
                                    )
                                } else {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Isomo Rishasha", maxLines = 1)
                                }
                            }
                            Button(
                                onClick = { onStartPractice(activeCourse) },
                                enabled = !loadingQuiz && !loadingLesson,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Emerald500,
                                    contentColor = Obsidian950,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("start_practice_button"),
                            ) {
                                if (loadingQuiz) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = Obsidian950,
                                    )
                                } else {
                                    Icon(Icons.Rounded.Quiz, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Practice Ubu", maxLines = 1)
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = { onGenerateMultipleLessons(activeCourse) },
                            enabled = !loadingLesson && !loadingQuiz,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("generate_5_lessons_button"),
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Cyan400, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Tegura Ivyigwa 5 icyarimwe", color = Cyan400)
                        }

                        // Ask Tutor Follow-up Box (with Voice + Auto-Hide Keyboard)
                        OutlinedTextField(
                            value = tutorQuestionDraft,
                            onValueChange = { tutorQuestionDraft = it },
                            label = { Text("Baza mwarimu ikibazo") },
                            placeholder = { Text("Sobanura kurushaho canke vuga...") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                val q = tutorQuestionDraft.trim()
                                if (q.isNotBlank() && !askingTutor) {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                    onAskTutor(activeCourse, q)
                                    tutorQuestionDraft = ""
                                }
                            }),
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { launchVoice("tutor") },
                                        modifier = Modifier.testTag("ask_tutor_voice_button"),
                                    ) {
                                        Icon(Icons.Rounded.Mic, contentDescription = "Vuga ikibazo", tint = Sapphire400)
                                    }
                                    IconButton(
                                        onClick = {
                                            val q = tutorQuestionDraft.trim()
                                            if (q.isNotBlank() && !askingTutor) {
                                                focusManager.clearFocus()
                                                keyboardController?.hide()
                                                onAskTutor(activeCourse, q)
                                                tutorQuestionDraft = ""
                                            }
                                        },
                                        enabled = tutorQuestionDraft.isNotBlank() && !askingTutor,
                                        modifier = Modifier.testTag("ask_tutor_button"),
                                    ) {
                                        if (askingTutor) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = Cyan400,
                                            )
                                        } else {
                                            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Ohereza", tint = Cyan400)
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ask_tutor_input"),
                        )

                        AnimatedVisibility(visible = !tutorReply.isNullOrBlank()) {
                            val replyText = tutorReply.orEmpty()
                            val isSpeakingReply = speakingLessonKey == "tutor_reply"
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Sapphire900,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Text(
                                        text = replyText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f).padding(vertical = 4.dp),
                                    )
                                    IconButton(
                                        onClick = { toggleSpeak("tutor_reply", replyText, activeCourse.language) },
                                        modifier = Modifier.testTag("speak_tutor_reply_button"),
                                    ) {
                                        Icon(
                                            imageVector = if (isSpeakingReply) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                                            contentDescription = if (isSpeakingReply) "Hagarika" else "Soma",
                                            tint = if (isSpeakingReply) Rose400 else Emerald400,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "two_hour_practice_timer") {
                TwoHourPracticeTimerCard(
                    learningState = learningState,
                    onStartOrResume = onStartTwoHourTimer,
                    onPause = onPauseTwoHourTimer,
                    onReset = onResetTwoHourTimer,
                )
            }

            item(key = "word_spelling_trainer_${activeCourse.id}") {
                WordSpellingTrainerCard(
                    course = activeCourse,
                    loadingWords = loadingQuiz,
                    onSpeakWord = { key, word, lang -> toggleSpeak(key, word, lang) },
                    onGenerateMoreWords = onGenerateSpellingWords,
                    onRecordSpellingResult = onRecordSpellingResult,
                )
            }

            // Saved Lessons (readable offline!) with guaranteed unique LazyColumn keys
            itemsIndexed(
                items = activeCourse.lessons.reversed(),
                key = { idx, lesson -> "${activeCourse.id}_idx${idx}_L${lesson.lessonNumber}" },
            ) { _, lesson ->
                val speakKey = "${activeCourse.id}_L${lesson.lessonNumber}"
                val isSpeaking = speakingLessonKey == speakKey
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Obsidian850,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Isomo ${lesson.lessonNumber}: ${lesson.title}",
                                style = MaterialTheme.typography.titleSmall,
                                color = Cyan400,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = {
                                    toggleSpeak(
                                        speakKey,
                                        "${lesson.title}. ${lesson.summary} ${lesson.miniExercise}",
                                    )
                                },
                                modifier = Modifier.testTag("speak_lesson_${lesson.lessonNumber}"),
                            ) {
                                Icon(
                                    imageVector = if (isSpeaking) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = if (isSpeaking) "Hagarika" else "Soma",
                                    tint = if (isSpeaking) Rose400 else Emerald400,
                                )
                            }
                        }
                        Text(
                            text = lesson.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (lesson.keyPoints.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Obsidian800,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = "Ingingo nyamukuru:",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Sapphire400,
                                    )
                                    lesson.keyPoints.forEach { pt ->
                                        Text(
                                            text = "• $pt",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                        if (lesson.miniExercise.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Emerald500.copy(alpha = 0.12f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Umwitozo muto: ${lesson.miniExercise}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Emerald400,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Instant Ask Anything card when no course has been created yet
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Obsidian850,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Sapphire400.copy(alpha = 0.45f), RoundedCornerShape(18.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Baza Mwarimu Ikintu Cose Ubu",
                            style = MaterialTheme.typography.titleSmall,
                            color = Cyan400,
                        )
                        OutlinedTextField(
                            value = quickAskDraft,
                            onValueChange = { quickAskDraft = it },
                            placeholder = { Text("Akarorero: Nsobanurira uko internet ikora...") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                val q = quickAskDraft.trim()
                                if (q.isNotBlank() && !askingTutor) {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                    onAskAnything(q, selectedLang)
                                    quickAskDraft = ""
                                }
                            }),
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { launchVoice("quick") }) {
                                        Icon(Icons.Rounded.Mic, contentDescription = "Vuga ikibazo", tint = Sapphire400)
                                    }
                                    IconButton(
                                        onClick = {
                                            val q = quickAskDraft.trim()
                                            if (q.isNotBlank() && !askingTutor) {
                                                focusManager.clearFocus()
                                                keyboardController?.hide()
                                                onAskAnything(q, selectedLang)
                                                quickAskDraft = ""
                                            }
                                        },
                                        enabled = quickAskDraft.isNotBlank() && !askingTutor,
                                    ) {
                                        if (askingTutor) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = Cyan400,
                                            )
                                        } else {
                                            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Baza", tint = Cyan400)
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("quick_ask_tutor_input"),
                        )
                        AnimatedVisibility(visible = !tutorReply.isNullOrBlank()) {
                            val replyText = tutorReply.orEmpty()
                            val isSpeakingReply = speakingLessonKey == "quick_tutor_reply"
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Sapphire900,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Text(
                                        text = replyText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f).padding(vertical = 4.dp),
                                    )
                                    IconButton(
                                        onClick = { toggleSpeak("quick_tutor_reply", replyText, selectedLang) },
                                    ) {
                                        Icon(
                                            imageVector = if (isSpeakingReply) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                                            contentDescription = if (isSpeakingReply) "Hagarika" else "Soma",
                                            tint = if (isSpeakingReply) Rose400 else Emerald400,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Daily Practice Reminder Setup Card
        item {
            val rem = learningState.reminder
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = Amber400)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Kwibutsa Practice Buri Musi",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Igihe: ${DailyPlannerScheduler.formatTime(rem.hour, rem.minute)}",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (rem.enabled) Emerald400 else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = rem.enabled,
                            onCheckedChange = { enabled -> onUpdateReminder(rem.copy(enabled = enabled)) },
                            modifier = Modifier.testTag("learn_reminder_switch"),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(7 to 0, 12 to 30, 18 to 0, 20 to 0).forEach { (h, m) ->
                            val selected = rem.hour == h && rem.minute == m
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) Sapphire900 else Obsidian800,
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .border(
                                        1.dp,
                                        if (selected) Cyan400 else MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable { onUpdateReminder(rem.copy(hour = h, minute = m, enabled = true)) },
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = DailyPlannerScheduler.formatTime(h, m),
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) Cyan400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !DailyPlannerNotifications.hasNotificationPermission(context)
                            ) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onTestReminder()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("test_learn_reminder_button"),
                    ) {
                        Text("Gerageza Ubutumwa (Test Reminder)")
                    }
                }
            }
        }

        // 6. Recent Practice History
        if (learningState.recentHistory.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Obsidian850,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Amateka ya Practice",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        learningState.recentHistory.take(6).forEach { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = entry.courseTitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${entry.scorePercent}% · +${entry.xpEarned} XP",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (entry.scorePercent >= 60) Emerald400 else Amber400,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LearnStatPill(
    label: String,
    value: String,
    highlight: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Obsidian800,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (highlight) {
                    Icon(
                        imageVector = Icons.Rounded.LocalFireDepartment,
                        contentDescription = null,
                        tint = Amber400,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = value,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (highlight) Amber400 else Cyan400,
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
