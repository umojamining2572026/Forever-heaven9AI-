package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.Amber400
import com.example.ui.theme.RogElectric
import com.example.ui.theme.RogGold
import com.example.ui.theme.RogPdfRed

private data class RogTile(
    val id: String,
    val destination: PhoneMenuDestination?,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val isPdfBadge: Boolean = false,
    val isMoreTools: Boolean = false,
)

/**
 * Exact golden 5-point ROG crown matching the user's reference photo.
 */
@Composable
internal fun RogGoldCrown(
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val crownPath = Path().apply {
            moveTo(w * 0.08f, h * 0.80f)
            lineTo(w * 0.04f, h * 0.28f)
            lineTo(w * 0.28f, h * 0.54f)
            lineTo(w * 0.50f, h * 0.12f)
            lineTo(w * 0.72f, h * 0.54f)
            lineTo(w * 0.96f, h * 0.28f)
            lineTo(w * 0.92f, h * 0.80f)
            close()
        }
        drawPath(
            path = crownPath,
            brush = Brush.verticalGradient(
                listOf(
                    Color(0xFFFFF3A1).copy(alpha = alpha),
                    Color(0xFFFFD026).copy(alpha = alpha),
                    Color(0xFFE09400).copy(alpha = alpha),
                )
            ),
        )
        // Crown base band
        drawRoundRect(
            brush = Brush.horizontalGradient(
                listOf(Color(0xFFC97B00).copy(alpha = alpha), Color(0xFFFFE566).copy(alpha = alpha), Color(0xFFC97B00).copy(alpha = alpha))
            ),
            topLeft = Offset(w * 0.09f, h * 0.80f),
            size = androidx.compose.ui.geometry.Size(w * 0.82f, h * 0.14f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.06f, w * 0.06f),
        )
        // Center jewel dots
        drawCircle(Color(0xFFFFFBE0).copy(alpha = alpha), radius = w * 0.045f, center = Offset(w * 0.50f, h * 0.12f))
        drawCircle(Color(0xFFFFFBE0).copy(alpha = alpha), radius = w * 0.035f, center = Offset(w * 0.04f, h * 0.28f))
        drawCircle(Color(0xFFFFFBE0).copy(alpha = alpha), radius = w * 0.035f, center = Offset(w * 0.96f, h * 0.28f))
    }
}

/**
 * Exact folded-corner red PDF document badge matching the user's reference photo.
 */
@Composable
internal fun RogPdfFileBadge(badgeSize: Dp) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(badgeSize)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val fold = w * 0.28f
            val body = Path().apply {
                moveTo(w * 0.12f, 0f)
                lineTo(w - fold, 0f)
                lineTo(w, fold)
                lineTo(w, h)
                lineTo(w * 0.12f, h)
                close()
            }
            drawPath(
                path = body,
                brush = Brush.verticalGradient(listOf(Color(0xFFFF2B38), RogPdfRed, Color(0xFFB50B16))),
            )
            val corner = Path().apply {
                moveTo(w - fold, 0f)
                lineTo(w - fold, fold)
                lineTo(w, fold)
                close()
            }
            drawPath(path = corner, color = Color(0xFFFF9CA3))
        }
        Text(
            text = "PDF",
            color = Color.White,
            fontSize = (badgeSize.value * 0.28f).sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            modifier = Modifier.padding(top = badgeSize * 0.14f, start = badgeSize * 0.1f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioAiHomeScreen(
    isOnline: Boolean,
    onSelect: (PhoneMenuDestination) -> Unit,
    onMicClick: () -> Unit,
    onLockClick: () -> Unit,
    customPhotoPath: String = "",
    renderConfigured: Boolean = false,
    pendingTaskCount: Int = 0,
    onOpenMenu: () -> Unit = { onSelect(PhoneMenuDestination.SETTINGS) },
) {
    var showMoreToolsSheet by remember { mutableStateOf(false) }

    val rogTransition = rememberInfiniteTransition(label = "rogLogoGlow")
    val rogGlowAlpha by rogTransition.animateFloat(
        initialValue = 0.78f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "rogGlowAlpha",
    )

    val inspectionMode = LocalInspectionMode.current
    val fallbackPainter = if (inspectionMode) painterResource(R.drawable.ic_rog_home_hero) else null

    // EXACT 4x3 (12 tiles) Home Dashboard grid matching the user's photo word-for-word!
    val primaryTiles = remember {
        listOf(
            // Row 1
            RogTile("ai_chat", PhoneMenuDestination.DOLPHIN_AI, "AI Chat", "Guganira n'Ikiganiro", Icons.Rounded.Forum),
            RogTile("voice", PhoneMenuDestination.VOICE_BUBBLE, "Voice Assistant", "Uvuga n'Umviriza", Icons.Rounded.Mic),
            RogTile("image_studio", PhoneMenuDestination.IMAGE_STUDIO, "Image Studio", "Gutunganya Amafoto", Icons.Rounded.Image),
            // Row 2
            RogTile("video_studio", PhoneMenuDestination.VIDEO_STUDIO, "Video Studio", "Gukora Ama video", Icons.Rounded.PlayArrow),
            RogTile("pdf_docs", PhoneMenuDestination.PDF_TOOLS, "PDF & Documents", "Soma no Kora PDF", Icons.Rounded.GridView, isPdfBadge = true),
            RogTile("internet", PhoneMenuDestination.AUTOMATE, "Internet Search", "Gushakisha amakuru", Icons.Rounded.Language),
            // Row 3
            RogTile("dev_studio", PhoneMenuDestination.MODULES, "Developer Studio", "Kwandika Code", Icons.Rounded.Code),
            RogTile("social", PhoneMenuDestination.SOCIAL, "Social Media", "Gukoresha Imbuga", Icons.Rounded.Groups),
            RogTile("agent_tasks", PhoneMenuDestination.TASKS, "Agent Tasks", "Gukora Imirimo", Icons.Rounded.SmartToy),
            // Row 4
            RogTile("reports", PhoneMenuDestination.REPORTS, "Reports", "Raporo n'Amakuru", Icons.Rounded.BarChart),
            RogTile("settings", PhoneMenuDestination.SETTINGS, "Settings", "Guhindura Igenamiterere", Icons.Rounded.Settings),
            RogTile("more_tools", null, "More Tools", "Ibindi Bikorwa", Icons.Rounded.GridView, isMoreTools = true),
        )
    }

    // All 17 preserved existing programs inside the More Tools sheet so the Home screen matches the photo 100%!
    val extraTiles = remember {
        listOf(
            RogTile("weather_stone", PhoneMenuDestination.WEATHER_STONE, "Ikirere & Amabuye", "Imvura & AI Scan", Icons.Rounded.Cloud),
            RogTile("overlay_chat", PhoneMenuDestination.OVERLAY_CHAT, "Akadirisha", "Floating chat", Icons.Rounded.PictureInPictureAlt),
            RogTile("music", PhoneMenuDestination.MUSIC, "Indirimbo", "Music player", Icons.Rounded.MusicNote),
            RogTile("recorder", PhoneMenuDestination.RECORDER, "Recorder", "Fata amajwi", Icons.Rounded.GraphicEq),
            RogTile("photo_search", PhoneMenuDestination.PHOTO_SEARCH, "Rondera Ifoto", "Social lookup", Icons.Rounded.Image),
            RogTile("planner", PhoneMenuDestination.PLANNER, "Ejo Planner", "Tegura umusi", Icons.Rounded.Bedtime),
            RogTile("business", PhoneMenuDestination.BUSINESS, "Business Hub", "Ubucuruzi & stock", Icons.Rounded.Storefront),
            RogTile("memory", PhoneMenuDestination.MEMORY, "Memory", "Ibuka vyose", Icons.Rounded.Psychology),
            RogTile("automate", PhoneMenuDestination.AUTOMATE, "Automate", "Docs & Rules", Icons.Rounded.AutoFixHigh),
            RogTile("diagnostics", PhoneMenuDestination.DIAGNOSTICS, "Diagnostics", "Status & health", Icons.Rounded.VerifiedUser),
            RogTile("security", PhoneMenuDestination.SECURITY, "Security", "PIN & Camera", Icons.Rounded.Lock),
            RogTile("ai_brain", PhoneMenuDestination.AI_BRAIN, "AI Brain", "Ubwenge & Models", Icons.Rounded.Psychology),
            RogTile("speed", PhoneMenuDestination.SPEED_CENTER, "Speed Center", "Umuvuduko", Icons.Rounded.Speed),
            RogTile("knowledge", PhoneMenuDestination.KNOWLEDGE, "Knowledge", "Isomero", Icons.Rounded.Code),
            RogTile("backup", PhoneMenuDestination.BACKUP, "Backup", "Kubika neza", Icons.Rounded.Backup),
            RogTile("privacy", PhoneMenuDestination.PRIVACY, "Privacy", "Ibanga", Icons.Rounded.PrivacyTip),
            RogTile("location", PhoneMenuDestination.MY_LOCATION, "My Location", "Aho Ndi (GPS)", Icons.Rounded.LocationOn),
        )
    }

    if (showMoreToolsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showMoreToolsSheet = false },
            sheetState = sheetState,
            containerColor = Color(0xFF04143B),
            contentColor = Color.White,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 24.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "More Tools · Ibindi Bikorwa",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { showMoreToolsSheet = false }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Funga", tint = RogElectric)
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    modifier = Modifier.heightIn(max = 460.dp),
                ) {
                    items(extraTiles, key = { it.id }) { tile ->
                        RogGridButtonCard(
                            tile = tile,
                            onClick = {
                                showMoreToolsSheet = false
                                tile.destination?.let(onSelect)
                            },
                            modifier = Modifier.fillMaxWidth().height(92.dp),
                        )
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF010B2B), Color(0xFF04226E), Color(0xFF021447), Color(0xFF010923))
                )
            )
    ) {
        // Subtle cosmic starlight & electric blue glow behind top hero
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x5500B4FF), Color(0x180052CC), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.24f),
                    radius = size.width * 0.9f,
                ),
                center = Offset(size.width * 0.5f, size.height * 0.24f),
                radius = size.width * 0.9f,
            )
            val stars = listOf(
                0.08f to 0.04f, 0.22f to 0.07f, 0.78f to 0.03f, 0.91f to 0.09f,
                0.35f to 0.02f, 0.65f to 0.05f, 0.14f to 0.12f, 0.86f to 0.14f,
            )
            stars.forEachIndexed { idx, (fx, fy) ->
                drawCircle(
                    color = if (idx % 2 == 0) Color(0xAA80ECFF) else Color(0x88FFFFFF),
                    radius = if (idx % 3 == 0) 2.4f else 1.5f,
                    center = Offset(size.width * fx, size.height * fy),
                )
            }
        }

        // Single-screen non-scrolling exact layout matching the user's photo!
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            // 1. Top Header: Hamburger Menu • Big Golden Crown ROG • Bell with red badge
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .height(52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onOpenMenu, modifier = Modifier.testTag("home_menu_button")) {
                    Icon(Icons.Rounded.Menu, contentDescription = "Menu", tint = Color.White, modifier = Modifier.size(30.dp))
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    RogGoldCrown(
                        alpha = rogGlowAlpha,
                        modifier = Modifier.size(width = 34.dp, height = 18.dp),
                    )
                    Text(
                        text = "ROG",
                        color = RogGold.copy(alpha = rogGlowAlpha),
                        fontSize = 23.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontStyle = FontStyle.Italic,
                        letterSpacing = 1.5.sp,
                        lineHeight = 22.sp,
                    )
                }
                Box(contentAlignment = Alignment.Center) {
                    IconButton(onClick = { onSelect(PhoneMenuDestination.TASKS) }, modifier = Modifier.testTag("home_bell_button")) {
                        Icon(Icons.Rounded.Notifications, contentDescription = "Notifications & Tasks", tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                    val badgeNum = if (pendingTaskCount > 0) pendingTaskCount.coerceAtMost(99) else 0
                    if (badgeNum > 0) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = (-6).dp, y = 6.dp)
                                .size(19.dp)
                                .background(Color(0xFFEF233C), CircleShape)
                                .border(1.2.dp, Color.White, CircleShape),
                        ) {
                            Text(
                                text = badgeNum.toString(),
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                    }
                }
            }

            // 2. Full-bleed seamless Hero Banner (exact photo UFO + Aliens + Owner + Child + Dolphin + "DOLPHIN AI 10 / Powered by ROG")
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.36f)
                    .clickable { onSelect(PhoneMenuDestination.SETTINGS) }
                    .testTag("hero_real_portrait"),
            ) {
                AsyncImage(
                    model = R.drawable.ic_rog_home_hero,
                    contentDescription = "DOLPHIN AI 10 Powered by ROG",
                    placeholder = fallbackPainter,
                    error = fallbackPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                // Soft blend at very top and bottom edges so hero melts seamlessly into starry blue & welcome card
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color(0x88010B2B), Color.Transparent)))
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x9902184F))))
                )
            }

            Spacer(Modifier.height(6.dp))

            // 3. Exact Welcome Bar (Gold Crown • "Mwaramutse Dolphin !" • Solid Emerald Check Circle)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Transparent,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .height(58.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.horizontalGradient(listOf(Color(0xFF062C85), Color(0xFF093CAE), Color(0xFF052470))),
                        RoundedCornerShape(16.dp),
                    )
                    .border(
                        width = 1.6.dp,
                        brush = Brush.horizontalGradient(listOf(Color(0xFF38E8FF), Color(0xFF00A6FF), Color(0xFF38E8FF))),
                        shape = RoundedCornerShape(16.dp),
                    )
                    .clickable { onSelect(PhoneMenuDestination.DOLPHIN_AI) }
                    .testTag("home_welcome_bubble"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RogGoldCrown(modifier = Modifier.size(width = 36.dp, height = 24.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Mwaramutse Dolphin !",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Dolphin AI 10 irakora neza kuri wewe.",
                            color = Color(0xFFE0F0FF),
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // Solid bright green circle checkmark matching the photo!
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (isOnline) Color(0xFF00D65B) else Amber400)
                            .border(2.dp, if (isOnline) Color(0xFFA7F3D0) else Color(0xFFFDE68A), CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = if (isOnline) "Online" else "Offline",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // 4. EXACT 4x3 Glowing Electric-Blue Grid (fills remaining space cleanly on 1 screen, NO scrolling!)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.54f)
                    .padding(horizontal = 10.dp)
                    .padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                for (rowIdx in 0 until 4) {
                    val rowItems = primaryTiles.drop(rowIdx * 3).take(3)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        rowItems.forEach { tile ->
                            RogGridButtonCard(
                                tile = tile,
                                onClick = {
                                    if (tile.isMoreTools) {
                                        showMoreToolsSheet = true
                                    } else {
                                        tile.destination?.let(onSelect)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RogGridButtonCard(
    tile: RogTile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .clip(cardShape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0A47BD), Color(0xFF05246E), Color(0xFF03154B))
                ),
                cardShape,
            )
            .border(
                width = 1.5.dp,
                brush = Brush.verticalGradient(listOf(Color(0xFF66F0FF), Color(0xFF0099FF), Color(0xFF0055CC))),
                shape = cardShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .testTag("studio_tile_${tile.id}"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (tile.isPdfBadge) {
                RogPdfFileBadge(badgeSize = 30.dp)
            } else {
                Icon(
                    imageVector = tile.icon,
                    contentDescription = tile.title,
                    tint = Color(0xFF4CE9FF),
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = tile.title,
                color = Color.White,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 12.sp,
            )
            Text(
                text = tile.subtitle,
                color = Color(0xFFC8E2FF),
                fontSize = 8.2.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 10.sp,
            )
        }
    }
}
