package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.PhoneAiAgentExecutor
import com.example.ai.SimpleMathEvaluator
import com.example.desktop.DesktopCommandParser
import com.example.desktop.DesktopPreferencesStore
import com.example.desktop.TerminalCommand
import com.example.diagnostics.DeviceHealthSnapshot
import com.example.diagnostics.OwnerDiagnosticsHelper
import com.example.overlay.DolphinOverlayService
import com.example.planner.InstalledAppInfo
import com.example.ui.theme.Cyan400
import java.util.Locale
import kotlinx.coroutines.launch

private val GoldAccent = Color(0xFFFFD54F)
private val DeepGlass = Color(0xFF06163A)
private val CardGlass = Color(0xFF0D2457)

@Composable
internal fun rememberAppIconBitmap(context: Context, packageName: String): ImageBitmap? {
    return remember(packageName) {
        runCatching {
            val drawable: Drawable = context.packageManager.getApplicationIcon(packageName)
            val size = 96
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bmp.asImageBitmap()
        }.getOrNull()
    }
}

@Composable
internal fun DesktopAppsWindowContent(
    installedApps: List<InstalledAppInfo>,
    pinnedPackages: Set<String>,
    onTogglePin: (String) -> Unit,
    onLaunchApp: (InstalledAppInfo) -> Unit,
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    val filtered = remember(installedApps, search) {
        val q = search.trim().lowercase(Locale.ROOT)
        if (q.isBlank()) installedApps
        else installedApps.filter {
            it.label.lowercase(Locale.ROOT).contains(q) ||
                it.packageName.lowercase(Locale.ROOT).contains(q)
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Rondera app (${installedApps.size})...", color = Color(0xFF9EB5D4), fontSize = 12.sp) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = Cyan400, modifier = Modifier.size(18.dp)) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = GoldAccent,
                unfocusedBorderColor = Cyan400.copy(alpha = 0.4f),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedContainerColor = DeepGlass,
                unfocusedContainerColor = DeepGlass,
            ),
            modifier = Modifier.fillMaxWidth().testTag("desktop_apps_search"),
        )
        Text(
            text = "Apps za Android zifunguka muri window ya Android (split/adjacent). Kanda pin kugira uyihe kuri Desktop.",
            color = Color(0xFFB8CCE6),
            fontSize = 10.sp,
            lineHeight = 13.sp,
        )
        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nta app ibonetse.", color = Color(0xFF9EB5D4), fontSize = 12.sp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 88.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    val iconBmp = rememberAppIconBitmap(context, app.packageName)
                    val isPinned = pinnedPackages.contains(app.packageName)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = CardGlass.copy(alpha = 0.72f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = if (isPinned) GoldAccent.copy(alpha = 0.7f) else Cyan400.copy(alpha = 0.25f),
                                shape = RoundedCornerShape(10.dp),
                            )
                            .clickable { onLaunchApp(app) },
                    ) {
                        Column(
                            modifier = Modifier.padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (iconBmp != null) {
                                    Image(
                                        bitmap = iconBmp,
                                        contentDescription = app.label,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .align(Alignment.Center),
                                    )
                                } else {
                                    Icon(
                                        Icons.Rounded.Apps,
                                        contentDescription = app.label,
                                        tint = Cyan400,
                                        modifier = Modifier.size(32.dp).align(Alignment.Center),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .minimumInteractiveComponentSize()
                                        .clickable { onTogglePin(app.packageName) },
                                    contentAlignment = Alignment.TopEnd,
                                ) {
                                    Icon(
                                        Icons.Rounded.PushPin,
                                        contentDescription = if (isPinned) "Kura kuri Desktop" else "Shira kuri Desktop",
                                        tint = if (isPinned) GoldAccent else Color(0xFF6B85AA),
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = app.label,
                                color = Color.White,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DesktopTerminalWindowContent(
    installedApps: List<InstalledAppInfo>,
    onExitDesktop: () -> Unit,
    onStatusToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val lines = remember {
        mutableStateListOf(
            "Dolphin OS Console v1.0",
            "Andika 'help' kugira ubone amategeko yose.",
            "Canke andika itegeko nka: open whatsapp, youtube Calm Down, battery, calc 12*8.",
        )
    }

    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) {
            listState.animateScrollToItem(lines.lastIndex)
        }
    }

    fun runCommand(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return
        lines.add("$ $trimmed")
        input = ""
        when (val cmd = DesktopCommandParser.parseTerminalCommand(trimmed)) {
            TerminalCommand.Help -> {
                lines.add("Amategeko: help | apps | battery | storage | ram | gps | open <app> | youtube <song> | calc <expr> | clear | exit")
            }
            TerminalCommand.Apps -> {
                val sample = installedApps.take(20).joinToString(", ") { it.label }
                lines.add("Apps (${installedApps.size}): $sample${if (installedApps.size > 20) " ..." else ""}")
            }
            TerminalCommand.Battery -> {
                val h = OwnerDiagnosticsHelper.readDeviceHealth(context)
                lines.add("Batiri: ${h.batteryPercent}% (${if (h.isCharging) "iriko iracajwa" else "iriko irakoreshwa"})")
            }
            TerminalCommand.Storage -> {
                val h = OwnerDiagnosticsHelper.readDeviceHealth(context)
                lines.add(String.format(Locale.US, "Ububiko: %.1f GB free / %.1f GB total", h.storageFreeGb, h.storageTotalGb))
            }
            TerminalCommand.Ram -> {
                val h = OwnerDiagnosticsHelper.readDeviceHealth(context)
                lines.add("RAM: ${h.ramFreeMb} MB free / ${h.ramTotalMb} MB total")
            }
            TerminalCommand.Gps -> {
                val ok = DolphinOverlayService.showFloatingTrailMapPopup(context)
                lines.add(if (ok) "Nafunguye akadirisha ka GPS Map." else "Tangira uruhusha rwa Overlay kugira ufungure akadirisha ka GPS.")
            }
            is TerminalCommand.Youtube -> {
                val ok = DolphinOverlayService.showYouTubeMiniPlayer(context, query = cmd.query)
                if (ok) {
                    lines.add("Nafunguye YouTube mini-player: ${cmd.query}")
                } else {
                    DesktopCommandParser.openSystemUrl(context, "https://www.youtube.com/results?search_query=${Uri.encode(cmd.query)}")
                    lines.add("Nafunguye YouTube browser: ${cmd.query}")
                }
            }
            is TerminalCommand.OpenApp -> {
                val match = installedApps.firstOrNull {
                    it.label.equals(cmd.target, ignoreCase = true) ||
                        it.label.contains(cmd.target, ignoreCase = true) ||
                        it.packageName.contains(cmd.target, ignoreCase = true)
                }
                if (match != null) {
                    val launched = DesktopCommandParser.launchAppDesktopStyle(context, match.packageName)
                    lines.add(if (launched) "Nafunguye ${match.label}." else "Sinashoboye gufungura ${match.label}.")
                } else {
                    lines.add("Sinabonye app yitwa '${cmd.target}'.")
                }
            }
            is TerminalCommand.Calc -> {
                val res = runCatching { SimpleMathEvaluator.evaluate(cmd.expression) }.getOrNull()
                lines.add(if (res != null) "= $res" else "Imibare ntiyumvikanye: ${cmd.expression}")
            }
            TerminalCommand.Clear -> {
                lines.clear()
                lines.add("Console yasibwe.")
            }
            TerminalCommand.Exit -> onExitDesktop()
            is TerminalCommand.Agent -> {
                if (busy) return
                busy = true
                scope.launch {
                    val result = runCatching {
                        PhoneAiAgentExecutor.executePhoneGoal(context = context, rawPrompt = cmd.raw)
                    }.getOrNull()
                    if (result != null) {
                        lines.add(result.replyText.take(280))
                        onStatusToast("AI Agent yarangije.")
                    } else {
                        lines.add("AI Agent ntishoboye gukora iryo tegeko ubu.")
                    }
                    busy = false
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(Color(0xFF020B1F)).padding(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("help", "battery", "storage", "ram", "apps", "gps", "clear").forEach { chip ->
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = CardGlass,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .border(1.dp, Cyan400.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                        .clickable { runCommand(chip) },
                ) {
                    Text(
                        text = chip,
                        color = GoldAccent,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(lines) { line ->
                Text(
                    text = line,
                    color = if (line.startsWith("$ ")) GoldAccent else Color(0xFF86EFAC),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Andika itegeko...", color = Color(0xFF6B85AA), fontSize = 11.sp) },
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = GoldAccent,
                    unfocusedBorderColor = Cyan400.copy(alpha = 0.4f),
                    focusedContainerColor = DeepGlass,
                    unfocusedContainerColor = DeepGlass,
                ),
                modifier = Modifier.weight(1f).testTag("desktop_terminal_input"),
            )
            IconButton(
                onClick = { runCommand(input) },
                enabled = !busy,
                modifier = Modifier.testTag("desktop_terminal_send"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Rungika itegeko", tint = GoldAccent)
            }
        }
    }
}

@Composable
internal fun DesktopNotepadWindowContent(onStatusToast: (String) -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(DesktopPreferencesStore.loadNotepadText(context)) }

    Column(modifier = Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Yabitswe ubwonyene · ${text.length} indome",
                color = Cyan400,
                fontSize = 10.sp,
            )
            Row {
                IconButton(onClick = {
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("Dolphin Notepad", text))
                    onStatusToast("Inyandiko yakopiwe.")
                }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Kopi inyandiko", tint = GoldAccent, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = {
                    text = ""
                    DesktopPreferencesStore.saveNotepadText(context, "")
                    onStatusToast("Notepad yasibwe.")
                }) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Siba inyandiko", tint = Color(0xFFFCA5A5), modifier = Modifier.size(18.dp))
                }
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = {
                text = it
                DesktopPreferencesStore.saveNotepadText(context, it)
            },
            placeholder = { Text("Andika ivyiyumviro, inyandiko canke urutonde hano...", color = Color(0xFF9EB5D4), fontSize = 12.sp) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = GoldAccent,
                unfocusedBorderColor = Cyan400.copy(alpha = 0.35f),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedContainerColor = DeepGlass,
                unfocusedContainerColor = DeepGlass,
            ),
            modifier = Modifier.fillMaxWidth().weight(1f).testTag("desktop_notepad_field"),
        )
    }
}

@Composable
internal fun DesktopCalculatorWindowContent() {
    var expr by remember { mutableStateOf("") }
    var resultText by remember { mutableStateOf("0") }
    val keys = listOf(
        listOf("C", "(", ")", "÷"),
        listOf("7", "8", "9", "×"),
        listOf("4", "5", "6", "-"),
        listOf("1", "2", "3", "+"),
        listOf("0", ".", "⌫", "="),
    )

    fun evaluateNow() {
        val sanitized = expr.replace("×", "*").replace("÷", "/")
        if (sanitized.isBlank()) {
            resultText = "0"
            return
        }
        val value = runCatching { SimpleMathEvaluator.evaluate(sanitized) }.getOrNull()
        resultText = if (value == null || value.isNaN() || value.isInfinite()) {
            "Ikosa"
        } else {
            if (value % 1.0 == 0.0) value.toLong().toString() else String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF020B1F))
                .border(1.dp, Cyan400.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Text(expr.ifBlank { " " }, color = Color(0xFF9EB5D4), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(resultText, color = GoldAccent, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            keys.forEach { row ->
                Row(modifier = Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { key ->
                        val isAction = key == "="
                        val isOp = key in setOf("+", "-", "×", "÷", "(", ")", "C", "⌫")
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = when {
                                isAction -> GoldAccent
                                isOp -> Color(0xFF15377E)
                                else -> CardGlass
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    when (key) {
                                        "C" -> { expr = ""; resultText = "0" }
                                        "⌫" -> if (expr.isNotEmpty()) expr = expr.dropLast(1)
                                        "=" -> evaluateNow()
                                        else -> expr += key
                                    }
                                },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = key,
                                    color = if (isAction) Color(0xFF041336) else if (isOp) Cyan400 else Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DesktopSystemInfoWindowContent(
    health: DeviceHealthSnapshot,
    onRefresh: () -> Unit,
    onStatusToast: (String) -> Unit,
) {
    val context = LocalContext.current
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(health.modelName, color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton(onClick = { onRefresh(); onStatusToast("Amakuru yasubiriwe gusomwa.") }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Vugurura amakuru", tint = Cyan400, modifier = Modifier.size(18.dp))
                }
            }
            Text(health.androidVersion, color = Color(0xFFB8CCE6), fontSize = 11.sp)
        }
        item {
            SystemStatRow(
                icon = if (health.isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                label = "Batiri",
                value = "${health.batteryPercent}%${if (health.isCharging) " • Iracajwa" else ""}",
            )
        }
        item {
            SystemStatRow(
                icon = Icons.Rounded.Storage,
                label = "Ububiko (Storage)",
                value = String.format(Locale.US, "%.1f / %.1f GB free", health.storageFreeGb, health.storageTotalGb),
            )
        }
        item {
            SystemStatRow(
                icon = Icons.Rounded.Memory,
                label = "RAM",
                value = "${health.ramFreeMb} / ${health.ramTotalMb} MB free",
            )
        }
        item {
            SystemStatRow(
                icon = Icons.Rounded.Wifi,
                label = "Network",
                value = health.networkLabel,
            )
        }
        item { HorizontalDivider(color = Cyan400.copy(alpha = 0.25f)) }
        item {
            Text(
                text = "Kugira apps za Android zifunguke mu budirisha buto (freeform), ushobora gukoresha Android Desktop/Freeform muri Developer Options canke ukagira Dolphin Default Home Screen.",
                color = Color(0xFFB8CCE6),
                fontSize = 10.sp,
                lineHeight = 14.sp,
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = { DesktopCommandParser.openSettingsScreen(context, Settings.ACTION_HOME_SETTINGS) },
                    colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = Color(0xFF041336)),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Home, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Shira kuri Default Home Screen", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { DesktopCommandParser.openSettingsScreen(context, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.DeveloperMode, contentDescription = null, tint = Cyan400, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Android Freeform / Desktop Options", color = Color.White, fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = { DesktopCommandParser.openSettingsScreen(context, Settings.ACTION_SETTINGS) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Android Settings", color = Color.White, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun SystemStatRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(CardGlass.copy(alpha = 0.7f))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(20.dp))
        Column {
            Text(label, color = Color(0xFF9EB5D4), fontSize = 10.sp)
            Text(value, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

private data class PickedDesktopFile(val name: String, val sizeLabel: String, val mime: String, val uri: Uri)

@Composable
internal fun DesktopFilesWindowContent(onStatusToast: (String) -> Unit) {
    val context = LocalContext.current
    val pickedFiles = remember { mutableStateListOf<PickedDesktopFile>() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val cr = context.contentResolver
                var name = uri.lastPathSegment ?: "File"
                var size = 0L
                cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        name = c.getString(0) ?: name
                        size = if (!c.isNull(1)) c.getLong(1) else 0L
                    }
                }
                val mime = cr.getType(uri) ?: "application/octet-stream"
                val sizeLabel = if (size > 1024 * 1024) String.format(Locale.US, "%.1f MB", size / (1024.0 * 1024.0))
                else if (size > 1024) "${size / 1024} KB" else "$size B"
                pickedFiles.add(0, PickedDesktopFile(name, sizeLabel, mime, uri))
            }.onFailure {
                onStatusToast("Sinashoboye gusoma file.")
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { picker.launch(arrayOf("*/*")) },
                colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = Color(0xFF041336)),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Hitamo File", fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
            OutlinedButton(
                onClick = {
                    val ok = runCatching {
                        context.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        true
                    }.getOrDefault(false)
                    if (!ok) onStatusToast("Files app ntiyabonetse.")
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Downloads", color = Color.White, fontSize = 11.sp)
            }
        }
        if (pickedFiles.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Kanda 'Hitamo File' kugira ubone amafoto, inyandiko canke PDF kuri telefone yawe (zero storage permissions).",
                    color = Color(0xFF9EB5D4),
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(12.dp),
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxSize()) {
                items(pickedFiles, key = { it.uri.toString() + it.name }) { file ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(CardGlass)
                            .clickable {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW)
                                            .setDataAndType(file.uri, file.mime)
                                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }.onFailure { onStatusToast("Nta app yugurura ubu bwoko bwa file.") }
                            }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Description, contentDescription = null, tint = Cyan400, modifier = Modifier.size(22.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.name, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${file.sizeLabel} · ${file.mime}", color = Color(0xFF9EB5D4), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Fungura file", tint = GoldAccent, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun DesktopQuickWebWindowContent(onStatusToast: (String) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val bookmarks = listOf(
        "Google" to "https://www.google.com",
        "YouTube" to "https://m.youtube.com",
        "BBC Gahuza" to "https://www.bbc.com/gahuza",
        "Wikipedia" to "https://en.wikipedia.org",
        "Facebook" to "https://m.facebook.com",
    )

    Column(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("https://... canke rondera", color = Color(0xFF9EB5D4), fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Rounded.Language, contentDescription = null, tint = Cyan400, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = GoldAccent,
                    unfocusedBorderColor = Cyan400.copy(alpha = 0.4f),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedContainerColor = DeepGlass,
                    unfocusedContainerColor = DeepGlass,
                ),
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    val ok = DesktopCommandParser.openSystemUrl(context, query.ifBlank { "https://www.google.com" })
                    if (!ok) onStatusToast("URL ntiyashobotse gufungurwa.")
                },
                colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = Color(0xFF041336)),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Go", fontWeight = FontWeight.Bold)
            }
        }
        Text("Bookmarks", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 120.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(bookmarks) { (label, url) ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CardGlass,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .border(1.dp, Cyan400.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                        .clickable {
                            if (!DesktopCommandParser.openSystemUrl(context, url)) {
                                onStatusToast("Sinashoboye gufungura $label.")
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Language, contentDescription = label, tint = Cyan400, modifier = Modifier.size(18.dp))
                        Text(label, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
