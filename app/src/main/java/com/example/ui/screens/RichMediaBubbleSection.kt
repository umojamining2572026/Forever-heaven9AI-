package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.ai.NewsAndMediaClient
import com.example.ai.NewsArticleItem
import com.example.ai.RichMediaPayload
import com.example.ai.WebPhotoItem
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire500
import com.example.ui.theme.Slate50

/**
 * Renders assistant text in an editorial ChatGPT-like flow, weaving large rounded
 * story photos directly between paragraphs when photos are available.
 */
@Composable
fun InlineStoryWithPhotos(
    text: String,
    photos: List<WebPhotoItem>,
    textColor: Color,
    messageId: String,
    onOpenPhoto: (WebPhotoItem) -> Unit,
) {
    val paragraphs = remember(text) {
        text.split(Regex("""\n\s*\n"""))
            .map { it.trim() }
            .filter { it.isNotBlank() }
    }

    val validPhotos = remember(photos) {
        photos.filter { isValidDisplayPhoto(it) }
    }

    if (validPhotos.isEmpty()) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
            color = textColor,
        )
        return
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (paragraphs.size >= 2) {
            var photoIdx = 0
            // Place a crisp hero photo right after paragraph 1, then weave the rest naturally
            val interval = if (validPhotos.size >= paragraphs.size) 1 else maxOf(1, paragraphs.size / validPhotos.size)
            paragraphs.forEachIndexed { pIdx, paragraph ->
                Text(
                    text = paragraph,
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
                    color = textColor,
                )
                val shouldInsertPhoto = photoIdx < validPhotos.size && (
                    pIdx == 0 || ((pIdx + 1) % interval == 0 && pIdx < paragraphs.lastIndex)
                )
                if (shouldInsertPhoto) {
                    EditorialStoryPhotoCard(
                        photo = validPhotos[photoIdx],
                        testTag = "story_inline_photo_${messageId}_$photoIdx",
                        onClick = { onOpenPhoto(validPhotos[photoIdx]) },
                    )
                    photoIdx++
                }
            }
            if (photoIdx < validPhotos.size) {
                val remaining = validPhotos.subList(photoIdx, validPhotos.size)
                if (remaining.size == 1) {
                    EditorialStoryPhotoCard(
                        photo = remaining.first(),
                        testTag = "story_inline_photo_${messageId}_$photoIdx",
                        onClick = { onOpenPhoto(remaining.first()) },
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        remaining.forEachIndexed { rIdx, photo ->
                            WebPhotoCard(
                                photo = photo,
                                testTag = "web_photo_${messageId}_${photoIdx + rIdx}",
                                onClick = { onOpenPhoto(photo) },
                            )
                        }
                    }
                }
            }
        } else {
            // Short response: large hero photo on top (or below text), plus swipeable extras
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
                color = textColor,
            )
            EditorialStoryPhotoCard(
                photo = validPhotos.first(),
                testTag = "story_inline_photo_${messageId}_0",
                onClick = { onOpenPhoto(validPhotos.first()) },
            )
            if (validPhotos.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    validPhotos.drop(1).forEachIndexed { idx, photo ->
                        WebPhotoCard(
                            photo = photo,
                            testTag = "web_photo_${messageId}_${idx + 1}",
                            onClick = { onOpenPhoto(photo) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorialStoryPhotoCard(
    photo: WebPhotoItem,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Sapphire400.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .clip(RoundedCornerShape(16.dp)),
        ) {
            AsyncImage(
                model = photo.imageUrl,
                contentDescription = photo.title.ifBlank { "Story photo" },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (photo.title.isNotBlank() || photo.source.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Obsidian950.copy(alpha = 0.88f))
                            )
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (photo.title.isNotBlank()) {
                            Text(
                                text = photo.title,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = Slate50,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (photo.source.isNotBlank()) {
                            Text(
                                text = photo.source,
                                style = MaterialTheme.typography.labelSmall,
                                color = Cyan400,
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

private fun isValidDisplayPhoto(photo: WebPhotoItem): Boolean {
    val url = photo.imageUrl.trim()
    if (!url.startsWith("https://") && !url.startsWith("http://") && !url.startsWith("content://")) {
        return false
    }
    val low = url.lowercase(java.util.Locale.ROOT)
    val titleLow = photo.title.lowercase(java.util.Locale.ROOT)
    val junkPatterns = listOf(
        "placeholder", "blank", "1x1", "pixel", "favicon", "no_image", "noimage",
        "default_image", "spider bite", "spider_bite", "spider-bite", "disambig",
        ".svg", "commons-logo", "wikimedia-logo", "wiki-logo"
    )
    if (junkPatterns.any { low.contains(it) || titleLow.contains(it) }) {
        return false
    }
    return true
}

private fun isValidDisplayArticle(article: NewsArticleItem): Boolean {
    val url = article.imageUrl.trim()
    if (!url.startsWith("https://") && !url.startsWith("http://")) {
        return false
    }
    val low = url.lowercase(java.util.Locale.ROOT)
    val titleLow = article.title.lowercase(java.util.Locale.ROOT)
    val junkPatterns = listOf(
        "placeholder", "blank", "1x1", "pixel", "favicon", "no_image",
        "spider bite", "spider_bite", "spider-bite", "disambig", ".svg"
    )
    if (junkPatterns.any { low.contains(it) || titleLow.contains(it) }) {
        return false
    }
    return true
}

@Composable
fun RichMediaBubbleSection(
    media: RichMediaPayload,
    messageId: String,
    includePhotos: Boolean = true,
    onOpenPhoto: ((WebPhotoItem) -> Unit)? = null,
) {
    val context = LocalContext.current

    val validImages = remember(media.images) {
        media.images.filter { isValidDisplayPhoto(it) }
    }
    val validArticles = remember(media.articles) {
        media.articles.filter { isValidDisplayArticle(it) }
    }

    if (validImages.isEmpty() && validArticles.isEmpty() && media.videoSearchUrl.isBlank()) {
        return
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Horizontal scrollable photo strip (only when valid photos are available)
        if (includePhotos && validImages.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                validImages.forEachIndexed { idx, photo ->
                    WebPhotoCard(
                        photo = photo,
                        testTag = "web_photo_${messageId}_$idx",
                        onClick = {
                            if (onOpenPhoto != null) {
                                onOpenPhoto(photo)
                            } else {
                                val target = photo.pageUrl.ifBlank { photo.imageUrl }
                                NewsAndMediaClient.openExternalUrl(context, target)
                            }
                        },
                    )
                }
            }
        }

        // Structured news article cards with thumbnail + Read & Video buttons (only valid articles with images)
        if (validArticles.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                validArticles.forEachIndexed { idx, article ->
                    NewsArticleCard(
                        article = article,
                        testTag = "news_article_${messageId}_$idx",
                        onReadClick = { NewsAndMediaClient.openExternalUrl(context, article.url) },
                        onVideoClick = {
                            val vUrl = article.videoUrl.ifBlank {
                                NewsAndMediaClient.buildYouTubeSearchUrl(article.title)
                            }
                            NewsAndMediaClient.openExternalUrl(context, vUrl)
                        },
                    )
                }
            }
        }

        // General video search CTA
        val videoUrl = media.videoSearchUrl.trim()
        val isValidVideo = videoUrl.startsWith("https://") && !videoUrl.contains("spider+bite", ignoreCase = true)
        if (isValidVideo && (validImages.isNotEmpty() || validArticles.isNotEmpty())) {
            Button(
                onClick = { NewsAndMediaClient.openExternalUrl(context, videoUrl) },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Sapphire500,
                    contentColor = Slate50,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("watch_related_videos_$messageId"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayCircle,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (validArticles.isNotEmpty()) "Reba Ama Video y'Amakuru" else "Reba Video Zijanye n'Ibi",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun FullScreenWebPhotoDialog(
    photo: WebPhotoItem,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Obsidian950.copy(alpha = 0.97f))
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp),
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .testTag("close_web_photo_preview_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close photo",
                    tint = Slate50,
                )
            }

            AsyncImage(
                model = photo.imageUrl,
                contentDescription = photo.title.ifBlank { "Photo" },
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp)),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (photo.title.isNotBlank()) {
                    Text(
                        text = photo.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = Slate50,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val openUrl = photo.pageUrl.ifBlank { photo.imageUrl }
                OutlinedButton(
                    onClick = { NewsAndMediaClient.openExternalUrl(context, openUrl) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("open_web_photo_source_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = Cyan400,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = photo.source.ifBlank { "Fungura aho ivuye" },
                        color = Cyan400,
                    )
                }
            }
        }
    }
}

@Composable
private fun WebPhotoCard(
    photo: WebPhotoItem,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Obsidian800,
        modifier = Modifier
            .width(196.dp)
            .border(1.dp, Sapphire400.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Column {
            AsyncImage(
                model = photo.imageUrl,
                contentDescription = photo.title.ifBlank { "Photo" },
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(124.dp)
                    .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)),
            )
            if (photo.title.isNotBlank()) {
                Text(
                    text = photo.title,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun NewsArticleCard(
    article: NewsArticleItem,
    testTag: String,
    onReadClick: () -> Unit,
    onVideoClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Obsidian800,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Cyan400.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
            .testTag(testTag),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (article.imageUrl.startsWith("https://")) {
                    AsyncImage(
                        model = article.imageUrl,
                        contentDescription = article.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Sapphire400.copy(alpha = 0.3f), RoundedCornerShape(10.dp)),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = article.title,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = listOf(article.source, article.publishedAt)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onReadClick,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("${testTag}_read"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Soma")
                }
                Button(
                    onClick = onVideoClick,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Sapphire500,
                        contentColor = Slate50,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("${testTag}_video"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayCircle,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Video")
                }
            }
        }
    }
}
