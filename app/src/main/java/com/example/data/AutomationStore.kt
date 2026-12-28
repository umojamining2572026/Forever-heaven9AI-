package com.example.data

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class AutomationWorkflow(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val scheduleText: String,
    val steps: String,
    val enabled: Boolean = true,
    val requiresApproval: Boolean = true,
    val lastRunMs: Long = 0L,
    val lastStatus: String = "idle", // idle | ok | paused | error
)

data class AutomationLogItem(
    val id: String = UUID.randomUUID().toString(),
    val workflowTitle: String,
    val status: String,
    val detail: String,
    val timestampMs: Long = System.currentTimeMillis(),
) {
    fun formattedTime(): String =
        SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(timestampMs))
}

data class QuickNote(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val body: String,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Local Automation Engine & Quick Notes store for AI Dolphin.
 * Respects the Emergency Stop kill-switch and owner-approval requirements.
 */
object AutomationStore {
    private const val PREFS_NAME = "dolphin_automation_engine"
    private const val KEY_WORKFLOWS = "workflows_json"
    private const val KEY_LOGS = "logs_json"
    private const val KEY_NOTES = "quick_notes_json"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getWorkflows(context: Context): List<AutomationWorkflow> {
        val raw = prefs(context).getString(KEY_WORKFLOWS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val title = o.optString("title").trim()
                    if (title.isBlank()) continue
                    add(
                        AutomationWorkflow(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            title = title,
                            scheduleText = o.optString("scheduleText").trim(),
                            steps = o.optString("steps").trim(),
                            enabled = o.optBoolean("enabled", true),
                            requiresApproval = o.optBoolean("requiresApproval", true),
                            lastRunMs = o.optLong("lastRunMs", 0L),
                            lastStatus = o.optString("lastStatus").ifBlank { "idle" },
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addWorkflow(
        context: Context,
        title: String,
        scheduleText: String,
        steps: String,
        requiresApproval: Boolean,
    ): List<AutomationWorkflow> {
        if (title.isBlank()) return getWorkflows(context)
        val list = getWorkflows(context).toMutableList()
        list.add(
            0,
            AutomationWorkflow(
                title = title.trim().take(80),
                scheduleText = scheduleText.trim().ifBlank { "Daily" }.take(60),
                steps = steps.trim().take(280),
                requiresApproval = requiresApproval,
            )
        )
        saveWorkflows(context, list)
        return list
    }

    fun toggleWorkflow(context: Context, id: String): List<AutomationWorkflow> {
        val list = getWorkflows(context).map {
            if (it.id == id) it.copy(enabled = !it.enabled) else it
        }
        saveWorkflows(context, list)
        return list
    }

    fun markWorkflowRun(context: Context, id: String, status: String, detail: String): List<AutomationWorkflow> {
        var matchedTitle = "Workflow"
        val list = getWorkflows(context).map {
            if (it.id == id) {
                matchedTitle = it.title
                it.copy(lastRunMs = System.currentTimeMillis(), lastStatus = status)
            } else it
        }
        saveWorkflows(context, list)
        addLog(context, matchedTitle, status, detail)
        return list
    }

    fun deleteWorkflow(context: Context, id: String): List<AutomationWorkflow> {
        val list = getWorkflows(context).filterNot { it.id == id }
        saveWorkflows(context, list)
        return list
    }

    private fun saveWorkflows(context: Context, list: List<AutomationWorkflow>) {
        val arr = JSONArray()
        list.take(40).forEach { w ->
            arr.put(
                JSONObject().apply {
                    put("id", w.id)
                    put("title", w.title)
                    put("scheduleText", w.scheduleText)
                    put("steps", w.steps)
                    put("enabled", w.enabled)
                    put("requiresApproval", w.requiresApproval)
                    put("lastRunMs", w.lastRunMs)
                    put("lastStatus", w.lastStatus)
                }
            )
        }
        prefs(context).edit().putString(KEY_WORKFLOWS, arr.toString()).apply()
    }

    fun getLogs(context: Context): List<AutomationLogItem> {
        val raw = prefs(context).getString(KEY_LOGS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        AutomationLogItem(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            workflowTitle = o.optString("workflowTitle"),
                            status = o.optString("status"),
                            detail = o.optString("detail"),
                            timestampMs = o.optLong("timestampMs", 0L),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addLog(context: Context, title: String, status: String, detail: String) {
        val list = getLogs(context).toMutableList()
        list.add(0, AutomationLogItem(workflowTitle = title, status = status, detail = detail.take(200)))
        val arr = JSONArray()
        list.take(50).forEach { l ->
            arr.put(
                JSONObject().apply {
                    put("id", l.id)
                    put("workflowTitle", l.workflowTitle)
                    put("status", l.status)
                    put("detail", l.detail)
                    put("timestampMs", l.timestampMs)
                }
            )
        }
        prefs(context).edit().putString(KEY_LOGS, arr.toString()).apply()
    }

    // Personal Quick Notes
    fun getNotes(context: Context): List<QuickNote> {
        val raw = prefs(context).getString(KEY_NOTES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val title = o.optString("title").trim()
                    val body = o.optString("body").trim()
                    if (title.isBlank() && body.isBlank()) continue
                    add(
                        QuickNote(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            title = title.ifBlank { "Note" },
                            body = body,
                            updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis()),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addNote(context: Context, title: String, body: String): List<QuickNote> {
        if (title.isBlank() && body.isBlank()) return getNotes(context)
        val list = getNotes(context).toMutableList()
        list.add(0, QuickNote(title = title.trim().ifBlank { "Note" }.take(80), body = body.trim().take(600)))
        saveNotes(context, list)
        return list
    }

    fun deleteNote(context: Context, id: String): List<QuickNote> {
        val list = getNotes(context).filterNot { it.id == id }
        saveNotes(context, list)
        return list
    }

    private fun saveNotes(context: Context, list: List<QuickNote>) {
        val arr = JSONArray()
        list.take(100).forEach { n ->
            arr.put(
                JSONObject().apply {
                    put("id", n.id)
                    put("title", n.title)
                    put("body", n.body)
                    put("updatedAtMs", n.updatedAtMs)
                }
            )
        }
        prefs(context).edit().putString(KEY_NOTES, arr.toString()).apply()
    }
}
