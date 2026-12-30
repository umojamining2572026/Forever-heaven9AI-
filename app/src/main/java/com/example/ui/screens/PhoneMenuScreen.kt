package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire500

enum class PhoneMenuDestination {
    DOLPHIN_AI,
    LEARN,
    VOICE_BUBBLE,
    OVERLAY_CHAT,
    VIDEO_STUDIO,
    MUSIC,
    RECORDER,
    SOCIAL,
    PHOTO_SEARCH,
    PLANNER,
    TASKS,
    MODULES,
    BUSINESS,
    MEMORY,
    AUTOMATE,
    DIAGNOSTICS,
    SECURITY,
    SETTINGS,
    AI_BRAIN,
    SPEED_CENTER,
    KNOWLEDGE,
    BACKUP,
    PRIVACY,
    DEVELOPER,
    MY_LOCATION,
    DESKTOP_MODE,
}

private data class PhoneMenuItem(
    val id: String,
    val destination: PhoneMenuDestination,
    val label: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color,
    val keywords: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneMenuScreen(
    onSelect: (PhoneMenuDestination) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val allItems = remember {
        listOf(
            PhoneMenuItem("dolphin_ai", PhoneMenuDestination.DOLPHIN_AI, "Dolphin AI", "Chat & ubwenge", Icons.Rounded.AutoAwesome, Sapphire400, "ai chat ubwenge ibibazo"),
            PhoneMenuItem("learn", PhoneMenuDestination.LEARN, "AI Ivyigwa", "Kwiga & quiz", Icons.Rounded.School, Cyan400, "learn kwiga school ivyigwa"),
            PhoneMenuItem("voice_bubble", PhoneMenuDestination.VOICE_BUBBLE, "Ijwi Bubble", "Vuga gikore", Icons.Rounded.Mic, Cyan400, "voice ijwi mic speak"),
            PhoneMenuItem("overlay_chat", PhoneMenuDestination.OVERLAY_CHAT, "Akadirisha", "Floating chat", Icons.Rounded.ChatBubbleOutline, Sapphire500, "overlay floating akadirisha"),
            PhoneMenuItem("video_studio", PhoneMenuDestination.VIDEO_STUDIO, "Video Studio", "AI films", Icons.Rounded.Movie, Rose400, "video film studio movie"),
            PhoneMenuItem("music", PhoneMenuDestination.MUSIC, "Indirimbo", "Music player", Icons.Rounded.MusicNote, Emerald400, "music song indirimbo audio"),
            PhoneMenuItem("recorder", PhoneMenuDestination.RECORDER, "Recorder", "Fata amajwi", Icons.Rounded.GraphicEq, Amber400, "record recorder audio ijwi"),
            PhoneMenuItem("social", PhoneMenuDestination.SOCIAL, "Social", "Auto-reply", Icons.Rounded.Public, Emerald400, "social whatsapp facebook auto reply"),
            PhoneMenuItem("photo_search", PhoneMenuDestination.PHOTO_SEARCH, "Rondera Ifoto", "Social lookup", Icons.Rounded.ImageSearch, Cyan400, "photo ifoto search rondera"),
            PhoneMenuItem("planner", PhoneMenuDestination.PLANNER, "Ejo Planner", "Tegura umusi", Icons.Rounded.Bedtime, Sapphire400, "plan ejo schedule tomorrow"),
            PhoneMenuItem("tasks", PhoneMenuDestination.TASKS, "Tasks", "Ibikorwa", Icons.Rounded.Checklist, Amber400, "tasks todo ibikorwa"),
            PhoneMenuItem("modules", PhoneMenuDestination.MODULES, "Modules", "Code & tools", Icons.Rounded.Code, Sapphire400, "code modules scripts"),
            PhoneMenuItem("business", PhoneMenuDestination.BUSINESS, "Business Hub", "Orders & stock", Icons.Rounded.Storefront, Emerald400, "business shop clients orders sales"),
            PhoneMenuItem("memory", PhoneMenuDestination.MEMORY, "Memory", "Ibuka vyose", Icons.Rounded.Psychology, Cyan400, "memory ibuka conversation"),
            PhoneMenuItem("automate", PhoneMenuDestination.AUTOMATE, "Automate", "Docs & rules", Icons.Rounded.AutoFixHigh, Amber400, "automate documents rules"),
            PhoneMenuItem("diagnostics", PhoneMenuDestination.DIAGNOSTICS, "Diagnostics", "Status & health", Icons.Rounded.HealthAndSafety, Emerald400, "status battery health diagnostics"),
            PhoneMenuItem("security", PhoneMenuDestination.SECURITY, "Security", "PIN & Camera", Icons.Rounded.Security, Rose400, "security pin guard camera intruder"),
            PhoneMenuItem("settings", PhoneMenuDestination.SETTINGS, "Settings", "API, Ijwi & URL", Icons.Rounded.Settings, Color(0xFF94A3B8), "settings url language voice api"),
            // 6 New Integrated Centers (non-duplicate)
            PhoneMenuItem("ai_brain", PhoneMenuDestination.AI_BRAIN, "AI Brain", "Model Router", Icons.Rounded.Psychology, Cyan400, "brain router model reasoning"),
            PhoneMenuItem("speed_center", PhoneMenuDestination.SPEED_CENTER, "Speed Center", "Latency & Cache", Icons.Rounded.Speed, Emerald400, "speed latency benchmark cache"),
            PhoneMenuItem("knowledge", PhoneMenuDestination.KNOWLEDGE, "Knowledge", "Research lib", Icons.Rounded.MenuBook, Sapphire400, "knowledge research documents"),
            PhoneMenuItem("backup", PhoneMenuDestination.BACKUP, "Backup", "AES Recovery", Icons.Rounded.Backup, Emerald400, "backup recovery export restore"),
            PhoneMenuItem("privacy", PhoneMenuDestination.PRIVACY, "Privacy", "Data controls", Icons.Rounded.Lock, Rose400, "privacy data permissions memory"),
            PhoneMenuItem("developer", PhoneMenuDestination.DEVELOPER, "Developer", "Logs & Health", Icons.Rounded.BugReport, Amber400, "developer logs diagnostics bugs"),
            PhoneMenuItem("my_location", PhoneMenuDestination.MY_LOCATION, "Aho Ndi (Map)", "GPS & Inzira", Icons.Rounded.MyLocation, Color(0xFFFFD54F), "gps map location aho ndi inzira satellite track"),
            PhoneMenuItem("desktop_mode", PhoneMenuDestination.DESKTOP_MODE, "Computer Mode", "Desktop & Windows", Icons.Rounded.Computer, Cyan400, "computer desktop pc windows taskbar start menu ordinateur kompyuta"),
        )
    }

    val filteredItems = remember(searchQuery, allItems) {
        val q = searchQuery.trim().lowercase()
        if (q.isBlank()) allItems
        else allItems.filter {
            it.label.lowercase().contains(q) ||
                it.subtitle.lowercase().contains(q) ||
                it.keywords.contains(q)
        }
    }

    Scaffold(
        containerColor = Obsidian950,
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xCC041336),
                    titleContentColor = Color.White,
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("phone_menu_back"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Subira inyuma", tint = Color.White)
                    }
                },
                title = {
                    Column {
                        Text(
                            text = "Menu ya Dolphin",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            text = "Hitamwo ico ushaka",
                            style = MaterialTheme.typography.labelSmall,
                            color = Cyan400,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(Obsidian950),
        ) {
            coil.compose.AsyncImage(
                model = com.example.R.drawable.ic_fh_custom_cover,
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            colors = listOf(
                                Color(0x55041336),
                                Color(0x70041336),
                                Color(0x88041336),
                            )
                        )
                    ),
            )
            Column(modifier = Modifier.fillMaxSize()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Rondera igice (Social, Memory, Ijwi...)", color = Color(0xFFD5E4F7)) },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = Cyan400)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Futa", tint = Color.White)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Cyan400,
                        unfocusedBorderColor = Cyan400.copy(alpha = 0.55f),
                        focusedContainerColor = Color(0x99061945),
                        unfocusedContainerColor = Color(0x88061945),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = Cyan400,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("phone_menu_search"),
                )

                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 24.dp, top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(filteredItems, key = { it.id }) { item ->
                        val tileShape = CutCornerShape(topStart = 14.dp, bottomEnd = 14.dp, topEnd = 4.dp, bottomStart = 4.dp)
                        val iconShape = CutCornerShape(topStart = 10.dp, bottomEnd = 10.dp, topEnd = 3.dp, bottomStart = 3.dp)
                        Surface(
                            shape = tileShape,
                            color = Color(0x6E041336),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 104.dp)
                                .minimumInteractiveComponentSize()
                                .border(1.2.dp, item.accent.copy(alpha = 0.80f), tileShape)
                                .clickable { onSelect(item.destination) }
                                .testTag("menu_tile_${item.id}"),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .background(item.accent.copy(alpha = 0.24f), iconShape)
                                        .border(1.dp, item.accent.copy(alpha = 0.85f), iconShape),
                                ) {
                                    Icon(
                                        imageVector = item.icon,
                                        contentDescription = item.label,
                                        tint = item.accent,
                                        modifier = Modifier.size(28.dp),
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
