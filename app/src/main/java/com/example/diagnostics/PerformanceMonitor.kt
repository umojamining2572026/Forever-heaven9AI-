package com.example.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import com.example.ai.AiResponseCache
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

data class RecordedModuleIssue(
    val module: String,
    val message: String,
    val timestampMs: Long,
    val count: Int = 1,
)

data class PerformanceSnapshot(
    val startupMs: Long,
    val lastFirstTokenMs: Long,
    val avgFirstTokenMs: Long,
    val lastTotalLatencyMs: Long,
    val avgTotalLatencyMs: Long,
    val lastModelUsed: String,
    val totalAiRequests: Int,
    val streamedRequests: Int,
    val networkFailures: Int,
    val retriesCount: Int,
    val cacheHits: Int,
    val cacheMisses: Int,
    val cacheEntries: Int,
    val avgDbQueryMs: Long,
    val appHeapUsedMb: Long,
    val appHeapMaxMb: Long,
    val deviceRamAvailMb: Long,
    val issues: List<RecordedModuleIssue>,
    val recommendations: List<String>,
)

/**
 * Real performance benchmarking & controlled self-diagnostics monitor.
 * Records only genuine runtime measurements — never fabricates metrics or modifies security rules.
 */
object PerformanceMonitor {
    private const val PREFS_NAME = "dolphin_perf_telemetry"
    private const val KEY_ISSUES_JSON = "module_issues_json"
    private const val KEY_START_MS = "last_startup_ms"

    private val lock = Any()
    private var appCreateClockMs: Long = 0L
    private var startupDurationMs: Long = 0L

    private var lastTtftMs: Long = 0L
    private var ttftSamples = ArrayDeque<Long>()
    private var lastTotalMs: Long = 0L
    private var totalSamples = ArrayDeque<Long>()
    private var dbSamples = ArrayDeque<Long>()

    private var lastModel: String = "N/A"
    private var totalRequests: Int = 0
    private var streamedRequests: Int = 0
    private var networkFailures: Int = 0
    private var retries: Int = 0

    fun markAppCreateStart() {
        appCreateClockMs = SystemClock.elapsedRealtime()
    }

    fun markFirstFrameReady(context: Context) {
        if (appCreateClockMs > 0L && startupDurationMs == 0L) {
            startupDurationMs = (SystemClock.elapsedRealtime() - appCreateClockMs).coerceAtLeast(1L)
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_START_MS, startupDurationMs)
                .apply()
        }
    }

    fun recordAiRequest(
        modelUsed: String,
        firstTokenMs: Long,
        totalMs: Long,
        streamed: Boolean,
        failed: Boolean = false,
        retried: Boolean = false,
    ) = synchronized(lock) {
        totalRequests += 1
        if (streamed) streamedRequests += 1
        if (failed) networkFailures += 1
        if (retried) retries += 1
        if (modelUsed.isNotBlank()) lastModel = modelUsed
        if (firstTokenMs > 0L) {
            lastTtftMs = firstTokenMs
            ttftSamples.addLast(firstTokenMs)
            while (ttftSamples.size > 25) ttftSamples.removeFirst()
        }
        if (totalMs > 0L) {
            lastTotalMs = totalMs
            totalSamples.addLast(totalMs)
            while (totalSamples.size > 25) totalSamples.removeFirst()
        }
    }

    fun recordRetry() = synchronized(lock) {
        retries += 1
    }

    fun recordNetworkFailure() = synchronized(lock) {
        networkFailures += 1
    }

    fun recordDbLatency(durationMs: Long) = synchronized(lock) {
        if (durationMs >= 0L) {
            dbSamples.addLast(durationMs)
            while (dbSamples.size > 30) dbSamples.removeFirst()
        }
    }

    fun recordModuleIssue(context: Context, module: String, message: String) {
        val cleanMsg = message.trim().take(200)
        if (cleanMsg.isBlank()) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = loadIssues(context).toMutableList()
        val matchIdx = existing.indexOfFirst { it.module == module && it.message == cleanMsg }
        if (matchIdx >= 0) {
            val prev = existing.removeAt(matchIdx)
            existing.add(0, prev.copy(timestampMs = System.currentTimeMillis(), count = prev.count + 1))
        } else {
            existing.add(0, RecordedModuleIssue(module = module, message = cleanMsg, timestampMs = System.currentTimeMillis(), count = 1))
        }
        val arr = JSONArray()
        existing.take(30).forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("module", item.module)
                    put("message", item.message)
                    put("timestampMs", item.timestampMs)
                    put("count", item.count)
                }
            )
        }
        prefs.edit().putString(KEY_ISSUES_JSON, arr.toString()).apply()
    }

    fun clearIssues(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().remove(KEY_ISSUES_JSON).apply()
    }

    fun loadIssues(context: Context): List<RecordedModuleIssue> {
        val raw = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ISSUES_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        RecordedModuleIssue(
                            module = o.optString("module").ifBlank { "System" },
                            message = o.optString("message"),
                            timestampMs = o.optLong("timestampMs", 0L),
                            count = o.optInt("count", 1),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun snapshot(context: Context): PerformanceSnapshot {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedStartup = if (startupDurationMs > 0L) startupDurationMs else prefs.getLong(KEY_START_MS, 0L)
        val runtime = Runtime.getRuntime()
        val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)
        val maxMb = runtime.maxMemory() / (1024L * 1024L)
        val am = context.getSystemService(ActivityManager::class.java)
        val memInfo = ActivityManager.MemoryInfo()
        runCatching { am?.getMemoryInfo(memInfo) }
        val issues = loadIssues(context)

        val snapshotCopy = synchronized(lock) {
            val avgTtft = if (ttftSamples.isEmpty()) 0L else ttftSamples.sum() / ttftSamples.size
            val avgTotal = if (totalSamples.isEmpty()) 0L else totalSamples.sum() / totalSamples.size
            val avgDb = if (dbSamples.isEmpty()) 0L else dbSamples.sum() / dbSamples.size
            arrayOf(avgTtft, avgTotal, avgDb)
        }

        val recs = buildList {
            if (networkFailures >= 2) {
                add("Umuhora wagarukanye amakosa $networkFailures. Suzuma internet canke Render Backend URL muri Settings.")
            }
            if (snapshotCopy[1] > 8000L) {
                add("Inyishu za AI ziraramba (${snapshotCopy[1]} ms). Guma ukoresha Auto-Route kugira ibibazo vyoroshe bikoreshe Flash-Lite.")
            }
            issues.filter { it.count >= 2 }.take(2).forEach {
                add("Ikosa risubirwamwo muri ${it.module} (${it.count}x): ${it.message.take(90)}")
            }
            if (isEmpty()) {
                add("Nta kosa ridasanzwe ryabonetse kugeza ubu.")
            }
        }

        return synchronized(lock) {
            PerformanceSnapshot(
                startupMs = savedStartup,
                lastFirstTokenMs = lastTtftMs,
                avgFirstTokenMs = snapshotCopy[0],
                lastTotalLatencyMs = lastTotalMs,
                avgTotalLatencyMs = snapshotCopy[1],
                lastModelUsed = lastModel,
                totalAiRequests = totalRequests,
                streamedRequests = streamedRequests,
                networkFailures = networkFailures,
                retriesCount = retries,
                cacheHits = AiResponseCache.hits,
                cacheMisses = AiResponseCache.misses,
                cacheEntries = AiResponseCache.size(),
                avgDbQueryMs = snapshotCopy[2],
                appHeapUsedMb = usedMb,
                appHeapMaxMb = maxMb,
                deviceRamAvailMb = memInfo.availMem / (1024L * 1024L),
                issues = issues,
                recommendations = recs,
            )
        }
    }

    fun formatTimestamp(ms: Long): String {
        if (ms <= 0L) return ""
        return SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(ms))
    }
}
