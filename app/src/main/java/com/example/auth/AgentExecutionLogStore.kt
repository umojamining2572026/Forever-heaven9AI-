package com.example.auth

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class AgentExecutionLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val taskId: String,
    val stepTitle: String,
    val toolId: String,
    val permissionState: String,
    val confirmationState: String,
    val outcome: String,
    val detail: String,
)

/**
 * Persistent audit trail for autonomous agent actions, permission checks,
 * destructive/publish confirmations, recoveries, and tool execution outcomes.
 * Sensitive detail payloads are encrypted via SecurityCryptoHelper (AES-256-GCM).
 */
object AgentExecutionLogStore {
    private const val PREFS_NAME = "dolphin_agent_execution_logs"
    private const val KEY_LOGS_ENC = "execution_logs_enc_v1"
    private const val MAX_ENTRIES = 120
    private val lock = Any()

    fun append(
        context: Context,
        taskId: String,
        stepTitle: String,
        toolId: String,
        permissionState: String,
        confirmationState: String,
        outcome: String,
        detail: String,
    ): AgentExecutionLogEntry = synchronized(lock) {
        val entry = AgentExecutionLogEntry(
            taskId = taskId.ifBlank { "direct" },
            stepTitle = stepTitle.trim().take(120),
            toolId = toolId.trim().take(64),
            permissionState = permissionState.trim().take(48),
            confirmationState = confirmationState.trim().take(48),
            outcome = outcome.trim().take(48),
            detail = detail.trim().take(280),
        )
        val updated = (listOf(entry) + loadAll(context)).take(MAX_ENTRIES)
        saveAll(context, updated)
        entry
    }

    fun loadAll(context: Context): List<AgentExecutionLogEntry> = synchronized(lock) {
        val rawStored = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LOGS_ENC, null)
            ?: return emptyList()

        val decrypted = SecurityCryptoHelper.decrypt(rawStored)
        val jsonText = decrypted.ifBlank { rawStored }
        runCatching {
            val arr = JSONArray(jsonText)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        AgentExecutionLogEntry(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            timestampMs = o.optLong("timestampMs", 0L),
                            taskId = o.optString("taskId"),
                            stepTitle = o.optString("stepTitle"),
                            toolId = o.optString("toolId"),
                            permissionState = o.optString("permissionState"),
                            confirmationState = o.optString("confirmationState"),
                            outcome = o.optString("outcome"),
                            detail = o.optString("detail"),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun loadForTask(context: Context, taskId: String): List<AgentExecutionLogEntry> =
        loadAll(context).filter { it.taskId == taskId }

    fun clearAll(context: Context) = synchronized(lock) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_LOGS_ENC)
            .apply()
    }

    fun exportAsPrettyText(context: Context, limit: Int = 40): String {
        val logs = loadAll(context).take(limit)
        if (logs.isEmpty()) return "Nta bikorwa vy'umutekano birabikwa muri log."
        val fmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault())
        return logs.joinToString("\n") { e ->
            "[${fmt.format(Date(e.timestampMs))}] ${e.toolId} · ${e.outcome} · perm=${e.permissionState} · conf=${e.confirmationState} — ${e.stepTitle}: ${e.detail}"
        }
    }

    private fun saveAll(context: Context, entries: List<AgentExecutionLogEntry>) {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("timestampMs", e.timestampMs)
                    put("taskId", e.taskId)
                    put("stepTitle", e.stepTitle)
                    put("toolId", e.toolId)
                    put("permissionState", e.permissionState)
                    put("confirmationState", e.confirmationState)
                    put("outcome", e.outcome)
                    put("detail", e.detail)
                }
            )
        }
        val encrypted = SecurityCryptoHelper.encrypt(arr.toString())
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LOGS_ENC, encrypted)
            .apply()
    }
}
