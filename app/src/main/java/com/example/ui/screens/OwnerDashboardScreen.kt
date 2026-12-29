package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.LaunchedEffect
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
import com.example.ai.RenderBackendClient
import com.example.auth.IntruderGuardStore
import com.example.data.AppSettings
import com.example.data.BusinessStore
import com.example.diagnostics.DiagnosticCheckResult
import com.example.diagnostics.OwnerDiagnosticsHelper
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Rose900
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire900
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OwnerDashboardScreen(
    settings: AppSettings,
    backendClient: RenderBackendClient,
    initialSection: Int = 0,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var section by rememberSaveable(initialSection) { mutableIntStateOf(initialSection) } // 0=Status, 1=Business, 2=Memory, 3=Automate
    var deviceHealth by remember { mutableStateOf(OwnerDiagnosticsHelper.readDeviceHealth(context)) }
    var permissions by remember { mutableStateOf(OwnerDiagnosticsHelper.auditPermissions(context)) }
    var diagnostics by remember { mutableStateOf<List<DiagnosticCheckResult>>(emptyList()) }
    var runningDiag by remember { mutableStateOf(false) }
    var emergencyStop by remember { mutableStateOf(IntruderGuardStore.isEmergencyStopActive(context)) }

    fun showMsg(msg: String) {
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    LaunchedEffect(Unit) {
        deviceHealth = OwnerDiagnosticsHelper.readDeviceHealth(context)
        permissions = OwnerDiagnosticsHelper.auditPermissions(context)
    }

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
                    IconButton(onClick = onClose, modifier = Modifier.testTag("owner_dashboard_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Text("Owner Dashboard", style = MaterialTheme.typography.titleMedium)
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) {
            // Section Tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Obsidian900)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("Status" to 0, "Business" to 1, "Memory" to 2, "Automate" to 3).forEach { (label, idx) ->
                    val selected = section == idx
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) Sapphire900 else Obsidian850,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .border(
                                1.dp,
                                if (selected) Sapphire400 else MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(10.dp),
                            )
                            .clickable { section = idx }
                            .testTag("owner_tab_$idx"),
                    ) {
                        Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) Cyan400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (section) {
                    0 -> {
                        // Emergency Stop Banner
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (emergencyStop) Rose900 else Obsidian850,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, if (emergencyStop) Rose400 else Emerald400.copy(alpha = 0.4f), RoundedCornerShape(16.dp)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.PowerSettingsNew,
                                        contentDescription = null,
                                        tint = if (emergencyStop) Rose400 else Emerald400,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            if (emergencyStop) "EMERGENCY STOP: ACTIVE" else "System Status: Normal",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (emergencyStop) Rose400 else Emerald400,
                                        )
                                        Text(
                                            if (emergencyStop) "Ibikorwa vyose vyikora vyahagaritswe." else "Ushobora guhagarika automation na auto-reply hano.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = emergencyStop,
                                        onCheckedChange = {
                                            emergencyStop = it
                                            IntruderGuardStore.setEmergencyStopActive(context, it)
                                            showMsg(if (it) "Emergency Stop yacanywe!" else "System yasubiye gukora.")
                                        },
                                        modifier = Modifier.testTag("dashboard_emergency_stop"),
                                    )
                                }
                            }
                        }

                        // Real Device Health
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = Obsidian850,
                                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, tint = Cyan400)
                                        Text("Device Status (Live)", style = MaterialTheme.typography.titleSmall)
                                    }
                                    Text("${deviceHealth.modelName} · ${deviceHealth.androidVersion}", style = MaterialTheme.typography.bodySmall, color = Cyan400)
                                    Text(
                                        "Battery: ${deviceHealth.batteryPercent}%${if (deviceHealth.isCharging) " (Charging)" else ""} · Network: ${deviceHealth.networkLabel}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Text(
                                        String.format(
                                            Locale.US,
                                            "Storage free: %.1f / %.1f GB · RAM free: %d / %d MB",
                                            deviceHealth.storageFreeGb,
                                            deviceHealth.storageTotalGb,
                                            deviceHealth.ramFreeMb,
                                            deviceHealth.ramTotalMb,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    val biz = remember { BusinessStore.computeSummary(context) }
                                    Text(
                                        "Business: ${biz.customerCount} customers · ${biz.pendingApprovalCount} orders awaiting approval · Security alerts: ${IntruderGuardStore.getEvents(context).size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Emerald400,
                                    )
                                }
                            }
                        }

                        // Real Scan & Oza (Cache & RAM Cleaner) + 24/7 Health
                        item {
                            PhoneCleanerCard(
                                onHealthUpdated = {
                                    deviceHealth = OwnerDiagnosticsHelper.readDeviceHealth(context)
                                    permissions = OwnerDiagnosticsHelper.auditPermissions(context)
                                },
                                onShowMessage = ::showMsg,
                            )
                        }

                        // Self-Diagnostics Engine
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = Obsidian850,
                                modifier = Modifier.fillMaxWidth().border(1.dp, Cyan400.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, tint = Cyan400)
                                        Text("Self-Diagnostics (Read-Only)", style = MaterialTheme.typography.titleSmall)
                                    }
                                    Button(
                                        onClick = {
                                            runningDiag = true
                                            deviceHealth = OwnerDiagnosticsHelper.readDeviceHealth(context)
                                            permissions = OwnerDiagnosticsHelper.auditPermissions(context)
                                            scope.launch {
                                                diagnostics = OwnerDiagnosticsHelper.runFullDiagnostics(
                                                    context = context,
                                                    renderBaseUrl = settings.renderBackendUrl,
                                                )
                                                runningDiag = false
                                            }
                                        },
                                        enabled = !runningDiag,
                                        colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("run_diagnostics_button"),
                                    ) {
                                        if (runningDiag) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Cyan400)
                                        } else {
                                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Cyan400, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Suzuma Vyose (Run Diagnostics)", color = Cyan400)
                                        }
                                    }
                                    diagnostics.forEach { d ->
                                        val tint = when (d.status) {
                                            "ok" -> Emerald400
                                            "error" -> Rose400
                                            else -> Amber400
                                        }
                                        val icon = when (d.status) {
                                            "ok" -> Icons.Rounded.CheckCircle
                                            "error" -> Icons.Rounded.ErrorOutline
                                            else -> Icons.Rounded.Warning
                                        }
                                        Surface(shape = RoundedCornerShape(10.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                                            Row(
                                                modifier = Modifier.padding(10.dp),
                                                verticalAlignment = Alignment.Top,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(d.name, style = MaterialTheme.typography.labelLarge, color = tint)
                                                    Text(d.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Permissions Audit Matrix
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = Obsidian850,
                                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Rounded.Security, contentDescription = null, tint = Sapphire400)
                                        Text("Permission Status (${permissions.count { it.granted }}/${permissions.size})", style = MaterialTheme.typography.titleSmall)
                                    }
                                    permissions.forEach { p ->
                                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                if (p.granted) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                                                contentDescription = null,
                                                tint = if (p.granted) Emerald400 else Amber400,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(p.label, style = MaterialTheme.typography.labelMedium)
                                                Text(p.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> item { OwnerBusinessSection(onMessage = ::showMsg) }
                    2 -> item { OwnerMemorySection(onMessage = ::showMsg) }
                    else -> item {
                        OwnerAutomationSection(
                            backendClient = backendClient,
                            appLanguage = settings.appLanguage,
                            onMessage = ::showMsg,
                        )
                    }
                }
            }
        }
    }
}
