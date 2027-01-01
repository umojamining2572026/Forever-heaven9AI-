package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ai.DocumentReportHelper
import com.example.ai.PickedDocumentPayload
import com.example.ai.RenderBackendClient
import com.example.auth.IntruderGuardStore
import com.example.data.AutomationStore
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire900
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun OwnerAutomationSection(
    backendClient: RenderBackendClient,
    appLanguage: String,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Automation workflows
    var workflows by remember { mutableStateOf(AutomationStore.getWorkflows(context)) }
    var logs by remember { mutableStateOf(AutomationStore.getLogs(context)) }
    var wfTitle by remember { mutableStateOf("") }
    var wfSchedule by remember { mutableStateOf("08:00 buri munsi") }
    var wfSteps by remember { mutableStateOf("") }
    var wfApproval by remember { mutableStateOf(true) }

    // Trusted devices & remote session revocation
    var trustedDevices by remember { mutableStateOf(IntruderGuardStore.getTrustedDevices(context)) }
    var deviceName by remember { mutableStateOf("") }
    var deviceRole by remember { mutableStateOf("Owner Device") }

    // Document intelligence (TXT / CSV / JSON / PDF / Images)
    var docText by remember { mutableStateOf("") }
    var docTask by remember { mutableStateOf("summarize") }
    var attachedDoc by remember { mutableStateOf<PickedDocumentPayload?>(null) }
    var docResult by remember { mutableStateOf<String?>(null) }
    var docVerified by remember { mutableStateOf<Boolean?>(null) }
    var docBusy by remember { mutableStateOf(false) }

    // Web Search & Background Server Jobs
    var searchQuery by remember { mutableStateOf("") }
    var searchBusy by remember { mutableStateOf(false) }
    var searchResultsText by remember { mutableStateOf<String?>(null) }
    var bgJobStatus by remember { mutableStateOf<String?>(null) }
    var bgJobBusy by remember { mutableStateOf(false) }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            DocumentReportHelper.readDocument(context, uri)
                .onSuccess { picked ->
                    attachedDoc = picked
                    if (!picked.isBinaryAttachment) {
                        docText = picked.textContent
                    }
                    onMessage("File yasomwe: ${picked.fileName} (${picked.sizeBytes / 1024} KB).")
                }
                .onFailure { err ->
                    onMessage(err.localizedMessage ?: "Hitamwo PDF, ifoto canke TXT/CSV/JSON.")
                }
        }
    }

    // Communication quick actions
    var commTarget by remember { mutableStateOf("") }
    var commMessage by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Automation Engine
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, Emerald400.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.AutoMode, contentDescription = null, tint = Emerald400)
                    Text("Automation Engine & Workflows", style = MaterialTheme.typography.titleSmall)
                }
                OutlinedTextField(value = wfTitle, onValueChange = { wfTitle = it }, label = { Text("Izina rya workflow") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = wfSchedule, onValueChange = { wfSchedule = it }, label = { Text("Igihe / Trigger") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = wfSteps, onValueChange = { wfSteps = it }, label = { Text("Intambwe (steps)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Saba uruhusha rwa Bosi imbere yo gukora", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Switch(checked = wfApproval, onCheckedChange = { wfApproval = it })
                }
                Button(
                    onClick = {
                        workflows = AutomationStore.addWorkflow(context, wfTitle, wfSchedule, wfSteps, wfApproval)
                        wfTitle = ""; wfSteps = ""
                        onMessage("Workflow yongeweko!")
                    },
                    enabled = wfTitle.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("automation_add_button"),
                ) { Text("Kora Workflow", color = Cyan400) }

                workflows.forEach { w ->
                    Surface(shape = RoundedCornerShape(10.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(w.title, style = MaterialTheme.typography.labelLarge)
                                    Text("${w.scheduleText} · Status: ${w.lastStatus}", style = MaterialTheme.typography.labelSmall, color = Cyan400)
                                }
                                Switch(checked = w.enabled, onCheckedChange = { workflows = AutomationStore.toggleWorkflow(context, w.id) })
                            }
                            if (w.steps.isNotBlank()) Text(w.steps, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        if (IntruderGuardStore.isEmergencyStopActive(context)) {
                                            workflows = AutomationStore.markWorkflowRun(context, w.id, "paused", "Emergency Stop active")
                                            onMessage("Emergency Stop iracanye — hagarika mbere yo kuyikoresha.")
                                        } else {
                                            workflows = AutomationStore.markWorkflowRun(context, w.id, "ok", "Workflow executed manually")
                                            onMessage("Workflow '${w.title}' yarakozwe.")
                                        }
                                        logs = AutomationStore.getLogs(context)
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Kora Ubu")
                                }
                                IconButton(onClick = { workflows = AutomationStore.deleteWorkflow(context, w.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Siba", tint = Rose400, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
                if (logs.isNotEmpty()) {
                    Text("Amateka (History):", style = MaterialTheme.typography.labelMedium, color = Amber400)
                    logs.take(4).forEach { l ->
                        Text("${l.formattedTime()} · ${l.workflowTitle} [${l.status}] — ${l.detail}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // Document Intelligence (PDF / Images / TXT / CSV / JSON + PDF Report Export)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, Cyan400.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Description, contentDescription = null, tint = Cyan400)
                    Text("PDF & Document Intelligence", style = MaterialTheme.typography.titleSmall)
                }
                OutlinedButton(
                    onClick = { docPicker.launch(arrayOf("application/pdf", "image/*", "text/*", "application/json")) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("doc_pick_button"),
                ) { Text("Hitamwo File (PDF / Ifoto / TXT / CSV / JSON)") }
                attachedDoc?.let { picked ->
                    Text(
                        text = "Yatoranyijwe: ${picked.fileName} (${picked.mimeType}, ${picked.sizeBytes / 1024} KB)",
                        style = MaterialTheme.typography.labelSmall,
                        color = Emerald400,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("summarize" to "Fupika", "report" to "Report", "extract" to "Kuramo", "translate" to "Hindura").forEach { (key, label) ->
                        FilterChip(
                            selected = docTask == key,
                            onClick = { docTask = key },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                OutlinedTextField(
                    value = docText,
                    onValueChange = { docText = it },
                    label = { Text("Canke wandike/paste inyandiko hano") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        docBusy = true
                        docResult = null
                        docVerified = null
                        scope.launch {
                            runCatching {
                                val payload = JSONObject().apply {
                                    if (docText.isNotBlank()) put("text", docText.take(16000))
                                    attachedDoc?.let { picked ->
                                        put("fileName", picked.fileName)
                                        put("mimeType", picked.mimeType)
                                        if (picked.isBinaryAttachment) put("fileBase64", picked.fileBase64)
                                    }
                                    put("task", docTask)
                                    put("language", appLanguage)
                                }
                                backendClient.postJson(
                                    endpointPath = "/api/document/analyze",
                                    payload = payload,
                                    readTimeoutMs = 55_000,
                                )
                            }.onSuccess { raw ->
                                val json = runCatching { JSONObject(raw) }.getOrNull()
                                docResult = json?.optString("result").orEmpty().ifBlank { raw }
                                docVerified = json?.optBoolean("verified", false)
                            }.onFailure { err ->
                                docVerified = false
                                docResult = "Ntivyashoboye gusuzuma kuri Render: ${err.localizedMessage ?: "Banza ushiremwo Render Backend URL muri Settings."}"
                            }
                            docBusy = false
                        }
                    },
                    enabled = (docText.isNotBlank() || attachedDoc != null) && !docBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("doc_analyze_button"),
                ) {
                    if (docBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Cyan400)
                    } else {
                        Text("Suzuma & Kora Report (AI)", color = Cyan400)
                    }
                }
                if (!docResult.isNullOrBlank()) {
                    Surface(shape = RoundedCornerShape(10.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            docVerified?.let { ok ->
                                Text(
                                    text = if (ok) "Verified result ✓" else "Unverified / error",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (ok) Emerald400 else Amber400,
                                )
                            }
                            Text(docResult.orEmpty(), style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(
                                onClick = {
                                    DocumentReportHelper.exportPdfReport(
                                        context = context,
                                        title = attachedDoc?.fileName ?: "AI Report ($docTask)",
                                        body = docResult.orEmpty(),
                                    ).onSuccess { pdfFile ->
                                        onMessage("PDF Report yakozwe: ${pdfFile.name}")
                                        DocumentReportHelper.shareReportPdf(context, pdfFile)
                                    }.onFailure { err ->
                                        onMessage("PDF error: ${err.localizedMessage}")
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("doc_export_pdf_button"),
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Bika & Sangira PDF Report")
                            }
                        }
                    }
                }
            }
        }

        // Web Search & Background Server Tasks (with completion notification)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, Emerald400.copy(alpha = 0.4f), RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Public, contentDescription = null, tint = Cyan400)
                    Text("Web Search & Background Server Tasks", style = MaterialTheme.typography.titleSmall)
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Rondera kuri internet canke umugambi wa server...") },
                    minLines = 1,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("web_search_input"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            searchBusy = true
                            searchResultsText = null
                            scope.launch {
                                runCatching {
                                    backendClient.postJson(
                                        endpointPath = "/api/search",
                                        payload = JSONObject().apply {
                                            put("query", searchQuery.trim())
                                            put("limit", 5)
                                        },
                                    )
                                }.onSuccess { raw ->
                                    val json = runCatching { JSONObject(raw) }.getOrNull()
                                    val arr = json?.optJSONArray("results")
                                    if (arr == null || arr.length() == 0) {
                                        searchResultsText = "Nta makuru yabonetse kuri: $searchQuery"
                                    } else {
                                        val sb = StringBuilder()
                                        for (i in 0 until arr.length()) {
                                            val item = arr.optJSONObject(i) ?: continue
                                            sb.append("${i + 1}. ${item.optString("title")} (${item.optString("source")})\n")
                                            val sn = item.optString("snippet")
                                            if (sn.isNotBlank()) sb.append("   $sn\n")
                                            sb.append("   ${item.optString("url")}\n\n")
                                        }
                                        searchResultsText = sb.toString().trim()
                                    }
                                }.onFailure { err ->
                                    searchResultsText = "Web search yanze: ${err.localizedMessage ?: "Suzuma Render Backend URL muri Settings."}"
                                }
                                searchBusy = false
                            }
                        },
                        enabled = searchQuery.isNotBlank() && !searchBusy,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("web_search_button"),
                    ) {
                        if (searchBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Cyan400)
                        } else {
                            Text("Rondera")
                        }
                    }
                    Button(
                        onClick = {
                            bgJobBusy = true
                            bgJobStatus = "Birarungitswe kuri server..."
                            scope.launch {
                                runCatching {
                                    backendClient.postJson(
                                        endpointPath = "/api/jobs",
                                        payload = JSONObject().apply {
                                            put("prompt", searchQuery.trim())
                                            put("type", "web_research")
                                            put("language", appLanguage)
                                        },
                                    )
                                }.onSuccess { createdRaw ->
                                    val jobId = runCatching {
                                        JSONObject(createdRaw).optJSONObject("job")?.optString("id").orEmpty()
                                    }.getOrDefault("")
                                    if (jobId.isBlank()) {
                                        bgJobStatus = "Server ntiyatanze job ID."
                                    } else {
                                        bgJobStatus = "Job $jobId iriko irakora kuri server..."
                                        var finished = false
                                        for (attempt in 1..20) {
                                            delay(2000L)
                                            val pollRaw = runCatching {
                                                backendClient.getJson("/api/jobs/$jobId")
                                            }.getOrNull() ?: continue
                                            val jobObj = runCatching { JSONObject(pollRaw).optJSONObject("job") }.getOrNull() ?: continue
                                            val status = jobObj.optString("status")
                                            if (status == "completed" || status == "failed") {
                                                val resultText = jobObj.optString("result").ifBlank { jobObj.optString("error") }
                                                val verified = jobObj.optBoolean("verified", false)
                                                bgJobStatus = if (status == "completed") "Yarangiye (verified=$verified)" else "Yanse: ${jobObj.optString("error")}"
                                                searchResultsText = resultText
                                                DocumentReportHelper.notifyJobCompleted(
                                                    context = context,
                                                    title = if (status == "completed") "DOLPHIN AI 10 · Task Yarangiye" else "DOLPHIN AI 10 · Task Yanse",
                                                    summary = resultText.ifBlank { bgJobStatus.orEmpty() },
                                                )
                                                finished = true
                                                break
                                            }
                                        }
                                        if (!finished) {
                                            bgJobStatus = "Job $jobId iracabandanya kuri server."
                                        }
                                    }
                                }.onFailure { err ->
                                    bgJobStatus = "Job yanze: ${err.localizedMessage ?: "Suzuma Render Backend URL."}"
                                }
                                bgJobBusy = false
                            }
                        },
                        enabled = searchQuery.isNotBlank() && !bgJobBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("bg_job_start_button"),
                    ) {
                        if (bgJobBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Cyan400)
                        } else {
                            Text("Server Task", color = Cyan400)
                        }
                    }
                }
                bgJobStatus?.let { st ->
                    Text(st, style = MaterialTheme.typography.labelSmall, color = Cyan400)
                }
                searchResultsText?.let { resText ->
                    Surface(shape = RoundedCornerShape(10.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(resText, style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(
                                onClick = {
                                    DocumentReportHelper.exportPdfReport(
                                        context = context,
                                        title = searchQuery.take(36).ifBlank { "Research Report" },
                                        body = resText,
                                    ).onSuccess { pdf ->
                                        DocumentReportHelper.shareReportPdf(context, pdf)
                                    }.onFailure { err ->
                                        onMessage("PDF error: ${err.localizedMessage}")
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Bika nk'Igitabo ca PDF")
                            }
                        }
                    }
                }
            }
        }

        // Communication Quick Actions (authorized Android intents)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Communication (Call / SMS / Email Draft)", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(value = commTarget, onValueChange = { commTarget = it }, label = { Text("Numero canke Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = commMessage, onValueChange = { commMessage = it }, label = { Text("Ubutumwa") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val i = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(commTarget.trim())}")).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            runCatching { context.startActivity(i) }
                        },
                        enabled = commTarget.isNotBlank(),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Call")
                    }
                    OutlinedButton(
                        onClick = {
                            val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(commTarget.trim())}")).apply {
                                putExtra("sms_body", commMessage)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(i) }
                        },
                        enabled = commTarget.isNotBlank(),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Sms, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("SMS")
                    }
                    OutlinedButton(
                        onClick = {
                            val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(commTarget.trim())}")).apply {
                                putExtra(Intent.EXTRA_SUBJECT, "AI Dolphin")
                                putExtra(Intent.EXTRA_TEXT, commMessage)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(i) }
                        },
                        enabled = commTarget.contains("@"),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Mail")
                    }
                }
            }
        }

        // Trusted Devices & Remote Session Revocation
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, Amber400.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Devices, contentDescription = null, tint = Amber400)
                    Text("Trusted Devices & Session Control", style = MaterialTheme.typography.titleSmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = deviceName, onValueChange = { deviceName = it }, label = { Text("Izina ry'igikoresho") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = deviceRole, onValueChange = { deviceRole = it }, label = { Text("Uruhare") }, singleLine = true, modifier = Modifier.weight(0.8f))
                }
                OutlinedButton(
                    onClick = {
                        trustedDevices = IntruderGuardStore.addTrustedDevice(context, deviceName, deviceRole)
                        deviceName = ""
                    },
                    enabled = deviceName.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Andikisha Igikoresho Cizewe") }
                trustedDevices.forEach { d ->
                    Surface(shape = RoundedCornerShape(10.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(d.name, style = MaterialTheme.typography.labelLarge)
                                Text("${d.role} · ${if (d.active) "Active" else "Revoked"}", style = MaterialTheme.typography.labelSmall, color = if (d.active) Emerald400 else Rose400)
                            }
                            OutlinedButton(
                                onClick = { trustedDevices = IntruderGuardStore.toggleTrustedDevice(context, d.id) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text(if (d.active) "Revoke" else "Allow") }
                            IconButton(onClick = { trustedDevices = IntruderGuardStore.removeTrustedDevice(context, d.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Siba", tint = Rose400, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
