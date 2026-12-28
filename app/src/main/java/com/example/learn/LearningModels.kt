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

data class SpellingWord(
    val word: String,
    val meaningKirundi: String,
    val syllables: String,
    val exampleSentence: String = "",
    val language: String = "rn",
)

data class LearningCourse(
    val id: String,
    val topic: String,
    val level: String = LearningLevel.BEGINNER.wireValue,
    val language: String = "rn",
    val lessons: List<LearningLesson> = emptyList(),
    val spellingWords: List<SpellingWord> = emptyList(),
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
    // 2-hour (120 min) guided practice session state
    val practiceTimerEndMs: Long = 0L,
    val practicePausedRemainingMs: Long = TWO_HOURS_MS,
    val practiceTimerRunning: Boolean = false,
) {
    companion object {
        const val TWO_HOURS_MINUTES = 120
        const val TWO_HOURS_MS = 120L * 60L * 1000L
    }
}

object StarterCurriculumLibrary {

    fun buildDefaultLessons(topic: String, language: String = "rn"): List<LearningLesson> {
        val clean = topic.trim().ifBlank { "Ubumenyi" }
        return listOf(
            LearningLesson(
                lessonNumber = 1,
                title = "Intango kuri $clean",
                summary = "Iri somo rigusobanurira neza ico \"$clean\" arico, aho gikoreshwa mu buzima bwa misi yose, n'impamvu ari ngirakamaro kukimenya intambwe ku yindi.",
                keyPoints = listOf(
                    "Menya insiguro nyamukuru ya $clean.",
                    "Rondera uturorero 3 tw'aho gikoreshwa.",
                    "Tegura umwanya w'amasaha 2 yo kwimenyereza.",
                    "Andika amajambo mashasha wize mu gitabo cawe.",
                ),
                miniExercise = "Andika interuro 2 zisobanura ico ushaka kugeraho muri $clean.",
                nextLessonTitle = "Amajambo n'imvugo nyamukuru",
            ),
            LearningLesson(
                lessonNumber = 2,
                title = "Amajambo nyamukuru & kwandika",
                summary = "Iga amajambo y'ishingiro akoreshwa kenshi muri \"$clean\" hamwe n'uburyo bwo kuyandika neza utabesha inyuguti.",
                keyPoints = listOf(
                    "Soma ijambo buhoro buhoro ucagura imigabane (syllables).",
                    "Vuga ijambo mu jwi riranguruye uce urisubiramwo wandika.",
                    "Kosora inyuguti zikunda kwibeshwako (nk'l/r canke ingombajwi).",
                ),
                miniExercise = "Koresha igice ca 'Kwandika Amajambo' hepfo wandike amajambo 5 atagira ikosa.",
                nextLessonTitle = "Gushira mu ngiro (Practice)",
            ),
            LearningLesson(
                lessonNumber = 3,
                title = "Gushira mu ngiro intambwe ku yindi",
                summary = "Kugira umenye neza \"$clean\", bikenewe ko utaguma mu magambo gusa — kora imyitozo mito buri minota 20 muri practice y'amasaha 2.",
                keyPoints = listOf(
                    "Iminota 30 ya mbere: Soma ivyigwa vyose.",
                    "Iminota 30 ya kabiri: Imenyereze kwandika amajambo.",
                    "Iminota 30 ya gatatu: Kora Quiz wikosore.",
                    "Iminota 30 ya nyuma: Subiramwo ivyo wibeshemwo.",
                ),
                miniExercise = "Tangura timer y'amasaha 2 maze ukore icyiciro ca mbere utarinze guhagarika.",
                nextLessonTitle = "Amakosa akunda gukorwa & uko uyakosora",
            ),
            LearningLesson(
                lessonNumber = 4,
                title = "Amakosa akunda kubaho n'uburyo bwo kuyirinda",
                summary = "Mu gihe uriko uriga \"$clean\", amakosa ni inzira yo kumenya. Iri somo rigufasha kubona amakosa asanzwe n'uko uyakosora vuba.",
                keyPoints = listOf(
                    "Ntukirukanke wandika — itegerezwa gusuzuma buri nyuguti.",
                    "Subiramwo ibibazo watsinzwe inyuma y'iminota 10.",
                    "Baza mwarimu hano muri AI Ivyigwa igihe utatahuye.",
                ),
                miniExercise = "Fata ikibazo kimwe wakosheje muri Quiz uce wandika inyishu yuzuye.",
                nextLessonTitle = "Ikizamini gito & gutegura urwego rukurikira",
            ),
            LearningLesson(
                lessonNumber = 5,
                title = "Isesengura & Ikizamini c'isubiramwo",
                summary = "Raba ivyo umaze kumenya muri \"$clean\", gereranya n'intango, maze utegure ivyigwa bikurikira vya 6–10 kugira ukomere kurushaho.",
                keyPoints = listOf(
                    "Vuga mu Kirundi ibintu 3 bishasha wize.",
                    "Andika amajambo 5 wize utarabye.",
                    "Fyonda 'Ivyigwa 5 icyarimwe' kugira ubone urundi rwego.",
                ),
                miniExercise = "Kora Practice Ubu urondere amanota ari hejuru ya 80%!",
                nextLessonTitle = "Urwego rwo hagati: Gukora imishinga mito",
            ),
        )
    }

    fun buildDefaultSpellingWords(language: String = "rn"): List<SpellingWord> =
        when (language.lowercase()) {
            "en" -> listOf(
                SpellingWord("business", "ubudandaji / umushinga", "bu-si-ness", "I am growing my small business.", "en"),
                SpellingWord("knowledge", "ubumenyi", "know-ledge", "Knowledge brings great power.", "en"),
                SpellingWord("tomorrow", "ejo hazaza", "to-mor-row", "We will practice again tomorrow.", "en"),
                SpellingWord("language", "ururimi", "lan-guage", "Learning a new language takes practice.", "en"),
                SpellingWord("message", "ubutumwa", "mes-sage", "Please send me a clear message.", "en"),
                SpellingWord("customer", "umunywanyi / umukiriya", "cus-to-mer", "Every customer deserves respect.", "en"),
                SpellingWord("success", "intsinzi", "suc-cess", "Daily practice builds success.", "en"),
                SpellingWord("beautiful", "mwiza cane", "beau-ti-ful", "Burundi is a beautiful country.", "en"),
            )
            "fr" -> listOf(
                SpellingWord("bonjour", "mwaramutse / bwacyeye", "bon-jour", "Bonjour mon ami, comment vas-tu ?", "fr"),
                SpellingWord("entreprise", "ishirahamwe / business", "en-tre-prise", "Je développe mon entreprise.", "fr"),
                SpellingWord("apprentissage", "kwiga / kwimenyereza", "ap-pren-tis-sage", "L'apprentissage demande de la patience.", "fr"),
                SpellingWord("message", "ubutumwa", "mes-sage", "J'ai bien reçu ton message.", "fr"),
                SpellingWord("client", "umunywanyi / umukiriya", "cli-ent", "Chaque client est important.", "fr"),
                SpellingWord("réussite", "intsinzi", "ré-us-site", "La pratique mène à la réussite.", "fr"),
                SpellingWord("mercredi", "ku wa gatatu", "mer-cre-di", "Nous étudions mercredi matin.", "fr"),
                SpellingWord("bibliothèque", "isomero", "bi-bli-o-thè-que", "Je vais lire à la bibliothèque.", "fr"),
            )
            "sw" -> listOf(
                SpellingWord("biashara", "ubudandaji / business", "bi-a-sha-ra", "Biashara yangu inakua kila siku.", "sw"),
                SpellingWord("mafanikio", "intsinzi", "ma-fa-ni-ki-o", "Kujifunza kunaleta mafanikio.", "sw"),
                SpellingWord("mteja", "umunywanyi / umukiriya", "m-te-ja", "Mteja ni mfalme.", "sw"),
                SpellingWord("ujumbe", "ubutumwa", "u-jum-be", "Nimepata ujumbe wako.", "sw"),
                SpellingWord("maarifa", "ubumenyi", "ma-a-ri-fa", "Maarifa ni hazina kubwa.", "sw"),
                SpellingWord("asante", "murakoze", "a-san-te", "Asante sana kwa msaada wako.", "sw"),
            )
            else -> listOf(
                SpellingWord("mwaramutse", "indamutso yo mu gitondo", "mwa-ra-mu-tse", "Mwaramutse neza banywanyi banje.", "rn"),
                SpellingWord("umunywanyi", "umukiriya / umukunzi", "u-mu-nywa-nyi", "Buri munywanyi wese ni uw'agaciro.", "rn"),
                SpellingWord("ubutumwa", "message / amakuru wandika", "u-bu-tu-mwa", "Nabonye ubutumwa bwawe vuba.", "rn"),
                SpellingWord("ubumenyi", "ivyigwa n'ubwenge", "u-bu-me-nyi", "Ubumenyi buragukingurira imiryango.", "rn"),
                SpellingWord("iterambere", "gutera imbere", "i-te-ra-mbe-re", "Kwiga buri musi kuzana iterambere.", "rn"),
                SpellingWord("umwete", "gukora udacika intege", "u-mwe-te", "Umwete mu kwiga uzana intsinzi.", "rn"),
                SpellingWord("indamutso", "gushikana amahoro / greetings", "i-nda-mu-tso", "Ndakwohereje indamutso nyinshi.", "rn"),
                SpellingWord("gukorana", "kugira ubufatanye", "gu-ko-ra-na", "Gukorana neza bitanga umusaruro.", "rn"),
            )
        }
}
