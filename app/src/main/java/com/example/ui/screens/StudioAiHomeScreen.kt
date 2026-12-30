package com.example.ui.screens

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R

private data class StudioTile(
    val id: String,
    val destination: PhoneMenuDestination,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val gradStart: Color,
    val gradEnd: Color,
    val borderGlow: Color,
    val keywords: String,
)

@Composable
fun StudioAiHomeScreen(
    isOnline: Boolean,
    onSelect: (PhoneMenuDestination) -> Unit,
    onMicClick: () -> Unit,
    onLockClick: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val inspectionMode = LocalInspectionMode.current
    val heroPlaceholder = if (inspectionMode) painterResource(R.drawable.ic_fh_custom_cover) else null
    val orbPlaceholder = if (inspectionMode) painterResource(R.drawable.ic_fh_custom_cover) else null

    val coreTiles = remember {
        listOf(
            // Row 1
            StudioTile("dolphin_ai", PhoneMenuDestination.DOLPHIN_AI, "Dolphin AI", "Chat & Ubumenyi", Icons.Rounded.ChatBubble, Color(0xFF007BFF), Color(0xFF003B9E), Color(0xFF60C5FF), "ai chat ubwenge"),
            StudioTile("learn", PhoneMenuDestination.LEARN, "AI Ivyigwa", "Kwandika & Quiz", Icons.Rounded.AutoFixHigh, Color(0xFF7C3AED), Color(0xFF3B0764), Color(0xFFC084FC), "learn kwiga quiz"),
            StudioTile("voice_bubble", PhoneMenuDestination.VOICE_BUBBLE, "Ijwi Bubble", "Hura Ijwi", Icons.Rounded.Mic, Color(0xFF22C55E), Color(0xFF14532D), Color(0xFF86EFAC), "voice ijwi mic"),
            // Row 2
            StudioTile("overlay_chat", PhoneMenuDestination.OVERLAY_CHAT, "Akadirisha", "Floating chat", Icons.Rounded.PictureInPictureAlt, Color(0xFFFF6B00), Color(0xFF9A1C00), Color(0xFFFFB066), "overlay floating akadirisha"),
            StudioTile("video_studio", PhoneMenuDestination.VIDEO_STUDIO, "Video Studio", "AI Films", Icons.Rounded.PlayCircle, Color(0xFF06B6D4), Color(0xFF0E4F6B), Color(0xFF67E8F9), "video film studio"),
            StudioTile("music", PhoneMenuDestination.MUSIC, "Indirimbo", "Music player", Icons.Rounded.MusicNote, Color(0xFFEC4899), Color(0xFF701A75), Color(0xFFF9A8D4), "music song indirimbo"),
            // Row 3
            StudioTile("recorder", PhoneMenuDestination.RECORDER, "Recorder", "Fata amajwi", Icons.Rounded.GraphicEq, Color(0xFF10B981), Color(0xFF064E3B), Color(0xFF6EE7B7), "recorder audio"),
            StudioTile("social", PhoneMenuDestination.SOCIAL, "Social", "Auto reply", Icons.Rounded.Hub, Color(0xFFF59E0B), Color(0xFF78350F), Color(0xFFFDE68A), "social whatsapp facebook"),
            StudioTile("photo_search", PhoneMenuDestination.PHOTO_SEARCH, "Rondera Ifoto", "Social lookup", Icons.Rounded.Image, Color(0xFF0EA5E9), Color(0xFF0C4A6E), Color(0xFF7DD3FC), "photo ifoto search"),
            // Row 4
            StudioTile("planner", PhoneMenuDestination.PLANNER, "Ejo Planner", "Tegura umusi", Icons.Rounded.Bedtime, Color(0xFF8B5CF6), Color(0xFF3B0764), Color(0xFFD8B4FE), "plan ejo tomorrow"),
            StudioTile("tasks", PhoneMenuDestination.TASKS, "Tasks", "Ibikorwa", Icons.Rounded.Checklist, Color(0xFF16A34A), Color(0xFF052E16), Color(0xFF86EFAC), "tasks todo"),
            StudioTile("modules", PhoneMenuDestination.MODULES, "Modules", "Code & Tools", Icons.Rounded.Code, Color(0xFF2563EB), Color(0xFF172554), Color(0xFF93C5FD), "modules code"),
            // Row 5
            StudioTile("business", PhoneMenuDestination.BUSINESS, "Business Hub", "Ubucuruzi & stock", Icons.Rounded.Storefront, Color(0xFF14B8A6), Color(0xFF115E59), Color(0xFF5EEAD4), "business shop orders"),
            StudioTile("memory", PhoneMenuDestination.MEMORY, "Memory", "Ibuka vyose", Icons.Rounded.Psychology, Color(0xFFA855F7), Color(0xFF4C1D95), Color(0xFFE9D5FF), "memory ibuka"),
            StudioTile("automate", PhoneMenuDestination.AUTOMATE, "Automate", "Docs & Rules", Icons.Rounded.AutoFixHigh, Color(0xFFF97316), Color(0xFF7C2D12), Color(0xFFFDBA74), "automate docs"),
            // Row 6
            StudioTile("diagnostics", PhoneMenuDestination.DIAGNOSTICS, "Diagnostics", "Status & health", Icons.Rounded.VerifiedUser, Color(0xFF4ADE80), Color(0xFF14532D), Color(0xFFBBF7D0), "diagnostics health"),
            StudioTile("security", PhoneMenuDestination.SECURITY, "Security", "PIN & Camera", Icons.Rounded.Lock, Color(0xFFF43F5E), Color(0xFF881337), Color(0xFFFDA4AF), "security pin camera"),
            StudioTile("settings", PhoneMenuDestination.SETTINGS, "Settings", "API, Ijwi & URL", Icons.Rounded.Settings, Color(0xFF4F70B8), Color(0xFF1E2E5C), Color(0xFFA5B4FC), "settings url voice api"),
        )
    }

    val centerTiles = remember {
        listOf(
            StudioTile("ai_brain", PhoneMenuDestination.AI_BRAIN, "AI Brain", "Model Router", Icons.Rounded.Psychology, Color(0xFF0284C7), Color(0xFF082F49), Color(0xFF38BDF8), "brain router"),
            StudioTile("speed_center", PhoneMenuDestination.SPEED_CENTER, "Speed Center", "Latency & Cache", Icons.Rounded.Speed, Color(0xFF059669), Color(0xFF022C22), Color(0xFF34D399), "speed benchmark"),
            StudioTile("knowledge", PhoneMenuDestination.KNOWLEDGE, "Knowledge", "Research Lib", Icons.Rounded.MenuBook, Color(0xFF4F46E5), Color(0xFF1E1B4B), Color(0xFF818CF8), "knowledge research"),
            StudioTile("backup", PhoneMenuDestination.BACKUP, "Backup", "AES Recovery", Icons.Rounded.Backup, Color(0xFF0D9488), Color(0xFF042F2E), Color(0xFF2DD4BF), "backup restore"),
            StudioTile("privacy", PhoneMenuDestination.PRIVACY, "Privacy", "Data Controls", Icons.Rounded.Lock, Color(0xFFE11D48), Color(0xFF4C0519), Color(0xFFFB7185), "privacy memory"),
            StudioTile("developer", PhoneMenuDestination.DEVELOPER, "Developer", "Logs & Health", Icons.Rounded.BugReport, Color(0xFFD97706), Color(0xFF451A03), Color(0xFFFCD34D), "developer logs"),
        )
    }

    val q = query.trim().lowercase()
    val filteredCore = remember(q, coreTiles) {
        if (q.isBlank()) coreTiles else coreTiles.filter {
            it.title.lowercase().contains(q) || it.subtitle.lowercase().contains(q) || it.keywords.contains(q)
        }
    }
    val filteredCenters = remember(q, centerTiles) {
        if (q.isBlank()) centerTiles else centerTiles.filter {
            it.title.lowercase().contains(q) || it.subtitle.lowercase().contains(q) || it.keywords.contains(q)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF041336)),
    ) {
        // Royal Heaven photo spanning full-screen behind all menu buttons
        AsyncImage(
            model = R.drawable.ic_fh_custom_cover,
            contentDescription = null,
            placeholder = heroPlaceholder,
            error = heroPlaceholder,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0x38041336),
                            Color(0x66041336),
                            Color(0x7A041336),
                        )
                    )
                ),
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 1. Hero Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 6.dp, start = 2.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Glowing Royal Gold Orb Emblem
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .border(
                                width = 2.dp,
                                brush = Brush.sweepGradient(
                                    listOf(Color(0xFFFFD54F), Color(0xFF2B7BF7), Color(0xFFFFCA28), Color(0xFFFFD54F))
                                ),
                                shape = CircleShape,
                            )
                            .clickable { onSelect(PhoneMenuDestination.OVERLAY_CHAT) }
                            .testTag("hero_dolphin_orb"),
                    ) {
                        AsyncImage(
                            model = R.drawable.ic_fh_custom_cover,
                            contentDescription = "Dolphin AI Emblem",
                            placeholder = orbPlaceholder,
                            error = orbPlaceholder,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    // Center Brand Title: Dolphin AI 🐬 + Crown
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WorkspacePremium,
                                contentDescription = null,
                                tint = Color(0xFFFFD54F),
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "SMART ASSISTANT",
                                color = Color(0xFF67E8F9),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = buildAnnotatedString {
                                withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.ExtraBold)) {
                                    append("Dolphin ")
                                }
                                withStyle(SpanStyle(color = Color(0xFFFFD54F), fontWeight = FontWeight.ExtraBold, fontStyle = FontStyle.Italic)) {
                                    append("AI 🐬")
                                }
                            },
                            fontSize = 21.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Create • Automate • Innovate",
                            color = Color(0xFFD5E4F7),
                            fontSize = 10.sp,
                            fontStyle = FontStyle.Italic,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // Right Status / Lock Badge (tap to lock app)
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF4C1D95), Color(0xFF1D4ED8))
                                )
                            )
                            .border(1.2.dp, Color(0xFF60A5FA), RoundedCornerShape(14.dp))
                            .clickable { onLockClick() }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("hero_lock_badge"),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (isOnline) Color(0xFF00F090) else Color(0xFFFFB020)),
                                )
                                Text(
                                    text = if (isOnline) "ONLINE" else "OFFLINE",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.5.sp,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = "Funga App",
                                    tint = Color(0xFFBAE6FD),
                                    modifier = Modifier.size(11.dp),
                                )
                                Text("Funga", color = Color(0xFFE0F2FE), fontWeight = FontWeight.SemiBold, fontSize = 10.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // 2. Glowing Search Pill Bar
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(Color(0xEE08152E))
                        .border(
                            width = 1.4.dp,
                            brush = Brush.horizontalGradient(
                                listOf(Color(0xFF38BDF8), Color(0xFF2563EB), Color(0xFF00E5FF))
                            ),
                            shape = RoundedCornerShape(26.dp),
                        )
                        .padding(start = 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = Color(0xFFE0F2FE),
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = "Rondera igice (urugero: Social, Memory, Ijwi...)",
                                color = Color(0xFF9EB5D4),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                            cursorBrush = SolidColor(Color(0xFF00E5FF)),
                            modifier = Modifier.fillMaxWidth().testTag("studio_home_search"),
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Futa", tint = Color(0xFF9EB5D4), modifier = Modifier.size(18.dp))
                        }
                    }
                    IconButton(
                        onClick = onMicClick,
                        modifier = Modifier.testTag("studio_home_mic"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = "Vuga itegeko",
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            // 2b. Quick-Access Live GPS & Route Trail Banner
            if (q.isBlank() || "gps map location aho ndi inzira satellite".contains(q)) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xE60B2A6B), Color(0xE61E3A8A), Color(0xE63B2505))
                                )
                            )
                            .border(
                                width = 1.2.dp,
                                brush = Brush.horizontalGradient(
                                    listOf(Color(0xFF38BDF8), Color(0xFFFFD54F))
                                ),
                                shape = RoundedCornerShape(16.dp),
                            )
                            .clickable { onSelect(PhoneMenuDestination.MY_LOCATION) }
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                            .testTag("studio_home_location_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0x33FFD54F))
                                .border(1.dp, Color(0xFFFFD54F), CircleShape),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MyLocation,
                                contentDescription = "Aho Ndi & Inzira GPS",
                                tint = Color(0xFFFFD54F),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Aho Ndi & Inzira (Live GPS)",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Reba aho ugiye hose kuri Satellite Map",
                                color = Color(0xFFFFE082),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = Color(0xFFFFD54F),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            if (q.isBlank() || "computer desktop pc windows taskbar start menu ordinateur kompyuta".contains(q)) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xE6041B4B), Color(0xE60A2D72), Color(0xE60B4F6C))
                                )
                            )
                            .border(
                                width = 1.2.dp,
                                brush = Brush.horizontalGradient(
                                    listOf(Color(0xFFFFD54F), Color(0xFF38BDF8))
                                ),
                                shape = RoundedCornerShape(16.dp),
                            )
                            .clickable { onSelect(PhoneMenuDestination.DESKTOP_MODE) }
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                            .testTag("studio_home_desktop_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0x3338BDF8))
                                .border(1.dp, Color(0xFF38BDF8), CircleShape),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Computer,
                                contentDescription = "Computer Mode (Desktop)",
                                tint = Color(0xFF67E8F9),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Computer Mode (Dolphin Desktop)",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Windows, Start Menu, Taskbar & Apps zose",
                                color = Color(0xFFBAE6FD),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            // 3. Vibrant 3-Column Gradient Rows (18 Core Modules)
            val coreRows = filteredCore.chunked(3)
            items(coreRows.size) { rowIdx ->
                val rowItems = coreRows[rowIdx]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    rowItems.forEach { tile ->
                        GradientModuleTile(
                            tile = tile,
                            modifier = Modifier.weight(1f),
                            onClick = { onSelect(tile.destination) },
                        )
                    }
                    repeat(3 - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            // 4. Section Divider for 6 New Integrated Centers
            if (filteredCenters.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier.weight(1f).height(1.dp).background(
                                Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFF00E5FF)))
                            )
                        )
                        Text(
                            text = "Centres Nshasha (6)",
                            color = Color(0xFF67E8F9),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Box(
                            modifier = Modifier.weight(1f).height(1.dp).background(
                                Brush.horizontalGradient(listOf(Color(0xFF00E5FF), Color.Transparent))
                            )
                        )
                    }
                }

                val centerRows = filteredCenters.chunked(3)
                items(centerRows.size) { rowIdx ->
                    val rowItems = centerRows[rowIdx]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        rowItems.forEach { tile ->
                            GradientModuleTile(
                                tile = tile,
                                modifier = Modifier.weight(1f),
                                onClick = { onSelect(tile.destination) },
                            )
                        }
                        repeat(3 - rowItems.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            // 5. Glowing Footer Tagline
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier.weight(1f).height(1.5.dp).background(
                            Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFF38BDF8)))
                        )
                    )
                    Text(
                        text = "Dolphin AI 🐬 — Your Smart Assistant",
                        color = Color(0xFFE0F2FE),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontStyle = FontStyle.Italic,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        modifier = Modifier.weight(1f).height(1.5.dp).background(
                            Brush.horizontalGradient(listOf(Color(0xFF38BDF8), Color.Transparent))
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun GradientModuleTile(
    tile: StudioTile,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .heightIn(min = 78.dp)
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        tile.gradStart.copy(alpha = 0.24f),
                        Color(0x85041336),
                    ),
                )
            )
            .border(1.2.dp, tile.borderGlow.copy(alpha = 0.85f), shape)
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 10.dp)
            .testTag("home_tile_${tile.id}"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .background(tile.gradStart.copy(alpha = 0.30f), CircleShape)
                    .border(1.dp, tile.borderGlow.copy(alpha = 0.85f), CircleShape),
            ) {
                Icon(
                    imageVector = tile.icon,
                    contentDescription = tile.title,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = tile.title,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 13.sp,
            )
        }
    }
}
