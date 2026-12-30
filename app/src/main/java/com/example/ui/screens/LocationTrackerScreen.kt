package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.location.DolphinLocationTrackingService
import com.example.location.LocationPoint
import com.example.location.LocationTrailStore
import com.example.overlay.DolphinOverlayService
import com.example.overlay.DolphinPermissionsHelper
import com.example.overlay.WhatsAppCallLocationHelper
import kotlinx.coroutines.delay
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire900
import java.util.Locale

private val GoldAccent = Color(0xFFFFD54F)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationTrackerScreen(
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val trail by LocationTrailStore.points.collectAsStateWithLifecycle()
    val isTracking by LocationTrailStore.isTracking.collectAsStateWithLifecycle()
    val sessionExpiresAtMs by LocationTrailStore.sessionExpiresAtMs.collectAsStateWithLifecycle()

    var mapMode by remember { mutableStateOf(LocationTrailStore.getMapMode(context)) }
    val satelliteMode = mapMode == LocationTrailStore.MAP_MODE_SATELLITE
    val offlineMode = mapMode == LocationTrailStore.MAP_MODE_OFFLINE
    var hasLocation by remember { mutableStateOf(WhatsAppCallLocationHelper.hasLocationPermission(context)) }
    var hasFineLocation by remember { mutableStateOf(WhatsAppCallLocationHelper.hasFineLocationPermission(context)) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var pendingAutoStart by remember { mutableStateOf(false) }
    var nowClockMs by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(isTracking, sessionExpiresAtMs) {
        while (isTracking || sessionExpiresAtMs > System.currentTimeMillis()) {
            nowClockMs = System.currentTimeMillis()
            delay(20_000L)
        }
    }

    val remainingMs = remember(sessionExpiresAtMs, nowClockMs) {
        (sessionExpiresAtMs - nowClockMs).coerceAtLeast(0L)
    }
    val totalDistanceMeters = remember(trail) { LocationTrailStore.computeTotalDistanceMeters(trail) }
    val latestPoint = trail.lastOrNull()

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        hasLocation = WhatsAppCallLocationHelper.hasLocationPermission(context)
        hasFineLocation = WhatsAppCallLocationHelper.hasFineLocationPermission(context)
        if (hasLocation && pendingAutoStart) {
            pendingAutoStart = false
            val ok = DolphinLocationTrackingService.start(context)
            Toast.makeText(
                context,
                if (ok) "Dolphin yatangiye gukurikirana inzira yawe!" else "Ntivyashoboye gutangura GPS.",
                Toast.LENGTH_SHORT,
            ).show()
        } else if (!hasLocation) {
            pendingAutoStart = false
            Toast.makeText(context, "Emera uburenganzira bwa GPS kugira ikwereke aho ugiye.", Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(Unit) {
        LocationTrailStore.hydrate(context)
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasLocation = WhatsAppCallLocationHelper.hasLocationPermission(context)
                hasFineLocation = WhatsAppCallLocationHelper.hasFineLocationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    fun requestPermissionsAndStart() {
        val perms = buildList {
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        pendingAutoStart = true
        permissionLauncher.launch(perms)
    }

    fun captureCurrentFixNow() {
        if (!hasLocation) {
            requestPermissionsAndStart()
            return
        }
        val dev = WhatsAppCallLocationHelper.getDeviceLastKnownLocation(context)
        if (dev == null) {
            Toast.makeText(context, "Cama Location kuri telefone hama utegereze gato.", Toast.LENGTH_SHORT).show()
            return
        }
        LocationTrailStore.recordPoint(
            context = context,
            point = LocationPoint(
                lat = dev.latitude,
                lng = dev.longitude,
                accuracyM = 0f,
                timestampMs = System.currentTimeMillis(),
            ),
            forceSave = true,
        )
        Toast.makeText(
            context,
            String.format(Locale.US, "Aho uri hafashwe: %.5f, %.5f", dev.latitude, dev.longitude),
            Toast.LENGTH_SHORT,
        ).show()
    }

    val mapHtml = remember(trail.size, latestPoint?.timestampMs, mapMode) {
        LocationTrailStore.buildTrailMapHtml(
            trail = trail,
            satellite = satelliteMode,
            offlineOnly = offlineMode,
        )
    }

    Scaffold(
        containerColor = Obsidian950,
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Obsidian900,
                    titleContentColor = Color.White,
                ),
                navigationIcon = {
                    IconButton(onClick = onClose, modifier = Modifier.testTag("location_tracker_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Subira inyuma", tint = Color.White)
                    }
                },
                title = {
                    Column {
                        Text(
                            text = "Aho Ndi & Inzira (GPS)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (isTracking) Emerald400 else GoldAccent),
                            )
                            Text(
                                text = when {
                                    isTracking && remainingMs > 0L ->
                                        "12h Offline GPS · Hasigaye ${LocationTrailStore.formatRemainingDuration(remainingMs)}"
                                    isTracking -> "Iriko irakurikirana ubu (Offline GPS)"
                                    else -> "Yahagaze — fyonda Tangura (12h Offline)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isTracking) Emerald400 else GoldAccent,
                            )
                        }
                    }
                },
                actions = {
                    if (trail.isNotEmpty()) {
                        IconButton(
                            onClick = { showClearConfirm = true },
                            modifier = Modifier.testTag("clear_trail_button"),
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Siba inzira", tint = Rose400)
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Live Interactive Satellite / Map View with Gold Trail Polyline
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Obsidian850,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.5.dp, GoldAccent.copy(alpha = 0.7f), RoundedCornerShape(18.dp)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(270.dp)
                            .clip(RoundedCornerShape(18.dp)),
                    ) {
                        TrailMapWebView(
                            html = mapHtml,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            // 2. Metrics Bar (Points, Total Distance, Accuracy)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TrailMetricCard(
                        label = "Ahantu",
                        value = trail.size.toString(),
                        accent = GoldAccent,
                        modifier = Modifier.weight(1f),
                    )
                    TrailMetricCard(
                        label = "Intera",
                        value = LocationTrailStore.formatDistance(totalDistanceMeters),
                        accent = Emerald400,
                        modifier = Modifier.weight(1f),
                    )
                    TrailMetricCard(
                        label = "Igihe",
                        value = if (isTracking && remainingMs > 0L) {
                            LocationTrailStore.formatRemainingDuration(remainingMs)
                        } else {
                            "12h"
                        },
                        accent = if (isTracking) Cyan400 else GoldAccent,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 3. Primary Start / Stop 12h Offline Tracking Button + Floating Mini-Map Window Button
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            if (isTracking) {
                                DolphinLocationTrackingService.stop(context)
                                Toast.makeText(context, "Gukurikirana inzira vyahagaze.", Toast.LENGTH_SHORT).show()
                            } else if (!hasLocation) {
                                requestPermissionsAndStart()
                            } else {
                                val ok = DolphinLocationTrackingService.start(context)
                                Toast.makeText(
                                    context,
                                    if (ok) "Dolphin yatangiye (12h Offline GPS)!" else "Ntivyashoboye gutangura GPS.",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isTracking) Color(0xFF9F1239) else GoldAccent,
                            contentColor = if (isTracking) Color.White else Color(0xFF041336),
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("toggle_location_tracking_button"),
                    ) {
                        Icon(
                            imageVector = if (isTracking) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isTracking) "Hagarika" else "Tangura (12h)",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = {
                            if (!DolphinPermissionsHelper.canDrawOverlays(context)) {
                                Toast.makeText(
                                    context,
                                    "Emera 'Display over other apps' kugira akadirisha ka Maps gakareremba.",
                                    Toast.LENGTH_LONG,
                                ).show()
                                DolphinPermissionsHelper.openOverlayPermissionSettings(context)
                            } else {
                                val ok = DolphinOverlayService.showFloatingTrailMapPopup(context)
                                Toast.makeText(
                                    context,
                                    if (ok) "Akadirisha ka Dolphin GPS kafunguwe (Offline + Zoom)!" else "Ntivyashoboye gufungura akadirisha.",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Sapphire900,
                            contentColor = Cyan400,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .heightIn(min = 52.dp)
                            .border(1.2.dp, Cyan400, RoundedCornerShape(14.dp))
                            .testTag("open_floating_trail_map_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PictureInPictureAlt,
                            contentDescription = "Fungura akadirisha ka Maps",
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Akadirisha", fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }

            // 4. Secondary Controls: Instant Fix | Satellite/Map | Open Google Maps
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = ::captureCurrentFixNow,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("capture_fix_now_button"),
                    ) {
                        Icon(Icons.Rounded.GpsFixed, contentDescription = null, tint = Emerald400, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Fata Ubu", maxLines = 1, color = Emerald400)
                    }
                    OutlinedButton(
                        onClick = {
                            val next = when (mapMode) {
                                LocationTrailStore.MAP_MODE_OFFLINE -> LocationTrailStore.MAP_MODE_SATELLITE
                                LocationTrailStore.MAP_MODE_SATELLITE -> LocationTrailStore.MAP_MODE_MAP
                                else -> LocationTrailStore.MAP_MODE_OFFLINE
                            }
                            mapMode = next
                            LocationTrailStore.setMapMode(context, next)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("toggle_trail_satellite_button"),
                    ) {
                        Icon(Icons.Rounded.Layers, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = when (mapMode) {
                                LocationTrailStore.MAP_MODE_OFFLINE -> "Offline"
                                LocationTrailStore.MAP_MODE_SATELLITE -> "Satellite"
                                else -> "Map"
                            },
                            maxLines = 1,
                            color = GoldAccent,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val lat = latestPoint?.lat ?: -3.3822
                            val lng = latestPoint?.lng ?: 29.3644
                            WhatsAppCallLocationHelper.openGoogleMaps(
                                context = context,
                                lat = lat,
                                lng = lng,
                                label = "Aho Ndi (Dolphin)",
                                satellite = satelliteMode,
                                zoom = if (latestPoint != null) 16 else 6,
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("open_trail_google_maps_button"),
                    ) {
                        Icon(Icons.Rounded.Map, contentDescription = null, tint = Cyan400, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Maps", maxLines = 1, color = Cyan400)
                    }
                }
            }

            // 5. Privacy & Offline Note
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Obsidian800,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Offline 12h: GPS irakora amasaha 12 ata internet ikoreshwa (satellites za telefone). Urahindura zoom na +, − canke intoki zibiri (pinch). Akadirisha kagaragara hejuru y'izindi apps. Inzira yawe ibikwa kuri telefone yawe gusa.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            // 6. Visited Places History Log (Newest first)
            item {
                Text(
                    text = "Ahantu Naciye (${trail.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = GoldAccent,
                )
            }

            if (trail.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Obsidian850,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, Sapphire400.copy(alpha = 0.25f), RoundedCornerShape(14.dp)),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.MyLocation, contentDescription = null, tint = Cyan400, modifier = Modifier.size(28.dp))
                            Text(
                                text = "Nta hantu harafatwa ubu.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White,
                            )
                            Text(
                                text = "Fyonda 'Tangura Gukurikirana' canke 'Fata Ubu' kugira utangure kwerekana aho ugiye hose.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                val reversed = trail.asReversed().take(60)
                itemsIndexed(
                    items = reversed,
                    key = { index, p -> "${p.timestampMs}_${p.lat}_${p.lng}_$index" },
                ) { idx, point ->
                    val accLabel = if (point.accuracyM > 0f) " · ±${point.accuracyM.toInt()}m" else ""
                    val isLatest = idx == 0
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isLatest) Sapphire900 else Obsidian850,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = if (isLatest) Emerald400.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable {
                                WhatsAppCallLocationHelper.openGoogleMaps(
                                    context = context,
                                    lat = point.lat,
                                    lng = point.lng,
                                    label = "Aho nari ${LocationTrailStore.formatTimestamp(point.timestampMs)}",
                                    satellite = satelliteMode,
                                    zoom = 17,
                                )
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(if (isLatest) Emerald400.copy(alpha = 0.22f) else GoldAccent.copy(alpha = 0.18f)),
                            ) {
                                Icon(
                                    imageVector = if (isLatest) Icons.Rounded.MyLocation else Icons.Rounded.Map,
                                    contentDescription = null,
                                    tint = if (isLatest) Emerald400 else GoldAccent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isLatest) "Aho ndi ubu (Nyuma)" else LocationTrailStore.formatTimestamp(point.timestampMs),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isLatest) Emerald400 else Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = String.format(Locale.US, "%.5f, %.5f%s", point.lat, point.lng, accLabel),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Cyan400,
                                )
                                if (isLatest) {
                                    Text(
                                        text = LocationTrailStore.formatTimestamp(point.timestampMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Text(
                                text = "Map →",
                                style = MaterialTheme.typography.labelMedium,
                                color = GoldAccent,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Siba inzira yose?") },
            text = { Text("Ibi bizosiba ahantu hose (${trail.size}) habitswe kuri iyi telefone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        LocationTrailStore.clearAll(context)
                        showClearConfirm = false
                        Toast.makeText(context, "Inzira yose yasibwe.", Toast.LENGTH_SHORT).show()
                    },
                ) {
                    Text("Siba", color = Rose400, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Reka")
                }
            },
        )
    }
}

@Composable
private fun TrailMetricCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Obsidian850,
        modifier = modifier.border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun TrailMapWebView(
    html: String,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadsImagesAutomatically = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webChromeClient = WebChromeClient()
                webViewClient = WebViewClient()
                setBackgroundColor(AndroidColor.parseColor("#041336"))
                loadDataWithBaseURL("https://dolphin.local/", html, "text/html", "UTF-8", null)
                tag = html
            }
        },
        update = { wv ->
            if (wv.tag != html) {
                wv.tag = html
                wv.loadDataWithBaseURL("https://dolphin.local/", html, "text/html", "UTF-8", null)
            }
        },
    )
}
