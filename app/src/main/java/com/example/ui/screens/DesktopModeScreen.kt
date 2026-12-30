package com.example.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.FilterNone
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.example.R
import com.example.desktop.DesktopCommandParser
import com.example.desktop.DesktopPreferencesStore
import com.example.desktop.DesktopWindowKind
import com.example.desktop.DesktopWindowState
import com.example.diagnostics.OwnerDiagnosticsHelper
import com.example.overlay.DolphinOverlayService
import com.example.planner.AppCommandLauncher
import com.example.planner.InstalledAppInfo
import com.example.ui.theme.Cyan400
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val DesktopGold = Color(0xFFFFD54F)
private val TaskbarBg = Color(0xEE04102C)
private val WindowHeaderBg = Color(0xFF0C2355)
private val WindowBodyBg = Color(0xF0061538)

private data class DesktopShortcut(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val accent: Color,
    val onClick: () -> Unit,
)

@Composable
fun DesktopModeScreen(onExit: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val installedApps = remember { AppCommandLauncher.listInstalledApps(context) }
    var pinnedPackages by remember { mutableStateOf(DesktopPreferencesStore.loadPinnedPackages(context)) }
    var isLandscape by remember { mutableStateOf(DesktopPreferencesStore.isLandscapePreferred(context)) }
    var startMenuOpen by remember { mutableStateOf(false) }
    var startSearch by remember { mutableStateOf("") }
    var toastMessage by remember { mutableStateOf<String?>(null) }
    var health by remember { mutableStateOf(OwnerDiagnosticsHelper.readDeviceHealth(context)) }
    var clockText by remember { mutableStateOf(formatDesktopTime()) }
    var dateText by remember { mutableStateOf(formatDesktopDate()) }
    var zCounter by remember { mutableIntStateOf(1) }
    val windows = remember { mutableStateListOf<DesktopWindowState>() }

    LaunchedEffect(Unit) {
        while (true) {
            clockText = formatDesktopTime()
            dateText = formatDesktopDate()
            health = OwnerDiagnosticsHelper.readDeviceHealth(context)
            delay(15_000L)
        }
    }

    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(2800L)
            toastMessage = null
        }
    }

    fun showToast(msg: String) {
        toastMessage = msg
    }

    fun openWindow(kind: DesktopWindowKind) {
        startMenuOpen = false
        val existingIndex = windows.indexOfFirst { it.kind == kind }
        zCounter += 1
        if (existingIndex >= 0) {
            windows[existingIndex] = windows[existingIndex].copy(isMinimized = false, zIndex = zCounter)
        } else {
            val offset = (windows.size % 5) * 18f
            windows.add(
                DesktopWindowState(
                    kind = kind,
                    xDp = 12f + offset,
                    yDp = 16f + offset,
                    zIndex = zCounter,
                )
            )
        }
    }

    fun bringToFront(id: String) {
        val idx = windows.indexOfFirst { it.id == id }
        if (idx >= 0) {
            zCounter += 1
            windows[idx] = windows[idx].copy(isMinimized = false, zIndex = zCounter)
        }
    }

    fun toggleMinimize(id: String) {
        val idx = windows.indexOfFirst { it.id == id }
        if (idx >= 0) {
            val cur = windows[idx]
            windows[idx] = cur.copy(isMinimized = !cur.isMinimized)
        }
    }

    fun toggleMaximize(id: String) {
        val idx = windows.indexOfFirst { it.id == id }
        if (idx >= 0) {
            zCounter += 1
            val cur = windows[idx]
            windows[idx] = cur.copy(isMaximized = !cur.isMaximized, zIndex = zCounter)
        }
    }

    fun closeWindow(id: String) {
        windows.removeAll { it.id == id }
    }

    fun launchInstalledApp(app: InstalledAppInfo) {
        startMenuOpen = false
        val ok = DesktopCommandParser.launchAppDesktopStyle(context, app.packageName, adjacent = true)
        showToast(if (ok) "Nafunguye ${app.label}..." else "Sinashoboye gufungura ${app.label}.")
    }

    fun toggleOrientation() {
        val next = !isLandscape
        isLandscape = next
        DesktopPreferencesStore.setLandscapePreferred(context, next)
        activity?.requestedOrientation = if (next) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        showToast(if (next) "Screen yahinduwe Landscape (PC)" else "Screen yasubiye Portrait")
    }

    BackHandler {
        when {
            startMenuOpen -> startMenuOpen = false
            windows.any { !it.isMinimized } -> {
                val top = windows.filter { !it.isMinimized }.maxByOrNull { it.zIndex }
                if (top != null) closeWindow(top.id)
            }
            else -> onExit()
        }
    }

    val shortcuts = remember(installedApps, pinnedPackages) {
        val base = listOf(
            DesktopShortcut("apps", "Apps Zose", Icons.Rounded.Apps, Cyan400) { openWindow(DesktopWindowKind.APPS) },
            DesktopShortcut("terminal", "Terminal AI", Icons.Rounded.Terminal, Color(0xFF4ADE80)) { openWindow(DesktopWindowKind.TERMINAL) },
            DesktopShortcut("files", "Files", Icons.Rounded.FolderOpen, DesktopGold) { openWindow(DesktopWindowKind.FILES) },
            DesktopShortcut("notepad", "Notepad", Icons.Rounded.Description, Color(0xFF93C5FD)) { openWindow(DesktopWindowKind.NOTEPAD) },
            DesktopShortcut("calc", "Calculator", Icons.Rounded.Calculate, Color(0xFFFBBF24)) { openWindow(DesktopWindowKind.CALCULATOR) },
            DesktopShortcut("browser", "Browser", Icons.Rounded.Language, Color(0xFF38BDF8)) { openWindow(DesktopWindowKind.QUICK_WEB) },
            DesktopShortcut("system", "System Info", Icons.Rounded.Info, Color(0xFFA78BFA)) {
                health = OwnerDiagnosticsHelper.readDeviceHealth(context)
                openWindow(DesktopWindowKind.SYSTEM_INFO)
            },
            DesktopShortcut("yt_mini", "YouTube Mini", Icons.Rounded.PlayCircle, Color(0xFFF87171)) {
                val ok = DolphinOverlayService.showYouTubeMiniPlayer(context, query = "trending music")
                if (!ok) {
                    DesktopCommandParser.openSystemUrl(context, "https://m.youtube.com")
                    showToast("Nafunguye YouTube (tangira Overlay kugira ibe mini-window).")
                }
            },
            DesktopShortcut("gps_map", "GPS Map", Icons.Rounded.MyLocation, DesktopGold) {
                val ok = DolphinOverlayService.showFloatingTrailMapPopup(context)
                if (!ok) showToast("Tangira uruhusha rwa Overlay muri Settings kugira ufungure GPS mini-map.")
            },
        )
        base
    }

    val pinnedInstalled = remember(installedApps, pinnedPackages) {
        installedApps.filter { pinnedPackages.contains(it.packageName) }.take(8)
    }

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF030B1F))) {
        // Wallpaper + Royal Blue glass tint + subtle PC grid
        AsyncImage(
            model = R.drawable.ic_fh_custom_cover,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0x88030F2E), Color(0xAA041336), Color(0xCC020A1E)))
            ),
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 36.dp.toPx()
            var x = 0f
            while (x < size.width) {
                drawLine(Color(0x1438BDF8), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                x += step
            }
            var y = 0f
            while (y < size.height) {
                drawLine(Color(0x1038BDF8), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                y += step
            }
        }

        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            // Top subtle status pill bar (Dolphin OS branding)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Computer, contentDescription = null, tint = DesktopGold, modifier = Modifier.size(16.dp))
                    Text("Dolphin OS • Computer Mode", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                Text(
                    text = "${windows.count { !it.isMinimized }} windows",
                    color = Cyan400,
                    fontSize = 11.sp,
                )
            }

            // Main Desktop Workspace (icons + floating draggable windows)
            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val maxWidthDp = maxWidth.value
                val maxHeightDp = maxHeight.value
                val density = LocalDensity.current

                // Desktop Icons Grid
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 84.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(shortcuts, key = { it.id }) { sc ->
                        DesktopShortcutTile(
                            label = sc.label,
                            icon = sc.icon,
                            accent = sc.accent,
                            onClick = sc.onClick,
                            modifier = Modifier.testTag("desktop_icon_${sc.id}"),
                        )
                    }
                    items(pinnedInstalled, key = { "pin_${it.packageName}" }) { app ->
                        val bmp = rememberAppIconBitmap(context, app.packageName)
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { launchInstalledApp(app) }
                                .padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xCC0A2255),
                                modifier = Modifier.size(48.dp).border(1.dp, DesktopGold.copy(alpha = 0.6f), RoundedCornerShape(12.dp)),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (bmp != null) {
                                        Image(bitmap = bmp, contentDescription = app.label, modifier = Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)))
                                    } else {
                                        Icon(Icons.Rounded.Apps, contentDescription = app.label, tint = DesktopGold, modifier = Modifier.size(26.dp))
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(app.label, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        }
                    }
                }

                // Multi-Window Layer
                windows.filter { !it.isMinimized }.sortedBy { it.zIndex }.forEach { win ->
                    val wDp = if (win.isMaximized) (maxWidthDp - 12f).coerceAtLeast(220f) else win.widthDp.coerceAtMost(maxWidthDp - 12f).coerceAtLeast(220f)
                    val hDp = if (win.isMaximized) (maxHeightDp - 12f).coerceAtLeast(200f) else win.heightDp.coerceAtMost(maxHeightDp - 12f).coerceAtLeast(200f)
                    val clampedX = if (win.isMaximized) 6f else win.xDp.coerceIn(4f, (maxWidthDp - wDp - 4f).coerceAtLeast(4f))
                    val clampedY = if (win.isMaximized) 6f else win.yDp.coerceIn(4f, (maxHeightDp - hDp - 4f).coerceAtLeast(4f))

                    val xPx = with(density) { clampedX.dp.roundToPx() }
                    val yPx = with(density) { clampedY.dp.roundToPx() }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = WindowBodyBg,
                        modifier = Modifier
                            .offset { IntOffset(xPx, yPx) }
                            .width(wDp.dp)
                            .height(hDp.dp)
                            .zIndex(win.zIndex.toFloat())
                            .shadow(12.dp, RoundedCornerShape(14.dp))
                            .border(1.2.dp, Cyan400.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                            .clickable { bringToFront(win.id) },
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Draggable Window Title Bar
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(WindowHeaderBg)
                                    .pointerInput(win.id, win.isMaximized) {
                                        if (!win.isMaximized) {
                                            detectDragGestures(
                                                onDragStart = { bringToFront(win.id) },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    val idx = windows.indexOfFirst { it.id == win.id }
                                                    if (idx >= 0) {
                                                        val cur = windows[idx]
                                                        val dxDp = dragAmount.x / density.density
                                                        val dyDp = dragAmount.y / density.density
                                                        windows[idx] = cur.copy(
                                                            xDp = (cur.xDp + dxDp).coerceIn(0f, (maxWidthDp - wDp).coerceAtLeast(0f)),
                                                            yDp = (cur.yDp + dyDp).coerceIn(0f, (maxHeightDp - hDp).coerceAtLeast(0f)),
                                                        )
                                                    }
                                                },
                                            )
                                        }
                                    }
                                    .padding(start = 12.dp, end = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = win.title,
                                    color = DesktopGold,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { toggleMinimize(win.id) }) {
                                    Icon(Icons.Rounded.Remove, contentDescription = "Minimize", tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { toggleMaximize(win.id) }) {
                                    Icon(
                                        if (win.isMaximized) Icons.Rounded.FilterNone else Icons.Rounded.CropSquare,
                                        contentDescription = if (win.isMaximized) "Restore" else "Maximize",
                                        tint = Cyan400,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                IconButton(onClick = { closeWindow(win.id) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Funga", tint = Color(0xFFFCA5A5), modifier = Modifier.size(18.dp))
                                }
                            }
                            HorizontalDivider(color = Cyan400.copy(alpha = 0.25f))
                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                when (win.kind) {
                                    DesktopWindowKind.APPS -> DesktopAppsWindowContent(
                                        installedApps = installedApps,
                                        pinnedPackages = pinnedPackages,
                                        onTogglePin = { pkg ->
                                            pinnedPackages = DesktopPreferencesStore.togglePinnedPackage(context, pkg)
                                            showToast(if (pinnedPackages.contains(pkg)) "Yashizwe kuri Desktop." else "Yakuwe kuri Desktop.")
                                        },
                                        onLaunchApp = ::launchInstalledApp,
                                    )
                                    DesktopWindowKind.TERMINAL -> DesktopTerminalWindowContent(
                                        installedApps = installedApps,
                                        onExitDesktop = onExit,
                                        onStatusToast = ::showToast,
                                    )
                                    DesktopWindowKind.NOTEPAD -> DesktopNotepadWindowContent(onStatusToast = ::showToast)
                                    DesktopWindowKind.CALCULATOR -> DesktopCalculatorWindowContent()
                                    DesktopWindowKind.SYSTEM_INFO -> DesktopSystemInfoWindowContent(
                                        health = health,
                                        onRefresh = { health = OwnerDiagnosticsHelper.readDeviceHealth(context) },
                                        onStatusToast = ::showToast,
                                    )
                                    DesktopWindowKind.FILES -> DesktopFilesWindowContent(onStatusToast = ::showToast)
                                    DesktopWindowKind.QUICK_WEB -> DesktopQuickWebWindowContent(onStatusToast = ::showToast)
                                }
                            }
                        }
                    }
                }

                // Start Menu Popup
                androidx.compose.animation.AnimatedVisibility(
                    visible = startMenuOpen,
                    enter = fadeIn() + slideInVertically { it / 3 },
                    exit = fadeOut() + slideOutVertically { it / 3 },
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).zIndex(9999f),
                ) {
                    StartMenuPanel(
                        search = startSearch,
                        onSearchChange = { startSearch = it },
                        installedApps = installedApps,
                        onOpenTool = ::openWindow,
                        onLaunchApp = ::launchInstalledApp,
                        onExit = onExit,
                    )
                }

                // Transient toast pill
                toastMessage?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color(0xEE0D2A66),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp)
                            .zIndex(10000f)
                            .border(1.dp, DesktopGold, RoundedCornerShape(20.dp)),
                    ) {
                        Text(msg, color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                    }
                }
            }

            // Bottom Taskbar (respects system navigation bars!)
            Surface(
                color = TaskbarBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .border(width = 1.dp, color = Cyan400.copy(alpha = 0.25f)),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // Start Button
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (startMenuOpen) DesktopGold else Color(0xFF14367A),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .border(1.dp, DesktopGold, RoundedCornerShape(10.dp))
                            .clickable { startMenuOpen = !startMenuOpen }
                            .testTag("desktop_start_button"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Computer,
                                contentDescription = "Start Menu",
                                tint = if (startMenuOpen) Color(0xFF041336) else DesktopGold,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                "Start",
                                color = if (startMenuOpen) Color(0xFF041336) else Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                            )
                        }
                    }

                    // Open Window Chips
                    Row(
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        windows.forEach { win ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (win.isMinimized) Color(0xFF0A1D47) else Color(0xFF1D4ED8),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .border(1.dp, if (win.isMinimized) Color.Transparent else DesktopGold, RoundedCornerShape(8.dp))
                                    .clickable {
                                        if (win.isMinimized) bringToFront(win.id) else toggleMinimize(win.id)
                                    },
                            ) {
                                Text(
                                    text = win.title.take(10),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }

                    // Live System Tray
                    IconButton(onClick = ::toggleOrientation, modifier = Modifier.testTag("desktop_rotate_button")) {
                        Icon(Icons.Rounded.ScreenRotation, contentDescription = "Hindura Landscape/Portrait", tint = if (isLandscape) DesktopGold else Cyan400, modifier = Modifier.size(18.dp))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                health = OwnerDiagnosticsHelper.readDeviceHealth(context)
                                openWindow(DesktopWindowKind.SYSTEM_INFO)
                            }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            if (health.isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                            contentDescription = "Batiri ${health.batteryPercent}%",
                            tint = DesktopGold,
                            modifier = Modifier.size(15.dp),
                        )
                        Text("${health.batteryPercent}%", color = Color.White, fontSize = 10.sp)
                        Column(horizontalAlignment = Alignment.End) {
                            Text(clockText, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text(dateText, color = Color(0xFF9EB5D4), fontSize = 8.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopShortcutTile(
    label: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xCC0A2255),
            modifier = Modifier.size(48.dp).border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(12.dp)),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(26.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun StartMenuPanel(
    search: String,
    onSearchChange: (String) -> Unit,
    installedApps: List<InstalledAppInfo>,
    onOpenTool: (DesktopWindowKind) -> Unit,
    onLaunchApp: (InstalledAppInfo) -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val filteredApps = remember(installedApps, search) {
        val q = search.trim().lowercase(Locale.ROOT)
        if (q.isBlank()) installedApps.take(12)
        else installedApps.filter { it.label.lowercase(Locale.ROOT).contains(q) }.take(20)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xF5061538),
        modifier = Modifier
            .width(300.dp)
            .heightIn(max = 430.dp)
            .shadow(16.dp, RoundedCornerShape(16.dp))
            .border(1.2.dp, DesktopGold.copy(alpha = 0.7f), RoundedCornerShape(16.dp)),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("Dolphin Start Menu", color = DesktopGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                IconButton(onClick = onExit, modifier = Modifier.testTag("desktop_exit_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ExitToApp, contentDescription = "Sohoka muri Computer Mode", tint = Color(0xFFFCA5A5))
                }
            }
            OutlinedTextField(
                value = search,
                onValueChange = onSearchChange,
                placeholder = { Text("Rondera app canke tool...", color = Color(0xFF9EB5D4), fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = Cyan400, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = DesktopGold,
                    unfocusedBorderColor = Cyan400.copy(alpha = 0.4f),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                ),
                modifier = Modifier.fillMaxWidth().testTag("desktop_start_search"),
            )
            // Quick system controls
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                QuickSysButton(Icons.Rounded.Wifi, "Wi-Fi") { DesktopCommandParser.openSettingsScreen(context, Settings.ACTION_WIFI_SETTINGS) }
                QuickSysButton(Icons.Rounded.Bluetooth, "BT") { DesktopCommandParser.openSettingsScreen(context, Settings.ACTION_BLUETOOTH_SETTINGS) }
                QuickSysButton(Icons.Rounded.VolumeUp, "Ijwi") { DesktopCommandParser.openSettingsScreen(context, Settings.ACTION_SOUND_SETTINGS) }
                QuickSysButton(Icons.Rounded.Settings, "Set") { DesktopCommandParser.openSettingsScreen(context, Settings.ACTION_SETTINGS) }
            }
            HorizontalDivider(color = Cyan400.copy(alpha = 0.25f))
            LazyColumn(modifier = Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StartToolChip("Apps", Icons.Rounded.Apps, Modifier.weight(1f)) { onOpenTool(DesktopWindowKind.APPS) }
                        StartToolChip("Terminal", Icons.Rounded.Terminal, Modifier.weight(1f)) { onOpenTool(DesktopWindowKind.TERMINAL) }
                        StartToolChip("Files", Icons.Rounded.FolderOpen, Modifier.weight(1f)) { onOpenTool(DesktopWindowKind.FILES) }
                    }
                }
                item { Spacer(Modifier.height(4.dp)) }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF0D2A66))
                            .clickable { DesktopCommandParser.openSettingsScreen(context, Settings.ACTION_HOME_SETTINGS) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Home, contentDescription = null, tint = DesktopGold, modifier = Modifier.size(18.dp))
                        Text("Shira Dolphin kuri Home Screen", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF0B2152))
                            .clickable { DesktopCommandParser.openSettingsScreen(context, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.DeveloperMode, contentDescription = null, tint = Cyan400, modifier = Modifier.size(18.dp))
                        Text("Android Freeform / Desktop Options", color = Color(0xFFB8CCE6), fontSize = 11.sp)
                    }
                }
                item { Text("Apps za Telefone", color = Cyan400, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp)) }
                items(filteredApps, key = { it.packageName }) { app ->
                    val bmp = rememberAppIconBitmap(context, app.packageName)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onLaunchApp(app) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (bmp != null) {
                            Image(bitmap = bmp, contentDescription = app.label, modifier = Modifier.size(26.dp).clip(CircleShape))
                        } else {
                            Icon(Icons.Rounded.Apps, contentDescription = app.label, tint = Cyan400, modifier = Modifier.size(24.dp))
                        }
                        Text(app.label, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickSysButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0D2457))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = label, tint = Cyan400, modifier = Modifier.size(18.dp))
        Text(label, color = Color.White, fontSize = 9.sp)
    }
}

@Composable
private fun StartToolChip(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = Color(0xFF12306E),
        modifier = modifier.heightIn(min = 48.dp).clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, contentDescription = label, tint = DesktopGold, modifier = Modifier.size(18.dp))
            Text(label, color = Color.White, fontSize = 10.sp)
        }
    }
}

private fun formatDesktopTime(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

private fun formatDesktopDate(): String =
    SimpleDateFormat("dd/MM", Locale.getDefault()).format(Date())
