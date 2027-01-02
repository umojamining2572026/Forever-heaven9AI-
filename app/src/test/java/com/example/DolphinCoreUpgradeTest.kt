package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AgentTaskPlan
import com.example.ai.AgentTaskRunner
import com.example.ai.AgentTaskStatus
import com.example.ai.AiModelRouter
import com.example.ai.ForeverHeavenAgent
import com.example.ai.RoutingTier
import com.example.ai.SimpleMathEvaluator
import com.example.auth.IntruderGuardStore
import com.example.data.AgentModelOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DolphinCoreUpgradeTest {

    @Test
    fun `agent task status enum exposes exact seven lifecycle states`() {
        val values = AgentTaskStatus.entries.map { it.wireValue }.toSet()
        assertEquals(
            setOf("pending", "in_progress", "paused", "cancelled", "completed", "failed", "requires_authorization"),
            values,
        )
    }

    @Test
    fun `multilingual task decomposition gates sensitive actions`() {
        val steps = AgentTaskRunner.decomposeGoalLocally(
            "Search news in Kirundi then publish to all social media accounts; send money to supplier"
        )
        assertEquals(3, steps.size)
        assertEquals(AgentTaskStatus.PENDING, steps[0].status)
        assertFalse(steps[0].requiresAuthorization)
        assertEquals("web_research", steps[0].service)

        assertEquals(AgentTaskStatus.REQUIRES_AUTHORIZATION, steps[1].status)
        assertTrue(steps[1].requiresAuthorization)
        assertEquals("social_media_agent", steps[1].service)

        assertEquals(AgentTaskStatus.REQUIRES_AUTHORIZATION, steps[2].status)
        assertTrue(steps[2].requiresAuthorization)
    }

    @Test
    fun `truthful verification report never fabricates success`() {
        val steps = AgentTaskRunner.decomposeGoalLocally("Search latest news then delete all logs")
        val initialPlan = AgentTaskPlan(
            goal = "Search latest news then delete all logs",
            steps = steps,
            overallStatus = AgentTaskRunner.computeOverallStatus(steps),
        )
        val afterFirstDone = AgentTaskRunner.updateStepStatus(
            plan = initialPlan,
            stepId = steps[0].id,
            newStatus = AgentTaskStatus.COMPLETED,
            resultSummary = "Fetched 5 headlines",
        )
        val report = AgentTaskRunner.buildTruthfulReport(afterFirstDone)
        assertEquals(AgentTaskStatus.REQUIRES_AUTHORIZATION, report.overallStatus)
        assertEquals(1, report.succeeded.size)
        assertEquals(0, report.failed.size)
        assertEquals(1, report.remainsUnfinished.size)
        assertTrue(report.toFormattedSummary().contains("Waiting for permission"))
    }

    @Test
    fun `plan persistence round trips through shared preferences`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AgentTaskRunner.clearPlans(context)
        val plan = AgentTaskPlan(
            goal = "Open settings then search news",
            language = "en",
            steps = AgentTaskRunner.decomposeGoalLocally("Open settings then search news"),
            overallStatus = AgentTaskStatus.PENDING,
        )
        AgentTaskRunner.savePlan(context, plan)
        val loaded = AgentTaskRunner.loadPlans(context)
        assertEquals(1, loaded.size)
        assertEquals(plan.id, loaded[0].id)
        assertEquals(2, loaded[0].steps.size)
    }

    @Test
    fun `model router supports multilingual greetings and deep reasoning`() {
        val greeting = AiModelRouter.route(
            prompt = "你好",
            preferredModel = AgentModelOption.HYDROGEN,
            autoRoutingEnabled = true,
        )
        assertEquals(RoutingTier.FAST, greeting.tier)

        val deepArabic = AiModelRouter.route(
            prompt = "تحليل خطة العمل",
            preferredModel = AgentModelOption.FLASH_LITE,
            autoRoutingEnabled = true,
        )
        assertEquals(RoutingTier.DEEP, deepArabic.tier)
        assertTrue(deepArabic.reasoningMode)

        val deepKirundi = AiModelRouter.route(
            prompt = "Sobanura umugambi w'ubucuruzi",
            preferredModel = AgentModelOption.FLASH_LITE,
            autoRoutingEnabled = true,
        )
        assertEquals(RoutingTier.DEEP, deepKirundi.tier)

        assertTrue(AiModelRouter.isSensitivePrompt("Siba amakuru yose"))
        assertFalse(AiModelRouter.isSensitivePrompt("What is the weather in Bujumbura?"))
    }

    @Test
    fun `supported languages cover 14 world languages plus auto detect`() {
        assertTrue(ForeverHeavenAgent.SUPPORTED_LANGUAGES.size >= 15)
        assertEquals("Auto-detect", ForeverHeavenAgent.resolveLanguageLabel("auto"))
        assertEquals("Kirundi", ForeverHeavenAgent.resolveLanguageLabel("rn"))
        assertEquals("Arabic", ForeverHeavenAgent.resolveLanguageLabel("ar"))
        assertEquals("Chinese", ForeverHeavenAgent.resolveLanguageLabel("zh"))
        assertEquals("Swahili", ForeverHeavenAgent.resolveLanguageLabel("sw"))
    }

    @Test
    fun `simple math evaluator handles precedence and rejects divide by zero`() {
        assertEquals(14.0, SimpleMathEvaluator.evaluate("2 + 3 * 4"), 0.0001)
        assertEquals(20.0, SimpleMathEvaluator.evaluate("(2 + 3) * 4"), 0.0001)
        var threw = false
        try {
            SimpleMathEvaluator.evaluate("10 / 0")
        } catch (_: ArithmeticException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun `anti theft settings persist and sms draft intent validates phone`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        IntruderGuardStore.setAntiTheftModeEnabled(context, true)
        IntruderGuardStore.setAntiTheftAlarmEnabled(context, true)
        IntruderGuardStore.setAntiTheftThreshold(context, 3)
        IntruderGuardStore.setEmergencyContactPhone(context, "+257 79 000 111")

        assertTrue(IntruderGuardStore.isAntiTheftModeEnabled(context))
        assertTrue(IntruderGuardStore.isAntiTheftAlarmEnabled(context))
        assertEquals(3, IntruderGuardStore.getAntiTheftThreshold(context))
        assertEquals("+25779000111", IntruderGuardStore.getEmergencyContactPhone(context))

        val smsIntent = IntruderGuardStore.buildEmergencySmsIntent(context, "+25779000111", 3)
        assertNotNull(smsIntent)
        assertEquals("smsto:+25779000111", smsIntent?.data.toString())
        assertNull(IntruderGuardStore.buildEmergencySmsIntent(context, "   ", 1))
    }

    @Test
    fun `visual search query extracts clean subject from kirundi history prompts`() {
        val q1 = com.example.ai.ChatIntentDetector.extractVisualSearchQuery("Mbwira amateka ya Burundi hamwe namafoto")
        assertEquals("Burundi", q1)
        val q2 = com.example.ai.ChatIntentDetector.extractVisualSearchQuery("Inkuru y'ubuzima bwa Nelson Mandela")
        assertEquals("Nelson Mandela", q2)
        val q3 = com.example.ai.ChatIntentDetector.extractVisualSearchQuery("Histoire de l'Empire Romain avec photos")
        assertTrue(q3?.contains("Empire Romain", ignoreCase = true) == true)
    }

    @Test
    fun `social reply verbs parse kirundi french swahili and english commands`() {
        val waReply = com.example.planner.SocialAppActionHelper.parseContactAction(
            "Subiza Zerubaber kuri WhatsApp ngo amakuru"
        )
        assertNotNull(waReply)
        assertEquals(com.example.planner.ContactActionKind.WHATSAPP_MESSAGE, waReply?.kind)
        assertEquals("Zerubaber", waReply?.targetQuery)
        assertEquals("amakuru", waReply?.messageBody)

        val fbReply = com.example.planner.SocialAppActionHelper.parseContactAction(
            "Ishura Jean kuri Facebook ngo sawa"
        )
        assertNotNull(fbReply)
        assertEquals(com.example.planner.ContactActionKind.FACEBOOK_MESSAGE, fbReply?.kind)
        assertEquals("Jean", fbReply?.targetQuery)
        assertEquals("sawa", fbReply?.messageBody)

        val bareReply = com.example.planner.SocialAppActionHelper.parseContactAction(
            "Andikira Zerubaber ngo bite"
        )
        assertNotNull(bareReply)
        assertEquals(com.example.planner.ContactActionKind.WHATSAPP_MESSAGE, bareReply?.kind)
        assertEquals("Zerubaber", bareReply?.targetQuery)
        assertEquals("bite", bareReply?.messageBody)
    }

    @Test
    fun `all social briefing includes already visited and auto replied items across platforms`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        com.example.overlay.DolphinNotificationStore.clearAll(context)
        val now = System.currentTimeMillis()

        com.example.overlay.DolphinNotificationStore.record(
            context = context,
            item = com.example.overlay.CapturedNotification(
                id = "wa_biz_1",
                packageName = "com.whatsapp.w4b",
                appLabel = "WhatsApp Business",
                appKey = "whatsapp",
                senderTitle = "Zerubaber 2",
                messageText = "Muraho, komande irakora?",
                timestampMs = now,
                needsReply = true,
                isCommitmentOrReminder = false,
                handled = true,
                wasAutoReplied = true,
                lastReplyText = "Ego, ndiko ndayikurikirana.",
            ),
        )
        com.example.overlay.DolphinNotificationStore.record(
            context = context,
            item = com.example.overlay.CapturedNotification(
                id = "fb_1",
                packageName = "com.facebook.katana",
                appLabel = "Facebook",
                appKey = "facebook",
                senderTitle = "Jean Pierre",
                messageText = "Yagize comment kuri post yawe",
                timestampMs = now - 1000L,
                needsReply = false,
                isCommitmentOrReminder = false,
                handled = true,
                wasAutoReplied = false,
            ),
        )
        com.example.overlay.DolphinNotificationStore.record(
            context = context,
            item = com.example.overlay.CapturedNotification(
                id = "wa_new_1",
                packageName = "com.whatsapp",
                appLabel = "WhatsApp",
                appKey = "whatsapp",
                senderTitle = "Bareke Prof",
                messageText = "Egoooo",
                timestampMs = now - 2000L,
                needsReply = true,
                isCommitmentOrReminder = false,
                handled = false,
                wasAutoReplied = false,
            ),
        )

        val briefing = com.example.overlay.DolphinNotificationStore.buildAllSocialBriefing(context)
        assertTrue(briefing.contains("WhatsApp Business"))
        assertTrue(briefing.contains("Zerubaber 2"))
        assertTrue(briefing.contains("[Yasubijwe]"))
        assertTrue(briefing.contains("Facebook"))
        assertTrue(briefing.contains("Jean Pierre"))
        assertTrue(briefing.contains("[Yarabonwe]"))
        assertTrue(briefing.contains("Bareke Prof"))
        assertTrue(briefing.contains("[Nshasha]"))

        com.example.overlay.DolphinNotificationStore.clearAll(context)
    }

    @Test
    fun `kirundi photo requests detect impa ifoto and normalize standalone planet earth`() {
        assertEquals(
            "Planet Earth",
            com.example.ai.ChatIntentDetector.extractImageGenerationPrompt("impa ifoto yumubumbe wisi")
        )
        assertEquals(
            "mpagaze kumubumbe wisi",
            com.example.ai.ChatIntentDetector.extractImageGenerationPrompt("Nkorera ifoto mpagaze kumubumbe wisi")
        )
        assertEquals(
            "Planet Earth",
            com.example.ai.ChatIntentDetector.extractVisualSearchQuery("impa ifoto yumubumbe wisi")
        )
    }

    @Test
    fun `phone settings controller recognizes alarm and timer commands`() {
        assertTrue(com.example.planner.PhoneSettingsController.looksLikeSettingsCommand("Shiraho alarme 06:30"))
        assertTrue(com.example.planner.PhoneSettingsController.looksLikeSettingsCommand("Timer iminota 10"))
        assertTrue(com.example.planner.PhoneSettingsController.looksLikeSettingsCommand("Set alarm 7:00 am"))
    }

    @Test
    fun `whatsapp call detector recognizes active calls and skips missed or non-whatsapp`() {
        assertTrue(
            com.example.overlay.WhatsAppCallLocationHelper.isWhatsAppCallNotification(
                pkg = "com.whatsapp",
                category = android.app.Notification.CATEGORY_CALL,
                title = "Bareke Prof",
                text = "Incoming voice call",
            )
        )
        assertTrue(
            com.example.overlay.WhatsAppCallLocationHelper.isWhatsAppCallNotification(
                pkg = "com.whatsapp.w4b",
                category = null,
                title = "+257 79 123 456",
                text = "Appel vidéo entrant",
            )
        )
        assertFalse(
            com.example.overlay.WhatsAppCallLocationHelper.isWhatsAppCallNotification(
                pkg = "com.whatsapp",
                category = null,
                title = "Jean",
                text = "Missed voice call",
            )
        )
        assertFalse(
            com.example.overlay.WhatsAppCallLocationHelper.isWhatsAppCallNotification(
                pkg = "com.facebook.katana",
                category = android.app.Notification.CATEGORY_CALL,
                title = "Jean",
                text = "Incoming call",
            )
        )
    }

    @Test
    fun `whatsapp location helper parses gps links and infers country prefix honestly`() {
        val c1 = com.example.overlay.WhatsAppCallLocationHelper.extractCoordinatesFromText(
            "Raba aho ndi: https://maps.google.com/?q=-3.3822,29.3644"
        )
        assertNotNull(c1)
        assertEquals(-3.3822, c1!!.first, 0.0001)
        assertEquals(29.3644, c1.second, 0.0001)

        val c2 = com.example.overlay.WhatsAppCallLocationHelper.extractCoordinatesFromText(
            "geo:-1.9441,30.0619"
        )
        assertNotNull(c2)
        assertEquals(-1.9441, c2!!.first, 0.0001)

        assertNull(com.example.overlay.WhatsAppCallLocationHelper.extractCoordinatesFromText("0.0000, 0.0000"))

        val region = com.example.overlay.WhatsAppCallLocationHelper.inferApproxRegionFromPhone("+257 66 26 24 76")
        assertNotNull(region)
        assertTrue(region!!.isApproximate)
        assertFalse(region.isSharedPin)
        assertTrue(region.sourceLabel.contains("Burundi"))

        val satUrl = com.example.overlay.WhatsAppCallLocationHelper.buildGoogleMapsSatelliteUrl(-3.3822, 29.3644, 16, true)
        assertTrue(satUrl.contains("data=!3m1!1e3"))

        val satHtml = com.example.overlay.WhatsAppCallLocationHelper.buildMiniMapHtml(-3.3822, 29.3644, 15, "<Test>", true)
        assertTrue(satHtml.contains("World_Imagery"))
        assertTrue(satHtml.contains("&lt;Test&gt;"))

        val mapHtml = com.example.overlay.WhatsAppCallLocationHelper.buildMiniMapHtml(-3.3822, 29.3644, 15, "Map", false)
        assertTrue(mapHtml.contains("tile.openstreetmap.org"))
    }

    @Test
    fun `dolphin song identifier parses found and honest not-found responses`() {
        val found = com.example.music.DolphinSongIdentifier.parseIdentifyResponse(
            """{"found":true,"title":"Malaika","artist":"Fadhili William","confidence":"high","lyricsHint":"Malaika nakupenda","summary":"Malaika ya Fadhili William","youtubeQuery":"Malaika Fadhili William"}"""
        )
        assertTrue(found.found)
        assertEquals("Malaika", found.title)
        assertEquals("Fadhili William", found.artist)
        assertEquals("high", found.confidence)
        assertNull(found.errorMessage)

        val missing = com.example.music.DolphinSongIdentifier.parseIdentifyResponse(
            """{"found":false,"title":"","artist":"","confidence":"low","summary":"Nta ruririmbo rushoboye kumenyekana."}"""
        )
        assertFalse(missing.found)
        assertTrue(missing.summary.contains("Nta ruririmbo"))
    }

    @Test
    fun `dolphin song identifier saves and clears offline pending audio clip`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        com.example.music.DolphinSongIdentifier.clearPendingClip(context)
        assertFalse(com.example.music.DolphinSongIdentifier.hasPendingOfflineClip(context))

        val fakeClip = java.io.File(context.filesDir, "unit_test_song_clip.m4a")
        fakeClip.writeBytes(ByteArray(1024) { 1 })
        com.example.music.DolphinSongIdentifier.savePendingClip(context, fakeClip)
        assertTrue(com.example.music.DolphinSongIdentifier.hasPendingOfflineClip(context))

        com.example.music.DolphinSongIdentifier.clearPendingClip(context)
        assertFalse(com.example.music.DolphinSongIdentifier.hasPendingOfflineClip(context))
    }

    @Test
    fun `dolphin music player holder returns same singleton instance`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val a = com.example.music.DolphinMusicPlayerHolder.get(context)
        val b = com.example.music.DolphinMusicPlayerHolder.get(context)
        assertTrue(a === b)
    }

    @Test
    fun `location share session parser accepts valid https token link and rejects invalid`() {
        val valid = com.example.overlay.WhatsAppCallLocationHelper.parseLocationShareSession(
            """{"token":"abc123_XYZ-78901234","url":"https://dolphin.onrender.com/loc/abc123_XYZ-78901234","expiresAt":1890000000000,"caller":"Bareke"}"""
        )
        assertNotNull(valid)
        assertEquals("abc123_XYZ-78901234", valid?.token)
        assertEquals("Bareke", valid?.callerName)
        assertTrue(valid?.url?.startsWith("https://") == true)

        assertNull(
            com.example.overlay.WhatsAppCallLocationHelper.parseLocationShareSession(
                """{"token":"short","url":"https://dolphin.onrender.com/loc/short"}"""
            )
        )
        assertNull(
            com.example.overlay.WhatsAppCallLocationHelper.parseLocationShareSession(
                """{"token":"abc123_XYZ-78901234","url":"javascript:alert(1)"}"""
            )
        )
    }

    @Test
    fun `location share status parser returns verified pin only when shared with valid coords`() {
        val waiting = com.example.overlay.WhatsAppCallLocationHelper.parseLocationShareStatus(
            """{"found":true,"shared":false,"caller":"Bareke","lat":null,"lng":null}"""
        )
        assertNull(waiting)

        val shared = com.example.overlay.WhatsAppCallLocationHelper.parseLocationShareStatus(
            """{"found":true,"shared":true,"caller":"Bareke","lat":-3.3822,"lng":29.3644,"accuracy":12,"updatedAt":1700000000000}"""
        )
        assertNotNull(shared)
        assertTrue(shared!!.isSharedPin)
        assertFalse(shared.isApproximate)
        assertEquals(-3.3822, shared.latitude, 0.0001)
        assertEquals(29.3644, shared.longitude, 0.0001)
        assertEquals(16, shared.zoom)
        assertTrue(shared.sourceLabel.contains("Bareke"))
        assertTrue(shared.sourceLabel.contains("±12m"))

        val zeroed = com.example.overlay.WhatsAppCallLocationHelper.parseLocationShareStatus(
            """{"found":true,"shared":true,"caller":"Bareke","lat":0.0,"lng":0.0}"""
        )
        assertNull(zeroed)
    }

    @Test
    fun `location trail store computes haversine distance and round trips valid points`() {
        val p1 = com.example.location.LocationPoint(lat = -3.3822, lng = 29.3644, accuracyM = 8f, timestampMs = 1_700_000_000_000L, label = "Bujumbura")
        val p2 = com.example.location.LocationPoint(lat = -3.3732, lng = 29.3644, accuracyM = 10f, timestampMs = 1_700_000_600_000L, label = "North")
        val dist = com.example.location.LocationTrailStore.haversineMeters(p1.lat, p1.lng, p2.lat, p2.lng)
        assertTrue(dist in 950.0..1050.0)
        assertEquals(dist, com.example.location.LocationTrailStore.computeTotalDistanceMeters(listOf(p1, p2)), 0.01)

        val raw = com.example.location.LocationTrailStore.serializePoints(
            listOf(
                p1,
                com.example.location.LocationPoint(lat = 0.0, lng = 0.0),
                com.example.location.LocationPoint(lat = Double.NaN, lng = 29.0),
                p2,
            )
        )
        val parsed = com.example.location.LocationTrailStore.parsePoints(raw)
        assertEquals(2, parsed.size)
        assertEquals(-3.3822, parsed[0].lat, 0.0001)
        assertEquals("North", parsed[1].label)
    }

    @Test
    fun `location trail store filters tiny moves unless forced and builds satellite map html`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        com.example.location.LocationTrailStore.clearAll(context)
        val baseTs = 1_700_000_000_000L

        assertTrue(
            com.example.location.LocationTrailStore.recordPoint(
                context,
                com.example.location.LocationPoint(lat = -3.3822, lng = 29.3644, timestampMs = baseTs),
            )
        )
        // Too close (<20m) and too soon (<5min) -> skipped
        assertFalse(
            com.example.location.LocationTrailStore.recordPoint(
                context,
                com.example.location.LocationPoint(lat = -3.38222, lng = 29.36442, timestampMs = baseTs + 10_000L),
            )
        )
        // Forced manual fix -> saved even when stationary
        assertTrue(
            com.example.location.LocationTrailStore.recordPoint(
                context,
                com.example.location.LocationPoint(lat = -3.38222, lng = 29.36442, timestampMs = baseTs + 12_000L, label = "Manual"),
                forceSave = true,
            )
        )
        val saved = com.example.location.LocationTrailStore.points.value
        assertEquals(2, saved.size)

        val satHtml = com.example.location.LocationTrailStore.buildTrailMapHtml(saved, satellite = true)
        assertTrue(satHtml.contains("World_Imagery"))
        assertTrue(satHtml.contains("moveTo") && satHtml.contains("lineTo"))

        val mapHtml = com.example.location.LocationTrailStore.buildTrailMapHtml(saved, satellite = false)
        assertTrue(mapHtml.contains("tile.openstreetmap.org"))

        com.example.location.LocationTrailStore.clearAll(context)
    }

    @Test
    fun `auto reply queues follow ups during in flight and cooldown without dropping`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        com.example.overlay.DolphinNotificationStore.clearAll(context)

        assertTrue(com.example.overlay.DolphinNotificationStore.tryBeginAutoReply("whatsapp", "Bareke"))
        assertTrue(com.example.overlay.DolphinNotificationStore.isAutoReplyInFlight("whatsapp", "Bareke"))

        // Second message while first is still running -> returns false AND queues follow-up
        assertFalse(com.example.overlay.DolphinNotificationStore.tryBeginAutoReply("whatsapp", "Bareke"))

        // Completing first message releases lock and reports follow-up pending
        assertTrue(com.example.overlay.DolphinNotificationStore.finishAutoReply("whatsapp", "Bareke", succeeded = true))
        assertFalse(com.example.overlay.DolphinNotificationStore.isAutoReplyInFlight("whatsapp", "Bareke"))

        // Cooldown is active right after a successful reply, and a rapid follow-up is queued rather than lost
        assertTrue(com.example.overlay.DolphinNotificationStore.remainingCooldownMs("whatsapp", "Bareke") > 0L)
        assertFalse(com.example.overlay.DolphinNotificationStore.tryBeginAutoReply("whatsapp", "Bareke"))

        com.example.overlay.DolphinNotificationStore.clearAll(context)
        assertEquals(0L, com.example.overlay.DolphinNotificationStore.remainingCooldownMs("whatsapp", "Bareke"))
    }

    @Test
    fun `location trail 12h offline session persists countdown and offline html makes zero tile requests`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        com.example.location.LocationTrailStore.endSession(context)
        assertEquals(0L, com.example.location.LocationTrailStore.remainingSessionMs())

        val expires = com.example.location.LocationTrailStore.startSession(context, preserveActiveExpiry = false)
        val remaining = com.example.location.LocationTrailStore.remainingSessionMs()
        assertTrue(expires > System.currentTimeMillis())
        assertTrue(remaining in (11L * 60L * 60L * 1000L)..com.example.location.LocationTrailStore.SESSION_DURATION_MS)
        assertTrue(com.example.location.LocationTrailStore.formatRemainingDuration(11L * 60L * 60L * 1000L + 58L * 60L * 1000L) == "11h 58m")

        com.example.location.LocationTrailStore.setMapMode(context, com.example.location.LocationTrailStore.MAP_MODE_OFFLINE)
        assertEquals(com.example.location.LocationTrailStore.MAP_MODE_OFFLINE, com.example.location.LocationTrailStore.getMapMode(context))

        val offlineHtml = com.example.location.LocationTrailStore.buildTrailMapHtml(
            trail = listOf(com.example.location.LocationPoint(lat = -3.3822, lng = 29.3644)),
            satellite = false,
            offlineOnly = true,
            initialZoom = 17,
        )
        assertTrue(offlineHtml.contains("OFFLINE GPS"))
        assertTrue(offlineHtml.contains("pinchDist"))
        assertTrue(offlineHtml.contains("fitTrail()"))
        assertFalse(offlineHtml.contains("arcgisonline.com"))
        assertFalse(offlineHtml.contains("tile.openstreetmap.org"))

        com.example.location.LocationTrailStore.endSession(context)
        assertEquals(0L, com.example.location.LocationTrailStore.remainingSessionMs())
    }

    @Test
    fun `phone ai agent routes phone commands and ignores general knowledge questions`() {
        val fbPhotosPrompt = "ja kuri Facebook yanje unzanire amafoto yanje abiri"
        assertTrue(com.example.ai.PhoneAiAgentExecutor.isFacebookPhotosFetchCommand(fbPhotosPrompt))
        assertTrue(com.example.ai.PhoneAiAgentExecutor.isPhoneRelatedCommand(fbPhotosPrompt))
        assertFalse(com.example.planner.SocialAppActionHelper.isFacebookPhotoShareCommand(fbPhotosPrompt))

        // Standard phone commands route to the AI Agent
        assertTrue(com.example.ai.PhoneAiAgentExecutor.isPhoneRelatedCommand("fungura YouTube"))
        assertTrue(com.example.ai.PhoneAiAgentExecutor.isPhoneRelatedCommand("shiraho alarme 06:30"))
        assertTrue(com.example.ai.PhoneAiAgentExecutor.isPhoneRelatedCommand("reba aho ndi kuri GPS"))
        assertTrue(com.example.ai.PhoneAiAgentExecutor.isPhoneRelatedCommand("reba batiri ya phone"))
        assertTrue(com.example.ai.PhoneAiAgentExecutor.isPhoneRelatedCommand("fetch 2 photos from my facebook"))

        // General knowledge & creative prompts stay on normal chat/image pipeline
        assertFalse(com.example.ai.PhoneAiAgentExecutor.isPhoneRelatedCommand("Sobanura amateka y'isi"))
        assertFalse(com.example.ai.PhoneAiAgentExecutor.isPhoneRelatedCommand("What is photosynthesis?"))
        assertFalse(com.example.ai.PhoneAiAgentExecutor.isPhoneRelatedCommand("Nkorera ifoto y'intare"))
    }

    @Test
    fun `phone ai agent extracts requested photo count across languages`() {
        assertEquals(2, com.example.ai.PhoneAiAgentExecutor.extractRequestedPhotoCount("unzanire amafoto yanje abiri"))
        assertEquals(2, com.example.ai.PhoneAiAgentExecutor.extractRequestedPhotoCount("unzanire amafo yanje abiri"))
        assertEquals(2, com.example.ai.PhoneAiAgentExecutor.extractRequestedPhotoCount("apporte deux photos de facebook"))
        assertEquals(3, com.example.ai.PhoneAiAgentExecutor.extractRequestedPhotoCount("bring me 3 photos from facebook"))
        assertEquals(2, com.example.ai.PhoneAiAgentExecutor.extractRequestedPhotoCount("bring me two photos from facebook"))
        assertEquals(1, com.example.ai.PhoneAiAgentExecutor.extractRequestedPhotoCount("niletee picha moja kutoka facebook"))
        assertEquals(2, com.example.ai.PhoneAiAgentExecutor.extractRequestedPhotoCount("nyereka amafoto yanje kuri facebook"))
    }

    @Test
    fun `phone ai agent never fabricates personal facebook photos when backend is unavailable`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AgentTaskRunner.clearPlans(context)

        val result = kotlinx.coroutines.runBlocking {
            com.example.ai.PhoneAiAgentExecutor.executePhoneGoal(
                context = context,
                rawPrompt = "ja kuri Facebook yanje unzanire amafoto yanje abiri",
                settingsStore = null,
                socialClient = null,
                isOnline = false,
                language = "rn",
            )
        }

        // Must NEVER fabricate photos or falsely mark the Facebook fetch step as COMPLETED
        assertTrue(result.returnedPhotos.isEmpty())
        assertEquals(AgentTaskStatus.FAILED, result.plan.steps[0].status)
        assertTrue(result.replyText.contains("Meta/Facebook"))
        assertEquals(1, AgentTaskRunner.loadPlans(context).size)
    }

    @Test
    fun `phone ai agent gates sensitive actions inside multi step phone prompts`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AgentTaskRunner.clearPlans(context)

        val result = kotlinx.coroutines.runBlocking {
            com.example.ai.PhoneAiAgentExecutor.executePhoneGoal(
                context = context,
                rawPrompt = "reba batiri ya phone hama siba amakuru yose",
                settingsStore = null,
                socialClient = null,
                isOnline = false,
                language = "rn",
            )
        }

        assertEquals(2, result.plan.steps.size)
        assertEquals(AgentTaskStatus.COMPLETED, result.plan.steps[0].status)
        assertEquals(AgentTaskStatus.REQUIRES_AUTHORIZATION, result.plan.steps[1].status)
        assertEquals(AgentTaskStatus.REQUIRES_AUTHORIZATION, result.report.overallStatus)
        assertTrue(result.replyText.contains("⏸"))
    }

    @Test
    fun `news query extraction strips kirundi noise and routes biographies away from rss`() {
        assertEquals("Gaza", com.example.ai.ChatIntentDetector.extractNewsQuery("Mbwira amakuru ajanye na Gaza"))
        assertEquals("Messi", com.example.ai.ChatIntentDetector.extractNewsQuery("Ndagusaba umbwire inkuru ya Messi"))
        assertNull(com.example.ai.ChatIntentDetector.extractNewsQuery("Amakuru yawe"))
        assertNull(com.example.ai.ChatIntentDetector.extractNewsQuery("Inkuru y'ubuzima bwa Nelson Mandela"))

        // Visual query must NOT corrupt words starting with y + vowel
        val ytQuery = com.example.ai.ChatIntentDetector.extractVisualSearchQuery("Sobanura YouTube")
        assertTrue(ytQuery?.contains("YouTube", ignoreCase = true) == true)
        val yaoundeQuery = com.example.ai.ChatIntentDetector.extractVisualSearchQuery("Mbwira kuri Yaounde")
        assertTrue(yaoundeQuery?.contains("Yaounde", ignoreCase = true) == true)
    }

    @Test
    fun `news photo relevance filter rejects junk and unrelated wikipedia thumbnails`() {
        assertTrue(
            com.example.ai.NewsAndMediaClient.isRelevantPhoto(
                query = "Lionel Messi",
                candidateTitle = "Lionel Messi",
                imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/b/b4/Lionel-Messi-Argentina-2022.jpg/640px-Lionel-Messi-Argentina-2022.jpg",
            )
        )
        // Unrelated page title must be rejected
        assertFalse(
            com.example.ai.NewsAndMediaClient.isRelevantPhoto(
                query = "Lionel Messi",
                candidateTitle = "Saint-Denis commune",
                imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/1/12/Saint-Denis.jpg/640px-Saint-Denis.jpg",
            )
        )
        // SVG logos, flags, and locator maps must be rejected even if title matches
        assertFalse(
            com.example.ai.NewsAndMediaClient.isRelevantPhoto(
                query = "Burundi",
                candidateTitle = "Flag of Burundi",
                imageUrl = "https://upload.wikimedia.org/wikipedia/commons/5/50/Flag_of_Burundi.svg",
            )
        )
        assertFalse(
            com.example.ai.NewsAndMediaClient.isRelevantPhoto(
                query = "Burundi",
                candidateTitle = "Burundi location map",
                imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a1/Burundi_location_map.png/640px-Burundi_location_map.png",
            )
        )
    }

    @Test
    fun `bubble primary action prefers matched article url over generic youtube search`() {
        val withArticle = com.example.ai.RichMediaPayload(
            articles = listOf(
                com.example.ai.NewsArticleItem(
                    title = "Gaza ceasefire talks update",
                    source = "BBC World",
                    url = "https://www.bbc.com/news/world-middle-east-123456",
                )
            ),
            videoSearchUrl = "https://www.youtube.com/results?search_query=Gaza+news",
        )
        val (url1, label1) = com.example.ai.NewsAndMediaClient.resolvePrimaryAction(withArticle)
        assertEquals("https://www.bbc.com/news/world-middle-east-123456", url1)
        assertEquals("Soma Inkuru", label1)

        val videoOnly = com.example.ai.RichMediaPayload(
            articles = emptyList(),
            videoSearchUrl = "https://www.youtube.com/results?search_query=Gaza",
        )
        val (url2, label2) = com.example.ai.NewsAndMediaClient.resolvePrimaryAction(videoOnly)
        assertEquals("https://www.youtube.com/results?search_query=Gaza", url2)
        assertEquals("Reba kuri YouTube", label2)
    }

    @Test
    fun `youtube song query parses kirundi phrases and rejects non music prompts`() {
        assertEquals("Calm Down", com.example.music.PhoneMusicRepository.extractMusicQuery("nzaniri ururirimbo kwitwa Calm Down"))
        assertEquals("Jerusalema", com.example.music.PhoneMusicRepository.extractMusicQuery("nzanira indirimbo rwitwa Jerusalema mukadirisha gato"))
        assertEquals("Despacito", com.example.music.PhoneMusicRepository.extractMusicQuery("play Despacito on youtube"))
        assertTrue(com.example.music.PhoneMusicRepository.prefersYouTubeMiniWindow("nzaniri ururirimbo kwitwa Calm Down"))
        assertTrue(com.example.music.PhoneMusicRepository.prefersYouTubeMiniWindow("nzanira indirimbo rwitwa Jerusalema mukadirisha gato"))
        assertNull(com.example.music.PhoneMusicRepository.extractMusicQuery("Sobanura amateka y'isi"))
    }

    @Test
    fun `youtube search client parses real ytInitialData videoRenderers and builds safe embed html`() {
        val sampleHtml = """
            <html><script>var ytInitialData = {"contents":{"twoColumnSearchResultsRenderer":{"primaryContents":{"sectionListRenderer":{"contents":[{"itemSectionRenderer":{"contents":[{"videoRenderer":{"videoId":"WcIcVapfqXw","title":{"runs":[{"text":"Rema, Selena Gomez - Calm Down"}]},"ownerText":{"runs":[{"text":"SelenaGomezVEVO"}]},"lengthText":{"simpleText":"3:59"}}},{"videoRenderer":{"videoId":"invalid","title":{"runs":[{"text":"Bad"}]}}}]}}]}}}}};</script></html>
        """.trimIndent()
        val parsed = com.example.music.YouTubeSearchClient.parseYouTubeSearchHtml(sampleHtml, limit = 5)
        assertEquals(1, parsed.size)
        assertEquals("WcIcVapfqXw", parsed[0].videoId)
        assertEquals("Rema, Selena Gomez - Calm Down", parsed[0].title)
        assertEquals("SelenaGomezVEVO", parsed[0].channel)
        assertEquals("3:59", parsed[0].durationText)

        val embedHtml = com.example.music.YouTubeSearchClient.buildEmbedHtml("WcIcVapfqXw")
        assertTrue(embedHtml.contains("https://www.youtube.com/iframe_api"))
        assertTrue(embedHtml.contains("videoId: 'WcIcVapfqXw'"))
        assertTrue(embedHtml.contains("DolphinYT.onError"))
    }

    @Test
    fun `news deduplication filters seen articles sorts newest first and rotates across sources`() {
        val older = com.example.ai.NewsArticleItem(
            title = "Burundi economy report released earlier today",
            source = "BBC Gahuza",
            publishedAt = "Wed, 30 Dec 2026 08:00:00 GMT",
            url = "https://www.bbc.com/gahuza/old",
        )
        val newerBbc = com.example.ai.NewsArticleItem(
            title = "East Africa summit reaches trade agreement",
            source = "BBC Gahuza",
            publishedAt = "Wed, 30 Dec 2026 15:30:00 GMT",
            url = "https://www.bbc.com/gahuza/new",
        )
        val rfi = com.example.ai.NewsArticleItem(
            title = "New solar project launches in Bujumbura",
            source = "RFI Afrique",
            publishedAt = "Wed, 30 Dec 2026 15:00:00 GMT",
            url = "https://www.rfi.fr/solar",
        )
        val alJazeera = com.example.ai.NewsArticleItem(
            title = "Global climate talks conclude with pledge",
            source = "Al Jazeera",
            publishedAt = "Wed, 30 Dec 2026 14:45:00 GMT",
            url = "https://www.aljazeera.com/climate",
        )

        assertTrue(
            com.example.ai.NewsAndMediaClient.parseRssPubDateMillis(newerBbc.publishedAt) >
                com.example.ai.NewsAndMediaClient.parseRssPubDateMillis(older.publishedAt)
        )

        val picked = com.example.ai.NewsAndMediaClient.selectFreshVariedArticles(
            candidates = listOf(older, newerBbc, rfi, alJazeera),
            seenKeys = setOf(com.example.ai.NewsAndMediaClient.articleDedupeKey(older)),
            limit = 5,
        )
        assertEquals(3, picked.size)
        // Must NOT contain the already-seen article
        assertFalse(picked.any { it.title == older.title })
        // First picks rotate across distinct sources (BBC Gahuza, RFI Afrique, Al Jazeera)
        assertEquals(3, picked.map { it.source }.distinct().size)
        assertEquals(newerBbc.title, picked[0].title)
    }

    @Test
    fun `seen news history store persists seen keys rotates queries and suppresses identical digests`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        com.example.ai.SeenNewsHistoryStore.clearForTest(context)

        val art = com.example.ai.NewsArticleItem(
            title = "Breaking African tech milestone announced",
            source = "France 24",
            publishedAt = "Wed, 30 Dec 2026 16:00:00 GMT",
            url = "https://www.france24.com/tech-1",
        )
        com.example.ai.SeenNewsHistoryStore.markSeen(context, listOf(art))
        val keys = com.example.ai.SeenNewsHistoryStore.loadSeenKeys(context)
        assertTrue(keys.contains(com.example.ai.NewsAndMediaClient.articleDedupeKey(art)))

        val q1 = com.example.ai.SeenNewsHistoryStore.nextRotatedQuery(context, "rn")
        val q2 = com.example.ai.SeenNewsHistoryStore.nextRotatedQuery(context, "rn")
        assertTrue(q1 != q2)

        assertTrue(com.example.ai.SeenNewsHistoryStore.shouldPostSocialDigest(context, "WhatsApp: Jean - Muraho", force = false))
        assertFalse(com.example.ai.SeenNewsHistoryStore.shouldPostSocialDigest(context, "WhatsApp: Jean - Muraho", force = false))
        assertTrue(com.example.ai.SeenNewsHistoryStore.shouldPostSocialDigest(context, "WhatsApp: Jean - Amakuru?", force = false))

        com.example.ai.SeenNewsHistoryStore.clearForTest(context)
    }

    @Test
    fun `accessibility eyes and hands parser handles multilingual actions without hijacking social messages`() {
        val svc = com.example.agent.DolphinAccessibilityService.Companion
        assertEquals(com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.ReadScreen, svc.parseEyesOrHandsAction("soma ekrani"))
        assertEquals(com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.ReadScreen, svc.parseEyesOrHandsAction("What is on my screen?"))
        assertEquals(com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.ReadScreen, svc.parseEyesOrHandsAction("lis l'écran"))
        assertEquals(com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.Back, svc.parseEyesOrHandsAction("subira inyuma"))
        assertEquals(com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.Home, svc.parseEyesOrHandsAction("go home"))
        assertEquals(com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.Recents, svc.parseEyesOrHandsAction("apps ziheruka"))
        assertEquals(com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.Notifications, svc.parseEyesOrHandsAction("nyereka notifications"))
        assertEquals(com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.Scroll(forward = true), svc.parseEyesOrHandsAction("scroll down"))
        assertEquals(com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.Scroll(forward = false), svc.parseEyesOrHandsAction("zamuka"))
        assertEquals(com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.ClickLabel("Bluetooth"), svc.parseEyesOrHandsAction("fyonda Bluetooth"))
        assertEquals(com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.ClickLabel("Send"), svc.parseEyesOrHandsAction("tap \"Send\""))
        assertEquals(com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.TypeText("Muraho"), svc.parseEyesOrHandsAction("andika Muraho"))

        // Must NOT hijack messaging commands targeting WhatsApp / Facebook / SMS
        assertNull(svc.parseEyesOrHandsAction("andika Muraho kuri WhatsApp"))
        assertNull(svc.parseEyesOrHandsAction("andika kuri Facebook"))
        assertNull(svc.parseEyesOrHandsAction("andikira Jean kuri WhatsApp"))
    }

    @Test
    fun `news selector pulls one article per newspaper before taking a second from the same outlet`() {
        val articles = listOf(
            com.example.ai.NewsArticleItem("BBC 1", "BBC Gahuza", "Wed, 30 Dec 2026 16:59:00 GMT", "https://bbc.com/1"),
            com.example.ai.NewsArticleItem("BBC 2", "BBC Gahuza", "Wed, 30 Dec 2026 16:58:00 GMT", "https://bbc.com/2"),
            com.example.ai.NewsArticleItem("BBC 3", "BBC Gahuza", "Wed, 30 Dec 2026 16:57:00 GMT", "https://bbc.com/3"),
            com.example.ai.NewsArticleItem("Iwacu 1", "Iwacu Burundi", "Wed, 30 Dec 2026 16:50:00 GMT", "https://iwacu.bi/1"),
            com.example.ai.NewsArticleItem("RFI 1", "RFI Afrique", "Wed, 30 Dec 2026 16:40:00 GMT", "https://rfi.fr/1"),
            com.example.ai.NewsArticleItem("DW 1", "DW Africa", "Wed, 30 Dec 2026 16:30:00 GMT", "https://dw.com/1"),
        )
        val picked = com.example.ai.NewsAndMediaClient.selectFreshVariedArticles(
            candidates = articles,
            seenKeys = emptySet(),
            limit = 4,
        )
        assertEquals(4, picked.size)
        assertEquals(
            setOf("BBC Gahuza", "Iwacu Burundi", "RFI Afrique", "DW Africa"),
            picked.map { it.source }.toSet(),
        )
    }

    @Test
    fun `agent task runner numbers plans persists execution time and handles pause resume cancel delete`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AgentTaskRunner.clearPlans(context)
        context.getSharedPreferences("dolphin_agent_tasks", Context.MODE_PRIVATE)
            .edit().remove("next_task_number").apply()

        val first = AgentTaskPlan(
            goal = "Open settings",
            steps = AgentTaskRunner.decomposeGoalLocally("Open settings"),
            overallStatus = AgentTaskStatus.PENDING,
            executionTimeMs = 1420L,
        )
        val second = AgentTaskPlan(
            goal = "Check battery then check storage",
            steps = AgentTaskRunner.decomposeGoalLocally("Check battery then check storage"),
            overallStatus = AgentTaskStatus.PENDING,
            executionTimeMs = 385L,
        )
        AgentTaskRunner.savePlan(context, first)
        AgentTaskRunner.savePlan(context, second)

        val loaded = AgentTaskRunner.loadPlans(context)
        assertEquals(2, loaded.size)
        val savedSecond = loaded[0]
        val savedFirst = loaded[1]
        assertEquals(1, savedFirst.taskNumber)
        assertEquals(1420L, savedFirst.executionTimeMs)
        assertEquals(2, savedSecond.taskNumber)
        assertEquals(385L, savedSecond.executionTimeMs)

        // Pause -> Resume -> Cancel
        val afterPause = AgentTaskRunner.updatePlanStatus(context, savedSecond.id, AgentTaskStatus.PAUSED)
            .first { it.id == savedSecond.id }
        assertEquals(AgentTaskStatus.PAUSED, afterPause.overallStatus)
        assertTrue(afterPause.steps.all { it.status == AgentTaskStatus.PAUSED })

        val afterResume = AgentTaskRunner.updatePlanStatus(context, savedSecond.id, AgentTaskStatus.PENDING)
            .first { it.id == savedSecond.id }
        assertEquals(AgentTaskStatus.PENDING, afterResume.overallStatus)
        assertTrue(afterResume.steps.all { it.status == AgentTaskStatus.PENDING })

        val afterCancel = AgentTaskRunner.updatePlanStatus(context, savedSecond.id, AgentTaskStatus.CANCELLED)
            .first { it.id == savedSecond.id }
        assertEquals(AgentTaskStatus.CANCELLED, afterCancel.overallStatus)
        assertTrue(afterCancel.steps.all { it.status == AgentTaskStatus.CANCELLED })

        // Delete
        val afterDelete = AgentTaskRunner.deletePlan(context, savedSecond.id)
        assertEquals(1, afterDelete.size)
        assertEquals(savedFirst.id, afterDelete[0].id)

        AgentTaskRunner.clearPlans(context)
    }

    @Test
    fun `phone settings controller recognizes app permissions commands across languages`() {
        assertTrue(com.example.planner.PhoneSettingsController.looksLikeSettingsCommand("open app permissions"))
        assertTrue(com.example.planner.PhoneSettingsController.looksLikeSettingsCommand("fungura uruhusha"))
        assertTrue(com.example.planner.PhoneSettingsController.looksLikeSettingsCommand("autorisation des applications"))
        assertTrue(com.example.planner.PhoneSettingsController.looksLikeSettingsCommand("ruhusa ya programu"))
    }

    @Test
    fun `screen agent parses action tags strips markup and detects natural screen questions`() {
        assertTrue(com.example.agent.DolphinScreenAgent.isScreenContextRequest("uri kubona iki kuri iyi page?"))
        assertTrue(com.example.agent.DolphinScreenAgent.isScreenContextRequest("raba ekrani hama umbwire"))
        assertTrue(com.example.agent.DolphinScreenAgent.isScreenContextRequest("what's on my screen right now?"))
        assertTrue(com.example.agent.DolphinScreenAgent.isScreenContextRequest("regarde mon écran"))
        assertTrue(com.example.agent.DolphinScreenAgent.isScreenContextRequest("kuna nini kwenye skrini"))
        assertFalse(com.example.agent.DolphinScreenAgent.isScreenContextRequest("Mwaramutse, umeze gute?"))

        val aiOut = "Nabonye buto ya Bluetooth iri OFF. Ngiye kuyifyonda.\n[ACTION:CLICK|Bluetooth]"
        val action = com.example.agent.DolphinScreenAgent.extractScreenAction(aiOut)
        assertEquals(com.example.agent.PlannedScreenAction.Click("Bluetooth"), action)
        assertEquals(
            "Nabonye buto ya Bluetooth iri OFF. Ngiye kuyifyonda.",
            com.example.agent.DolphinScreenAgent.stripActionTags(aiOut),
        )

        val snap = com.example.agent.VisibleScreenSnapshot(
            packageName = "com.android.settings",
            visibleTexts = listOf("Connected devices", "Connection preferences"),
            clickableLabels = listOf("Bluetooth", "Pair new device"),
            editableHints = listOf("Search settings"),
            toggleStates = listOf("Bluetooth: OFF"),
        )
        val ctx = com.example.agent.DolphinScreenAgent.buildScreenPromptContext(snap)
        assertTrue(ctx.contains("com.android.settings"))
        assertTrue(ctx.contains("Bluetooth: OFF"))
        assertTrue(ctx.contains("Pair new device"))
        assertTrue(snap.toCompactSummary().contains("Ibicanwa/ibizimye: Bluetooth: OFF"))
    }

    @Test
    fun `accessibility parser understands natural click prefixes across languages`() {
        val svc = com.example.agent.DolphinAccessibilityService.Companion
        assertEquals(
            com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.ClickLabel("Bluetooth"),
            svc.parseEyesOrHandsAction("fyonda kuri Bluetooth"),
        )
        assertEquals(
            com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.ClickLabel("Send"),
            svc.parseEyesOrHandsAction("clique sur Send"),
        )
        assertEquals(
            com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.ReadScreen,
            svc.parseEyesOrHandsAction("uri kubona iki"),
        )
    }

    @Test
    fun `notification listener matcher accepts full and short component formats`() {
        val expected = android.content.ComponentName(
            "com.aistudio.foreverheaven.xrkqmp",
            "com.example.overlay.DolphinNotificationListener",
        )
        val full = expected.flattenToString()
        val short = expected.flattenToShortString()

        assertTrue(com.example.overlay.DolphinPermissionsHelper.matchesNotificationListenerEntry(full, expected))
        assertTrue(com.example.overlay.DolphinPermissionsHelper.matchesNotificationListenerEntry(short, expected))
        assertTrue(
            com.example.overlay.DolphinPermissionsHelper.matchesNotificationListenerEntry(
                "com.other.pkg/.OtherListener:$full:com.another.pkg/com.another.Service",
                expected,
            ),
        )
        assertTrue(
            com.example.overlay.DolphinPermissionsHelper.matchesNotificationListenerEntry(
                "com.other.pkg/.OtherListener:$short",
                expected,
            ),
        )
        assertFalse(com.example.overlay.DolphinPermissionsHelper.matchesNotificationListenerEntry("", expected))
        assertFalse(
            com.example.overlay.DolphinPermissionsHelper.matchesNotificationListenerEntry(
                "com.other.pkg/com.example.overlay.DolphinNotificationListener",
                expected,
            ),
        )
        assertFalse(
            com.example.overlay.DolphinPermissionsHelper.matchesNotificationListenerEntry(
                "com.aistudio.foreverheaven.xrkqmp/com.example.overlay.OtherService",
                expected,
            ),
        )
    }

    @Test
    fun `auto reply trimmer keeps replies short natural and clean without cutting sentences awkwardly`() {
        val longReply = "**Mwaramutse!** Ndi neza cane, urakoze kumbaza. Weho amakuru yawe uyu musi ni gute? Ndizera ko vyose biriko bigenda neza hamwe n'umuryango wawe wose mu rugo."
        val trimmed = com.example.overlay.DolphinNotificationListener.trimToConciseHumanReply(longReply, maxWords = 20)
        assertFalse(trimmed.contains("**"))
        assertTrue(trimmed.split(" ").size <= 20)
        assertTrue(trimmed.endsWith(".") || trimmed.endsWith("?"))
        assertTrue(trimmed.contains("Mwaramutse!"))
    }

    @Test
    fun `concise human fallback matches sender language and stays short without false promises`() {
        val rnGreet = com.example.overlay.DolphinNotificationListener.buildConciseHumanFallback("Mwaramutse, umeze gute?", "", "rn")
        val enWhere = com.example.overlay.DolphinNotificationListener.buildConciseHumanFallback("Hey where are you?", "", "rn")
        val frThanks = com.example.overlay.DolphinNotificationListener.buildConciseHumanFallback("Merci beaucoup !", "", "rn")
        val swQuestion = com.example.overlay.DolphinNotificationListener.buildConciseHumanFallback("Bei ni ngapi?", "", "rn")

        assertTrue(rnGreet.split(" ").size in 4..18)
        assertTrue(enWhere.split(" ").size in 4..18)
        assertTrue(frThanks.split(" ").size in 4..18)
        assertTrue(swQuestion.split(" ").size in 4..18)
        assertTrue(rnGreet.contains("neza", ignoreCase = true))
        assertFalse(enWhere.contains("exact spot", ignoreCase = true))
        assertTrue(frThanks.contains("plaisir", ignoreCase = true))
        assertTrue(swQuestion.contains("punde", ignoreCase = true))
    }

    @Test
    fun `news selector prioritizes kirundi sources first when requested`() {
        val articles = listOf(
            com.example.ai.NewsArticleItem(
                title = "World Summit Opens Today in Europe",
                source = "BBC World",
                publishedAt = "Wed, 31 Dec 2026 12:00:00 GMT",
                url = "https://bbc.co.uk/world/summit",
                imageUrl = "",
                videoUrl = "",
            ),
            com.example.ai.NewsArticleItem(
                title = "Amakuru y'uyu musi i Bujumbura mu Burundi",
                source = "BBC Gahuza",
                publishedAt = "Wed, 31 Dec 2026 10:00:00 GMT",
                url = "https://bbc.com/gahuza/burundi",
                imageUrl = "",
                videoUrl = "",
            ),
            com.example.ai.NewsArticleItem(
                title = "Iwacu: Ibikorwa bishasha mu gisagara",
                source = "Iwacu Burundi",
                publishedAt = "Wed, 31 Dec 2026 09:00:00 GMT",
                url = "https://iwacu-burundi.org/gisagara",
                imageUrl = "",
                videoUrl = "",
            ),
        )
        val selected = com.example.ai.NewsAndMediaClient.selectFreshVariedArticles(
            candidates = articles,
            seenKeys = emptySet(),
            limit = 3,
            preferKirundiSources = true,
        )
        assertEquals(3, selected.size)
        assertEquals("BBC Gahuza", selected[0].source)
        assertEquals("Iwacu Burundi", selected[1].source)
        assertEquals("BBC World", selected[2].source)
    }

    @Test
    fun `screen agent detects kirundi english french and swahili hands-free multi-step goals`() {
        val agent = com.example.agent.DolphinScreenAgent
        assertTrue(agent.isMultiStepAutonomousGoal("Soma icra uyikore ubwonyene ntayikozeko"))
        assertTrue(agent.isMultiStepAutonomousGoal("Genda kuri Settings hama uzimye Bluetooth"))
        assertTrue(agent.isMultiStepAutonomousGoal("Go to Bluetooth and turn off the switch"))
        assertTrue(agent.isMultiStepAutonomousGoal("Va dans Paramètres puis désactive Wi-Fi"))
        assertTrue(agent.isMultiStepAutonomousGoal("Nenda kwenye mipangilio kisha zima Bluetooth"))
        assertFalse(agent.isMultiStepAutonomousGoal("Mwaramutse, umeze gute?"))
        assertFalse(agent.isMultiStepAutonomousGoal("none wewe nibiki ushuboye gukora kuri phone yanje"))
        assertFalse(agent.isMultiStepAutonomousGoal("nkorera inkuru y'urukundo hama uce uyibika kuri pdf"))
    }

    @Test
    fun `screen agent dangerous action guardrail blocks payment delete reset and uninstall buttons`() {
        val agent = com.example.agent.DolphinScreenAgent
        assertTrue(agent.isDangerousActionLabel("Pay now"))
        assertTrue(agent.isDangerousActionLabel("Send money"))
        assertTrue(agent.isDangerousActionLabel("Tuma amafaranga"))
        assertTrue(agent.isDangerousActionLabel("Siba vyose"))
        assertTrue(agent.isDangerousActionLabel("Factory reset"))
        assertTrue(agent.isDangerousActionLabel("Uninstall"))
        assertTrue(agent.isDangerousActionLabel("Lipa sasa"))
        assertFalse(agent.isDangerousActionLabel("Bluetooth"))
        assertFalse(agent.isDangerousActionLabel("Next"))
    }

    @Test
    fun `screen agent parses open app wait confirm and done tags cleanly`() {
        val agent = com.example.agent.DolphinScreenAgent
        assertEquals(
            com.example.agent.PlannedScreenAction.OpenApp("WhatsApp"),
            agent.extractScreenAction("Ngiye gufungura WhatsApp. [ACTION:OPEN_APP|WhatsApp]"),
        )
        assertEquals(
            com.example.agent.PlannedScreenAction.Wait("Loading list"),
            agent.extractScreenAction("Ndindiriye. [ACTION:WAIT|Loading list]"),
        )
        assertEquals(
            com.example.agent.PlannedScreenAction.NeedConfirm("Urashaka koko gutuma amafaranga?"),
            agent.extractScreenAction("[ACTION:CONFIRM|Urashaka koko gutuma amafaranga?]"),
        )
        assertEquals(
            com.example.agent.PlannedScreenAction.Done("Bluetooth yazimye neza."),
            agent.extractScreenAction("Byarangiye! [ACTION:DONE|Bluetooth yazimye neza.]"),
        )
        assertEquals("Byarangiye!", agent.stripActionTags("Byarangiye! [ACTION:DONE|Bluetooth yazimye neza.]"))
        assertTrue(agent.isInteractiveUiAction(com.example.agent.PlannedScreenAction.OpenApp("Settings")))
        assertFalse(agent.isInteractiveUiAction(com.example.agent.PlannedScreenAction.Done("OK")))
        assertFalse(agent.isInteractiveUiAction(com.example.agent.PlannedScreenAction.NeedConfirm("Sure?")))
    }

    @Test
    fun `screen fingerprint changes when toggles or visible controls change`() {
        val agent = com.example.agent.DolphinScreenAgent
        val s1 = com.example.agent.VisibleScreenSnapshot(
            packageName = "com.android.settings",
            visibleTexts = listOf("Bluetooth"),
            clickableLabels = listOf("Bluetooth", "Pair new device"),
            editableHints = emptyList(),
            toggleStates = listOf("Bluetooth: ON"),
        )
        val s2 = s1.copy(toggleStates = listOf("Bluetooth: OFF"))
        val s3 = s1.copy()
        assertEquals(agent.screenFingerprint(s1), agent.screenFingerprint(s3))
        assertTrue(agent.screenFingerprint(s1) != agent.screenFingerprint(s2))
    }

    @Test
    fun `screen agent parses full device control actions safely`() {
        val agent = com.example.agent.DolphinScreenAgent
        assertEquals(
            com.example.agent.PlannedScreenAction.OpenSetting("bluetooth"),
            agent.extractScreenAction("Ngiye muri Bluetooth. [ACTION:OPEN_SETTING|bluetooth]"),
        )
        assertEquals(
            com.example.agent.PlannedScreenAction.QuickSettings,
            agent.extractScreenAction("[ACTION:QUICK_SETTINGS]"),
        )
        assertEquals(
            com.example.agent.PlannedScreenAction.LongClick("Message"),
            agent.extractScreenAction("[ACTION:LONG_CLICK|Message]"),
        )
        assertEquals(
            com.example.agent.PlannedScreenAction.Swipe("left"),
            agent.extractScreenAction("[ACTION:SWIPE|left]"),
        )
        assertEquals(
            com.example.agent.PlannedScreenAction.Submit,
            agent.extractScreenAction("[ACTION:SUBMIT]"),
        )
        assertEquals(
            com.example.agent.PlannedScreenAction.Torch("on"),
            agent.extractScreenAction("[ACTION:TORCH|on]"),
        )
        assertEquals(
            com.example.agent.PlannedScreenAction.Volume("mute"),
            agent.extractScreenAction("[ACTION:VOLUME|mute]"),
        )
        assertEquals(
            com.example.agent.PlannedScreenAction.Brightness("80"),
            agent.extractScreenAction("[ACTION:BRIGHTNESS|80]"),
        )
        assertEquals(
            com.example.agent.PlannedScreenAction.SetAlarm("06:30|Akazi"),
            agent.extractScreenAction("[ACTION:SET_ALARM|06:30|Akazi]"),
        )
        assertEquals(
            com.example.agent.PlannedScreenAction.SetTimer("10"),
            agent.extractScreenAction("[ACTION:SET_TIMER|10]"),
        )
        assertEquals(
            com.example.agent.PlannedScreenAction.Dial("+25779123456"),
            agent.extractScreenAction("[ACTION:DIAL|+25779123456]"),
        )
        assertEquals(
            com.example.agent.PlannedScreenAction.Sms("+25779123456", "Mwaramutse"),
            agent.extractScreenAction("[ACTION:SMS|+25779123456|Mwaramutse]"),
        )
        assertEquals(
            com.example.agent.PlannedScreenAction.OpenUrl("https://bbc.com/gahuza"),
            agent.extractScreenAction("[ACTION:OPEN_URL|https://bbc.com/gahuza]"),
        )
        assertNull(agent.extractScreenAction("[ACTION:OPEN_URL|javascript:alert(1)]"))
        assertTrue(agent.isInteractiveUiAction(com.example.agent.PlannedScreenAction.QuickSettings))
        assertTrue(agent.isInteractiveUiAction(com.example.agent.PlannedScreenAction.Torch("on")))
    }

    @Test
    fun `phone settings controller detects restricted toggle requests needing AI screen follow-through`() {
        val ctrl = com.example.planner.PhoneSettingsController
        assertTrue(ctrl.wantsScreenToggleFollowThrough("Zimya Bluetooth"))
        assertTrue(ctrl.wantsScreenToggleFollowThrough("Turn off Wi-Fi"))
        assertTrue(ctrl.wantsScreenToggleFollowThrough("Désactive mode avion"))
        assertTrue(ctrl.wantsScreenToggleFollowThrough("Washa mobile data"))
        assertFalse(ctrl.wantsScreenToggleFollowThrough("Fungura itara"))
        assertFalse(ctrl.wantsScreenToggleFollowThrough("Shiraho alarme 06:30"))
    }

    @Test
    fun `auto reply trimmer removes duplicate repeated sentences`() {
        val dup = "Amahoro! Amahoro! Ndi neza, urakoze. Ndi neza, urakoze."
        val cleaned = com.example.overlay.DolphinNotificationListener.trimToConciseHumanReply(dup, maxWords = 24)
        assertEquals("Amahoro! Ndi neza, urakoze.", cleaned)
    }

    @Test
    fun `notification store preserves replied state on duplicate reposts and blocks duplicate outgoing reply`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        com.example.overlay.DolphinNotificationStore.clearAll(context)
        val first = com.example.overlay.CapturedNotification(
            id = "wa_dup_1",
            packageName = "com.whatsapp",
            appLabel = "WhatsApp",
            appKey = "whatsapp",
            senderTitle = "Jean",
            messageText = "Mwaramutse",
            timestampMs = System.currentTimeMillis(),
            needsReply = true,
            isCommitmentOrReminder = false,
        )
        com.example.overlay.DolphinNotificationStore.record(context, first)
        com.example.overlay.DolphinNotificationStore.recordReplySent(
            context = context,
            id = "wa_dup_1",
            replyText = "Mwaramutse! Ndi neza, urakoze.",
            autoReplied = true,
        )
        // Re-post of the exact same notification with wasAutoReplied = false must NOT wipe replied state!
        val repost = first.copy(id = "wa_dup_2", wasAutoReplied = false, handled = false)
        com.example.overlay.DolphinNotificationStore.record(context, repost)

        assertTrue(
            com.example.overlay.DolphinNotificationStore.isSameIncomingAlreadyReplied("whatsapp", "Jean", "Mwaramutse")
        )
        assertTrue(
            com.example.overlay.DolphinNotificationStore.wasSameReplyJustSent(
                "whatsapp",
                "Jean",
                "Mwaramutse! Ndi neza, urakoze.",
            )
        )
        assertFalse(
            com.example.overlay.DolphinNotificationStore.tryBeginAutoReply("whatsapp", "Jean", "Mwaramutse")
        )
        com.example.overlay.DolphinNotificationStore.clearAll(context)
    }

    @Test
    fun `floating follow-up reply parser handles kirundi english french and swahili`() {
        assertEquals(
            "ndaje vuba",
            com.example.overlay.DolphinOverlayService.parseFollowUpReplyInstruction("mubwire ngo ndaje vuba"),
        )
        assertEquals(
            "ndahuze gato",
            com.example.overlay.DolphinOverlayService.parseFollowUpReplyInstruction("Umubwire ko ndahuze gato"),
        )
        assertEquals(
            "I will call you soon",
            com.example.overlay.DolphinOverlayService.parseFollowUpReplyInstruction("tell him I will call you soon"),
        )
        assertEquals(
            "j'arrive bientôt",
            com.example.overlay.DolphinOverlayService.parseFollowUpReplyInstruction("dis-lui que j'arrive bientôt"),
        )
        assertEquals(
            "nitakupigia baadaye",
            com.example.overlay.DolphinOverlayService.parseFollowUpReplyInstruction("mwambie nitakupigia baadaye"),
        )
        assertNull(com.example.overlay.DolphinOverlayService.parseFollowUpReplyInstruction("Amakuru y'uyu musi"))
    }

    @Test
    fun `app command launcher never mistakes reply instructions for app names`() {
        assertFalse(com.example.planner.AppCommandLauncher.looksLikePhoneCommand("mubwire ngo ndahari"))
        assertFalse(com.example.planner.AppCommandLauncher.looksLikePhoneCommand("fungura umubwire ngo ndaje"))
        assertTrue(com.example.planner.AppCommandLauncher.looksLikePhoneCommand("fungura WhatsApp"))
    }

    @Test
    fun `whatsapp inbox read detector catches local inbox checks without hijacking general questions or sends`() {
        assertTrue(com.example.planner.SocialAppActionHelper.isWhatsAppInboxReadCommand("mbwira ibintu biri kuri Whatsapp yanje"))
        assertTrue(com.example.planner.SocialAppActionHelper.isWhatsAppInboxReadCommand("hari ubutumwa bwa whatsapp?"))
        assertTrue(com.example.planner.SocialAppActionHelper.isWhatsAppInboxReadCommand("check my whatsapp messages"))
        assertFalse(com.example.planner.SocialAppActionHelper.isWhatsAppInboxReadCommand("mbwira uko whatsapp ikora"))
        assertFalse(com.example.planner.SocialAppActionHelper.isWhatsAppInboxReadCommand("andikira Jean kuri whatsapp ngo amahoro"))
        assertTrue(com.example.ai.PhoneAiAgentExecutor.isPhoneRelatedCommand("mbwira ibintu biri kuri Whatsapp yanje"))
    }

    @Test
    fun `contact name extraction strictly strips kirundi verbs and extracts clean recipient and message`() {
        val action = com.example.planner.SocialAppActionHelper.parseContactAction(
            "ja kuri WhatsApp yanje wandikire Nade UTI; bite wewe"
        )
        assertNotNull(action)
        assertEquals(com.example.planner.ContactActionKind.WHATSAPP_MESSAGE, action?.kind)
        assertEquals("Nade UTI", action?.targetQuery)
        assertEquals("bite wewe", action?.messageBody)

        val actionColon = com.example.planner.SocialAppActionHelper.parseContactAction(
            "wandikire Nade UTI: bite wewe"
        )
        assertNotNull(actionColon)
        assertEquals("Nade UTI", actionColon?.targetQuery)
        assertEquals("bite wewe", actionColon?.messageBody)

        val stripped = com.example.ai.ChatIntentDetector.stripContactCommandPrefixes(
            "ja kuri WhatsApp yanje wandikire Nade UTI"
        )
        assertEquals("Nade UTI", stripped)
    }

    @Test
    fun `whatsapp missing contact fallback opens whatsapp and returns in-app search report`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val action = com.example.planner.ParsedContactAction(
            kind = com.example.planner.ContactActionKind.WHATSAPP_MESSAGE,
            targetQuery = "Nade UTI",
            messageBody = "bite wewe",
        )
        val res = com.example.planner.SocialAppActionHelper.executeContactAction(context, action)
        assertTrue(res.handled)
        assertTrue(res.replyText.contains("Nade UTI"))
        assertFalse(res.replyText.contains("Sinabonye izina \"Nade UTI\" muri Contacts zawe. Reba neza"))
    }

    @Test
    fun `photo requests are detected without refusal and topic is stripped cleanly`() {
        assertTrue(com.example.ai.PhoneAiAgentExecutor.isWebPhotoFetchCommand("search the internet and bring me photos of cars"))
        assertTrue(com.example.ai.PhoneAiAgentExecutor.isWebPhotoFetchCommand("find photos of flowers"))
        assertTrue(com.example.ai.PhoneAiAgentExecutor.isWebPhotoFetchCommand("find or show my photos"))
        assertTrue(com.example.ai.PhoneAiAgentExecutor.isWebPhotoFetchCommand("search the web for images of lion"))

        val topic = com.example.ai.PhoneAiAgentExecutor.extractWebPhotoSearchTopic("find photos of Bujumbura")
        assertEquals("Bujumbura", topic)
    }

    @Test
    fun `visual search query never extracts kirundi greeting bite into spider bite query`() {
        val query = com.example.ai.ChatIntentDetector.extractVisualSearchQuery("ja kuri WhatsApp yanje wandikire Nade UTI; bite wewe")
        // Should not query "Spider bite" or "bite"
        assertNull(query)
    }

    @Test
    fun `vlc playback command is detected and queries are extracted cleanly`() {
        assertTrue(com.example.planner.AppCommandLauncher.isVlcPlaybackCommand("shira indirimbo Bado Nakupenda ya Zuchu muri VLC"))
    }

    @Test
    fun `youtube kirundi search query cleaning strips kirundi prefixes and normalizes artist names`() {
        val q1 = com.example.music.YouTubeSearchClient.cleanYouTubeQuery("ururimbo rwa diamond")
        assertEquals("Diamond Platnumz", q1)
        val q2 = com.example.music.YouTubeSearchClient.cleanYouTubeQuery("indirimbo ya diamond")
        assertEquals("Diamond Platnumz", q2)
    }
}
