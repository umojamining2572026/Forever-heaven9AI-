package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.ai.NewsAndMediaClient
import com.example.ai.NewsArticleItem
import com.example.ai.RichMediaPayload
import com.example.ai.WebPhotoItem
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire500
import com.example.ui.theme.Slate50

@Composable
fun RichMediaBubbleSection(
    media: RichMediaPayload,
    messageId: String,
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Horizontal scrollable photo strip
        if (media.images.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                media.images.forEachIndexed { idx, photo ->
                    WebPhotoCard(
                        photo = photo,
                        testTag = "web_photo_${messageId}_$idx",
                        onClick = {
                            val target = photo.pageUrl.ifBlank { photo.imageUrl }
                            NewsAndMediaClient.openExternalUrl(context, target)
                        },
                    )
                }
            }
        }

        // Structured news article cards with thumbnail + Read & Video buttons
        if (media.articles.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                media.articles.forEachIndexed { idx, article ->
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
        if (media.videoSearchUrl.isNotBlank()) {
            Button(
                onClick = { NewsAndMediaClient.openExternalUrl(context, media.videoSearchUrl) },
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
                    text = if (media.articles.isNotEmpty()) "Reba Ama Video y'Amakuru" else "Reba Video Zijanye n'Ibi",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
            .width(156.dp)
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
                    .height(104.dp)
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
