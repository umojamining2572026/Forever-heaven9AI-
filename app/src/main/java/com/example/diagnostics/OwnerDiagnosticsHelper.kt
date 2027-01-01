package com.example.diagnostics

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import androidx.core.content.ContextCompat
import com.example.agent.DolphinAccessibilityService
import com.example.ai.AgentTaskRunner
import com.example.ai.AgentTaskStatus
import com.example.auth.DolphinDeviceAdminReceiver
import com.example.overlay.DolphinNotificationStore
import com.example.overlay.DolphinPermissionsHelper
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class DeviceHealthSnapshot(
    val batteryPercent: Int,
    val isCharging: Boolean,
    val storageFreeGb: Double,
    val storageTotalGb: Double,
    val ramFreeMb: Long,
    val ramTotalMb: Long,
    val networkLabel: String,
    val androidVersion: String,
    val modelName: String,
)

data class PermissionAuditItem(
    val label: String,
    val granted: Boolean,
    val detail: String,
)

data class DiagnosticCheckResult(
    val name: String,
    val status: String, // ok | warn | error | unconfigured
    val detail: String,
)

/**
 * Real device health reader, permission auditor, and read-only connectivity checker.
 * Never modifies Firebase, GitHub, or Render configuration.
 */
object OwnerDiagnosticsHelper {

    fun readDeviceHealth(context: Context): DeviceHealthSnapshot {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100 / scale) else 0
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        val stat = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
        val freeBytes = stat?.availableBytes ?: 0L
        val totalBytes = stat?.totalBytes ?: 0L
        val gb = 1024.0 * 1024.0 * 1024.0

        val am = context.getSystemService(ActivityManager::class.java)
        val memInfo = ActivityManager.MemoryInfo()
        runCatching { am?.getMemoryInfo(memInfo) }

        val network = describeNetwork(context)
        return DeviceHealthSnapshot(
            batteryPercent = batteryPct,
            isCharging = charging,
            storageFreeGb = freeBytes / gb,
            storageTotalGb = totalBytes / gb,
            ramFreeMb = memInfo.availMem / (1024L * 1024L),
            ramTotalMb = memInfo.totalMem / (1024L * 1024L),
            networkLabel = network,
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            modelName = "${Build.MANUFACTURER} ${Build.MODEL}",
        )
    }

    private fun describeNetwork(context: Context): String {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return "Unknown"
        val net = cm.activeNetwork ?: return "Offline"
        val caps = cm.getNetworkCapabilities(net) ?: return "Offline"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi (Online)"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data (Online)"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet (Online)"
            else -> "Connected"
        }
    }

    fun auditPermissions(context: Context): List<PermissionAuditItem> {
        val notifGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val camGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val contactsGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val locationGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        return listOf(
            PermissionAuditItem(
                "Overlay (Display over apps)",
                DolphinPermissionsHelper.canDrawOverlays(context),
                "Akadirisha ka Dolphin kareremba hejuru y'izindi apps",
            ),
            PermissionAuditItem(
                "Notification Listener",
                DolphinPermissionsHelper.isNotificationListenerEnabled(context),
                "Gusoma no gusubiza ubutumwa bwa WhatsApp/Facebook",
            ),
            PermissionAuditItem(
                "Lock-Screen Guard (Device Admin)",
                DolphinDeviceAdminReceiver.isAdminActive(context),
                "Kumenya PIN mbi kuri lock screen ya telefone",
            ),
            PermissionAuditItem(
                "Camera (Visible Security Camera)",
                camGranted,
                "Ifoto igaragara kuri Security Challenge / Recorder",
            ),
            PermissionAuditItem(
                "Microphone (Voice Assistant)",
                micGranted,
                "Amategeko y'ijwi na Recorder",
            ),
            PermissionAuditItem(
                "Notifications",
                notifGranted,
                "Imenyekanisha ry'umutekano, planner na business",
            ),
            PermissionAuditItem(
                "Contacts",
                contactsGranted,
                "Guhamagara no kurondera izina rya contact",
            ),
            PermissionAuditItem(
                "Location (GPS)",
                locationGranted,
                "Kumenya aho ugiye hose n'inzira yawe kuri Satellite Map",
            ),
            PermissionAuditItem(
                "Modify System Settings",
                DolphinPermissionsHelper.canWriteSystemSettings(context),
                "Guhindura umuco wa skrini (Brightness)",
            ),
            PermissionAuditItem(
                "Accessibility (Dolphin Eyes & Hands)",
                DolphinAccessibilityService.isEnabledInSettings(context),
                "Gusoma ekrani, gufyonda buto, scroll n'ukwandika igihe ubisavye",
            ),
            PermissionAuditItem(
                "Battery Unrestricted",
                DolphinPermissionsHelper.isIgnoringBatteryOptimizations(context),
                "Kuguma ikora 24/7 itazimijwe",
            ),
        )
    }

    suspend fun runFullDiagnostics(
        context: Context,
        renderBaseUrl: String,
    ): List<DiagnosticCheckResult> = withContext(Dispatchers.IO) {
        val results = mutableListOf<DiagnosticCheckResult>()
        val health = readDeviceHealth(context)
        val perms = auditPermissions(context)
        val grantedCount = perms.count { it.granted }

        results.add(
            DiagnosticCheckResult(
                name = "Device Storage & RAM",
                status = if (health.storageFreeGb >= 1.5) "ok" else "warn",
                detail = String.format(
                    Locale.US,
                    "Storage: %.1f / %.1f GB free · RAM: %d / %d MB free · Battery: %d%%",
                    health.storageFreeGb,
                    health.storageTotalGb,
                    health.ramFreeMb,
                    health.ramTotalMb,
                    health.batteryPercent,
                ),
            )
        )

        results.add(
            DiagnosticCheckResult(
                name = "Permissions Audit",
                status = if (grantedCount >= 6) "ok" else "warn",
                detail = "$grantedCount / ${perms.size} permissions active",
            )
        )

        results.add(
            DiagnosticCheckResult(
                name = "Always-On Overlay Service",
                status = if (DolphinNotificationStore.overlayRunning.value) "ok" else "warn",
                detail = if (DolphinNotificationStore.overlayRunning.value) "Running" else "Not running right now",
            )
        )

        val cleanedUrl = renderBaseUrl.trim().trimEnd('/')
        if (cleanedUrl.isBlank()) {
            results.add(
                DiagnosticCheckResult(
                    name = "Render AI Backend",
                    status = "unconfigured",
                    detail = "RENDER_BACKEND_URL is empty. Add your Render HTTPS URL in Settings (local features still work offline).",
                )
            )
            results.add(
                DiagnosticCheckResult(
                    name = "Gemini / Facebook Status",
                    status = "unconfigured",
                    detail = "Cannot verify remotely until Render Backend URL is set.",
                )
            )
        } else {
            try {
                val url = URL("$cleanedUrl/health")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 7000
                    readTimeout = 7000
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText().orEmpty()
                conn.disconnect()
                if (code in 200..299) {
                    val json = runCatching { JSONObject(body) }.getOrNull()
                    val geminiOk = json?.optBoolean("geminiConfigured", false) == true
                    val fbOk = json?.optBoolean("facebookConfigured", false) == true
                    val model = json?.optString("textModel").orEmpty()
                    results.add(
                        DiagnosticCheckResult(
                            name = "Render AI Backend",
                            status = "ok",
                            detail = "HTTP $code · Online (model: ${model.ifBlank { "default" }})",
                        )
                    )
                    results.add(
                        DiagnosticCheckResult(
                            name = "Gemini Provider (via Render)",
                            status = if (geminiOk) "ok" else "warn",
                            detail = if (geminiOk) "GEMINI_API_KEY configured on Render" else "GEMINI_API_KEY missing on Render",
                        )
                    )
                    results.add(
                        DiagnosticCheckResult(
                            name = "Facebook Graph API (via Render)",
                            status = if (fbOk) "ok" else "unconfigured",
                            detail = if (fbOk) "Connected" else "FB_PAGE_ID / FB_ACCESS_TOKEN not set on Render",
                        )
                    )
                } else {
                    results.add(
                        DiagnosticCheckResult(
                            name = "Render AI Backend",
                            status = "error",
                            detail = "HTTP $code from $cleanedUrl/health",
                        )
                    )
                }
            } catch (e: Exception) {
                results.add(
                    DiagnosticCheckResult(
                        name = "Render AI Backend",
                        status = "error",
                        detail = e.localizedMessage ?: "Unreachable (offline or invalid URL)",
                    )
                )
            }
        }

        // Self-repair: inspect recorded crashes, repeated errors, and failed agent operations
        val issues = PerformanceMonitor.loadIssues(context)
        val crashCount = issues.filter { it.module.equals("Crash", ignoreCase = true) }.sumOf { it.count }
        results.add(
            DiagnosticCheckResult(
                name = "Self-Repair · Crashes & Module Errors",
                status = when {
                    crashCount > 0 -> "error"
                    issues.isNotEmpty() -> "warn"
                    else -> "ok"
                },
                detail = when {
                    crashCount > 0 -> "$crashCount crash(es) recorded. Latest: ${issues.firstOrNull()?.message.orEmpty().take(120)}. Review logs before authorizing repairs."
                    issues.isNotEmpty() -> "${issues.size} module issue(s) recorded. Latest: ${issues.first().module} — ${issues.first().message.take(100)}"
                    else -> "No crashes or module errors recorded."
                },
            )
        )

        val savedPlans = AgentTaskRunner.loadPlans(context)
        val failedPlans = savedPlans.count { it.overallStatus == AgentTaskStatus.FAILED }
        results.add(
            DiagnosticCheckResult(
                name = "Autonomous Agent Task Health",
                status = if (failedPlans == 0) "ok" else "warn",
                detail = if (failedPlans == 0) {
                    "${savedPlans.size} tracked task(s) — no failed operations."
                } else {
                    "$failedPlans failed task(s) out of ${savedPlans.size}. Open Tasks to inspect errors or retry."
                },
            )
        )

        // Honest status for external integrations managed outside this Android binary
        results.add(
            DiagnosticCheckResult(
                name = "Firebase, GitHub & Render Status",
                status = "warn",
                detail = "Active mode: Render HTTPS + Local Room DB (owner choice). Firebase SDK is not linked in this build; GitHub workflow is configured for DOLPHIN AI 10 APK builds.",
            )
        )

        results
    }

    data class CacheScanReport(
        val cacheBytes: Long,
        val cacheFileCount: Int,
        val ramFreeMb: Long,
        val ramTotalMb: Long,
        val storageFreeGb: Double,
        val storageTotalGb: Double,
    )

    data class CacheCleanResult(
        val freedBytes: Long,
        val deletedFiles: Int,
        val ramBeforeFreeMb: Long,
        val ramAfterFreeMb: Long,
        val ramTotalMb: Long,
        val remainingCacheBytes: Long,
    )

    suspend fun scanAppCacheAndRam(context: Context): CacheScanReport = withContext(Dispatchers.IO) {
        val health = readDeviceHealth(context)
        val targets = cleanableDirectories(context)
        var bytes = 0L
        var files = 0
        targets.forEach { dir ->
            val (b, c) = measureDir(dir)
            bytes += b
            files += c
        }
        CacheScanReport(
            cacheBytes = bytes,
            cacheFileCount = files,
            ramFreeMb = health.ramFreeMb,
            ramTotalMb = health.ramTotalMb,
            storageFreeGb = health.storageFreeGb,
            storageTotalGb = health.storageTotalGb,
        )
    }

    suspend fun cleanAppCacheAndFreeRam(context: Context): CacheCleanResult = withContext(Dispatchers.IO) {
        val beforeHealth = readDeviceHealth(context)
        val targets = cleanableDirectories(context)
        var freedBytes = 0L
        var deletedFiles = 0

        targets.forEach { dir ->
            val (b, c) = deleteDirContents(dir)
            freedBytes += b
            deletedFiles += c
        }

        // Politely ask ART to collect unreferenced objects inside Dolphin's own heap
        runCatching { Runtime.getRuntime().gc() }
        val afterHealth = readDeviceHealth(context)
        var remaining = 0L
        targets.forEach { remaining += measureDir(it).first }

        CacheCleanResult(
            freedBytes = freedBytes,
            deletedFiles = deletedFiles,
            ramBeforeFreeMb = beforeHealth.ramFreeMb,
            ramAfterFreeMb = afterHealth.ramFreeMb,
            ramTotalMb = afterHealth.ramTotalMb,
            remainingCacheBytes = remaining,
        )
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", safe / (1024.0 * 1024.0))
            safe >= 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            else -> "$safe B"
        }
    }

    private fun cleanableDirectories(context: Context): List<java.io.File> {
        val appContext = context.applicationContext
        val list = mutableListOf<java.io.File>()
        list.add(appContext.cacheDir)
        appContext.externalCacheDir?.let { list.add(it) }
        val tempDir = java.io.File(appContext.filesDir, "temp")
        if (tempDir.exists()) list.add(tempDir)
        return list.filter { it.exists() }
    }

    private fun measureDir(dir: java.io.File): Pair<Long, Int> {
        var total = 0L
        var count = 0
        dir.listFiles()?.forEach { child ->
            if (child.isDirectory) {
                val (b, c) = measureDir(child)
                total += b
                count += c
            } else {
                total += child.length()
                count += 1
            }
        }
        return total to count
    }

    private fun deleteDirContents(dir: java.io.File): Pair<Long, Int> {
        var freed = 0L
        var count = 0
        dir.listFiles()?.forEach { child ->
            if (child.isDirectory) {
                val (b, c) = deleteDirContents(child)
                freed += b
                count += c
                if (child.listFiles().isNullOrEmpty()) {
                    runCatching { child.delete() }
                }
            } else {
                val size = child.length()
                if (runCatching { child.delete() }.getOrDefault(false)) {
                    freed += size
                    count += 1
                }
            }
        }
        return freed to count
    }
}
