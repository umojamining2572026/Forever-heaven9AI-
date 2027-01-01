package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.DocumentReportHelper
import com.example.ai.PickedDocumentPayload
import com.example.ai.RenderBackendClient
import com.example.ui.theme.Amber400
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.RogBorderBlue
import com.example.ui.theme.RogElectric
import com.example.ui.theme.RogGlassNavy
import com.example.ui.theme.RogGold
import com.example.ui.theme.RogPdfRed
import com.example.ui.theme.RogSuccessGreen
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire500
import java.io.File
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun PdfToolsScreen(
    backendClient: RenderBackendClient,
    appLanguage: String,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var docTitle by remember { mutableStateOf("DOLPHIN AI 10 Report") }
    var docText by remember { mutableStateOf("") }
    var attachedDoc by remember { mutableStateOf<PickedDocumentPayload?>(null) }
    var busy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var lastPdfFile by remember { mutableStateOf<File?>(null) }
    var verifiedResult by remember { mutableStateOf<Boolean?>(null) }

    fun runAiTask(task: String, label: String) {
        if (docText.isBlank() && attachedDoc == null) {
            statusMsg = "Banza uhitemwo file canke wandike inyandiko."
            isError = true
            return
        }
        busy = true
        verifiedResult = null
        statusMsg = "AI iriko irakora: $label..."
        isError = false
        scope.launch {
            runCatching {
                val payload = JSONObject().apply {
                    if (docText.isNotBlank()) put("text", docText.take(16000))
                    attachedDoc?.let { p ->
                        put("fileName", p.fileName)
                        put("mimeType", p.mimeType)
                        if (p.isBinaryAttachment) put("fileBase64", p.fileBase64)
                    }
                    put("task", task)
                    put("language", appLanguage)
                }
                backendClient.postJson(
                    endpointPath = "/api/document/analyze",
                    payload = payload,
                    readTimeoutMs = 55_000,
                )
            }.onSuccess { raw ->
                val obj = runCatching { JSONObject(raw) }.getOrNull()
                resultText = obj?.optString("result").orEmpty().ifBlank { raw }
                verifiedResult = obj?.optBoolean("verified", false)
                statusMsg = "Igikorwa ($label) kirarangiye."
                isError = false
            }.onFailure { err ->
                statusMsg = err.localizedMessage ?: "Suzuma Render Backend URL muri Settings."
                isError = true
            }
            busy = false
        }
    }

    val ocrPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            DocumentReportHelper.readDocument(context, uri)
                .onSuccess { picked ->
                    attachedDoc = picked
                    docTitle = "OCR_${picked.fileName}"
                    statusMsg = "Ifoto yasomwe (${picked.fileName}). Kuramwo inyandiko..."
                    isError = false
                    runAiTask("ocr_extract", "OCR Photo Text")
                }
                .onFailure { err ->
                    statusMsg = err.localizedMessage ?: "Hitamwo ifoto (PNG/JPG)."
                    isError = true
                }
        }
    }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            DocumentReportHelper.readDocument(context, uri)
                .onSuccess { picked ->
                    attachedDoc = picked
                    docTitle = picked.fileName
                    if (!picked.isBinaryAttachment) {
                        docText = picked.textContent
                    }
                    statusMsg = "File yasomwe neza: ${picked.fileName} (${picked.sizeBytes / 1024} KB)"
                    isError = false
                }
                .onFailure { err ->
                    statusMsg = err.localizedMessage ?: "Hitamwo PDF, Word (.docx), Ifoto, TXT, CSV canke JSON."
                    isError = true
                }
        }
    }

    fun createAndSharePdf(sourceText: String) {
        DocumentReportHelper.exportPdfReport(
            context = context,
            title = docTitle.ifBlank { "DOLPHIN AI 10 Document" },
            body = sourceText,
        ).onSuccess { file ->
            lastPdfFile = file
            statusMsg = "PDF yakozwe: ${file.name}"
            isError = false
            DocumentReportHelper.shareReportPdf(context, file)
        }.onFailure { err ->
            statusMsg = err.localizedMessage ?: "PDF yanze gukorwa."
            isError = true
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
                IconButton(onClick = onClose, modifier = Modifier.testTag("pdf_tools_back")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Subira inyuma", tint = Color.White)
                }
                Surface(shape = RoundedCornerShape(6.dp), color = RogPdfRed) {
                    Text("PDF", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
                }
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("PDF & Documents", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("ROG · Soma • Kora • Hindura", fontSize = 10.sp, color = RogGold)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.5.dp)
                    .background(Brush.horizontalGradient(listOf(Color.Transparent, RogPdfRed, RogElectric, Color.Transparent)))
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Action Rows mirroring PDF Reference Page 4 + Word/OCR/Business Templates
                PdfActionRow(
                    icon = Icons.Rounded.UploadFile,
                    tint = RogPdfRed,
                    title = "Read PDF / Word (.docx)",
                    subtitle = "Hitamwo PDF, Word (.docx), Ifoto, TXT, CSV canke JSON",
                    tag = "pdf_action_read",
                    onClick = {
                        docPicker.launch(
                            arrayOf(
                                "application/pdf",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                "image/*",
                                "text/*",
                                "application/json",
                            )
                        )
                    },
                )
                PdfActionRow(
                    icon = Icons.Rounded.Description,
                    tint = RogElectric,
                    title = "Extract Text from Photo (OCR)",
                    subtitle = "Hitamwo ifoto, AI ikuremwo inyandiko zose",
                    tag = "pdf_action_ocr",
                    onClick = { ocrPicker.launch(arrayOf("image/*")) },
                )
                PdfActionRow(
                    icon = Icons.Rounded.PictureAsPdf,
                    tint = Sapphire500,
                    title = "Create PDF",
                    subtitle = "Kora file ya PDF nyayo (.pdf) uvuye ku nyandiko",
                    tag = "pdf_action_create",
                    onClick = {
                        val content = resultText?.takeIf { it.isNotBlank() } ?: docText
                        if (content.isBlank()) {
                            statusMsg = "Andika inyandiko canke ukore summary mbere."
                            isError = true
                        } else {
                            createAndSharePdf(content)
                        }
                    },
                )
                PdfActionRow(
                    icon = Icons.Rounded.Translate,
                    tint = Color(0xFFF59E0B),
                    title = "Translate (AI)",
                    subtitle = "Hindura inyandiko mu rurimi rwawe",
                    tag = "pdf_action_translate",
                    onClick = { runAiTask("translate", "Translate") },
                )
                PdfActionRow(
                    icon = Icons.Rounded.Summarize,
                    tint = Color(0xFF0EA5E9),
                    title = "Summarize (AI)",
                    subtitle = "Fupika inyandiko mu ngingo ngufi",
                    tag = "pdf_action_summarize",
                    onClick = { runAiTask("summarize", "Summarize") },
                )
                PdfActionRow(
                    icon = Icons.Rounded.Description,
                    tint = RogSuccessGreen,
                    title = "Business Letter / Report / Contract",
                    subtitle = "Kora icegeranyo, ikete canke umushinga w'amasezerano",
                    tag = "pdf_action_report",
                    onClick = { runAiTask("report", "Executive Report") },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { runAiTask("business_letter", "Business Letter") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("pdf_template_letter"),
                    ) { Text("Ikete", color = RogElectric) }
                    OutlinedButton(
                        onClick = { runAiTask("contract", "Contract Draft") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("pdf_template_contract"),
                    ) { Text("Contract", color = RogGold) }
                }

                // Document Editor Card
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = RogGlassNavy,
                    modifier = Modifier.fillMaxWidth().border(1.dp, RogBorderBlue.copy(alpha = 0.6f), RoundedCornerShape(16.dp)),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.EditNote, contentDescription = null, tint = RogElectric)
                            Text("Edit Document", style = MaterialTheme.typography.titleSmall, color = Color.White)
                        }
                        attachedDoc?.let { p ->
                            Text("Attached: ${p.fileName} (${p.mimeType})", style = MaterialTheme.typography.labelSmall, color = RogSuccessGreen)
                        }
                        OutlinedTextField(
                            value = docTitle,
                            onValueChange = { docTitle = it },
                            label = { Text("Umutwe wa PDF / Document") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = docText,
                            onValueChange = { docText = it },
                            label = { Text("Andika / paste inyandiko hano") },
                            minLines = 4,
                            maxLines = 8,
                            modifier = Modifier.fillMaxWidth().testTag("pdf_editor_input"),
                        )
                    }
                }

                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(4.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = RogElectric)
                        Text(statusMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = RogElectric)
                    }
                } else statusMsg?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = if (isError) Rose400 else RogSuccessGreen)
                    if (isError && msg.contains("Render", ignoreCase = true)) {
                        OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text("Open Settings → Render URL", color = RogElectric)
                        }
                    }
                }

                resultText?.let { res ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = RogGlassNavy,
                        modifier = Modifier.fillMaxWidth().border(1.2.dp, RogElectric.copy(alpha = 0.75f), RoundedCornerShape(16.dp)),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            verifiedResult?.let { ok ->
                                Text(
                                    text = if (ok) "Verified Result ✓" else "Needs Review",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (ok) RogSuccessGreen else Amber400,
                                )
                            }
                            Text(res, style = MaterialTheme.typography.bodySmall, color = Color.White)
                            Button(
                                onClick = { createAndSharePdf(res) },
                                colors = ButtonDefaults.buttonColors(containerColor = Sapphire500),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pdf_download_share_button"),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Download & Share PDF")
                            }
                        }
                    }
                }

                lastPdfFile?.let { file ->
                    Text("PDF iheruka: ${file.name}", style = MaterialTheme.typography.labelSmall, color = RogGold)
                }
            }
        }
    }
}

@Composable
private fun PdfActionRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    tag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = RogGlassNavy,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .border(1.dp, RogBorderBlue.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(tag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(tint.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
                    .border(1.dp, tint.copy(alpha = 0.55f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Color.White)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Color(0xFFB4D3FF))
            }
        }
    }
}
