package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ai.AiModelRouter
import com.example.ai.AiResponseCache
import com.example.auth.IntruderGuardStore
import com.example.data.AgentModelOption
import com.example.data.AppSettings
import com.example.data.DolphinBackupManager
import com.example.data.DolphinMemoryStore
import com.example.data.KnowledgeLibraryStore
import com.example.diagnostics.OwnerDiagnosticsHelper
import com.example.diagnostics.PerformanceMonitor
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire900
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CapabilityCenterScreen(
    settings: AppSettings,
    initialTab: Int = 0, // 0=AI Brain, 1=Speed, 2=Knowledge, 3=Backup, 4=Privacy, 5=Developer
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var tab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 5)) }

    fun toast(msg: String) {
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    val tabs = listOf(
        "AI Brain" to Icons.Rounded.AutoAwesome,
        "Speed" to Icons.Rounded.Speed,
        "Knowledge" to Icons.Rounded.MenuBook,
        "Backup" to Icons.Rounded.Backup,
        "Privacy" to Icons.Rounded.Lock,
        "Developer" to Icons.Rounded.BugReport,
    )

    Scaffold(
        containerColor = Obsidian950,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        modifier = Modifier.fillMaxSize().safeDrawingPadding(),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Obsidian900,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                navigationIcon = {
                    IconButton(onClick = onClose, modifier = Modifier.testTag("capability_center_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Subira inyuma")
                    }
                },
                title = {
                    Text(tabs[tab].first, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Obsidian900)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tabs.forEachIndexed { idx, (label, icon) ->
                    val selected = tab == idx
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) Sapphire900 else Obsidian850,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .border(
                                1.dp,
                                if (selected) Cyan400 else MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(12.dp),
                            )
                            .clickable { tab = idx }
                            .testTag("cap_tab_$idx"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(icon, contentDescription = null, tint = if (selected) Cyan400 else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                            Text(label, style = MaterialTheme.typography.labelMedium, color = if (selected) Cyan400 else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    0 -> item { AiBrainSection(settings = settings, onUpdateSettings = onUpdateSettings) }
                    1 -> item { SpeedCenterSection(onMessage = ::toast) }
                    2 -> item { KnowledgeCenterSection(onMessage = ::toast) }
                    3 -> item { BackupCenterSection(onMessage = ::toast) }
                    4 -> item { PrivacyCenterSection(onMessage = ::toast) }
                    else -> item { DeveloperCenterSection(onMessage = ::toast) }
                }
            }
        }
    }
}

@Composable
private fun AiBrainSection(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
) {
    var testPrompt by remember { mutableStateOf("Kosora iki kibazo ca business strategy") }
    val preferred = AgentModelOption.fromId(settings.defaultAiModelId)
    val preview = remember(testPrompt, settings.autoModelRouting, preferred) {
        AiModelRouter.route(testPrompt, preferred, settings.autoModelRouting)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, Cyan400.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Intelligent Model Router", style = MaterialTheme.typography.titleSmall, color = Cyan400, fontWeight = FontWeight.Bold)
                Text(
                    "Ihitamwo model ibereye buri kibazo: yihuta ku bintu vyoroshe, n'iyikomeye ku bibazo bigoye.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SettingToggleRow(
                    title = "Auto-Route Models",
                    subtitle = "Koresha Flash-Lite ku bibazo vyoroshe, Hydrogen ku bisanzwe, Flash ku bigoye.",
                    checked = settings.autoModelRouting,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(autoModelRouting = enabled) } },
                )
                SettingToggleRow(
                    title = "Streaming Responses (SSE)",
                    subtitle = "Inyishu itangura kuboneka ako kanya iriko irandikwa (ifata TTFT nyayo).",
                    checked = settings.streamingEnabled,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(streamingEnabled = enabled) } },
                )
                SettingToggleRow(
                    title = "Offline Smart Fallback",
                    subtitle = "Subiza imibare, isaha, battery, storage na memory naho ata internet ihari.",
                    checked = settings.offlineLocalFallbackEnabled,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(offlineLocalFallbackEnabled = enabled) } },
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Gerageza Model Router", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = testPrompt,
                    onValueChange = { testPrompt = it },
                    label = { Text("Andika ikibazo...") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("router_test_input"),
                )
                Surface(shape = RoundedCornerShape(12.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Model: ${preview.selectedModel.label} (${preview.tier.label})", style = MaterialTheme.typography.labelLarge, color = Emerald400)
                        Text("Reasoning Mode: ${if (preview.reasoningMode) "ON" else "OFF"}", style = MaterialTheme.typography.labelSmall, color = Cyan400)
                        Text("Impamvu: ${preview.reason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Fallback chain: ${preview.fallbackChain.joinToString(" → ") { it.modelId }}", style = MaterialTheme.typography.labelSmall, color = Amber400)
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedCenterSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    var snap by remember { mutableStateOf(PerformanceMonitor.snapshot(context)) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, Emerald400.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Live Benchmarks (Real Data)", style = MaterialTheme.typography.titleSmall, color = Emerald400, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { snap = PerformanceMonitor.snapshot(context) }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = Cyan400)
                    }
                }
                MetricLine("App Startup Time", if (snap.startupMs > 0) "${snap.startupMs} ms" else "Measuring...")
                MetricLine("Last First-Token (TTFT)", if (snap.lastFirstTokenMs > 0) "${snap.lastFirstTokenMs} ms" else "Nta request irakorwa")
                MetricLine("Avg First-Token (TTFT)", if (snap.avgFirstTokenMs > 0) "${snap.avgFirstTokenMs} ms" else "—")
                MetricLine("Avg Full AI Response", if (snap.avgTotalLatencyMs > 0) "${snap.avgTotalLatencyMs} ms" else "—")
                MetricLine("Last Model Used", snap.lastModelUsed)
                MetricLine("Total / Streamed Requests", "${snap.totalAiRequests} / ${snap.streamedRequests}")
                MetricLine("Cache Hits / Misses (Size)", "${snap.cacheHits} / ${snap.cacheMisses} (${snap.cacheEntries} entries)")
                MetricLine("Network Failures / Retries", "${snap.networkFailures} / ${snap.retriesCount}")
                MetricLine("Avg DB Latency", if (snap.avgDbQueryMs > 0) "${snap.avgDbQueryMs} ms" else "—")
                MetricLine("App Heap RAM", "${snap.appHeapUsedMb} / ${snap.appHeapMaxMb} MB")
                MetricLine("Device Free RAM", "${snap.deviceRamAvailMb} MB")
                OutlinedButton(
                    onClick = {
                        AiResponseCache.clear()
                        snap = PerformanceMonitor.snapshot(context)
                        onMessage("AI Cache yasibwe.")
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("clear_ai_cache_button"),
                ) {
                    Text("Clear Response Cache")
                }
            }
        }
    }
}

@Composable
private fun KnowledgeCenterSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var items by remember { mutableStateOf(KnowledgeLibraryStore.getAll(context)) }
    var newTitle by remember { mutableStateOf("") }
    var newContent by remember { mutableStateOf("") }
    var newSource by remember { mutableStateOf("") }
    val filtered = remember(searchQuery, items) { KnowledgeLibraryStore.search(context, searchQuery) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, Cyan400.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Knowledge & Research Library", style = MaterialTheme.typography.titleSmall, color = Cyan400, fontWeight = FontWeight.Bold)
                Text(
                    "Bika inyandiko, incamake, n'amasoko nyayo (URL). Dolphin ntiyigera ihimba citations.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, label = { Text("Umutwe") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = newContent, onValueChange = { newContent = it }, label = { Text("Incamake canke amakuru...") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = newSource, onValueChange = { newSource = it }, label = { Text("Source URL (optional, https://...)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(
                    onClick = {
                        items = KnowledgeLibraryStore.add(context, newTitle, newContent, sourceUrl = newSource)
                        newTitle = ""; newContent = ""; newSource = ""
                        onMessage("Byabitswe muri Knowledge Library!")
                    },
                    enabled = newTitle.isNotBlank() || newContent.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("knowledge_add_button"),
                ) {
                    Text("Bika muri Library", color = Cyan400)
                }
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = Cyan400) },
            placeholder = { Text("Rondera muri Knowledge Library...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("knowledge_search_input"),
        )

        if (filtered.isEmpty()) {
            Text("Nta nyandiko ziri muri Knowledge Library.", style = MaterialTheme.typography.bodySmall, color = Amber400)
        } else {
            filtered.forEach { k ->
                Surface(shape = RoundedCornerShape(12.dp), color = Obsidian850, modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(k.title, style = MaterialTheme.typography.labelLarge, color = Cyan400)
                            Text(k.content, style = MaterialTheme.typography.bodySmall)
                            Text("${k.freshnessLabel()} · ${k.formattedDate()} · ${k.sourceLabel}", style = MaterialTheme.typography.labelSmall, color = Emerald400)
                            if (k.sourceUrl.isNotBlank()) Text(k.sourceUrl, style = MaterialTheme.typography.labelSmall, color = Sapphire400)
                        }
                        IconButton(onClick = { items = KnowledgeLibraryStore.delete(context, k.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Siba", tint = Rose400, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupCenterSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    var backups by remember { mutableStateOf(DolphinBackupManager.listBackups(context)) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, Emerald400.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Encrypted Backup & Recovery", style = MaterialTheme.typography.titleSmall, color = Emerald400, fontWeight = FontWeight.Bold)
                Text(
                    "Ibika Memory, Notes, Knowledge Library na Business muri file ya AES-256-GCM ifise SHA-256 checksum.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = {
                        DolphinBackupManager.createEncryptedBackup(context)
                            .onSuccess {
                                backups = DolphinBackupManager.listBackups(context)
                                onMessage("Backup yacungwe neza: ${it.fileName}")
                            }
                            .onFailure { onMessage("Ikosa rya backup: ${it.localizedMessage}") }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("create_backup_button"),
                ) {
                    Text("Kora Backup Nshasha (Encrypted)", color = Cyan400)
                }
                OutlinedButton(
                    onClick = {
                        val json = DolphinMemoryStore.exportJson(context)
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_SUBJECT, "Dolphin Memory Export")
                            putExtra(Intent.EXTRA_TEXT, json)
                        }
                        context.startActivity(Intent.createChooser(share, "Sangira Memory JSON"))
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export Memory JSON")
                }
            }
        }

        if (backups.isEmpty()) {
            Text("Nta backup irakorwa.", style = MaterialTheme.typography.bodySmall, color = Amber400)
        } else {
            backups.forEach { b ->
                Surface(shape = RoundedCornerShape(12.dp), color = Obsidian850, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(b.fileName, style = MaterialTheme.typography.labelLarge)
                            Text("${b.formattedDate()} · ${b.sizeBytes} bytes", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(
                            onClick = {
                                DolphinBackupManager.restoreEncryptedBackup(context, b.fileName)
                                    .onSuccess { onMessage(it) }
                                    .onFailure { onMessage("Restore yanze: ${it.localizedMessage}") }
                            },
                        ) {
                            Icon(Icons.Rounded.Restore, contentDescription = "Restore", tint = Emerald400)
                        }
                        IconButton(
                            onClick = {
                                DolphinBackupManager.deleteBackup(context, b.fileName)
                                backups = DolphinBackupManager.listBackups(context)
                            },
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = Rose400)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyCenterSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    var memEnabled by remember { mutableStateOf(DolphinMemoryStore.isEnabled(context)) }
    val perms = remember { OwnerDiagnosticsHelper.auditPermissions(context) }
    val emergency = remember { IntruderGuardStore.isEmergencyStopActive(context) }
    val memCount = remember(memEnabled) { DolphinMemoryStore.getAll(context).size }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, Rose400.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Privacy & Data Controls", style = MaterialTheme.typography.titleSmall, color = Rose400, fontWeight = FontWeight.Bold)
                MetricLine("Android Keystore Encryption", "Active (AES-256-GCM)")
                MetricLine("Emergency Stop", if (emergency) "ACTIVE" else "Normal")
                MetricLine("Stored Memory Items", "$memCount")
                MetricLine("Permissions Granted", "${perms.count { it.granted }} / ${perms.size}")
                SettingToggleRow(
                    title = "Bika Memory",
                    subtitle = "Zimya igihe udashaka ko Dolphin ibika ibiganiro.",
                    checked = memEnabled,
                    onCheckedChange = {
                        memEnabled = it
                        DolphinMemoryStore.setEnabled(context, it)
                    },
                )
                OutlinedButton(
                    onClick = {
                        DolphinMemoryStore.clearAll(context)
                        onMessage("Memory yose yasibwe.")
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("Siba Memory Yose", color = Rose400)
                }
            }
        }
    }
}

@Composable
private fun DeveloperCenterSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    var snap by remember { mutableStateOf(PerformanceMonitor.snapshot(context)) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, Sapphire400.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Developer & Controlled Self-Learning", style = MaterialTheme.typography.titleSmall, color = Sapphire400, fontWeight = FontWeight.Bold)
                MetricLine("Core Modules Active", "18 Core + Live GPS Tracker")
                MetricLine("Integrated Centers Added", "6 (Brain, Speed, Knowledge, Backup, Privacy, Dev)")
                MetricLine("Security Auto-Rewrite", "Blocked (Requires Owner)")
                Text("Impanuro z'ubwoko:", style = MaterialTheme.typography.labelLarge, color = Cyan400)
                snap.recommendations.forEach { rec ->
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Emerald400, modifier = Modifier.size(16.dp))
                        Text(rec, style = MaterialTheme.typography.bodySmall)
                    }
                }
                OutlinedButton(
                    onClick = {
                        PerformanceMonitor.clearIssues(context)
                        snap = PerformanceMonitor.snapshot(context)
                        onMessage("Error log yasibwe.")
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("Clear Diagnostics Log")
                }
            }
        }

        if (snap.issues.isNotEmpty()) {
            snap.issues.forEach { issue ->
                Surface(shape = RoundedCornerShape(12.dp), color = Obsidian850, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("${issue.module} · ${issue.count}x · ${PerformanceMonitor.formatTimestamp(issue.timestampMs)}", style = MaterialTheme.typography.labelMedium, color = Amber400)
                        Text(issue.message, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun MetricLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium, color = Cyan400, fontWeight = FontWeight.SemiBold)
    }
}
