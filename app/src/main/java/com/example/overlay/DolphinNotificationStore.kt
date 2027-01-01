package com.example.overlay

import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class CapturedNotification(
    val id: String,
    val packageName: String,
    val appLabel: String,
    val appKey: String = "other",
    val senderTitle: String,
    val messageText: String,
    val timestampMs: Long,
    val needsReply: Boolean,
    val isCommitmentOrReminder: Boolean,
    val handled: Boolean = false,
    val canDirectReply: Boolean = false,
    val wasAutoReplied: Boolean = false,
    val lastReplyText: String = "",
    val autoReplyStatus: String = "",
)

data class ReplyActionHandle(
    val pendingIntent: PendingIntent,
    val remoteInput: RemoteInput,
)

object DolphinNotificationStore {
    private const val PREFS_NAME = "dolphin_notifications_store"
    private const val KEY_ITEMS = "items_json"
    private const val KEY_CONTACT_THREADS = "contact_threads_json"
    private const val MAX_ITEMS = 120
    private const val MAX_THREAD_TURNS_PER_CONTACT = 24
    private const val MAX_SAVED_CONTACTS = 60
    private const val AUTO_REPLY_COOLDOWN_MS = 4_000L
    private const val STALE_INFLIGHT_MS = 35_000L
    private const val SELF_REPLY_ECHO_WINDOW_MS = 45_000L
    private const val DUPLICATE_INCOMING_WINDOW_MS = 120_000L
    private const val DUPLICATE_OUTGOING_WINDOW_MS = 90_000L

    private val _notifications = MutableStateFlow<List<CapturedNotification>>(emptyList())
    val notifications: StateFlow<List<CapturedNotification>> = _notifications.asStateFlow()

    private val _listenerConnected = MutableStateFlow(false)
    val listenerConnected: StateFlow<Boolean> = _listenerConnected.asStateFlow()

    private val _overlayRunning = MutableStateFlow(false)
    val overlayRunning: StateFlow<Boolean> = _overlayRunning.asStateFlow()

    private val _lastAutoReplyDiagnostic = MutableStateFlow("Ntarakira ubutumwa bushasha kuva app ifunguwe.")
    val lastAutoReplyDiagnostic: StateFlow<String> = _lastAutoReplyDiagnostic.asStateFlow()

    private val _lastIncomingSummary = MutableStateFlow("")
    val lastIncomingSummary: StateFlow<String> = _lastIncomingSummary.asStateFlow()

    private val _activeReplyHandlesCount = MutableStateFlow(0)
    val activeReplyHandlesCount: StateFlow<Int> = _activeReplyHandlesCount.asStateFlow()

    private const val TAG = "DolphinNotifStore"
    private val replyHandles = ConcurrentHashMap<String, ReplyActionHandle>()
    private val replyHandlesByContact = ConcurrentHashMap<String, ReplyActionHandle>()
    private val lastAutoReplyBySender = ConcurrentHashMap<String, Long>()
    private val inFlightAutoReplyBySender = ConcurrentHashMap<String, Long>()
    private val inFlightMessageBySender = ConcurrentHashMap<String, String>()
    private val pendingFollowUpBySender = ConcurrentHashMap<String, Boolean>()
    private val lastSentReplyByContact = ConcurrentHashMap<String, Pair<String, Long>>()
    private val lastIncomingByContact = ConcurrentHashMap<String, Pair<String, Long>>()

    fun setListenerConnected(connected: Boolean) {
        _listenerConnected.value = connected
        setAutoReplyDiagnostic(
            if (connected) "Notification Listener irahuza neza — irindiriye ubutumwa."
            else "Notification Listener yavuyeko — fyonda Rebind canke Emera Notification Access."
        )
    }

    fun setOverlayRunning(running: Boolean) {
        _overlayRunning.value = running
    }

    fun setAutoReplyDiagnostic(message: String) {
        _lastAutoReplyDiagnostic.value = message.take(220)
    }

    fun setLastIncomingSummary(summary: String) {
        _lastIncomingSummary.value = summary.take(180)
    }

    private fun refreshHandleCount() {
        _activeReplyHandlesCount.value = replyHandlesByContact.size.coerceAtLeast(replyHandles.size)
    }

    fun hydrate(context: Context) {
        if (_notifications.value.isNotEmpty()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ITEMS, null) ?: return
        val list = runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = obj.optString("id")
                val pkg = obj.optString("packageName")
                val sender = obj.optString("senderTitle")
                CapturedNotification(
                    id = id,
                    packageName = pkg,
                    appLabel = obj.optString("appLabel"),
                    appKey = obj.optString("appKey", "other"),
                    senderTitle = sender,
                    messageText = obj.optString("messageText"),
                    timestampMs = obj.optLong("timestampMs"),
                    needsReply = obj.optBoolean("needsReply"),
                    isCommitmentOrReminder = obj.optBoolean("isCommitmentOrReminder"),
                    handled = obj.optBoolean("handled"),
                    canDirectReply = replyHandles.containsKey(id) || replyHandlesByContact.containsKey(pkgContactKey(pkg, sender)),
                    wasAutoReplied = obj.optBoolean("wasAutoReplied", false),
                    lastReplyText = obj.optString("lastReplyText", ""),
                    autoReplyStatus = obj.optString("autoReplyStatus", ""),
                )
            }
        }.getOrDefault(emptyList())
        _notifications.value = list
    }

    fun record(
        context: Context,
        item: CapturedNotification,
        replyHandle: ReplyActionHandle? = null,
    ) {
        hydrate(context)
        val pKey = pkgContactKey(item.packageName, item.senderTitle)
        if (replyHandle != null) {
            replyHandles[item.id] = replyHandle
            replyHandlesByContact[pKey] = replyHandle
            refreshHandleCount()
        } else {
            replyHandlesByContact[pKey]?.let { cached ->
                replyHandles[item.id] = cached
            }
        }
        val canReplyNow = replyHandle != null || replyHandles.containsKey(item.id) || replyHandlesByContact.containsKey(pKey)
        val storedItem = item.copy(canDirectReply = canReplyNow)
        val existingMatch = _notifications.value.firstOrNull {
            it.packageName == storedItem.packageName &&
                it.senderTitle.equals(storedItem.senderTitle, ignoreCase = true) &&
                it.messageText.equals(storedItem.messageText, ignoreCase = true)
        }
        val mergedItem = if (existingMatch != null) {
            storedItem.copy(
                id = if (existingMatch.wasAutoReplied) existingMatch.id else storedItem.id,
                handled = storedItem.handled || existingMatch.handled,
                wasAutoReplied = storedItem.wasAutoReplied || existingMatch.wasAutoReplied,
                lastReplyText = storedItem.lastReplyText.ifBlank { existingMatch.lastReplyText },
                autoReplyStatus = if (existingMatch.wasAutoReplied) existingMatch.autoReplyStatus else storedItem.autoReplyStatus,
            )
        } else {
            storedItem
        }
        if (replyHandle != null && mergedItem.id != storedItem.id) {
            replyHandles[mergedItem.id] = replyHandle
        }
        val updated = (listOf(mergedItem) + _notifications.value.filterNot {
            it.packageName == mergedItem.packageName &&
                it.senderTitle.equals(mergedItem.senderTitle, ignoreCase = true) &&
                it.messageText.equals(mergedItem.messageText, ignoreCase = true)
        }).take(MAX_ITEMS)
        _notifications.value = updated
        persist(context, updated)
    }

    fun getCachedReplyHandle(packageName: String, senderTitle: String): ReplyActionHandle? =
        replyHandlesByContact[pkgContactKey(packageName, senderTitle)]

    fun invalidateReplyHandle(notificationId: String, packageName: String, senderTitle: String) {
        replyHandles.remove(notificationId)
        replyHandlesByContact.remove(pkgContactKey(packageName, senderTitle))
        refreshHandleCount()
    }

    fun hasReplyHandle(id: String): Boolean {
        if (replyHandles.containsKey(id)) return true
        val item = _notifications.value.firstOrNull { it.id == id } ?: return false
        return replyHandlesByContact.containsKey(pkgContactKey(item.packageName, item.senderTitle))
    }

    fun wasRecentlySentByUs(appKey: String, senderTitle: String, incomingText: String): Boolean {
        val clean = incomingText.trim()
        if (clean.isBlank()) return false
        val pair = lastSentReplyByContact[contactKey(appKey, senderTitle)] ?: return false
        val withinWindow = System.currentTimeMillis() - pair.second < SELF_REPLY_ECHO_WINDOW_MS
        return withinWindow && normalizeTextForDedupe(pair.first) == normalizeTextForDedupe(clean)
    }

    fun wasSameReplyJustSent(appKey: String, senderTitle: String, candidateReply: String): Boolean {
        val clean = normalizeTextForDedupe(candidateReply)
        if (clean.isBlank()) return true
        val pair = lastSentReplyByContact[contactKey(appKey, senderTitle)] ?: return false
        val withinWindow = System.currentTimeMillis() - pair.second < DUPLICATE_OUTGOING_WINDOW_MS
        return withinWindow && normalizeTextForDedupe(pair.first) == clean
    }

    fun isSameIncomingAlreadyReplied(appKey: String, senderTitle: String, incomingText: String): Boolean {
        val clean = normalizeTextForDedupe(incomingText)
        if (clean.isBlank()) return false
        return _notifications.value.any {
            it.appKey == appKey &&
                it.senderTitle.equals(senderTitle, ignoreCase = true) &&
                it.wasAutoReplied &&
                normalizeTextForDedupe(it.messageText) == clean &&
                System.currentTimeMillis() - it.timestampMs < 30 * 60_000L
        }
    }

    fun isDuplicateIncoming(appKey: String, senderTitle: String, incomingText: String): Boolean {
        val clean = normalizeTextForDedupe(incomingText)
        if (clean.isBlank()) return true
        val key = contactKey(appKey, senderTitle)
        val now = System.currentTimeMillis()
        val prev = lastIncomingByContact[key]
        if (prev != null && prev.first == clean && now - prev.second < DUPLICATE_INCOMING_WINDOW_MS) {
            return true
        }
        lastIncomingByContact[key] = clean to now
        return false
    }

    private fun normalizeTextForDedupe(raw: String): String =
        raw.trim().lowercase().replace(Regex("""\s+"""), " ")

    fun clearDuplicateIncoming(appKey: String, senderTitle: String) {
        lastIncomingByContact.remove(contactKey(appKey, senderTitle))
    }

    fun remainingCooldownMs(appKey: String, senderTitle: String): Long {
        val key = contactKey(appKey, senderTitle)
        val last = lastAutoReplyBySender[key] ?: return 0L
        return (AUTO_REPLY_COOLDOWN_MS - (System.currentTimeMillis() - last)).coerceAtLeast(0L)
    }

    fun isAutoReplyInFlight(appKey: String, senderTitle: String): Boolean {
        val key = contactKey(appKey, senderTitle)
        val started = inFlightAutoReplyBySender[key] ?: return false
        return (System.currentTimeMillis() - started) < STALE_INFLIGHT_MS
    }

    fun tryBeginAutoReply(appKey: String, senderTitle: String, incomingText: String = ""): Boolean {
        val key = contactKey(appKey, senderTitle)
        val normMsg = normalizeTextForDedupe(incomingText)
        if (normMsg.isNotBlank() && isSameIncomingAlreadyReplied(appKey, senderTitle, incomingText)) {
            return false
        }
        val now = System.currentTimeMillis()
        val existingStart = inFlightAutoReplyBySender[key]
        if (existingStart != null) {
            if (now - existingStart < STALE_INFLIGHT_MS) {
                // Queue a follow-up ONLY when the incoming message text is genuinely NEW (or unspecified).
                val activeMsg = inFlightMessageBySender[key].orEmpty()
                if (normMsg.isBlank() || normMsg != activeMsg) {
                    pendingFollowUpBySender[key] = true
                }
                return false
            }
            // Recover automatically if a previous coroutine stalled/died during Doze
            inFlightAutoReplyBySender.remove(key, existingStart)
            inFlightMessageBySender.remove(key)
        }
        val last = lastAutoReplyBySender[key] ?: 0L
        if (now - last < AUTO_REPLY_COOLDOWN_MS) {
            if (normMsg.isBlank() || !isSameIncomingAlreadyReplied(appKey, senderTitle, incomingText)) {
                pendingFollowUpBySender[key] = true
            }
            return false
        }
        val race = inFlightAutoReplyBySender.putIfAbsent(key, now)
        if (race != null) {
            val activeMsg = inFlightMessageBySender[key].orEmpty()
            if (normMsg.isBlank() || normMsg != activeMsg) {
                pendingFollowUpBySender[key] = true
            }
            return false
        }
        if (normMsg.isNotBlank()) inFlightMessageBySender[key] = normMsg
        return true
    }

    /**
     * Releases the in-flight lock and returns true if a newer message from this contact arrived while replying.
     */
    fun finishAutoReply(appKey: String, senderTitle: String, succeeded: Boolean): Boolean {
        val key = contactKey(appKey, senderTitle)
        if (succeeded) {
            lastAutoReplyBySender[key] = System.currentTimeMillis()
        }
        val hasFollowUp = pendingFollowUpBySender.remove(key) == true
        inFlightMessageBySender.remove(key)
        inFlightAutoReplyBySender.remove(key)
        return hasFollowUp
    }

    fun canAutoReplySender(appKey: String, senderTitle: String): Boolean =
        tryBeginAutoReply(appKey, senderTitle)

    fun findBestReplyTargetForContact(
        appKeys: Set<String>,
        queryName: String,
        requireLiveHandle: Boolean = true,
    ): CapturedNotification? {
        val pool = _notifications.value.filter { item ->
            (appKeys.isEmpty() || item.appKey in appKeys) &&
                item.senderTitle.isNotBlank() &&
                (!requireLiveHandle || hasReplyHandle(item.id))
        }
        if (pool.isEmpty()) return null
        val normQuery = normalizeForMatch(queryName)
        if (normQuery.isBlank()) {
            return pool.maxByOrNull { it.timestampMs }
        }
        return pool
            .mapNotNull { item ->
                val normSender = normalizeForMatch(item.senderTitle)
                val score = when {
                    normSender == normQuery -> 0
                    normSender.startsWith(normQuery) || normQuery.startsWith(normSender) -> 1
                    normSender.contains(normQuery) -> 2
                    else -> {
                        val words = normSender.split(" ").filter { it.length >= 2 }
                        val wordDist = words.minOfOrNull { levenshteinSimple(normQuery, it) } ?: 99
                        val fullDist = levenshteinSimple(normQuery, normSender)
                        val d = minOf(wordDist, fullDist)
                        val maxAllowed = (normQuery.length / 3).coerceAtLeast(2)
                        if (d <= maxAllowed) 3 + d else 999
                    }
                }
                if (score < 999) score to item else null
            }
            .minWithOrNull(compareBy<Pair<Int, CapturedNotification>> { it.first }.thenByDescending { it.second.timestampMs })
            ?.second
    }

    private fun normalizeForMatch(raw: String): String =
        raw.trim().lowercase().replace('l', 'r').replace(Regex("""[^a-z0-9\s]"""), "").replace(Regex("""\s+"""), " ")

    private fun levenshteinSimple(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }

    private fun pkgContactKey(packageName: String, senderTitle: String): String =
        "${packageName.lowercase().trim()}::${senderTitle.lowercase().trim()}"

    private fun contactKey(appKey: String, senderTitle: String): String =
        "${appKey.lowercase().trim()}::${senderTitle.lowercase().trim()}"

    /**
     * Persists a single conversation turn for a specific contact ("user" = contact, "model" = owner/auto-reply).
     */
    fun recordContactTurn(
        context: Context,
        appKey: String,
        senderTitle: String,
        role: String,
        text: String,
    ) {
        val clean = text.trim().take(300)
        if (clean.isBlank() || senderTitle.isBlank()) return
        val key = contactKey(appKey, senderTitle)
        val threads = loadContactThreads(context).toMutableMap()
        val list = threads[key]?.toMutableList() ?: mutableListOf()
        val last = list.lastOrNull()
        if (last != null && last.first == role && last.second == clean) return
        list.add(role to clean)
        threads[key] = list.takeLast(MAX_THREAD_TURNS_PER_CONTACT)
        saveContactThreads(context, threads)
    }

    /**
     * Merges multi-turn history extracted directly from Android MessagingStyle EXTRA_MESSAGES
     * so owner-typed replies and earlier chat messages are remembered per contact.
     */
    fun mergeContactThreadTurns(
        context: Context,
        appKey: String,
        senderTitle: String,
        extractedTurns: List<Pair<String, String>>,
    ) {
        if (extractedTurns.isEmpty() || senderTitle.isBlank()) return
        val key = contactKey(appKey, senderTitle)
        val threads = loadContactThreads(context).toMutableMap()
        val existing = threads[key]?.toMutableList() ?: mutableListOf()
        extractedTurns.forEach { (role, rawText) ->
            val clean = rawText.trim().take(300)
            if (clean.isBlank()) return@forEach
            val alreadyRecent = existing.takeLast(6).any { it.first == role && it.second == clean }
            if (!alreadyRecent) {
                existing.add(role to clean)
            }
        }
        threads[key] = existing.takeLast(MAX_THREAD_TURNS_PER_CONTACT)
        saveContactThreads(context, threads)
    }

    /**
     * Returns chronological conversation history (role to text) with a specific contact
     * so Dolphin AI replies consistently with past chats with that person.
     */
    fun getContactHistory(
        appKey: String,
        senderTitle: String,
        excludeId: String = "",
        maxTurns: Int = 12,
        context: Context? = null,
    ): List<Pair<String, String>> {
        val targetSender = senderTitle.lowercase().trim()
        val key = contactKey(appKey, senderTitle)
        val savedTurns = if (context != null) {
            loadContactThreads(context)[key].orEmpty()
        } else {
            emptyList()
        }
        if (savedTurns.isNotEmpty()) {
            return savedTurns.takeLast(maxTurns)
        }
        val items = _notifications.value
            .filter {
                it.id != excludeId &&
                    it.appKey == appKey &&
                    it.senderTitle.lowercase().trim() == targetSender &&
                    it.messageText.isNotBlank()
            }
            .sortedBy { it.timestampMs }
            .takeLast(maxTurns)
        val turns = mutableListOf<Pair<String, String>>()
        items.forEach { n ->
            turns.add("user" to n.messageText)
            if (n.lastReplyText.isNotBlank()) {
                turns.add("model" to n.lastReplyText)
            }
        }
        return turns.takeLast(maxTurns)
    }

    private fun loadContactThreads(context: Context): Map<String, List<Pair<String, String>>> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CONTACT_THREADS, null) ?: return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            buildMap {
                val keys = root.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val arr = root.optJSONArray(k) ?: continue
                    val list = (0 until arr.length()).mapNotNull { idx ->
                        val o = arr.optJSONObject(idx) ?: return@mapNotNull null
                        val role = o.optString("r").ifBlank { "user" }
                        val text = o.optString("t").trim()
                        if (text.isBlank()) null else role to text
                    }
                    if (list.isNotEmpty()) put(k, list)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun saveContactThreads(context: Context, map: Map<String, List<Pair<String, String>>>) {
        val trimmed = map.entries.toList().takeLast(MAX_SAVED_CONTACTS)
        val root = JSONObject()
        trimmed.forEach { (k, turns) ->
            val arr = JSONArray()
            turns.takeLast(MAX_THREAD_TURNS_PER_CONTACT).forEach { (role, text) ->
                arr.put(JSONObject().put("r", role).put("t", text))
            }
            root.put(k, arr)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CONTACT_THREADS, root.toString())
            .apply()
    }

    /**
     * Sends a real reply to WhatsApp / Messenger / Instagram / SMS / Telegram
     * through Android's official RemoteInput notification action.
     */
    fun sendDirectReply(
        context: Context,
        notificationId: String,
        replyText: String,
        autoReplied: Boolean = false,
    ): Boolean {
        val clean = replyText.trim()
        if (clean.isEmpty()) {
            setAutoReplyDiagnostic("Igisubizo cari kigaragara — ntaco nohereje.")
            return false
        }
        val item = _notifications.value.firstOrNull { it.id == notificationId }
        // Hard guard against sending duplicate identical auto-replies to the same contact.
        if (autoReplied && item != null && wasSameReplyJustSent(item.appKey, item.senderTitle, clean)) {
            Log.i(TAG, "Blocked duplicate auto-reply to ${item.senderTitle}: '$clean'")
            return false
        }
        // Always prefer the freshest contact handle so updated WhatsApp/Messenger notifications don't fail
        val handle = item?.let { replyHandlesByContact[pkgContactKey(it.packageName, it.senderTitle)] }
            ?: replyHandles[notificationId]
            ?: run {
                val msg = "Nta RemoteInput handle ibonetse kuri ${item?.senderTitle ?: notificationId}."
                Log.w(TAG, "sendDirectReply: $msg")
                setAutoReplyDiagnostic(msg)
                return false
            }

        return runCatching {
            val intent = Intent()
            val bundle = Bundle().apply {
                putCharSequence(handle.remoteInput.resultKey, clean)
            }
            RemoteInput.addResultsToIntent(arrayOf(handle.remoteInput), intent, bundle)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
            }
            handle.pendingIntent.send(context, 0, intent)
            if (item != null) {
                lastSentReplyByContact[contactKey(item.appKey, item.senderTitle)] =
                    clean to System.currentTimeMillis()
                setAutoReplyDiagnostic("Yasubije ${item.senderTitle} (${item.appLabel}): \"${clean.take(60)}\"")
            } else {
                setAutoReplyDiagnostic("Igisubizo carungitswe neza!")
            }
            recordReplySent(context, notificationId, clean, autoReplied)
            Log.i(TAG, "sendDirectReply succeeded for $notificationId (auto=$autoReplied)")
            true
        }.onFailure { err ->
            val reason = when (err) {
                is PendingIntent.CanceledException -> "PendingIntent yararenze igihe kuri ${item?.appLabel ?: "app"} — rindira ubutumwa bushasha."
                is SecurityException -> "SecurityException: ${item?.appLabel ?: "app"} yanze RemoteInput."
                else -> "Ikosa ryo gusubiza (${err.javaClass.simpleName}): ${err.localizedMessage.orEmpty()}"
            }
            Log.w(TAG, "sendDirectReply failed for $notificationId: $reason", err)
            setAutoReplyDiagnostic(reason)
            if (item != null) {
                clearDuplicateIncoming(item.appKey, item.senderTitle)
                invalidateReplyHandle(notificationId, item.packageName, item.senderTitle)
            }
        }.getOrDefault(false)
    }

    fun recordReplySent(
        context: Context,
        id: String,
        replyText: String,
        autoReplied: Boolean,
        statusLabel: String = "Yasubijwe neza",
    ) {
        hydrate(context)
        var matchedItem: CapturedNotification? = null
        val updated = _notifications.value.map {
            if (it.id == id) {
                matchedItem = it
                it.copy(
                    handled = true,
                    wasAutoReplied = autoReplied || it.wasAutoReplied,
                    lastReplyText = replyText.take(240),
                    autoReplyStatus = statusLabel,
                )
            } else it
        }
        matchedItem?.let { item ->
            lastSentReplyByContact[contactKey(item.appKey, item.senderTitle)] =
                replyText.trim() to System.currentTimeMillis()
            recordContactTurn(context, item.appKey, item.senderTitle, "model", replyText)
        }
        _notifications.value = updated
        persist(context, updated)
    }

    fun updateAutoReplyStatus(context: Context, id: String, status: String) {
        hydrate(context)
        val updated = _notifications.value.map {
            if (it.id == id) it.copy(autoReplyStatus = status.take(120)) else it
        }
        _notifications.value = updated
        persist(context, updated)
    }

    fun markHandled(context: Context, id: String) {
        hydrate(context)
        val updated = _notifications.value.map { if (it.id == id) it.copy(handled = true) else it }
        _notifications.value = updated
        persist(context, updated)
    }

    fun clearAll(context: Context) {
        replyHandles.clear()
        replyHandlesByContact.clear()
        refreshHandleCount()
        lastSentReplyByContact.clear()
        lastIncomingByContact.clear()
        lastAutoReplyBySender.clear()
        inFlightAutoReplyBySender.clear()
        inFlightMessageBySender.clear()
        pendingFollowUpBySender.clear()
        _notifications.value = emptyList()
        _lastIncomingSummary.value = ""
        setAutoReplyDiagnostic("Amateka yasibwe — irindiriye ubutumwa bushasha.")
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().remove(KEY_ITEMS).apply()
    }

    fun buildProactiveDigest(): String? {
        val pendingReplies = _notifications.value.filter { it.needsReply && !it.handled }
        val pendingTasks = _notifications.value.filter { it.isCommitmentOrReminder && !it.handled }
        return when {
            pendingReplies.isNotEmpty() -> {
                val first = pendingReplies.first()
                "Mwaramutse Delphine! Ufise ubutumwa (${pendingReplies.size}) butarisurwa — nk'ubwa ${first.senderTitle} kuri ${first.appLabel}: \"${first.messageText.take(70)}\"."
            }
            pendingTasks.isNotEmpty() -> {
                val first = pendingTasks.first()
                "Icirarane Delphine: \"${first.senderTitle} — ${first.messageText.take(80)}\" (${first.appLabel})."
            }
            else -> null
        }
    }

    /**
     * Summarizes ALL recent messages & alerts across every social platform
     * (WhatsApp, WhatsApp Business, Facebook, Messenger, Instagram, Telegram, SMS),
     * INCLUDING ones the user has already opened, visited, or replied to.
     */
    fun buildAllSocialBriefing(
        context: Context? = null,
        maxPerApp: Int = 3,
        maxTotal: Int = 10,
    ): String {
        if (context != null) hydrate(context)
        val socialItems = _notifications.value
            .filter { it.appKey != "other" || it.needsReply || it.isCommitmentOrReminder }
            .sortedByDescending { it.timestampMs }
            .distinctBy { "${it.appKey}|${it.senderTitle.lowercase().trim()}|${it.messageText.take(60).lowercase().trim()}" }

        if (socialItems.isEmpty()) return ""

        val grouped = socialItems.groupBy { it.appLabel.ifBlank { it.appKey.replaceFirstChar { c -> c.uppercase() } } }
        val lines = mutableListOf<String>()
        var added = 0
        for ((appName, items) in grouped) {
            if (added >= maxTotal) break
            val shown = items.take(maxPerApp)
            lines.add("• $appName (${items.size}):")
            for (item in shown) {
                if (added >= maxTotal) break
                val badge = when {
                    item.wasAutoReplied -> "Yasubijwe"
                    item.handled -> "Yarabonwe"
                    else -> "Nshasha"
                }
                val snippet = item.messageText.replace("\n", " ").trim().take(65)
                lines.add("   - ${item.senderTitle} [$badge]: \"$snippet\"")
                added++
            }
        }
        return lines.joinToString("\n")
    }

    private fun persist(context: Context, list: List<CapturedNotification>) {
        val arr = JSONArray()
        list.forEach { n ->
            arr.put(
                JSONObject()
                    .put("id", n.id)
                    .put("packageName", n.packageName)
                    .put("appLabel", n.appLabel)
                    .put("appKey", n.appKey)
                    .put("senderTitle", n.senderTitle)
                    .put("messageText", n.messageText)
                    .put("timestampMs", n.timestampMs)
                    .put("needsReply", n.needsReply)
                    .put("isCommitmentOrReminder", n.isCommitmentOrReminder)
                    .put("handled", n.handled)
                    .put("wasAutoReplied", n.wasAutoReplied)
                    .put("lastReplyText", n.lastReplyText)
                    .put("autoReplyStatus", n.autoReplyStatus)
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, arr.toString())
            .apply()
    }
}
