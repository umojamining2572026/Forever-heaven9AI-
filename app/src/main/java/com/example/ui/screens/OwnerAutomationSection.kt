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
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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

    // Document intelligence
    var docText by remember { mutableStateOf("") }
    var docResult by remember { mutableStateOf<String?>(null) }
    var docBusy by remember { mutableStateOf(false) }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val text = stream.bufferedReader().readText().take(8000)
                    docText = text
                    onMessage("File yasomwe (${text.length} inyugti).")
                }
            }.onFailure {
                onMessage("Hitamwo txt/csv/json canke wandike inyandiko hano.")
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

        // Document Intelligence
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, Cyan400.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Description, contentDescription = null, tint = Cyan400)
                    Text("Document Intelligence & Summary", style = MaterialTheme.typography.titleSmall)
                }
                OutlinedButton(
                    onClick = { docPicker.launch(arrayOf("text/*", "application/json")) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Hitamwo File (TXT / CSV / JSON)") }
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
                        scope.launch {
                            runCatching {
                                backendClient.postJson(
                                    endpointPath = "/api/document/analyze",
                                    payload = JSONObject().apply {
                                        put("text", docText.take(8000))
                                        put("task", "summarize")
                                        put("language", appLanguage)
                                    },
                                )
                            }.onSuccess { raw ->
                                val json = runCatching { JSONObject(raw) }.getOrNull()
                                docResult = json?.optString("result").orEmpty().ifBlank { raw }
                            }.onFailure { err ->
                                docResult = "Ntivyashoboye gusuzuma kuri Render: ${err.localizedMessage ?: "Banza ushiremwo Render Backend URL muri Settings."}"
                            }
                            docBusy = false
                        }
                    },
                    enabled = docText.isNotBlank() && !docBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("doc_analyze_button"),
                ) {
                    if (docBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Cyan400)
                    } else {
                        Text("Fupika & Suzuma (AI)", color = Cyan400)
                    }
                }
                if (!docResult.isNullOrBlank()) {
                    Surface(shape = RoundedCornerShape(10.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                        Text(docResult.orEmpty(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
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
