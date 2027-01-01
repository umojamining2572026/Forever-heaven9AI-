package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.RogElectric
import com.example.ui.theme.RogGlassNavy
import com.example.ui.theme.RogGold

enum class PhoneMenuDestination {
    DOLPHIN_AI,
    WEATHER_STONE,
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
    IMAGE_STUDIO,
    PDF_TOOLS,
    REPORTS,
}

private data class RogMenuEntry(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val iconTint: Color = Color(0xFF2CE3FF),
    val isPdfBadge: Boolean = false,
    val isActive: Boolean = false,
    val destination: PhoneMenuDestination? = null,
    val specialAction: String? = null, // "home" or "about"
)

/**
 * Exact Slide-Over Drawer Menu matching the RIGHT side of the user's supplied photo.
 * Renders over ~87% width so the dimmed Home screen peeks on the right edge!
 */
@Composable
fun PhoneMenuScreen(
    onSelect: (PhoneMenuDestination) -> Unit,
    onClose: () -> Unit,
    customPhotoPath: String = "",
    onLockClick: () -> Unit = onClose,
) {
    BackHandler { onClose() }
    var showAboutDialog by remember { mutableStateOf(false) }

    val rogTransition = rememberInfiniteTransition(label = "menuRogGlow")
    val glowAlpha by rogTransition.animateFloat(
        initialValue = 0.78f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "menuGlowAlpha",
    )

    val inspectionMode = LocalInspectionMode.current
    val fallbackPainter = if (inspectionMode) painterResource(R.drawable.ic_rog_menu_avatar) else null

    // EXACT 13-item list matching the user's supplied Menu photo 1-for-1!
    val menuItems = remember {
        listOf(
            RogMenuEntry("home", "Accueil / Home", Icons.Rounded.Home, Color.White, isActive = true, specialAction = "home"),
            RogMenuEntry("ai_chat", "AI Chat", Icons.Rounded.Forum, Color(0xFF00E5FF), destination = PhoneMenuDestination.DOLPHIN_AI),
            RogMenuEntry("voice", "Assistant Vocal", Icons.Rounded.Mic, Color(0xFF00E5FF), destination = PhoneMenuDestination.VOICE_BUBBLE),
            RogMenuEntry("image_studio", "Studio Images", Icons.Rounded.Image, Color(0xFF38BDF8), destination = PhoneMenuDestination.IMAGE_STUDIO),
            RogMenuEntry("video_studio", "Studio Vidéo", Icons.Rounded.PlayArrow, Color(0xFF38BDF8), destination = PhoneMenuDestination.VIDEO_STUDIO),
            RogMenuEntry("pdf_docs", "PDF & Documents", Icons.Rounded.Info, Color.White, isPdfBadge = true, destination = PhoneMenuDestination.PDF_TOOLS),
            RogMenuEntry("internet", "Recherche Internet", Icons.Rounded.Language, Color(0xFF38BDF8), destination = PhoneMenuDestination.AUTOMATE),
            RogMenuEntry("dev_studio", "Studio Développeur", Icons.Rounded.Code, Color(0xFF38E8FF), destination = PhoneMenuDestination.MODULES),
            RogMenuEntry("social", "Réseaux Sociaux", Icons.Rounded.Groups, Color(0xFF38BDF8), destination = PhoneMenuDestination.SOCIAL),
            RogMenuEntry("agent_tasks", "Tâches Agent", Icons.Rounded.SmartToy, Color(0xFF60A5FA), destination = PhoneMenuDestination.TASKS),
            RogMenuEntry("reports", "Rapports", Icons.Rounded.BarChart, Color(0xFF38BDF8), destination = PhoneMenuDestination.REPORTS),
            RogMenuEntry("settings", "Paramètres", Icons.Rounded.Settings, Color(0xFF93C5FD), destination = PhoneMenuDestination.SETTINGS),
            RogMenuEntry("about_rog", "À propos de ROG", Icons.Rounded.Info, Color(0xFF60A5FA), specialAction = "about"),
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            containerColor = Color(0xFF061A44),
            titleContentColor = Color.White,
            textContentColor = Color(0xFFD6E9FF),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RogGoldCrown(modifier = Modifier.size(width = 28.dp, height = 18.dp))
                    Text("DOLPHIN AI 10 · ROG", fontWeight = FontWeight.ExtraBold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Official Brand: ROG — Innovation • Intelligence • Succès", color = RogGold, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text("Application: DOLPHIN AI 10 (Android Kotlin / Jetpack Compose)", fontSize = 13.sp)
                    Text("• Backend: Render HTTPS (set URL in Settings)\n• Local Database: Room DB (Active)\n• CI Build: GitHub Actions APK Workflow\n• Cloud Firebase: Optional", fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("Funga", color = RogElectric, fontWeight = FontWeight.Bold)
                }
            },
        )
    }

    fun handleEntryClick(entry: RogMenuEntry) {
        when (entry.specialAction) {
            "home" -> onClose()
            "about" -> showAboutDialog = true
            else -> entry.destination?.let(onSelect)
        }
    }

    // Semi-transparent scrim covering the right edge so the Home screen peeks through exactly like the photo!
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x66010512))
            .clickable(onClick = onClose)
    ) {
        // Drawer panel covering 88% of screen width with bright electric-blue vertical right edge
        Box(
            modifier = Modifier
                .fillMaxWidth(0.88f)
                .fillMaxHeight()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF020C29), Color(0xFF03194D), Color(0xFF021138), Color(0xFF01081F))
                    )
                )
                .clickable(enabled = true, onClick = {}) // prevent scrim click-through
                .testTag("rog_menu_drawer_panel")
        ) {
            // Subtle bottom cosmic orbital glow behind ROG footer
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x4400B4FF), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.87f),
                        radius = size.width * 0.65f,
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.87f),
                    radius = size.width * 0.65f,
                )
                drawArc(
                    brush = Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFF38E8FF), Color.Transparent)),
                    startAngle = 195f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = Offset(-size.width * 0.1f, size.height * 0.80f),
                    size = Size(size.width * 1.2f, size.height * 0.22f),
                    style = Stroke(width = 2.5.dp.toPx()),
                )
                // Bright electric-blue right edge border (separates drawer from dimmed Home screen!)
                drawLine(
                    brush = Brush.verticalGradient(
                        listOf(Color(0xFF00A6FF), Color(0xFF56F0FF), Color(0xFF0077FF), Color(0xFF00A6FF))
                    ),
                    start = Offset(size.width - 1.dp.toPx(), 0f),
                    end = Offset(size.width - 1.dp.toPx(), size.height),
                    strokeWidth = 2.dp.toPx(),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                // 1. EXACT Profile Header (Circular Glowing Avatar • "DOLPHIN AI 10" • Crown "ROG")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(92.dp)
                            .clip(CircleShape)
                            .border(
                                width = 3.dp,
                                brush = Brush.sweepGradient(
                                    listOf(Color(0xFF5BF0FF), Color(0xFF0077FF), Color(0xFF5BF0FF))
                                ),
                                shape = CircleShape,
                            )
                            .clickable { onSelect(PhoneMenuDestination.SETTINGS) }
                            .testTag("menu_avatar"),
                    ) {
                        AsyncImage(
                            model = R.drawable.ic_rog_menu_avatar,
                            contentDescription = "DOLPHIN AI 10 ROG Profile",
                            placeholder = fallbackPainter,
                            error = fallbackPainter,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "DOLPHIN AI 10",
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontStyle = FontStyle.Italic,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        RogGoldCrown(
                            alpha = glowAlpha,
                            modifier = Modifier.size(width = 30.dp, height = 17.dp),
                        )
                        Text(
                            text = "ROG",
                            color = RogGold.copy(alpha = glowAlpha),
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontStyle = FontStyle.Italic,
                            letterSpacing = 2.sp,
                            lineHeight = 24.sp,
                        )
                    }
                }

                // 2. EXACT 13 Vertical Menu Rows filling screen evenly with ZERO scrolling clutter!
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.SpaceEvenly,
                ) {
                    menuItems.forEachIndexed { idx, entry ->
                        RogMenuRow(
                            entry = entry,
                            onClick = { handleEntryClick(entry) },
                            modifier = Modifier.weight(1f),
                        )
                        if (idx > 0 && idx < menuItems.lastIndex) {
                            HorizontalDivider(
                                color = Color(0xFF00B4FF).copy(alpha = 0.25f),
                                thickness = 0.8.dp,
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                // 3. EXACT Bottom ROG Brand Footer + "Se Déconnecter" pill button
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        RogGoldCrown(
                            alpha = glowAlpha,
                            modifier = Modifier.size(width = 36.dp, height = 20.dp),
                        )
                        Text(
                            text = "ROG",
                            color = RogGold.copy(alpha = glowAlpha),
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontStyle = FontStyle.Italic,
                            letterSpacing = 2.5.sp,
                            lineHeight = 26.sp,
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = RogGlassNavy.copy(alpha = 0.72f),
                            modifier = Modifier.border(1.dp, Color(0xFF38E8FF).copy(alpha = 0.5f), RoundedCornerShape(50)),
                        ) {
                            Text(
                                text = "Innovation • Intelligence • Succès",
                                color = RogGold,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontStyle = FontStyle.Italic,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onLockClick,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.6.dp, Color(0xFF4BE8FF)),
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .heightIn(min = 48.dp)
                            .background(Color(0x88062B73), RoundedCornerShape(50))
                            .testTag("menu_logout_lock_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Logout,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Se Déconnecter",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RogMenuRow(
    entry: RogMenuEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeBg = Brush.horizontalGradient(
        listOf(Color(0xFF0084FF), Color(0xFF00C2FF), Color(0xFF006BFF))
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (entry.isActive) {
                    Modifier
                        .padding(vertical = 2.dp)
                        .background(activeBg, RoundedCornerShape(14.dp))
                        .border(1.4.dp, Color(0xFF8EF4FF), RoundedCornerShape(14.dp))
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp)
            .testTag("menu_tile_${entry.id}"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (entry.isPdfBadge) {
                RogPdfFileBadge(badgeSize = 24.dp)
            } else {
                Icon(
                    imageVector = entry.icon,
                    contentDescription = entry.label,
                    tint = if (entry.isActive) Color.White else entry.iconTint,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Text(
                text = entry.label,
                color = Color.White,
                fontSize = 14.5.sp,
                fontWeight = if (entry.isActive) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = Color.White.copy(alpha = if (entry.isActive) 1f else 0.85f),
                modifier = Modifier.size(19.dp),
            )
        }
    }
}
