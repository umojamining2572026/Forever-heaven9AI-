package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SettingsApplications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.diagnostics.OwnerDiagnosticsHelper
import com.example.overlay.DolphinAlwaysOnHelper
import com.example.overlay.DolphinNotificationStore
import com.example.overlay.DolphinPermissionsHelper
import com.example.ui.theme.Cyan400
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire900
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Play-compliant, honest phone health scanner & Dolphin AI cache/RAM optimizer card.
 * Reports REAL ActivityManager.MemoryInfo RAM, StatFs storage, and actual bytes deleted from
 * Dolphin AI's own cache directories (never uses fake boost claims or KILL_BACKGROUND_PROCESSES).
 */
@Composable
fun PhoneCleanerCard(
    onHealthUpdated: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var cleaning by remember { mutableStateOf(false) }
    var scanReport by remember { mutableStateOf<OwnerDiagnosticsHelper.CacheScanReport?>(null) }
    var lastCleanResult by remember { mutableStateOf<OwnerDiagnosticsHelper.CacheCleanResult?>(null) }
    val isOverlayRunning by DolphinNotificationStore.overlayRunning.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        scanReport = OwnerDiagnosticsHelper.scanAppCacheAndRam(context)
    }

    val ramTotal = (scanReport?.ramTotalMb ?: 1L).coerceAtLeast(1L)
    val ramFree = (scanReport?.ramFreeMb ?: 0L).coerceIn(0L, ramTotal)
    val ramUsedFraction = ((ramTotal - ramFree).toFloat() / ramTotal.toFloat()).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                brush = Brush.verticalGradient(listOf(Sapphire900, Obsidian850)),
                shape = RoundedCornerShape(18.dp),
            )
            .border(1.dp, Cyan400.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .padding(14.dp)
            .testTag("phone_cleaner_card"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = null,
                    tint = Cyan400,
                    modifier = Modifier.size(24.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Scan & Oza Telefone (RAM & Cache)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Cyan400,
                    )
                    Text(
                        text = "Isukura cache ya Dolphin AI ikagaragaza RAM nyayo ihari.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Real RAM Usage Bar
            scanReport?.let { report ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "RAM Irikoreshwa: ${(ramUsedFraction * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${report.ramFreeMb} / ${report.ramTotalMb} MB free",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = Cyan400,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { ramUsedFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = Cyan400,
                        trackColor = Obsidian800,
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "Cache iboneka (Dolphin AI): %s (%d files) · Storage free: %.1f GB",
                            OwnerDiagnosticsHelper.formatBytes(report.cacheBytes),
                            report.cacheFileCount,
                            report.storageFreeGb,
                        ),
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Scan & Clean Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        if (scanning || cleaning) return@OutlinedButton
                        scope.launch {
                            scanning = true
                            try {
                                val report = OwnerDiagnosticsHelper.scanAppCacheAndRam(context)
                                scanReport = report
                                onHealthUpdated()
                                onShowMessage(
                                    "Scan irangiye: cache ${OwnerDiagnosticsHelper.formatBytes(report.cacheBytes)} · RAM free ${report.ramFreeMb} MB."
                                )
                            } finally {
                                scanning = false
                            }
                        }
                    },
                    enabled = !scanning && !cleaning,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("scan_phone_cache_button"),
                ) {
                    if (scanning) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Cyan400)
                    } else {
                        Icon(Icons.Rounded.Radar, contentDescription = null, tint = Cyan400, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan", color = Cyan400)
                    }
                }
                Button(
                    onClick = {
                        if (scanning || cleaning) return@Button
                        scope.launch {
                            cleaning = true
                            try {
                                val result = OwnerDiagnosticsHelper.cleanAppCacheAndFreeRam(context)
                                lastCleanResult = result
                                scanReport = OwnerDiagnosticsHelper.scanAppCacheAndRam(context)
                                onHealthUpdated()
                                val delta = result.ramAfterFreeMb - result.ramBeforeFreeMb
                                val deltaText = if (delta >= 0) "+${delta} MB" else "${delta} MB"
                                onShowMessage(
                                    "Hahanaguwe ${OwnerDiagnosticsHelper.formatBytes(result.freedBytes)} (${result.deletedFiles} files) · RAM: ${result.ramAfterFreeMb} MB free ($deltaText)."
                                )
                            } finally {
                                cleaning = false
                            }
                        }
                    },
                    enabled = !scanning && !cleaning,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Cyan400,
                        contentColor = Obsidian950,
                    ),
                    modifier = Modifier
                        .weight(1.3f)
                        .heightIn(min = 48.dp)
                        .testTag("clean_phone_ram_button"),
                ) {
                    if (cleaning) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Obsidian950)
                    } else {
                        Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Oza RAM & Cache", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Real Clean Result Summary
            lastCleanResult?.let { res ->
                val delta = res.ramAfterFreeMb - res.ramBeforeFreeMb
                val deltaLabel = if (delta >= 0) "+$delta MB" else "$delta MB"
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Obsidian800,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Ibyavuyemwo (nyakuri): hahanaguwe ${OwnerDiagnosticsHelper.formatBytes(res.freedBytes)} (${res.deletedFiles} files). RAM free: ${res.ramBeforeFreeMb} MB → ${res.ramAfterFreeMb} MB ($deltaLabel).",
                        style = MaterialTheme.typography.bodySmall,
                        color = Cyan400,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            // 24/7 Keep-Alive Quick Actions + System Apps Manager
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        DolphinAlwaysOnHelper.ensureRunning(context)
                        DolphinPermissionsHelper.openAutoStartOrBatterySettings(context)
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("fix_always_on_24_7_button"),
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, tint = Sapphire400, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isOverlayRunning) "24/7 Settings" else "Subiza 24/7",
                        style = MaterialTheme.typography.labelMedium,
                        color = Sapphire400,
                    )
                }
                OutlinedButton(
                    onClick = { DolphinPermissionsHelper.openAppDetailsSettings(context) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("open_system_app_info_button"),
                ) {
                    Icon(Icons.Rounded.SettingsApplications, contentDescription = null, tint = Cyan400, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("App Info", style = MaterialTheme.typography.labelMedium, color = Cyan400)
                }
            }
        }
    }
}
