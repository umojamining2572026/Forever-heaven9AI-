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
    private const val MAX_ITEMS = 120
    private const val AUTO_REPLY_COOLDOWN_MS = 4_000L

    private val _notifications = MutableStateFlow<List<CapturedNotification>>(emptyList())
    val notifications: StateFlow<List<CapturedNotification>> = _notifications.asStateFlow()

    private val _listenerConnected = MutableStateFlow(false)
    val listenerConnected: StateFlow<Boolean> = _listenerConnected.asStateFlow()

    private val _overlayRunning = MutableStateFlow(false)
    val overlayRunning: StateFlow<Boolean> = _overlayRunning.asStateFlow()

    private const val TAG = "DolphinNotifStore"
    private val replyHandles = ConcurrentHashMap<String, ReplyActionHandle>()
    private val lastAutoReplyBySender = ConcurrentHashMap<String, Long>()
    private val inFlightAutoReplyBySender = ConcurrentHashMap<String, Boolean>()

    fun setListenerConnected(connected: Boolean) {
        _listenerConnected.value = connected
    }

    fun setOverlayRunning(running: Boolean) {
        _overlayRunning.value = running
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
                CapturedNotification(
                    id = id,
                    packageName = obj.optString("packageName"),
                    appLabel = obj.optString("appLabel"),
                    appKey = obj.optString("appKey", "other"),
                    senderTitle = obj.optString("senderTitle"),
                    messageText = obj.optString("messageText"),
                    timestampMs = obj.optLong("timestampMs"),
                    needsReply = obj.optBoolean("needsReply"),
                    isCommitmentOrReminder = obj.optBoolean("isCommitmentOrReminder"),
                    handled = obj.optBoolean("handled"),
                    canDirectReply = replyHandles.containsKey(id),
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
        if (replyHandle != null) {
            replyHandles[item.id] = replyHandle
        }
        val storedItem = item.copy(canDirectReply = replyHandle != null || replyHandles.containsKey(item.id))
        val updated = (listOf(storedItem) + _notifications.value.filterNot {
            it.packageName == storedItem.packageName &&
                it.senderTitle == storedItem.senderTitle &&
                it.messageText == storedItem.messageText
        }).take(MAX_ITEMS)
        _notifications.value = updated
        persist(context, updated)
    }

    fun hasReplyHandle(id: String): Boolean = replyHandles.containsKey(id)

    fun tryBeginAutoReply(appKey: String, senderTitle: String): Boolean {
        val key = "$appKey::${senderTitle.lowercase().trim()}"
        val last = lastAutoReplyBySender[key] ?: 0L
        val now = System.currentTimeMillis()
        if (now - last < AUTO_REPLY_COOLDOWN_MS) return false
        return inFlightAutoReplyBySender.putIfAbsent(key, true) == null
    }

    fun finishAutoReply(appKey: String, senderTitle: String, succeeded: Boolean) {
        val key = "$appKey::${senderTitle.lowercase().trim()}"
        inFlightAutoReplyBySender.remove(key)
        if (succeeded) {
            lastAutoReplyBySender[key] = System.currentTimeMillis()
        }
    }

    fun canAutoReplySender(appKey: String, senderTitle: String): Boolean =
        tryBeginAutoReply(appKey, senderTitle)

    /**
     * Returns chronological conversation history (role to text) with a specific contact
     * so Dolphin AI replies consistently with past chats with that person.
     */
    fun getContactHistory(
        appKey: String,
        senderTitle: String,
        excludeId: String = "",
        maxTurns: Int = 6,
    ): List<Pair<String, String>> {
        val targetSender = senderTitle.lowercase().trim()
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
        return turns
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
        if (clean.isEmpty()) return false
        val handle = replyHandles[notificationId] ?: run {
            Log.w(TAG, "sendDirectReply: no reply handle for $notificationId")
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
            recordReplySent(context, notificationId, clean, autoReplied)
            Log.i(TAG, "sendDirectReply succeeded for $notificationId (auto=$autoReplied)")
            true
        }.onFailure { err ->
            Log.w(TAG, "sendDirectReply failed for $notificationId", err)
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
        val updated = _notifications.value.map {
            if (it.id == id) {
                it.copy(
                    handled = true,
                    wasAutoReplied = autoReplied || it.wasAutoReplied,
                    lastReplyText = replyText.take(240),
                    autoReplyStatus = statusLabel,
                )
            } else it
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
        _notifications.value = emptyList()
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
