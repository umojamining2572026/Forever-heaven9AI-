package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.GeneratedImageAspect
import com.example.data.AgentModelOption
import com.example.data.AiConversation
import com.example.ui.theme.GptAccentGreen
import com.example.ui.theme.GptBorder
import com.example.ui.theme.GptBubbleUser
import com.example.ui.theme.GptCanvas
import com.example.ui.theme.GptInputHover
import com.example.ui.theme.GptSidebar
import com.example.ui.theme.GptSurface
import com.example.ui.theme.GptTextMuted
import com.example.ui.theme.GptTextPrimary
import com.example.ui.theme.GptTextSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun ChatGptTopBar(
    selectedModel: AgentModelOption,
    modelMenuExpanded: Boolean,
    onToggleModelMenu: (Boolean) -> Unit,
    onSelectModel: (AgentModelOption) -> Unit,
    onOpenDrawer: () -> Unit,
    onNewSession: () -> Unit,
    isOnline: Boolean,
) {
    Surface(
        color = GptCanvas,
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = onOpenDrawer,
                modifier = Modifier.testTag("chat_history_menu_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Menu,
                    contentDescription = "Open chat history",
                    tint = GptTextPrimary,
                    modifier = Modifier.size(24.dp),
                )
            }

            Box {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Transparent,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onToggleModelMenu(true) }
                        .testTag("model_selector_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = selectedModel.label.ifBlank { "Dolphin AI" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = GptTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 200.dp),
                        )
                        if (!isOnline) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(GptTextMuted),
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Select model",
                            tint = GptTextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                DropdownMenu(
                    expanded = modelMenuExpanded,
                    onDismissRequest = { onToggleModelMenu(false) },
                    modifier = Modifier
                        .background(GptSurface)
                        .border(1.dp, GptBorder, RoundedCornerShape(12.dp)),
                ) {
                    AgentModelOption.entries.forEach { option ->
                        val isSelected = option == selectedModel
                        DropdownMenuItem(
                            text = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = option.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = GptTextPrimary,
                                        )
                                        Text(
                                            text = option.subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = GptTextSecondary,
                                        )
                                    }
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Selected",
                                            tint = GptAccentGreen,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            },
                            onClick = {
                                onSelectModel(option)
                                onToggleModelMenu(false)
                            },
                        )
                    }
                }
            }

            IconButton(
                onClick = onNewSession,
                modifier = Modifier.testTag("new_session_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.EditNote,
                    contentDescription = "New chat",
                    tint = GptTextPrimary,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
fun ChatGptHistoryDrawer(
    visible: Boolean,
    conversations: List<AiConversation>,
    activeConversationId: String?,
    onSelectConversation: (String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onNewSession: () -> Unit,
    onClose: () -> Unit,
    onOpenHome: (() -> Unit)?,
    onOpenSettings: (() -> Unit)?,
    onOpenPermissions: () -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    val filtered = remember(conversations, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isBlank()) conversations
        else conversations.filter { it.title.lowercase().contains(q) || it.lastMessage.lowercase().contains(q) }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(160)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.6f))
                .clickable(onClick = onClose),
        )
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(tween(220)) { -it },
        exit = slideOutHorizontally(tween(180)) { -it },
    ) {
        Surface(
            color = GptSidebar,
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .widthIn(max = 330.dp)
                .fillMaxHeight()
                .clickable(enabled = true, onClick = {})
                .testTag("chatgpt_history_drawer"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                // Search row + Close button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = GptSurface,
                        modifier = Modifier.weight(1f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = GptTextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                            TextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = {
                                    Text(
                                        text = "Rondera...",
                                        color = GptTextMuted,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                },
                                singleLine = true,
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                    focusedTextColor = GptTextPrimary,
                                    unfocusedTextColor = GptTextPrimary,
                                    cursorColor = GptTextPrimary,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    IconButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close history",
                            tint = GptTextSecondary,
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // New chat row
                DrawerRowItem(
                    icon = Icons.Rounded.EditNote,
                    label = "Ikiganiro gishasha",
                    onClick = {
                        onNewSession()
                        onClose()
                    },
                    testTag = "drawer_new_chat_button",
                )

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Ibiganiro vyaheruka",
                    style = MaterialTheme.typography.labelMedium,
                    color = GptTextMuted,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                text = "Nta biganiro biraboneka.",
                                style = MaterialTheme.typography.bodySmall,
                                color = GptTextMuted,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp),
                            )
                        }
                    } else {
                        items(filtered, key = { it.id }) { conv ->
                            val selected = conv.id == activeConversationId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) GptBubbleUser else Color.Transparent)
                                    .clickable {
                                        onSelectConversation(conv.id)
                                        onClose()
                                    }
                                    .padding(start = 12.dp, end = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = conv.title.ifBlank { "Ikiganiro" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (selected) GptTextPrimary else GptTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(vertical = 12.dp),
                                )
                                IconButton(
                                    onClick = { onDeleteConversation(conv.id) },
                                    modifier = Modifier.testTag("drawer_delete_${conv.id}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete conversation",
                                        tint = GptTextMuted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = GptBorder, modifier = Modifier.padding(vertical = 8.dp))

                DrawerRowItem(
                    icon = Icons.Rounded.Security,
                    label = "Emerera uburenganzira bwose",
                    tint = GptAccentGreen,
                    onClick = {
                        onClose()
                        onOpenPermissions()
                    },
                    testTag = "drawer_permissions_button",
                )
                if (onOpenHome != null) {
                    DrawerRowItem(
                        icon = Icons.Rounded.Home,
                        label = "Subira kuri Home",
                        onClick = {
                            onClose()
                            onOpenHome()
                        },
                        testTag = "drawer_home_button",
                    )
                }
                if (onOpenSettings != null) {
                    DrawerRowItem(
                        icon = Icons.Rounded.Settings,
                        label = "Settings",
                        onClick = {
                            onClose()
                            onOpenSettings()
                        },
                        testTag = "drawer_settings_button",
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerRowItem(
    icon: ImageVector,
    label: String,
    tint: Color = GptTextPrimary,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = GptTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatGptAttachmentSheet(
    imageMode: Boolean,
    selectedAspect: GeneratedImageAspect,
    onDismiss: () -> Unit,
    onAttachPhoto: () -> Unit,
    onToggleImageMode: () -> Unit,
    onSelectAspect: (GeneratedImageAspect) -> Unit,
    onVoiceInput: () -> Unit,
    onWebSearch: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenPermissions: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = GptSidebar,
        contentColor = GptTextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SheetQuickTile(
                    icon = Icons.Rounded.Image,
                    label = "Ifoto",
                    modifier = Modifier.weight(1f),
                    testTag = "sheet_attach_photo_tile",
                    onClick = {
                        onDismiss()
                        onAttachPhoto()
                    },
                )
                SheetQuickTile(
                    icon = Icons.Rounded.AutoFixHigh,
                    label = "Kora ifoto",
                    selected = imageMode,
                    modifier = Modifier.weight(1f),
                    testTag = "sheet_image_mode_tile",
                    onClick = {
                        onToggleImageMode()
                        onDismiss()
                    },
                )
                SheetQuickTile(
                    icon = Icons.Rounded.Mic,
                    label = "Ijwi",
                    modifier = Modifier.weight(1f),
                    testTag = "sheet_voice_tile",
                    onClick = {
                        onDismiss()
                        onVoiceInput()
                    },
                )
            }

            if (imageMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Ubunini:",
                        style = MaterialTheme.typography.labelMedium,
                        color = GptTextSecondary,
                    )
                    GeneratedImageAspect.entries.forEach { ratio ->
                        val active = selectedAspect == ratio
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) GptTextPrimary else GptBubbleUser,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { onSelectAspect(ratio) }
                                .testTag("aspect_chip_${ratio.wireValue.replace(':', '_')}"),
                        ) {
                            Text(
                                text = ratio.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) GptCanvas else GptTextPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = GptBorder)

            DrawerRowItem(
                icon = Icons.Rounded.Public,
                label = "Rondera kuri Internet",
                testTag = "sheet_web_search_row",
                onClick = {
                    onDismiss()
                    onWebSearch()
                },
            )
            DrawerRowItem(
                icon = Icons.Rounded.Build,
                label = "Tools zose za AI (14)",
                testTag = "console_tools_button",
                onClick = {
                    onDismiss()
                    onOpenTools()
                },
            )
            DrawerRowItem(
                icon = Icons.Rounded.Security,
                label = "Emerera uburenganzira bwose",
                tint = GptAccentGreen,
                testTag = "sheet_permissions_row",
                onClick = {
                    onDismiss()
                    onOpenPermissions()
                },
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun SheetQuickTile(
    icon: ImageVector,
    label: String,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) GptInputHover else GptBubbleUser,
        modifier = modifier
            .height(82.dp)
            .border(
                1.dp,
                if (selected) GptAccentGreen else Color.Transparent,
                RoundedCornerShape(16.dp),
            )
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) GptAccentGreen else GptTextPrimary,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = GptTextPrimary,
                maxLines = 1,
            )
        }
    }
}

/**
 * Renders ChatGPT-style formatted text supporting headings, bullet/numbered lists,
 * bold/italic inline formatting, inline code chips, and copyable fenced code blocks.
 */
@Composable
fun ChatGptMarkdownText(
    text: String,
    textColor: Color = GptTextPrimary,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val segments = remember(text) { splitMarkdownSegments(text) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        segments.forEach { seg ->
            when (seg) {
                is MarkdownSegment.CodeBlock -> {
                    GptCodeBlock(
                        language = seg.language.ifBlank { "code" },
                        code = seg.code,
                        onCopy = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText(seg.language, seg.code))
                        },
                    )
                }

                is MarkdownSegment.TextBlock -> {
                    val lines = seg.text.lines()
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        lines.forEach { rawLine ->
                            val line = rawLine.trimEnd()
                            if (line.isBlank()) {
                                Spacer(Modifier.height(4.dp))
                            } else if (line.startsWith("### ")) {
                                Text(
                                    text = parseInlineMarkdown(line.removePrefix("### ")),
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        lineHeight = 22.sp,
                                    ),
                                    color = textColor,
                                )
                            } else if (line.startsWith("## ")) {
                                Text(
                                    text = parseInlineMarkdown(line.removePrefix("## ")),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        lineHeight = 24.sp,
                                    ),
                                    color = textColor,
                                )
                            } else if (line.startsWith("# ")) {
                                Text(
                                    text = parseInlineMarkdown(line.removePrefix("# ")),
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        lineHeight = 26.sp,
                                    ),
                                    color = textColor,
                                )
                            } else if (line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ")) {
                                Row(
                                    modifier = Modifier.padding(start = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "•",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = textColor,
                                    )
                                    Text(
                                        text = parseInlineMarkdown(line.substring(2).trimStart()),
                                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
                                        color = textColor,
                                    )
                                }
                            } else {
                                Text(
                                    text = parseInlineMarkdown(line),
                                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
                                    color = textColor,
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
fun GptCodeBlock(
    language: String,
    code: String,
    onCopy: () -> Unit,
) {
    var copied by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color.Black,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, GptBorder, RoundedCornerShape(12.dp)),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GptBubbleUser)
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = language.lowercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = GptTextSecondary,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            onCopy()
                            copied = true
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = if (copied) "Copied" else "Copy code",
                        tint = if (copied) GptAccentGreen else GptTextSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (copied) "Vyabitswe" else "Copy",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (copied) GptAccentGreen else GptTextSecondary,
                    )
                }
            }
            Text(
                text = code.trimEnd(),
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                color = GptTextPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(14.dp),
            )
        }
    }
}

private sealed class MarkdownSegment {
    data class TextBlock(val text: String) : MarkdownSegment()
    data class CodeBlock(val language: String, val code: String) : MarkdownSegment()
}

private val CODE_FENCE_REGEX = Regex("```([a-zA-Z0-9_+-]*)\\n([\\s\\S]*?)```")

private fun splitMarkdownSegments(raw: String): List<MarkdownSegment> {
    val result = mutableListOf<MarkdownSegment>()
    var cursor = 0
    for (match in CODE_FENCE_REGEX.findAll(raw)) {
        if (match.range.first > cursor) {
            val before = raw.substring(cursor, match.range.first).trim()
            if (before.isNotEmpty()) result.add(MarkdownSegment.TextBlock(before))
        }
        result.add(
            MarkdownSegment.CodeBlock(
                language = match.groupValues[1],
                code = match.groupValues[2],
            )
        )
        cursor = match.range.last + 1
    }
    if (cursor < raw.length) {
        val tail = raw.substring(cursor).trim()
        if (tail.isNotEmpty()) result.add(MarkdownSegment.TextBlock(tail))
    }
    return if (result.isEmpty()) listOf(MarkdownSegment.TextBlock(raw)) else result
}

private fun parseInlineMarkdown(input: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < input.length) {
        when {
            input.startsWith("**", i) -> {
                val end = input.indexOf("**", i + 2)
                if (end > i + 2) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    append(input.substring(i + 2, end))
                    pop()
                    i = end + 2
                } else {
                    append("**")
                    i += 2
                }
            }
            input[i] == '`' -> {
                val end = input.indexOf('`', i + 1)
                if (end > i + 1) {
                    pushStyle(
                        SpanStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            background = GptBubbleUser,
                            color = GptTextPrimary,
                        )
                    )
                    append(" ${input.substring(i + 1, end)} ")
                    pop()
                    i = end + 1
                } else {
                    append('`')
                    i += 1
                }
            }
            input[i] == '*' && (i + 1 < input.length && input[i + 1] != ' ') -> {
                val end = input.indexOf('*', i + 1)
                if (end > i + 1) {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    append(input.substring(i + 1, end))
                    pop()
                    i = end + 1
                } else {
                    append('*')
                    i += 1
                }
            }
            else -> {
                append(input[i])
                i += 1
            }
        }
    }
}
