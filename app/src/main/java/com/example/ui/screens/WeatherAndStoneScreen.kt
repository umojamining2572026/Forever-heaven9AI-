package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.ai.RenderBackendClient
import com.example.audio.DolphinVoiceEngine
import com.example.nature.DailyWeatherPoint
import com.example.nature.HourlyWeatherPoint
import com.example.nature.WeatherCityResult
import com.example.nature.WeatherForecastClient
import com.example.nature.WeatherForecastSnapshot
import com.example.planner.DailyPlannerNotifications
import com.example.planner.DailyPlannerScheduler
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian700
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire500
import com.example.ui.theme.Sapphire900
import com.example.ui.theme.Slate200
import com.example.ui.theme.Slate400
import com.example.ui.theme.Slate50
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun WeatherAndStoneScreen(
    backendClient: RenderBackendClient,
    defaultLanguage: String,
    ttsSpeechRate: Float,
    ttsPitch: Float,
    voiceLanguageCode: String,
    voiceGenderPref: String,
    voiceName: String,
    isOnline: Boolean,
    initialSubTab: Int = 0,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    var subTab by rememberSaveable { mutableIntStateOf(initialSubTab.coerceIn(0, 1)) }
    val voiceEngine = remember { DolphinVoiceEngine(context) }

    DisposableEffect(Unit) {
        onDispose {
            voiceEngine.stop()
            voiceEngine.release()
        }
    }

    val speakText: (String) -> Unit = remember(defaultLanguage, ttsSpeechRate, ttsPitch, voiceLanguageCode, voiceGenderPref, voiceName) {
        { text ->
            voiceEngine.speak(
                rawText = text,
                utteranceId = "nature_${System.currentTimeMillis()}",
                preferredLanguage = defaultLanguage,
                speechRate = ttsSpeechRate,
                pitch = ttsPitch,
                voiceLanguageOverride = voiceLanguageCode,
                voiceGenderPref = voiceGenderPref,
                selectedVoiceName = voiceName,
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian950)
    ) {
        // Two-mode switcher: Ikirere & Imvura | Amabuye AI
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Obsidian900)
                .border(1.dp, Obsidian700, RoundedCornerShape(14.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SegmentTabButton(
                label = "Ikirere & Imvura",
                icon = Icons.Rounded.Cloud,
                selected = subTab == 0,
                testTag = "weather_subtab_forecast",
                onClick = { subTab = 0 },
                modifier = Modifier.weight(1f),
            )
            SegmentTabButton(
                label = "Amabuye AI",
                icon = Icons.Rounded.Diamond,
                selected = subTab == 1,
                testTag = "weather_subtab_stones",
                onClick = { subTab = 1 },
                modifier = Modifier.weight(1f),
            )
        }

        AnimatedContent(
            targetState = subTab,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "weatherStoneSubTab",
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { tab ->
            if (tab == 0) {
                WeatherSectionContent(
                    isOnline = isOnline,
                    onSpeak = speakText,
                    onShowMessage = onShowMessage,
                )
            } else {
                StoneScannerSection(
                    backendClient = backendClient,
                    defaultLanguage = defaultLanguage,
                    isOnline = isOnline,
                    onSpeak = speakText,
                    onShowMessage = onShowMessage,
                )
            }
        }
    }
}

@Composable
private fun SegmentTabButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) Sapphire500 else Color.Transparent
    val fg = if (selected) Slate50 else Slate400
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) Cyan400 else Slate400,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WeatherSectionContent(
    isOnline: Boolean,
    onSpeak: (String) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var snapshot by remember { mutableStateOf(WeatherForecastClient.loadCachedForecast(context)) }
    var loading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var alertsEnabled by remember { mutableStateOf(WeatherForecastClient.isAlertsEnabled(context)) }
    var showCityDialog by remember { mutableStateOf(false) }

    fun loadWeather(preferGps: Boolean = false, checkAndNotify: Boolean = false) {
        if (loading) return
        scope.launch {
            loading = true
            errorText = null
            val res = WeatherForecastClient.refreshSavedOrGps(context, preferGps = preferGps)
            res.onSuccess { (latest, previous) ->
                snapshot = latest
                if (checkAndNotify) {
                    val alert = WeatherForecastClient.detectWeatherChangeAlert(latest, previous)
                    val summary = WeatherForecastClient.buildRainSummary(latest)
                    if (alert != null) {
                        DailyPlannerNotifications.showWeatherAlertNotification(context, alert.title, alert.body)
                        onShowMessage(alert.title)
                    } else {
                        onShowMessage("${summary.headline}: ${latest.currentTempC.toInt()}°C")
                    }
                }
            }.onFailure { err ->
                errorText = err.localizedMessage ?: "Ntivyakunze gukura amakuru y'ikirere."
            }
            loading = false
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            loadWeather(preferGps = true, checkAndNotify = false)
        } else {
            onShowMessage("Ushobora guhitamo igisagara ukoresheje 'Hindura ahantu'.")
        }
    }

    LaunchedEffect(Unit) {
        val lastAgeMs = snapshot?.let { System.currentTimeMillis() - it.fetchedAtMs } ?: Long.MAX_VALUE
        if (isOnline && lastAgeMs > 20 * 60 * 1000L) {
            loadWeather(preferGps = true, checkAndNotify = false)
        }
        if (alertsEnabled) {
            DailyPlannerScheduler.scheduleWeatherCheck(context, intervalHours = 3L)
        }
    }

    if (showCityDialog) {
        CityPickerDialog(
            onDismiss = { showCityDialog = false },
            onSelectCity = { city ->
                showCityDialog = false
                WeatherForecastClient.saveSelectedLocation(context, city.displayLabel(), city.latitude, city.longitude)
                scope.launch {
                    loading = true
                    errorText = null
                    WeatherForecastClient.fetchForecast(context, city.latitude, city.longitude, city.displayLabel())
                        .onSuccess { snapshot = it }
                        .onFailure { errorText = it.localizedMessage ?: "Ntivyakunze guhindura igisagara." }
                    loading = false
                }
            },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Location & Refresh bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Obsidian850,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, Obsidian700, RoundedCornerShape(12.dp))
                        .clickable { showCityDialog = true }
                        .testTag("weather_city_picker_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.LocationOn, contentDescription = "Ahantu", tint = Cyan400, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = snapshot?.locationName ?: WeatherForecastClient.loadSavedLocation(context).first,
                            color = Slate50,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(Icons.Rounded.Search, contentDescription = "Hindura igisagara", tint = Slate400, modifier = Modifier.size(18.dp))
                    }
                }
                IconButton(
                    onClick = {
                        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        if (fine || coarse) {
                            loadWeather(preferGps = true, checkAndNotify = false)
                        } else {
                            locationPermissionLauncher.launch(
                                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                            )
                        }
                    },
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Obsidian850)
                        .border(1.dp, Obsidian700, CircleShape)
                        .testTag("weather_gps_button"),
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = "Koresha GPS", tint = Sapphire400)
                }
                IconButton(
                    onClick = { loadWeather(preferGps = false, checkAndNotify = false) },
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Obsidian850)
                        .border(1.dp, Obsidian700, CircleShape)
                        .testTag("weather_refresh_button"),
                ) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Cyan400, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Subira upime ikirere", tint = Emerald400)
                    }
                }
            }
        }

        if (errorText != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF3B1220),
                    modifier = Modifier.fillMaxWidth().border(1.dp, Rose400.copy(alpha = 0.6f), RoundedCornerShape(12.dp)),
                ) {
                    Text(
                        text = errorText.orEmpty(),
                        color = Slate50,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }

        val current = snapshot
        if (current == null) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Obsidian850,
                    modifier = Modifier.fillMaxWidth().border(1.dp, Obsidian700, RoundedCornerShape(18.dp)),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.Cloud, contentDescription = null, tint = Sapphire400, modifier = Modifier.size(48.dp))
                        Text(
                            text = if (loading) "Turiko turakura amakuru y'ikirere..." else "Amakuru y'ikirere ntaraboneka",
                            color = Slate50,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Fyonda hano kugira Dolphin imenye niba imvura igomba kurwa ubu canke mu misi ikurikira.",
                            color = Slate400,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(
                            onClick = { loadWeather(preferGps = false, checkAndNotify = false) },
                            colors = ButtonDefaults.buttonColors(containerColor = Sapphire500),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("weather_load_initial_button"),
                        ) {
                            Text("Reba ikirere ubu")
                        }
                    }
                }
            }
        } else {
            val rainSummary = WeatherForecastClient.buildRainSummary(current)

            // Hero Weather Card
            item {
                val heroBrush = weatherHeroGradient(current.currentWeatherCode)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(heroBrush)
                        .border(1.dp, Sapphire400.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                        .padding(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = String.format(Locale.US, "%.0f°C", current.currentTempC),
                                    color = Slate50,
                                    fontSize = 48.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                                Text(
                                    text = current.currentConditionKirundi,
                                    color = Slate200,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = String.format(Locale.US, "Bimeze nka %.0f°C · Yaheruka kuvugururwa %s", current.apparentTempC, formatClock(current.fetchedAtMs)),
                                    color = Slate200.copy(alpha = 0.82f),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = weatherIcon(current.currentWeatherCode),
                                    contentDescription = current.currentConditionKirundi,
                                    tint = if (WeatherForecastClient.isRainCode(current.currentWeatherCode)) Color(0xFF7DD3FC) else Cyan400,
                                    modifier = Modifier.size(64.dp),
                                )
                                IconButton(
                                    onClick = {
                                        onSpeak(
                                            "Ikirere muri ${current.locationName}: ${current.currentTempC.toInt()} dogere, ${current.currentConditionKirundi}. ${rainSummary.headline}. ${rainSummary.detail}"
                                        )
                                    },
                                    modifier = Modifier.testTag("weather_speak_button"),
                                ) {
                                    Icon(Icons.Rounded.VolumeUp, contentDescription = "Soma ikirere", tint = Slate50)
                                }
                            }
                        }

                        // Compact stats row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WeatherStatPill(
                                icon = Icons.Rounded.WaterDrop,
                                label = "Ubuhehere",
                                value = "${current.humidityPercent}%",
                                tint = Color(0xFF7DD3FC),
                                modifier = Modifier.weight(1f),
                            )
                            WeatherStatPill(
                                icon = Icons.Rounded.Air,
                                label = "Umuyaga",
                                value = "${current.windSpeedKmh.toInt()} km/h",
                                tint = Emerald400,
                                modifier = Modifier.weight(1f),
                            )
                            WeatherStatPill(
                                icon = Icons.Rounded.Cloud,
                                label = "Imvura ubu",
                                value = String.format(Locale.US, "%.1f mm", current.currentRainMm),
                                tint = Cyan400,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // Rain & Change Alert Banner
            item {
                val accent = when {
                    rainSummary.isStormRisk -> Rose400
                    rainSummary.isRainExpectedSoon -> Color(0xFF38BDF8)
                    rainSummary.nextRainDayLabel.isNotBlank() -> Amber400
                    else -> Emerald400
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = accent.copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(16.dp)),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = if (rainSummary.isStormRisk) Icons.Rounded.Thunderstorm else Icons.Rounded.WaterDrop,
                            contentDescription = "Iburira ry'imvura",
                            tint = accent,
                            modifier = Modifier.size(28.dp),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = rainSummary.headline,
                                color = Slate50,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = rainSummary.detail,
                                color = Slate200,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            // Hourly 24h Forecast
            item {
                Text(
                    text = "Amasaha 24 akurikira (Imvura & Ubushyuhe)",
                    color = Slate50,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(current.hourly, key = { it.isoTime }) { h ->
                        HourlyWeatherCard(h)
                    }
                }
            }

            // 7-day forecast
            item {
                Text(
                    text = "Iteganyagihe ry'imisi 7",
                    color = Slate50,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Obsidian850,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Obsidian700, RoundedCornerShape(16.dp)),
                ) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        current.daily.forEachIndexed { idx, day ->
                            DailyWeatherRow(day)
                            if (idx < current.daily.lastIndex) {
                                HorizontalDivider(color = Obsidian700.copy(alpha = 0.6f), modifier = Modifier.padding(horizontal = 14.dp))
                            }
                        }
                    }
                }
            }
        }

        // Background Weather Change Alert Settings
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Obsidian900,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Obsidian700, RoundedCornerShape(16.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.NotificationsActive,
                            contentDescription = "Iburira ry'ibihe",
                            tint = Cyan400,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Kuburirwa ku ihinduka ry'ibihe",
                                color = Slate50,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Dolphin iraba buri masaha 3 ikakumenyesha imvura yegereje canke ihinduka rikomeye.",
                                color = Slate400,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        Switch(
                            checked = alertsEnabled,
                            onCheckedChange = { enabled ->
                                alertsEnabled = enabled
                                WeatherForecastClient.setAlertsEnabled(context, enabled)
                                if (enabled) {
                                    DailyPlannerScheduler.scheduleWeatherCheck(context, intervalHours = 3L)
                                    onShowMessage("Dolphin izoguma iraba ihinduka ry'ibihe buri masaha 3.")
                                } else {
                                    DailyPlannerScheduler.cancelWeatherCheck(context)
                                    onShowMessage("Iburira ry'ibihe ryahagaritswe.")
                                }
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = Sapphire500, checkedThumbColor = Cyan400),
                            modifier = Modifier.testTag("weather_alerts_switch"),
                        )
                    }
                    OutlinedButton(
                        onClick = { loadWeather(preferGps = false, checkAndNotify = true) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("weather_check_now_button"),
                    ) {
                        Text("Raba ihinduka ubu & runga notification", color = Sapphire400)
                    }
                }
            }
        }
    }
}

@Composable
private fun WeatherStatPill(
    icon: ImageVector,
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Obsidian950.copy(alpha = 0.45f))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.height(2.dp))
        Text(value, color = Slate50, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, color = Slate200.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
private fun HourlyWeatherCard(point: HourlyWeatherPoint) {
    val rainHighlight = point.rainProbability >= 50 || point.rainMm >= 0.3
    Column(
        modifier = Modifier
            .width(74.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (rainHighlight) Color(0xFF0C3B66) else Obsidian850)
            .border(1.dp, if (rainHighlight) Color(0xFF38BDF8) else Obsidian700, RoundedCornerShape(14.dp))
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(point.hourLabel, color = Slate200, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        Icon(
            imageVector = weatherIcon(point.weatherCode),
            contentDescription = null,
            tint = if (rainHighlight) Color(0xFF7DD3FC) else Cyan400,
            modifier = Modifier.size(22.dp),
        )
        Text(String.format(Locale.US, "%.0f°", point.tempC), color = Slate50, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        Text(
            text = "${point.rainProbability}%",
            color = if (rainHighlight) Color(0xFF7DD3FC) else Slate400,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (rainHighlight) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

@Composable
private fun DailyWeatherRow(day: DailyWeatherPoint) {
    val rainy = day.rainProbabilityMax >= 45 || day.rainSumMm >= 0.5
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1.2f)) {
            Text(day.dayLabel, color = Slate50, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(day.conditionKirundi, color = Slate400, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(
            imageVector = weatherIcon(day.weatherCode),
            contentDescription = day.conditionKirundi,
            tint = if (rainy) Color(0xFF7DD3FC) else Cyan400,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(56.dp)) {
            Text(
                text = "${day.rainProbabilityMax}%",
                color = if (rainy) Color(0xFF7DD3FC) else Slate400,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (rainy) FontWeight.Bold else FontWeight.Normal,
            )
            if (day.rainSumMm >= 0.2) {
                Text(String.format(Locale.US, "%.1f mm", day.rainSumMm), color = Color(0xFF7DD3FC), style = MaterialTheme.typography.labelSmall)
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = String.format(Locale.US, "%.0f° / %.0f°", day.tempMinC, day.tempMaxC),
            color = Slate50,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun CityPickerDialog(
    onDismiss: () -> Unit,
    onSelectCity: (WeatherCityResult) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<WeatherCityResult>>(emptyList()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val quickCities = remember {
        listOf(
            WeatherCityResult("Bujumbura", "Burundi", "Bujumbura Mairie", -3.3822, 29.3644),
            WeatherCityResult("Gitega", "Burundi", "Gitega", -3.4271, 29.9246),
            WeatherCityResult("Ngozi", "Burundi", "Ngozi", -2.9075, 29.8306),
            WeatherCityResult("Kayanza", "Burundi", "Kayanza", -2.9221, 29.6293),
            WeatherCityResult("Rumonge", "Burundi", "Rumonge", -3.9736, 29.4386),
            WeatherCityResult("Muyinga", "Burundi", "Muyinga", -2.8451, 30.3414),
            WeatherCityResult("Makamba", "Burundi", "Makamba", -4.1348, 29.8040),
            WeatherCityResult("Kigali", "Rwanda", "Kigali", -1.9441, 30.0619),
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Obsidian900,
        title = { Text("Hitamo Igisagara / Intara", color = Slate50, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Andika izina (urugero: Kirundo)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Cyan400,
                            unfocusedBorderColor = Obsidian700,
                            focusedTextColor = Slate50,
                            unfocusedTextColor = Slate50,
                        ),
                        modifier = Modifier.weight(1f).testTag("weather_city_search_input"),
                    )
                    IconButton(
                        onClick = {
                            scope.launch {
                                searching = true
                                errorMsg = null
                                WeatherForecastClient.searchCities(query)
                                    .onSuccess { results = it }
                                    .onFailure { errorMsg = it.localizedMessage }
                                searching = false
                            }
                        },
                        modifier = Modifier.testTag("weather_city_search_submit"),
                    ) {
                        if (searching) CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Cyan400, strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.Search, contentDescription = "Rondera", tint = Cyan400)
                    }
                }
                if (errorMsg != null) {
                    Text(errorMsg.orEmpty(), color = Rose400, style = MaterialTheme.typography.labelSmall)
                }
                val listToShow = if (results.isNotEmpty()) results else quickCities
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listToShow.take(6).forEach { city ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Obsidian850)
                                .clickable { onSelectCity(city) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = Sapphire400, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(city.displayLabel(), color = Slate50, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Funga", color = Cyan400) }
        },
    )
}

private fun weatherIcon(code: Int): ImageVector = when {
    code in 95..99 -> Icons.Rounded.Thunderstorm
    WeatherForecastClient.isRainCode(code) -> Icons.Rounded.WaterDrop
    code == 3 || code == 45 || code == 48 -> Icons.Rounded.Cloud
    code == 1 || code == 2 -> Icons.Rounded.WbCloudy
    else -> Icons.Rounded.WbSunny
}

private fun weatherHeroGradient(code: Int): Brush = when {
    code in 95..99 -> Brush.linearGradient(listOf(Color(0xFF1F1652), Color(0xFF311B5C), Color(0xFF0E2F78)))
    WeatherForecastClient.isRainCode(code) -> Brush.linearGradient(listOf(Color(0xFF0A2E5C), Color(0xFF0F4C81), Color(0xFF082157)))
    else -> Brush.linearGradient(listOf(Color(0xFF0D4ED1), Color(0xFF1565F5), Color(0xFF0C3080)))
}

private fun formatClock(ms: Long): String =
    runCatching { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms)) }.getOrDefault("--:--")
