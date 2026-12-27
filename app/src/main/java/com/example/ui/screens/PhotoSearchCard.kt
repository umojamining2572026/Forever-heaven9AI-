package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.ai.BackendNotConfiguredException
import com.example.ai.NewsAndMediaClient
import com.example.ai.RenderBackendClient
import com.example.data.AppSettings
import com.example.social.PhotoSearchHelper
import com.example.social.PhotoSearchResult
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire900
import java.io.File
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoSearchCard(
    backendClient: RenderBackendClient,
    appSettings: AppSettings,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    var selectedFile by remember { mutableStateOf<File?>(null) }
    var hintQuery by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<PhotoSearchResult?>(null) }
    var statusNote by remember { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            PhotoSearchHelper.prepareSearchImageFile(context, uri)
                .onSuccess { file ->
                    selectedFile = file
                    result = null
                    statusNote = "Ifoto yakiriwe. Fyonda 'Google Lens' canke 'Rondera'!"
                }
                .onFailure { err ->
                    onShowMessage(err.localizedMessage ?: "Ntivyakunze gufungura iyi foto.")
                }
        }
    }

    val effectiveQuery = (result?.primaryQuery?.takeIf { it.isNotBlank() } ?: hintQuery).trim()
    val socialLinks = remember(result, hintQuery) {
        result?.socialLinks?.takeIf { it.isNotEmpty() }
            ?: PhotoSearchHelper.buildSocialLinksForQuery(hintQuery)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Sapphire400.copy(alpha = 0.35f), RoundedCornerShape(18.dp)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ImageSearch,
                    contentDescription = null,
                    tint = Cyan400,
                    modifier = Modifier.size(26.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Rondera n'Ifoto (Imbuga zose)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Shiramwo ifoto canke izina/@username kugira urondere kuri Facebook, X, Instagram, TikTok, LinkedIn, Google Images, WhatsApp na imo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (selectedFile != null) {
                AsyncImage(
                    model = selectedFile,
                    contentDescription = "Ifoto wahisemwo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Obsidian800),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        photoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("photo_search_pick_button"),
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (selectedFile == null) "Hitamwo Ifoto" else "Hindura Ifoto")
                }

                selectedFile?.let { file ->
                    Button(
                        onClick = {
                            val ok = PhotoSearchHelper.openInGoogleLens(context, file)
                            if (!ok) onShowMessage("Ntivyashoboye gufungura Google Lens.")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("photo_search_lens_button"),
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp), tint = Cyan400)
                        Spacer(Modifier.width(6.dp))
                        Text("Google Lens", color = Cyan400)
                    }
                }
            }

            OutlinedTextField(
                value = hintQuery,
                onValueChange = { hintQuery = it },
                placeholder = { Text("Izina, @username, canke numero (nka +257...)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("photo_search_query_input"),
            )

            Button(
                onClick = {
                    keyboard?.hide()
                    if (selectedFile == null && hintQuery.isBlank()) {
                        onShowMessage("Hitamwo ifoto canke wandike izina/@username.")
                        return@Button
                    }
                    scope.launch {
                        searching = true
                        statusNote = null
                        try {
                            PhotoSearchHelper.runBackendPhotoSearch(
                                backendClient = backendClient,
                                imageFile = selectedFile,
                                hintQuery = hintQuery,
                                language = appSettings.appLanguage,
                            ).onSuccess { res ->
                                result = res
                                if (res.publicName.isNotBlank() && hintQuery.isBlank()) {
                                    hintQuery = res.publicName
                                }
                                statusNote = res.summary
                            }.onFailure { err ->
                                statusNote = if (err is BackendNotConfiguredException) {
                                    "Koresha buto ya Google Lens hejuru kugira urondere iyi foto ubwonyene kuri internet, canke wandike izina hasi kugira urondere kuri Facebook, X, Instagram, TikTok, LinkedIn na Google Images. (Shira link ya server muri Settings → Render Backend URL kugira usesengure ifoto mu buryo bwuzuye.)"
                                } else {
                                    err.localizedMessage ?: "Ikosa ryabaye. Koresha Google Lens canke link zo hasi."
                                }
                            }
                        } finally {
                            searching = false
                        }
                    }
                },
                enabled = !searching,
                colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("photo_search_run_button"),
            ) {
                if (searching) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Cyan400)
                    Spacer(Modifier.width(8.dp))
                    Text("Ndiriko ndarondera...", color = Cyan400)
                } else {
                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp), tint = Cyan400)
                    Spacer(Modifier.width(8.dp))
                    Text("Rondera Amazina n'Ayandi Mafoto", color = Cyan400)
                }
            }

            if (!statusNote.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Obsidian800,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = statusNote.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            // Extracted visible hints / usernames / clues
            val hints = result?.visibleHints.orEmpty()
            if (hints.isNotEmpty()) {
                Text("Ibimenyetso vyabonetse ku foto:", style = MaterialTheme.typography.labelMedium, color = Emerald400)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    hints.forEach { hint ->
                        AssistChip(
                            onClick = { hintQuery = hint },
                            label = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }

            // Real public related photos returned by server search
            val photos = result?.relatedPhotos.orEmpty()
            if (photos.isNotEmpty()) {
                Text("Ayandi mafoto yabonetse:", style = MaterialTheme.typography.labelMedium, color = Cyan400)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(photos, key = { it.imageUrl }) { item ->
                        Column(
                            modifier = Modifier
                                .width(120.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Obsidian800)
                                .clickable {
                                    if (item.pageUrl.isNotBlank()) {
                                        NewsAndMediaClient.openExternalUrl(context, item.pageUrl)
                                    }
                                }
                                .padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            AsyncImage(
                                model = item.imageUrl,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(92.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                            Text(
                                text = item.title.ifBlank { item.source },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // One-tap search across real social platforms
            if (socialLinks.isNotEmpty()) {
                Text(
                    text = "Rondera \"$effectiveQuery\" kumbuga:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    socialLinks.forEach { link ->
                        OutlinedButton(
                            onClick = { NewsAndMediaClient.openExternalUrl(context, link.url) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(link.platform, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            if (!PhotoSearchHelper.openWhatsAppForQuery(context, effectiveQuery)) {
                                onShowMessage("WhatsApp ntiyabonetse kuri iyi telefone.")
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("WhatsApp", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = {
                            if (!PhotoSearchHelper.openImoApp(context)) {
                                onShowMessage("imo ntiyabonetse kuri iyi telefone. Koresha Google Lens canke numero.")
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("imo", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            Text(
                text = "Icitonderwa: WhatsApp na imo ni ibanga (encrypted); nta porogaramu ishobora kuraba konti z'abandi zifise ibanga. Google Lens irondera ku mbuga zisohoka hanze (Facebook, X, Instagram, TikTok, news).",
                style = MaterialTheme.typography.labelSmall,
                color = Amber400.copy(alpha = 0.9f),
            )
        }
    }
}
