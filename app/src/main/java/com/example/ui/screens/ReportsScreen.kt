package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.AgentTaskPlan
import com.example.ai.AgentTaskRunner
import com.example.ai.AgentTaskStatus
import com.example.ai.DocumentReportHelper
import com.example.ai.RenderBackendClient
import com.example.data.AutomationStore
import com.example.diagnostics.DiagnosticCheckResult
import com.example.diagnostics.OwnerDiagnosticsHelper
import com.example.ui.theme.Amber400
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.RogBorderBlue
import com.example.ui.theme.RogElectric
import com.example.ui.theme.RogGlassNavy
import com.example.ui.theme.RogGold
import com.example.ui.theme.RogSuccessGreen
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire500
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun ReportsScreen(
    backendClient: RenderBackendClient,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var plans by remember { mutableStateOf<List<AgentTaskPlan>>(emptyList()) }
    var diagnostics by remember { mutableStateOf<List<DiagnosticCheckResult>>(emptyList()) }
    var serverJobsSummary by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val automationLogs = remember(context) { AutomationStore.getLogs(context) }

    fun refreshAll() {
        loading = true
        scope.launch {
            plans = AgentTaskRunner.loadPlans(context)
            diagnostics = OwnerDiagnosticsHelper.runFullDiagnostics(context, backendClient.activeBaseUrl())
            if (backendClient.activeBaseUrl().startsWith("https://")) {
                runCatching {
                    backendClient.getJson("/api/jobs")
                }.onSuccess { raw ->
                    val root = runCatching { JSONObject(raw) }.getOrNull()
                    val arr = root?.optJSONArray("jobs")
                    val storageBackend = root?.optString("storageBackend").orEmpty()
                    val permanent = root?.optBoolean("permanentPersistence", false) == true
                    val note = root?.optString("persistenceNote").orEmpty()
                    val storageHeader = buildString {
                        if (storageBackend.isNotBlank()) {
                            append("Storage: $storageBackend (${if (permanent) "permanent" else "not guaranteed permanent"})")
                        }
                        if (note.isNotBlank()) {
                            if (isNotEmpty()) append("\n")
                            append(note)
                        }
                    }
                    serverJobsSummary = if (arr == null || arr.length() == 0) {
                        listOf(storageHeader, "Nta server jobs ziraboneka kuri Render.")
                            .filter { it.isNotBlank() }
                            .joinToString("\n\n")
                    } else {
                        buildString {
                            if (storageHeader.isNotBlank()) {
                                append(storageHeader)
                                append("\n\n")
                            }
                            for (i in 0 until minOf(arr.length(), 6)) {
                                val j = arr.optJSONObject(i) ?: continue
                                append("• ${j.optString("type")} [${j.optString("status")}] verified=${j.optBoolean("verified")}\n")
                                append("  ${j.optString("prompt").take(80)}\n")
                            }
                        }.trim()
                    }
                }.onFailure { err ->
                    serverJobsSummary = "Ntivyashoboye kubaza server jobs: ${err.localizedMessage}"
                }
            } else {
                serverJobsSummary = "Shiramwo Render Backend URL muri Settings kugira ubone background jobs."
            }
            loading = false
        }
    }

    LaunchedEffect(Unit) { refreshAll() }

    val completedCount = plans.count { it.overallStatus == AgentTaskStatus.COMPLETED }
    val failedCount = plans.count { it.overallStatus == AgentTaskStatus.FAILED }

    fun buildFullReportBody(): String = buildString {
        val now = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
        append("DOLPHIN AI 10 (ROG) - Full System & Agent Report\n")
        append("Generated: $now\n\n")
        append("SUMMARY\n")
        append("- Tracked Agent Plans: ${plans.size} (Completed: $completedCount, Failed: $failedCount)\n")
        append("- Automation Runs: ${automationLogs.size}\n")
        append("- Render Backend URL: ${backendClient.activeBaseUrl().ifBlank { "Not configured" }}\n\n")
        append("DIAGNOSTICS CHECKS\n")
        diagnostics.forEach { d ->
            append("- [${d.status.uppercase(Locale.US)}] ${d.name}: ${d.detail}\n")
        }
        append("\nRECENT AGENT PLANS\n")
        if (plans.isEmpty()) {
            append("- None yet.\n")
        } else {
            plans.take(10).forEach { p ->
                append("- [${p.overallStatus.name}] ${p.goal}\n")
            }
        }
        if (!serverJobsSummary.isNullOrBlank()) {
            append("\nSERVER JOBS\n$serverJobsSummary\n")
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF031130), Obsidian950, Color(0xFF020B24))))
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF051842))
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose, modifier = Modifier.testTag("reports_back")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Subira inyuma", tint = Color.White)
                }
                Icon(Icons.Rounded.Assessment, contentDescription = null, tint = RogElectric, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Reports & Analytics", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("ROG · Raporo n'Amakuru", fontSize = 10.sp, color = RogGold)
                }
                IconButton(onClick = { refreshAll() }, modifier = Modifier.testTag("reports_refresh")) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Subira urabe", tint = RogElectric)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.5.dp)
                    .background(Brush.horizontalGradient(listOf(Color.Transparent, RogElectric, RogGold, RogElectric, Color.Transparent)))
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // KPI Summary Row
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ReportKpiCard("Plans", plans.size.toString(), RogElectric, Modifier.weight(1f))
                    ReportKpiCard("Done", completedCount.toString(), RogSuccessGreen, Modifier.weight(1f))
                    ReportKpiCard("Failed", failedCount.toString(), if (failedCount > 0) Rose400 else RogGold, Modifier.weight(1f))
                }

                // Export PDF Report CTA
                Button(
                    onClick = {
                        DocumentReportHelper.exportPdfReport(
                            context = context,
                            title = "ROG System & Agent Report",
                            body = buildFullReportBody(),
                        ).onSuccess { pdf ->
                            statusMessage = "PDF yakozwe: ${pdf.name}"
                            DocumentReportHelper.shareReportPdf(context, pdf)
                        }.onFailure { err ->
                            statusMessage = "PDF error: ${err.localizedMessage}"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Sapphire500),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("reports_export_pdf_button"),
                ) {
                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Export Full PDF Report", fontWeight = FontWeight.Bold)
                }

                statusMessage?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = RogSuccessGreen)
                }

                if (loading) {
                    Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = RogElectric)
                    }
                }

                // Server Jobs
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = RogGlassNavy,
                    modifier = Modifier.fillMaxWidth().border(1.dp, RogBorderBlue.copy(alpha = 0.6f), RoundedCornerShape(16.dp)),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = RogElectric, modifier = Modifier.size(18.dp))
                            Text("Render Background Jobs", style = MaterialTheme.typography.titleSmall, color = Color.White)
                        }
                        Text(serverJobsSummary ?: "Loading...", style = MaterialTheme.typography.bodySmall, color = Color(0xFFD6E9FF))
                    }
                }

                // Diagnostics Checks
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = RogGlassNavy,
                    modifier = Modifier.fillMaxWidth().border(1.dp, RogBorderBlue.copy(alpha = 0.6f), RoundedCornerShape(16.dp)),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("System Diagnostics", style = MaterialTheme.typography.titleSmall, color = RogGold)
                        diagnostics.forEach { d ->
                            val iconColor = when (d.status) {
                                "ok" -> RogSuccessGreen
                                "error" -> Rose400
                                else -> Amber400
                            }
                            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(
                                    imageVector = if (d.status == "ok") Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = iconColor,
                                    modifier = Modifier.size(18.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(d.name, style = MaterialTheme.typography.labelMedium, color = Color.White)
                                    Text(d.detail, style = MaterialTheme.typography.labelSmall, color = Color(0xFFB4D3FF))
                                }
                            }
                        }
                    }
                }

                // Recent Agent Plans
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = RogGlassNavy,
                    modifier = Modifier.fillMaxWidth().border(1.dp, RogBorderBlue.copy(alpha = 0.6f), RoundedCornerShape(16.dp)),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Agent Task Reports", style = MaterialTheme.typography.titleSmall, color = RogElectric)
                        if (plans.isEmpty()) {
                            Text("Nta mirimo ya AI irabikwa. Bwira DOLPHIN AI 10 ikore igikorwa.", style = MaterialTheme.typography.bodySmall, color = Color(0xFFB4D3FF))
                        } else {
                            plans.take(8).forEach { plan ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(
                                        imageVector = if (plan.overallStatus == AgentTaskStatus.COMPLETED) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = if (plan.overallStatus == AgentTaskStatus.COMPLETED) RogSuccessGreen else Amber400,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(plan.goal, style = MaterialTheme.typography.bodySmall, color = Color.White, maxLines = 2)
                                        Text("${plan.overallStatus.name} · ${plan.steps.size} steps", style = MaterialTheme.typography.labelSmall, color = RogGold)
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = { refreshAll() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("Subira usuzume vyose", color = RogElectric)
                }
            }
        }
    }
}

@Composable
private fun ReportKpiCard(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = RogGlassNavy,
        modifier = modifier.border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(14.dp)),
    ) {
        Column(modifier = Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, color = accent)
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color(0xFFD6E9FF))
        }
    }
}
