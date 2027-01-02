package com.example.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import com.example.MainActivity
import com.example.agent.DolphinAccessibilityService
import com.example.auth.IntruderGuardStore
import com.example.data.AppSettingsStore
import com.example.data.PhoneFavoritesStore
import com.example.diagnostics.OwnerDiagnosticsHelper
import com.example.location.LocationTrailStore
import com.example.overlay.DolphinNotificationStore
import com.example.overlay.DolphinOverlayService
import com.example.planner.AppCommandLauncher
import com.example.planner.ParsedContactAction
import com.example.planner.PhoneSettingsController
import com.example.planner.SocialAppActionHelper
import com.example.social.SocialBackendClient
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

data class PhoneAgentExecutionResult(
    val plan: AgentTaskPlan,
    val report: AgentVerificationReport,
    val replyText: String,
    val actionUrl: String = "",
    val returnedPhotos: List<WebPhotoItem> = emptyList(),
    val needsContactsPermission: Boolean = false,
    val pendingContactAction: ParsedContactAction? = null,
    val didSendDirect: Boolean = false,
    val shouldNotifyConfirmation: Boolean = false,
    val toolCalls: List<String> = emptyList(),
)

/**
 * Unified autonomous phone AI agent dispatcher shared by both Main Chat and Floating Overlay/Voice.
 *
 * Rule: Whenever the user asks anything related to their phone, Dolphin automatically builds an
 * ordered [AgentTaskPlan], executes every genuinely supported Android/backend action, gates
 * sensitive actions as REQUIRES_AUTHORIZATION, persists the plan, and returns a truthful report.
 */
object PhoneAiAgentExecutor {

    private val CHAIN_SPLIT_REGEX = Regex(
        """\s+(?:hama|hanyuma|then|alafu|and\s+then|puis|ensuite|kisha)\s+|;\s*|\n+""",
        RegexOption.IGNORE_CASE,
    )

    private val FACEBOOK_MENTION_REGEX = Regex("""\b(?:facebook|face\s*book|fb)\b""", RegexOption.IGNORE_CASE)

    private val PHOTO_WORD_REGEX = Regex(
        """\b(?:amafoto|ifoto|ifoto|amafo|photo|photos|picture|pictures|pic|pics|image|images|picha|mapicha)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val FETCH_PHOTO_VERBS = listOf(
        "zanir", "unzanir", "nzanir", "ndongor", "nyerek", "ndek", "kur", "voma", "zana",
        "bring", "fetch", "get", "show", "give me", "grab", "download", "retrieve", "pull", "find",
        "apporte", "ramène", "ramene", "montre", "récupère", "recupere", "cherche", "telecharge",
        "lete", "niletee", "nionyeshe", "chota", "pakua",
    )

    private val WORD_NUMBER_MAP = listOf(
        Regex("""\b(?:rimwe|imwe|kamwe|umwe|one|un|une|moja|single)\b""", RegexOption.IGNORE_CASE) to 1,
        Regex("""\b(?:abiri|kabiri|ebiri|bibiri|two|deux|mbili|couple)\b""", RegexOption.IGNORE_CASE) to 2,
        Regex("""\b(?:atatu|gatatu|bitatu|three|trois|tatu)\b""", RegexOption.IGNORE_CASE) to 3,
        Regex("""\b(?:ane|kane|bine|four|quatre|nne)\b""", RegexOption.IGNORE_CASE) to 4,
        Regex("""\b(?:atanu|gatanu|bitanu|five|cinq|tano)\b""", RegexOption.IGNORE_CASE) to 5,
        Regex("""\b(?:atandatu|gatandatu|six|sita)\b""", RegexOption.IGNORE_CASE) to 6,
        Regex("""\b(?:indwi|seven|sept|saba)\b""", RegexOption.IGNORE_CASE) to 7,
        Regex("""\b(?:umunani|eight|huit|nane)\b""", RegexOption.IGNORE_CASE) to 8,
        Regex("""\b(?:icenda|nine|neuf|tisa)\b""", RegexOption.IGNORE_CASE) to 9,
        Regex("""\b(?:icumi|ten|dix|kumi)\b""", RegexOption.IGNORE_CASE) to 10,
    )

    private val DEVICE_STATUS_CUES = listOf(
        "battery", "batiri", "batterie", "betri", "charge", "umuriro",
        "storage", "ububiko", "stockage", "espace", "space", "memory", "ram",
        "device health", "phone status", "status ya phone", "amagara ya telefone", "phone info",
        "suzuma telefone", "check my phone", "check phone",
    )

    private val LOCATION_CUES = listOf(
        "gps", "aho ndi", "aho mperereye", "where am i", "my location", "ma position",
        "mahali nilipo", "location tracker", "akadirisha ka maps", "mini map", "minimap",
        "ikarita ya gps", "trail map", "offline map", "maps offline",
    )

    private val GALLERY_CUES = listOf(
        "gallery", "galerie", "google photos", "amafoto yanje muri phone",
        "amafoto yo muri phone", "amafoto kuri phone", "open photos", "fungura gallery",
        "fungura amafoto", "nyereka gallery",
    )

    /**
     * Detects whether the user wants Dolphin to fetch/bring photos FROM Facebook
     * (distinct from uploading/sharing a picked photo TO Facebook).
     */
    fun isFacebookPhotosFetchCommand(rawPrompt: String): Boolean {
        val low = rawPrompt.trim().lowercase(Locale.ROOT)
        if (!FACEBOOK_MENTION_REGEX.containsMatchIn(low)) return false
        if (!PHOTO_WORD_REGEX.containsMatchIn(low)) return false
        // Exclude pure upload/share-to-Facebook intents
        val isUploadToFb = listOf(
            "shira kuri", "uyishire", "post this", "upload to", "share to facebook",
            "weka kwenye", "iyi foto uyishire", "profile picture", "use as profile",
        ).any { low.contains(it) }
        if (isUploadToFb && FETCH_PHOTO_VERBS.none { low.contains(it) }) return false
        return FETCH_PHOTO_VERBS.any { low.contains(it) } ||
            low.contains("facebook yanje") ||
            low.contains("fb yanje") ||
            low.contains("my facebook") ||
            low.contains("mon facebook")
    }

    fun extractRequestedPhotoCount(rawPrompt: String, defaultCount: Int = 2): Int {
        val text = rawPrompt.trim()
        val digitMatch = Regex("""\b(\d{1,2})\b""").find(text)
        if (digitMatch != null) {
            val n = digitMatch.groupValues[1].toIntOrNull()
            if (n != null && n in 1..10) return n
        }
        for ((regex, value) in WORD_NUMBER_MAP) {
            if (regex.containsMatchIn(text)) return value
        }
        return defaultCount.coerceIn(1, 10)
    }

    fun isWebPhotoFetchCommand(rawPrompt: String): Boolean {
        val low = rawPrompt.trim().lowercase(Locale.ROOT)
        if (low.isBlank()) return false
        val hasUrl = low.contains("http://") || low.contains("https://")
        val hasSearchCue = listOf(
            "search the internet", "search internet", "search web", "search google",
            "search and bring", "bring me photos", "get photos of", "download photos of",
            "find photos", "show photos", "show me photos", "bring photos", "get photos", "fetch photos",
            "find or show my photos", "show my photos", "find my photos", "search the web for images",
            "search for images", "search images", "find images", "show images", "bring images",
            "rondera kuri internet", "shaka kuri internet", "zanira amafoto", "zana amafoto",
            "kura kuri internet amafoto", "nyereka amafoto ya", "amafoto yo kuri internet",
            "rondera amafoto", "shaka amafoto", "nyereka amafoto", "nzanira amafoto",
            "cherche sur internet", "trouve des photos", "ramène des photos", "ramene des photos", "telecharge des photos",
            "cherche des photos", "montre des photos", "montre-moi des photos",
            "tafuta picha", "niletee picha", "nionyeshe picha",
        ).any { low.contains(it) }
        val hasPhotoWord = PHOTO_WORD_REGEX.containsMatchIn(low) || hasUrl
        if (isFacebookPhotosFetchCommand(rawPrompt)) return false
        return (hasSearchCue && hasPhotoWord) || (hasUrl && (hasPhotoWord || low.contains("download") || low.contains("fetch") || low.contains("gallery")))
    }

    fun isMyPhotosRequest(rawPrompt: String): Boolean {
        val low = rawPrompt.lowercase(Locale.ROOT)
        return low.contains("my photo") || low.contains("my image") || low.contains("my pictures") ||
            low.contains("mes photos") || low.contains("amafoto yanje") || low.contains("picha zangu")
    }

    fun extractWebPhotoSearchTopic(rawPrompt: String): String {
        val text = rawPrompt.trim()
        val urlRegex = Regex("""https?://[^\s]+""")
        val urlMatch = urlRegex.find(text)
        if (urlMatch != null) return urlMatch.value.trim()

        val clean = text
            .replace(Regex("""(?i)^(?:please\s+)?(?:search\s+(?:the\s+)?internet\s+(?:and\s+)?(?:bring\s+me|get\s+me|find|show\s+me)?|find\s+or\s+show\s+my\s+photos|find\s+(?:me\s+)?photos\s+of|show\s+(?:me\s+)?photos\s+of|bring\s+me\s+photos\s+of|get\s+photos\s+of|download\s+photos\s+of|search\s+(?:the\s+web\s+for\s+)?images\s+of)\s*"""), "")
            .replace(Regex("""(?i)^(?:ndagusaba\s+)?(?:rondera\s+kuri\s+internet\s+(?:hama\s+unzanire|unzanire|unyereke)?|zanira\s+amafoto\s+ya|zana\s+amafoto\s+ya|nyereka\s+amafoto\s+ya|rondera\s+amafoto\s+ya|shaka\s+amafoto\s+ya)\s*"""), "")
            .replace(Regex("""(?i)^(?:s'il\s+te\s+pla[iî]t\s+)?(?:cherche\s+sur\s+internet\s+(?:des\s+photos\s+de)?|ram[èe]ne-moi\s+des\s+photos\s+de|t[ée]l[ée]charge\s+des\s+photos\s+de|trouve\s+des\s+photos\s+de|montre-moi\s+des\s+photos\s+de)\s*"""), "")
            .replace(Regex("""(?i)\b(?:photos?\s+of|images?\s+of|pictures?\s+of|amafoto\s+ya|ifoto\s+ya|des\s+photos\s+de|picha\s+za)\b"""), "")
            .replace(Regex("""(?i)\b(?:kuri\s+internet|on\s+the\s+internet|sur\s+internet|kwenye\s+mtandao)\b"""), "")
            .trim().trim('"', '\'', ':', '-')
        return clean.ifBlank { text }
    }

    fun isDeviceStatusCommand(rawPrompt: String): Boolean {
        val low = rawPrompt.trim().lowercase(Locale.ROOT)
        if (low.isBlank()) return false
        return DEVICE_STATUS_CUES.any { low.contains(it) } &&
            (low.contains("reba") || low.contains("check") || low.contains("nyerek") ||
                low.contains("show") || low.contains("how much") || low.contains("kangahe") ||
                low.contains("isigaye") || low.contains("status") || low.contains("health") ||
                low.contains("mbwir") || low.contains("tell me") || low.contains("suzuma") ||
                low.contains("combien") || low.contains("n'a") || low.contains("battery") ||
                low.contains("batiri") || low.contains("ububiko") || low.contains("storage") ||
                low.contains("ram"))
    }

    fun isLocationCommand(rawPrompt: String): Boolean {
        val low = rawPrompt.trim().lowercase(Locale.ROOT)
        if (low.isBlank()) return false
        return LOCATION_CUES.any { low.contains(it) }
    }

    fun isGalleryOpenCommand(rawPrompt: String): Boolean {
        val low = rawPrompt.trim().lowercase(Locale.ROOT)
        if (low.isBlank() || FACEBOOK_MENTION_REGEX.containsMatchIn(low)) return false
        return GALLERY_CUES.any { low.contains(it) }
    }

    /**
     * Returns true for any phone-related command that Dolphin should automatically route
     * through the AI Agent (never hijacking plain general-knowledge questions).
     */
    fun isPhoneRelatedCommand(rawPrompt: String): Boolean {
        val prompt = rawPrompt.trim()
        if (prompt.isBlank()) return false

        // Multi-step chained prompt where any step is phone-related
        val chainParts = splitSteps(prompt)
        if (chainParts.size > 1 && chainParts.any { isSingleStepPhoneCommand(it) }) {
            return true
        }
        return isSingleStepPhoneCommand(prompt)
    }

    private fun isSingleStepPhoneCommand(rawText: String): Boolean {
        val text = rawText.trim()
        if (text.isBlank()) return false
        val low = text.lowercase(Locale.ROOT)

        // Exclude explicit AI image-generation requests (handled by AiImageGenerator)
        if (ChatIntentDetector.extractImageGenerationPrompt(text) != null &&
            !FACEBOOK_MENTION_REGEX.containsMatchIn(low)
        ) {
            return false
        }

        if (isFacebookPhotosFetchCommand(text)) return true
        if (isWebPhotoFetchCommand(text)) return true
        if (SocialAppActionHelper.isFacebookNewsCommand(text)) return true
        if (SocialAppActionHelper.isWhatsAppInboxReadCommand(text)) return true
        if (SocialAppActionHelper.parseContactAction(text) != null) return true
        if (AppCommandLauncher.isDownloadOrVidmateCommand(text)) return true
        if (PhoneSettingsController.looksLikeSettingsCommand(text)) return true
        if (AppCommandLauncher.looksLikePhoneCommand(text)) return true
        if (DolphinAccessibilityService.isEyesOrHandsCommand(text)) return true
        if (isLocationCommand(text)) return true
        if (isDeviceStatusCommand(text)) return true
        if (isGalleryOpenCommand(text)) return true
        if (low.contains("nyibutsa") || low.contains("ivyo nkunda") || low.contains("favorites")) return true

        // Broad phone-control rule: prompt explicitly references performing an action on the user's phone/app
        val mentionsPhone = Regex("""\b(?:kuri\s+phone|muri\s+phone|kuri\s+telefone|muri\s+telefone|on\s+my\s+phone|in\s+my\s+phone|sur\s+mon\s+t[ée]l[ée]phone)\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(text)
        val hasActionCue = listOf(
            "ja kuri", "genda kuri", "fungura", "ugurura", "shira", "kuramo", "zanir",
            "open", "go to", "launch", "start", "check", "fetch", "bring", "turn on", "turn off",
            "set ", "enable", "disable", "ouvre", "lance", "va sur",
        ).any { low.contains(it) }
        return mentionsPhone && hasActionCue
    }

    private fun splitSteps(prompt: String): List<String> =
        prompt.split(CHAIN_SPLIT_REGEX)
            .map { it.trim().removePrefix("-").removePrefix("*").trim() }
            .filter { it.isNotBlank() }

    /**
     * Plans, executes, persists, and truthfully reports any phone-related goal.
     */
    suspend fun executePhoneGoal(
        context: Context,
        rawPrompt: String,
        settingsStore: AppSettingsStore? = null,
        socialClient: SocialBackendClient? = null,
        isOnline: Boolean = true,
        language: String = "rn",
        onOpenLocationTracker: (() -> Unit)? = null,
    ): PhoneAgentExecutionResult {
        val prompt = rawPrompt.trim()
        val appContext = context.applicationContext
        val startClockMs = System.currentTimeMillis()

        if (IntruderGuardStore.isEmergencyStopActive(appContext)) {
            val blockedStep = AgentTaskStep(
                order = 1,
                title = prompt.take(180),
                service = "security_guard",
                status = AgentTaskStatus.REQUIRES_AUTHORIZATION,
                requiresAuthorization = true,
                errorDetail = "Emergency Stop iracanye — ibikorwa vyikora vyahagaritswe.",
            )
            val plan = AgentTaskPlan(
                goal = prompt,
                language = language,
                overallStatus = AgentTaskStatus.REQUIRES_AUTHORIZATION,
                steps = listOf(blockedStep),
                plannerSource = "local_agent",
            )
            AgentTaskRunner.savePlan(appContext, plan)
            val report = AgentTaskRunner.buildTruthfulReport(plan)
            return PhoneAgentExecutionResult(
                plan = plan,
                report = report,
                replyText = "Emergency Stop iracanye — ibikorwa vyikora vyahagaritswe. Genda muri Owner Dashboard kugira usubize system gukora.",
                toolCalls = listOf("security_guard"),
            )
        }

        // Special autonomous goal for Web Photo Fetch & Gallery Download
        if (isWebPhotoFetchCommand(prompt)) {
            return executeWebPhotoFetchGoal(
                context = appContext,
                prompt = prompt,
                language = language,
            )
        }

        // Special multi-step decomposition for Facebook photo retrieval
        if (isFacebookPhotosFetchCommand(prompt)) {
            return executeFacebookPhotosGoal(
                context = appContext,
                prompt = prompt,
                socialClient = socialClient,
                isOnline = isOnline,
                language = language,
            )
        }

        val initialSteps = AgentTaskRunner.decomposeGoalLocally(prompt).ifEmpty {
            listOf(
                AgentTaskStep(
                    order = 1,
                    title = prompt.take(180),
                    service = AgentTaskRunner.inferServiceForStep(prompt),
                    status = AgentTaskStatus.PENDING,
                )
            )
        }

        var plan = AgentTaskPlan(
            goal = prompt,
            language = language,
            overallStatus = AgentTaskRunner.computeOverallStatus(initialSteps),
            steps = initialSteps,
            plannerSource = "local_agent",
        )

        val stepReplies = mutableListOf<String>()
        val toolCalls = mutableListOf<String>()
        var actionUrl = ""
        var needsContactsPerm = false
        var pendingContact: ParsedContactAction? = null
        var didSendDirect = false
        var shouldNotifyConfirm = false

        for (step in plan.steps) {
            // Strict safety gate: never silently execute sensitive actions
            if (step.requiresAuthorization || AgentTaskRunner.isSensitiveAction(step.title)) {
                plan = AgentTaskRunner.updateStepStatus(
                    plan = plan,
                    stepId = step.id,
                    newStatus = AgentTaskStatus.REQUIRES_AUTHORIZATION,
                    errorDetail = "Bisaba uruhusha rwawe mbere yuko Dolphin ibikora (mutekano).",
                )
                stepReplies.add("⏸ ${step.title} — Bisaba ko wemeza mbere yuko bikorwa (mutekano).")
                toolCalls.add("authorization_gate")
                continue
            }

            plan = AgentTaskRunner.updateStepStatus(plan, step.id, AgentTaskStatus.IN_PROGRESS)
            val outcome = executeSinglePhoneStep(
                context = appContext,
                stepText = step.title,
                settingsStore = settingsStore,
                socialClient = socialClient,
                isOnline = isOnline,
                onOpenLocationTracker = onOpenLocationTracker,
            )

            toolCalls.add(outcome.toolName)
            if (outcome.actionUrl.isNotBlank() && actionUrl.isBlank()) {
                actionUrl = outcome.actionUrl
            }
            if (outcome.needsContactsPermission) {
                needsContactsPerm = true
                pendingContact = outcome.pendingContactAction
            }
            if (outcome.didSendDirect) didSendDirect = true
            if (outcome.shouldNotifyConfirmation) shouldNotifyConfirm = true

            plan = AgentTaskRunner.updateStepStatus(
                plan = plan,
                stepId = step.id,
                newStatus = outcome.status,
                resultSummary = if (outcome.status == AgentTaskStatus.COMPLETED) outcome.replyText.take(220) else "",
                errorDetail = if (outcome.status != AgentTaskStatus.COMPLETED) outcome.replyText.take(220) else "",
            )
            stepReplies.add(outcome.replyText)
        }

        val elapsedMs = (System.currentTimeMillis() - startClockMs).coerceAtLeast(1L)
        plan = plan.copy(executionTimeMs = elapsedMs)
        AgentTaskRunner.savePlan(appContext, plan)
        val report = AgentTaskRunner.buildTruthfulReport(plan)
        val finalReply = buildConciseReply(plan, stepReplies)

        return PhoneAgentExecutionResult(
            plan = plan,
            report = report,
            replyText = finalReply,
            actionUrl = actionUrl,
            needsContactsPermission = needsContactsPerm,
            pendingContactAction = pendingContact,
            didSendDirect = didSendDirect,
            shouldNotifyConfirmation = shouldNotifyConfirm,
            toolCalls = toolCalls.distinct(),
        )
    }

    private suspend fun executeFacebookPhotosGoal(
        context: Context,
        prompt: String,
        socialClient: SocialBackendClient?,
        isOnline: Boolean,
        language: String,
    ): PhoneAgentExecutionResult {
        val count = extractRequestedPhotoCount(prompt, defaultCount = 2)
        val step1 = AgentTaskStep(
            order = 1,
            title = "Gura/zanira amafoto $count kuri Facebook (Graph API)",
            service = "social_media_agent",
            status = AgentTaskStatus.PENDING,
        )
        val step2 = AgentTaskStep(
            order = 2,
            title = "Fungura Facebook kugira utore amafoto yawe wenyene",
            service = "android_device_api",
            status = AgentTaskStatus.PENDING,
        )
        var plan = AgentTaskPlan(
            goal = prompt,
            language = language,
            overallStatus = AgentTaskStatus.IN_PROGRESS,
            steps = listOf(step1, step2),
            plannerSource = "local_agent",
        )

        val fetchedPhotos = mutableListOf<WebPhotoItem>()
        var apiFailureReason = ""
        val toolCalls = mutableListOf("social_media_agent")

        // 1. Check if Facebook Page API returns connected photos
        if (!isOnline) {
            apiFailureReason = "Nta internet iriho ubu kugira Dolphin igerageze Facebook Page."
        } else if (socialClient == null) {
            apiFailureReason = "Facebook Page API ntirahuza na server."
        } else {
            val res = runCatching { socialClient.fetchFacebookPhotos(count).getOrNull() }.getOrNull()
            if (res == null) {
                apiFailureReason = "Server ya Facebook Page ntishoboye gusubiza ubu."
            } else if (!res.connected) {
                apiFailureReason = res.message.ifBlank {
                    "Facebook Page ntirahuza (FB_PAGE_ID / FB_ACCESS_TOKEN ntibirashirwa kuri Render)."
                }
            } else if (res.photos.isEmpty()) {
                apiFailureReason = "Facebook Page yawe irahujwe ariko nta mafoto abonetse."
            } else {
                fetchedPhotos.addAll(res.photos.take(count))
            }
        }

        if (fetchedPhotos.isNotEmpty()) {
            for (p in fetchedPhotos) {
                com.example.social.PhotoSearchHelper.downloadImageToGallery(context, p.imageUrl, p.title)
            }
            plan = AgentTaskRunner.updateStepStatus(
                plan = plan,
                stepId = step1.id,
                newStatus = AgentTaskStatus.COMPLETED,
                resultSummary = "Nabonye amafoto ${fetchedPhotos.size} kuri Facebook Page yawe.",
            )
            plan = AgentTaskRunner.updateStepStatus(
                plan = plan,
                stepId = step2.id,
                newStatus = AgentTaskStatus.COMPLETED,
                resultSummary = "Amafoto yabitswe muri Gallery (Pictures/DolphinAI).",
            )
            AgentTaskRunner.savePlan(context, plan)
            val report = AgentTaskRunner.buildTruthfulReport(plan)
            val reply = "Dolphin AI Agent yaguzaniye amafoto ${fetchedPhotos.size} yo kuri Facebook Page yawe kandi yabitswe muri Gallery (Pictures/DolphinAI)!"
            return PhoneAgentExecutionResult(
                plan = plan,
                report = report,
                replyText = reply,
                actionUrl = fetchedPhotos.firstOrNull()?.pageUrl.orEmpty().ifBlank { "https://m.facebook.com" },
                returnedPhotos = fetchedPhotos,
                toolCalls = toolCalls,
            )
        }

        // 2. Meta/Facebook blocks external scraping of personal accounts.
        // Truthfully record Graph API step 1 as FAILED.
        plan = AgentTaskRunner.updateStepStatus(
            plan = plan,
            stepId = step1.id,
            newStatus = AgentTaskStatus.FAILED,
            errorDetail = apiFailureReason.ifBlank {
                "Meta/Facebook ntiyemera ko izindi app zinjira muri konti yawe bwite (personal profile) zikura amafoto ubwonyene."
            },
        )

        // 3. Autonomous In-App Social Media Photo Collector using Accessibility & Vision-Action coordinates
        toolCalls.add("dolphin_screen_agent")
        val (collectorOk, collectorSummary) = com.example.agent.DolphinScreenAgent.collectSocialPhotosFromApp(context, "Facebook")

        plan = AgentTaskRunner.updateStepStatus(
            plan = plan,
            stepId = step2.id,
            newStatus = if (collectorOk) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
            resultSummary = if (collectorOk) "Nafunguye Facebook, nagiye kuri Profile -> Photos ukoresheje Accessibility & Vision." else "Sinashoboye gufungura Facebook.",
            errorDetail = if (!collectorOk) collectorSummary else "",
        )
        AgentTaskRunner.savePlan(context, plan)
        val report = AgentTaskRunner.buildTruthfulReport(plan)

        val reply = buildString {
            appendLine("AI Agent yakoze ibi:")
            appendLine("• Ntishoboye gukura amafoto $count muri Facebook ubwonyene: Meta/Facebook ibuza izindi app kwinjira muri konti yawe bwite (personal profile) ngo zikure amafoto. ($apiFailureReason)")
            appendLine("• $collectorSummary")
        }.trim()

        return PhoneAgentExecutionResult(
            plan = plan,
            report = report,
            replyText = reply,
            actionUrl = "https://m.facebook.com",
            returnedPhotos = emptyList(),
            toolCalls = toolCalls,
        )
    }

    private suspend fun executeWebPhotoFetchGoal(
        context: Context,
        prompt: String,
        language: String,
    ): PhoneAgentExecutionResult {
        val topic = extractWebPhotoSearchTopic(prompt)
        val count = extractRequestedPhotoCount(prompt, defaultCount = 4)
        val step1 = AgentTaskStep(
            order = 1,
            title = "Search the web for photos of \"$topic\"",
            service = "web_research",
            status = AgentTaskStatus.PENDING,
        )
        val step2 = AgentTaskStep(
            order = 2,
            title = "Download high-resolution photos into Gallery (Pictures/DolphinAI)",
            service = "media_pipeline",
            status = AgentTaskStatus.PENDING,
        )
        var plan = AgentTaskPlan(
            goal = prompt,
            language = language,
            overallStatus = AgentTaskStatus.IN_PROGRESS,
            steps = listOf(step1, step2),
            plannerSource = "local_agent",
        )

        val (photos, downloadedFiles) = if (isMyPhotosRequest(prompt)) {
            val localPhotos = com.example.social.PhotoSearchHelper.findDevicePhotos(context, count)
            if (localPhotos.isNotEmpty()) {
                localPhotos to emptyList()
            } else {
                com.example.social.PhotoSearchHelper.searchAndDownloadWebPhotos(context, topic, count)
            }
        } else {
            com.example.social.PhotoSearchHelper.searchAndDownloadWebPhotos(context, topic, count)
        }
        val toolCalls = listOf("web_research", "media_pipeline")

        if (photos.isNotEmpty()) {
            val isLocal = photos.all { it.source == "Gallery" }
            plan = AgentTaskRunner.updateStepStatus(
                plan = plan,
                stepId = step1.id,
                newStatus = AgentTaskStatus.COMPLETED,
                resultSummary = if (isLocal) "Nabonye amafoto ${photos.size} yo muri Gallery yawe." else "Nabonye amafoto ${photos.size} kuri internet.",
            )
            plan = AgentTaskRunner.updateStepStatus(
                plan = plan,
                stepId = step2.id,
                newStatus = AgentTaskStatus.COMPLETED,
                resultSummary = if (isLocal) "Amafoto ari muri Gallery." else "Amafoto ${downloadedFiles.size} yabitswe muri Gallery (Pictures/DolphinAI).",
            )
            AgentTaskRunner.savePlan(context, plan)
            val report = AgentTaskRunner.buildTruthfulReport(plan)
            val reply = if (isLocal) {
                "Dolphin AI yaguzaniye amafoto ${photos.size} yo muri Gallery yawe!"
            } else {
                "Dolphin AI yaguzaniye amafoto ${photos.size} ya \"$topic\" kandi yabitswe muri Gallery ya telefone yawe (Pictures/DolphinAI)!"
            }
            return PhoneAgentExecutionResult(
                plan = plan,
                report = report,
                replyText = reply,
                actionUrl = photos.firstOrNull()?.pageUrl.orEmpty(),
                returnedPhotos = photos,
                toolCalls = toolCalls,
            )
        } else {
            plan = AgentTaskRunner.updateStepStatus(
                plan = plan,
                stepId = step1.id,
                newStatus = AgentTaskStatus.FAILED,
                errorDetail = "Nta mafoto ya \"$topic\" yabonetse kuri internet ubu.",
            )
            plan = AgentTaskRunner.updateStepStatus(
                plan = plan,
                stepId = step2.id,
                newStatus = AgentTaskStatus.FAILED,
                errorDetail = "Ntivyashobotse kubika amafoto kuko nta mafoto yabonetse.",
            )
            AgentTaskRunner.savePlan(context, plan)
            val report = AgentTaskRunner.buildTruthfulReport(plan)
            return PhoneAgentExecutionResult(
                plan = plan,
                report = report,
                replyText = "Sinashoboye kubona amafoto ya \"$topic\" kuri internet ubu. Gerageza irindi jambo.",
                toolCalls = toolCalls,
            )
        }
    }

    private data class SingleStepOutcome(
        val status: AgentTaskStatus,
        val replyText: String,
        val toolName: String,
        val actionUrl: String = "",
        val needsContactsPermission: Boolean = false,
        val pendingContactAction: ParsedContactAction? = null,
        val didSendDirect: Boolean = false,
        val shouldNotifyConfirmation: Boolean = false,
    )

    private suspend fun executeSinglePhoneStep(
        context: Context,
        stepText: String,
        settingsStore: AppSettingsStore?,
        socialClient: SocialBackendClient?,
        isOnline: Boolean,
        onOpenLocationTracker: (() -> Unit)?,
    ): SingleStepOutcome {
        val prompt = stepText.trim()

        // 0. Opt-in Dolphin Eyes & Hands (AccessibilityService screen reading / tapping / scrolling / typing)
        val eyesHandsAction = DolphinAccessibilityService.parseEyesOrHandsAction(prompt)
        if (eyesHandsAction != null) {
            if (!DolphinAccessibilityService.isRunning()) {
                val enabledInSettings = DolphinAccessibilityService.isEnabledInSettings(context)
                if (!enabledInSettings) {
                    DolphinAccessibilityService.openAccessibilitySettings(context)
                }
                return SingleStepOutcome(
                    status = AgentTaskStatus.REQUIRES_AUTHORIZATION,
                    replyText = if (enabledInSettings) {
                        "Dolphin AI Eyes & Hands iracanye ariko serivisi ntirafata — subira muri Accessibility Settings uyizimye hama uyicane kugira itangure gukora."
                    } else {
                        "Kugira Dolphin ibone ekrani kandi ikore nka Eyes & Hands, cana \"Dolphin AI Eyes & Hands\" muri Accessibility Settings (nafunguye Settings ubu). Ntisoma passwords kandi ntifata amajwi mu ibanga."
                    },
                    toolName = "accessibility_gate",
                )
            }
            return when (eyesHandsAction) {
                DolphinAccessibilityService.Companion.EyesHandsCommand.TakeScreenshot -> {
                    val outcome = suspendCancellableCoroutine { cont ->
                        DolphinAccessibilityService.takeAuthorizedScreenshot(context) { res ->
                            if (cont.isActive) cont.resume(res)
                        }
                    }
                    SingleStepOutcome(
                        status = if (outcome.succeeded) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                        replyText = outcome.message,
                        toolName = "screen_control",
                    )
                }
                DolphinAccessibilityService.Companion.EyesHandsCommand.ReadScreen -> {
                    val snapshot = DolphinAccessibilityService.readVisibleScreen()
                    if (snapshot != null) {
                        SingleStepOutcome(
                            status = AgentTaskStatus.COMPLETED,
                            replyText = snapshot.toCompactSummary(),
                            toolName = "dolphin_eyes",
                        )
                    } else {
                        SingleStepOutcome(
                            status = AgentTaskStatus.FAILED,
                            replyText = "Sinashoboye gusoma ibiri kuri ekrani ubu.",
                            toolName = "dolphin_eyes",
                        )
                    }
                }
                DolphinAccessibilityService.Companion.EyesHandsCommand.Back -> {
                    val ok = DolphinAccessibilityService.performBack()
                    SingleStepOutcome(
                        status = if (ok) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                        replyText = if (ok) "Nasubiye inyuma (Back)." else "Sinashoboye gusubira inyuma.",
                        toolName = "dolphin_hands",
                    )
                }
                DolphinAccessibilityService.Companion.EyesHandsCommand.Home -> {
                    val ok = DolphinAccessibilityService.performHome()
                    SingleStepOutcome(
                        status = if (ok) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                        replyText = if (ok) "Nagiye kuri Home." else "Sinashoboye kuja kuri Home.",
                        toolName = "dolphin_hands",
                    )
                }
                DolphinAccessibilityService.Companion.EyesHandsCommand.Recents -> {
                    val ok = DolphinAccessibilityService.performRecents()
                    SingleStepOutcome(
                        status = if (ok) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                        replyText = if (ok) "Nafunguye apps ziheruka (Recents)." else "Sinashoboye gufungura Recents.",
                        toolName = "dolphin_hands",
                    )
                }
                DolphinAccessibilityService.Companion.EyesHandsCommand.Notifications -> {
                    val ok = DolphinAccessibilityService.openNotifications()
                    SingleStepOutcome(
                        status = if (ok) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                        replyText = if (ok) "Nafunguye panel ya Notifications." else "Sinashoboye gufungura Notifications.",
                        toolName = "dolphin_hands",
                    )
                }
                is DolphinAccessibilityService.Companion.EyesHandsCommand.Scroll -> {
                    val ok = DolphinAccessibilityService.scrollScreen(eyesHandsAction.forward)
                    val dirLabel = if (eyesHandsAction.forward) "hasi" else "hejuru"
                    SingleStepOutcome(
                        status = if (ok) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                        replyText = if (ok) "Namanuye/nazamuye ekrani ($dirLabel)." else "Nta gice gishobora ku-scroll kibonetse kuri iyi ekrani.",
                        toolName = "dolphin_hands",
                    )
                }
                is DolphinAccessibilityService.Companion.EyesHandsCommand.ClickLabel -> {
                    val ok = DolphinAccessibilityService.clickVisibleControl(eyesHandsAction.label)
                    SingleStepOutcome(
                        status = if (ok) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                        replyText = if (ok) {
                            "Nafyondeye \"${eyesHandsAction.label}\" kuri ekrani."
                        } else {
                            "Sinabonye buto yitwa \"${eyesHandsAction.label}\" kuri iyi ekrani."
                        },
                        toolName = "dolphin_hands",
                    )
                }
                is DolphinAccessibilityService.Companion.EyesHandsCommand.TypeText -> {
                    val ok = DolphinAccessibilityService.typeText(eyesHandsAction.text)
                    SingleStepOutcome(
                        status = if (ok) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                        replyText = if (ok) {
                            "Nanditse \"${eyesHandsAction.text.take(80)}\" aho kwandika."
                        } else {
                            "Sinabonye ahantu ho kwandika kuri iyi ekrani (canke ni ijambo ry'ibanga)."
                        },
                        toolName = "dolphin_hands",
                    )
                }
            }
        }

        // 1. Facebook news / updates
        if (SocialAppActionHelper.isFacebookNewsCommand(prompt)) {
            DolphinNotificationStore.hydrate(context)
            val fbNotifs = DolphinNotificationStore.notifications.value.filter {
                val key = it.appKey.lowercase(Locale.ROOT)
                val pkg = it.packageName.lowercase(Locale.ROOT)
                key == "facebook" || key == "messenger" || pkg.contains("facebook") || pkg.contains("orca")
            }.take(5)
            val sb = StringBuilder()
            if (isOnline && socialClient != null) {
                val analytics = runCatching { socialClient.fetchFacebookAnalytics().getOrNull() }.getOrNull()
                if (analytics != null && analytics.connected) {
                    sb.append("${analytics.pageName}: ${analytics.followers} followers · ${analytics.likes} likes · ${analytics.comments} comments.\n")
                    analytics.recentPosts.take(2).forEach { post ->
                        sb.append("• ${post.message.ifBlank { "Post" }.take(90)}\n")
                    }
                }
            }
            if (fbNotifs.isNotEmpty()) {
                fbNotifs.forEach { n ->
                    sb.append("• ${n.senderTitle}: ${n.messageText.take(90)}\n")
                }
            } else if (sb.isEmpty()) {
                val opened = SocialAppActionHelper.openFacebookApp(context)
                return SingleStepOutcome(
                    status = if (opened) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                    replyText = if (opened) {
                        "Nta butumwa bushasha bwa Facebook bubitswe ubu. Nafunguye Facebook kugira uyirabe."
                    } else {
                        "Sinabonye ubutumwa bwa Facebook kandi sinashoboye gufungura app."
                    },
                    toolName = "social_media_agent",
                    actionUrl = "https://m.facebook.com",
                )
            }
            return SingleStepOutcome(
                status = AgentTaskStatus.COMPLETED,
                replyText = sb.toString().trim(),
                toolName = "social_media_agent",
                actionUrl = "https://m.facebook.com",
            )
        }

        // 1b. WhatsApp inbox / notifications summary (100% local on the phone — works offline too!)
        if (SocialAppActionHelper.isWhatsAppInboxReadCommand(prompt)) {
            DolphinNotificationStore.hydrate(context)
            val listenerEnabled = com.example.overlay.DolphinPermissionsHelper.isNotificationListenerEnabled(context)
            val waNotifs = DolphinNotificationStore.notifications.value.filter {
                val key = it.appKey.lowercase(Locale.ROOT)
                val pkg = it.packageName.lowercase(Locale.ROOT)
                key == "whatsapp" || pkg.contains("whatsapp")
            }.take(8)

            if (waNotifs.isNotEmpty()) {
                val lines = waNotifs.joinToString("\n") { n ->
                    val statusTag = when {
                        n.wasAutoReplied -> " [Yarasubijwe]"
                        n.handled -> " [Byasomwe]"
                        else -> ""
                    }
                    "• ${n.senderTitle}: ${n.messageText.take(120)}$statusTag"
                }
                return SingleStepOutcome(
                    status = AgentTaskStatus.COMPLETED,
                    replyText = "Ngibi ibintu biheruka kuza kuri WhatsApp yawe (vyafashwe na Notification Listener):\n$lines",
                    toolName = "whatsapp_inbox_reader",
                )
            }
            if (!listenerEnabled) {
                return SingleStepOutcome(
                    status = AgentTaskStatus.REQUIRES_AUTHORIZATION,
                    replyText = "Sinshobora gusoma ubutumwa bwa WhatsApp yawe ubu kuko **Notification Listener** itaremerwa. Genda muri **Settings → Notification Listener → Enable** kugira ndashobore kubona ubutumwa bushasha buza kuri WhatsApp (ata internet bisaba).",
                    toolName = "whatsapp_inbox_reader",
                )
            }
            return SingleStepOutcome(
                status = AgentTaskStatus.COMPLETED,
                replyText = "Notification Listener irakora neza, ariko nta butumwa bushasha bwa WhatsApp burashikira iyi telefone kuva app itanguye. Umuntu nakwandikira kuri WhatsApp ubutaha, nzoca ndabukwereka hano.",
                toolName = "whatsapp_inbox_reader",
            )
        }

        // 2. WhatsApp / Facebook / Messenger message or phone call
        val contactAction = SocialAppActionHelper.parseContactAction(prompt)
        if (contactAction != null) {
            val callRes = SocialAppActionHelper.executeContactAction(context, contactAction)
            val plain = callRes.replyText.replace("**", "")
            val status = when {
                callRes.needsContactsPermission -> AgentTaskStatus.REQUIRES_AUTHORIZATION
                callRes.handled -> AgentTaskStatus.COMPLETED
                else -> AgentTaskStatus.FAILED
            }
            return SingleStepOutcome(
                status = status,
                replyText = plain,
                toolName = "messaging_agent",
                actionUrl = callRes.actionUrl,
                needsContactsPermission = callRes.needsContactsPermission,
                pendingContactAction = if (callRes.needsContactsPermission) contactAction else null,
                didSendDirect = callRes.didSendDirect,
                shouldNotifyConfirmation = callRes.shouldNotifyConfirmation,
            )
        }

        // 3. Offline GPS / Location tracker / Floating mini-map window
        if (isLocationCommand(prompt)) {
            val low = prompt.lowercase(Locale.ROOT)
            LocationTrailStore.hydrate(context)
            val pts = LocationTrailStore.points.value
            val latest = pts.lastOrNull()
            val wantsMiniMap = low.contains("akadirisha") || low.contains("mini") || low.contains("floating")
            if (wantsMiniMap) {
                runCatching {
                    val intent = Intent(context, DolphinOverlayService::class.java).apply {
                        action = DolphinOverlayService.ACTION_SHOW_TRAIL_MAP
                    }
                    context.startService(intent)
                }
            } else if (onOpenLocationTracker != null) {
                onOpenLocationTracker()
            } else {
                runCatching {
                    val intent = Intent(context, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        putExtra(MainActivity.EXTRA_OPEN_LOCATION_TRACKER, true)
                    }
                    context.startActivity(intent)
                }
            }
            val rem = LocationTrailStore.remainingSessionMs()
            val summary = buildString {
                if (wantsMiniMap) append("Nafunguye akadirisha ka Maps (offline 12h + zoom). ")
                else append("Nafunguye GPS Tracker (offline 12h). ")
                if (latest != null) {
                    append("Aho uheruka: %.5f, %.5f. ".format(Locale.US, latest.lat, latest.lng))
                } else {
                    append("Fyonda Start kugira utangure gufata GPS. ")
                }
                if (rem > 0L) append("Igihe gisigaye: ${LocationTrailStore.formatRemainingDuration(rem)}.")
            }.trim()
            return SingleStepOutcome(
                status = AgentTaskStatus.COMPLETED,
                replyText = summary,
                toolName = "android_gps_agent",
            )
        }

        // 4. Device health / battery / storage / RAM
        if (isDeviceStatusCommand(prompt)) {
            val health = OwnerDiagnosticsHelper.readDeviceHealth(context)
            val chargeLabel = if (health.isCharging) "iriko iracajwa" else "ntiriko iracajwa"
            val summary = "Telefone yawe (${health.modelName}): Batiri ${health.batteryPercent}% ($chargeLabel), " +
                "Ububiko busigaye %.1f GB / %.1f GB, RAM isigaye ${health.ramFreeMb} MB / ${health.ramTotalMb} MB, Internet: ${health.networkLabel}."
                    .format(Locale.US, health.storageFreeGb, health.storageTotalGb)
            return SingleStepOutcome(
                status = AgentTaskStatus.COMPLETED,
                replyText = summary,
                toolName = "device_diagnostics",
            )
        }

        // 5. Open phone Gallery / Photos
        if (isGalleryOpenCommand(prompt)) {
            val opened = runCatching {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    type = "image/*"
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false) || runCatching {
                val intent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            return SingleStepOutcome(
                status = if (opened) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                replyText = if (opened) {
                    "Nafunguye Gallery ya telefone yawe kugira urabe amafoto."
                } else {
                    "Sinashoboye gufungura Gallery kuri iyi telefone."
                },
                toolName = "android_device_api",
            )
        }

        // 5b. Web Photo search & download directly to Gallery
        if (isWebPhotoFetchCommand(prompt)) {
            val topic = extractWebPhotoSearchTopic(prompt)
            val count = extractRequestedPhotoCount(prompt, defaultCount = 4)
            val (photos, downloadedFiles) = com.example.social.PhotoSearchHelper.searchAndDownloadWebPhotos(context, topic, count)
            return if (photos.isNotEmpty()) {
                SingleStepOutcome(
                    status = AgentTaskStatus.COMPLETED,
                    replyText = "Nabonye amafoto ${photos.size} ya \"$topic\" kuri internet kandi ${downloadedFiles.size} yabitswe muri Gallery (Pictures/DolphinAI).",
                    toolName = "web_research",
                    actionUrl = photos.firstOrNull()?.pageUrl.orEmpty(),
                )
            } else {
                SingleStepOutcome(
                    status = AgentTaskStatus.FAILED,
                    replyText = "Nta mafoto ya \"$topic\" yabonetse kuri internet ubu.",
                    toolName = "web_research",
                )
            }
        }

        // 6. Device Settings, Brightness, Flashlight, Volume, Alarm, Timer
        if (PhoneSettingsController.looksLikeSettingsCommand(prompt)) {
            val settingsRes = PhoneSettingsController.tryExecute(context, prompt, settingsStore)
            if (settingsRes != null) {
                return SingleStepOutcome(
                    status = if (settingsRes.handled) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                    replyText = settingsRes.replyText,
                    toolName = "android_settings_api",
                    actionUrl = settingsRes.actionUrl,
                )
            }
        }

        // 7. VidMate, Installed Apps Launcher, Dialer, SMS, Camera
        if (AppCommandLauncher.isDownloadOrVidmateCommand(prompt) || AppCommandLauncher.looksLikePhoneCommand(prompt)) {
            val cmdRes = AppCommandLauncher.tryExecutePhoneCommand(context, prompt)
            if (cmdRes != null) {
                if (cmdRes.replyText.startsWith("Sinabonye application yitwa")) {
                    val contactMatch = SocialAppActionHelper.tryOpenContactOrNotificationTarget(context, prompt)
                    if (contactMatch != null) {
                        return SingleStepOutcome(
                            status = AgentTaskStatus.COMPLETED,
                            replyText = contactMatch.replyText.replace("**", ""),
                            toolName = "messaging_agent",
                            actionUrl = contactMatch.actionUrl,
                        )
                    }
                    return SingleStepOutcome(
                        status = AgentTaskStatus.FAILED,
                        replyText = cmdRes.replyText,
                        toolName = "local_agent",
                    )
                }
                val failed = cmdRes.replyText.startsWith("Sinashoboye")
                return SingleStepOutcome(
                    status = if (failed) AgentTaskStatus.FAILED else AgentTaskStatus.COMPLETED,
                    replyText = cmdRes.replyText,
                    toolName = "android_device_api",
                )
            }
        }

        // 8. Favorites / Reminders
        val low = prompt.lowercase(Locale.ROOT)
        if (low.contains("nyibutsa") || low.contains("ivyo nkunda") || low.contains("favorites")) {
            val rem = PhoneFavoritesStore.buildReminderMessage(context)
            return SingleStepOutcome(
                status = AgentTaskStatus.COMPLETED,
                replyText = rem ?: "Shiramwo ivyo ukunda muri Social → Ivyo Nkunda kuri Telefone kugira ngume ndakwibutsa!",
                toolName = "favorites_agent",
            )
        }

        // Unhandled phone step — report honestly instead of pretending it ran
        val fbWebFallback = if (FACEBOOK_MENTION_REGEX.containsMatchIn(low)) {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://m.facebook.com"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            " Nafunguye Facebook kugira ubikore wenyene."
        } else {
            ""
        }
        return SingleStepOutcome(
            status = AgentTaskStatus.FAILED,
            replyText = "Sinashoboye kurangiza \"$prompt\" ubwonyene kuri iyi telefone.$fbWebFallback",
            toolName = "local_agent",
        )
    }

    private fun buildConciseReply(plan: AgentTaskPlan, stepReplies: List<String>): String {
        if (plan.steps.size == 1) {
            return stepReplies.firstOrNull().orEmpty().ifBlank {
                AgentTaskRunner.buildTruthfulReport(plan).toFormattedSummary()
            }
        }
        val sb = StringBuilder()
        sb.append("AI Agent (${plan.steps.size} intambwe · ${plan.overallStatus.displayLabel}):\n")
        plan.steps.forEachIndexed { idx, step ->
            val badge = when (step.status) {
                AgentTaskStatus.COMPLETED -> "✓"
                AgentTaskStatus.FAILED -> "✕"
                AgentTaskStatus.REQUIRES_AUTHORIZATION -> "⏸"
                else -> "•"
            }
            val detail = stepReplies.getOrNull(idx).orEmpty().ifBlank {
                step.resultSummary.ifBlank { step.errorDetail.ifBlank { step.title } }
            }
            sb.append("$badge $detail\n")
        }
        return sb.toString().trim()
    }
}
