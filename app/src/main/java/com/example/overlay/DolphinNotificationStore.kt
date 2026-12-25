package com.example.overlay

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class CapturedNotification(
    val id: String,
    val packageName: String,
    val appLabel: String,
    val senderTitle: String,
    val messageText: String,
    val timestampMs: Long,
    val needsReply: Boolean,
    val isCommitmentOrReminder: Boolean,
    val handled: Boolean = false,
)

object DolphinNotificationStore {
    private const val PREFS_NAME = "dolphin_notifications_store"
    private const val KEY_ITEMS = "items_json"
    private const val MAX_ITEMS = 40

    private val _notifications = MutableStateFlow<List<CapturedNotification>>(emptyList())
    val notifications: StateFlow<List<CapturedNotification>> = _notifications.asStateFlow()

    private val _listenerConnected = MutableStateFlow(false)
    val listenerConnected: StateFlow<Boolean> = _listenerConnected.asStateFlow()

    private val _overlayRunning = MutableStateFlow(false)
    val overlayRunning: StateFlow<Boolean> = _overlayRunning.asStateFlow()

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
                CapturedNotification(
                    id = obj.optString("id"),
                    packageName = obj.optString("packageName"),
                    appLabel = obj.optString("appLabel"),
                    senderTitle = obj.optString("senderTitle"),
                    messageText = obj.optString("messageText"),
                    timestampMs = obj.optLong("timestampMs"),
                    needsReply = obj.optBoolean("needsReply"),
                    isCommitmentOrReminder = obj.optBoolean("isCommitmentOrReminder"),
                    handled = obj.optBoolean("handled"),
                )
            }
        }.getOrDefault(emptyList())
        _notifications.value = list
    }

    fun record(context: Context, item: CapturedNotification) {
        hydrate(context)
        val updated = (listOf(item) + _notifications.value.filterNot {
            it.packageName == item.packageName &&
                it.senderTitle == item.senderTitle &&
                it.messageText == item.messageText
        }).take(MAX_ITEMS)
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
                    .put("senderTitle", n.senderTitle)
                    .put("messageText", n.messageText)
                    .put("timestampMs", n.timestampMs)
                    .put("needsReply", n.needsReply)
                    .put("isCommitmentOrReminder", n.isCommitmentOrReminder)
                    .put("handled", n.handled)
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, arr.toString())
            .apply()
    }
}
