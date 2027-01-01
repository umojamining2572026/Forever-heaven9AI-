package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.ai.AiImageGenerator
import com.example.ai.GeneratedImageAspect
import com.example.ai.GeneratedImageResult
import com.example.ai.RenderBackendClient
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.RogBorderBlue
import com.example.ui.theme.RogElectric
import com.example.ui.theme.RogGlassNavy
import com.example.ui.theme.RogGold
import com.example.ui.theme.RogSuccessGreen
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire500
import com.example.ui.theme.Sapphire900
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ImageStudioScreen(
    backendClient: RenderBackendClient,
    defaultAspect: GeneratedImageAspect = GeneratedImageAspect.SQUARE,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenVideoStudio: () -> Unit = {},
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val generator = remember(backendClient) { AiImageGenerator(backendClient) }

    var mode by remember { mutableStateOf(0) } // 0 = Générer, 1 = Éditer
    var prompt by remember { mutableStateOf("") }
    var selectedStyle by remember { mutableStateOf("Realistic") }
    var aspect by remember { mutableStateOf(defaultAspect) }
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var generatedResult by remember { mutableStateOf<GeneratedImageResult?>(null) }

    val styles = remember {
        listOf("Realistic", "Cyber Blue ROG", "3D Art", "Cinematic", "Illustration")
    }
    val creativePresets = remember {
        listOf(
            "Ad / Poster" to "Professional high-impact advertisement poster with bold electric-blue ROG lighting, clean layout, sharp typography space, studio quality",
            "Remove BG" to "Remove the background completely and isolate the main subject cleanly on a transparent or pure dark studio background, preserve original faces accurately",
            "Replace BG" to "Keep the main subject and faces completely unchanged, replace the background with a sleek futuristic dark-blue cosmic studio environment",
            "Enhance HD" to "Enhance sharpness, lighting, clarity, and color balance to crisp HD studio quality while strictly preserving the original identity and faces",
        )
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            BitmapFactory.decodeStream(stream)
                        }
                    }.getOrNull()
                }
                if (bmp != null) {
                    sourceBitmap = bmp
                    mode = 1
                    statusMessage = "Ifoto yawe yatoranyijwe. Andika uko ushaka kuyihindura."
                    isError = false
                } else {
                    statusMessage = "Ntivyashoboye gusoma ifoto."
                    isError = true
                }
            }
        }
    }

    val hasRenderUrl = backendClient.activeBaseUrl().startsWith("https://")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF031130), Obsidian950, Color(0xFF020B24))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Futuristic ROG Header Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF051842))
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose, modifier = Modifier.testTag("image_studio_back")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Subira inyuma", tint = Color.White)
                }
                Icon(Icons.Rounded.Image, contentDescription = null, tint = RogElectric, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Image Studio", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("ROG · DOLPHIN AI 10", fontSize = 10.sp, color = RogGold, fontWeight = FontWeight.SemiBold)
                }
                IconButton(onClick = onOpenSettings, modifier = Modifier.testTag("image_studio_settings")) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = RogElectric)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.5.dp)
                    .background(Brush.horizontalGradient(listOf(Color.Transparent, RogElectric, RogGold, RogElectric, Color.Transparent)))
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!hasRenderUrl) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = RogGlassNavy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, RogGold.copy(alpha = 0.6f), RoundedCornerShape(14.dp)),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Shiramwo Render Backend URL kugira ukore amafoto ya AI.", style = MaterialTheme.typography.bodySmall, color = RogGold)
                            OutlinedButton(
                                onClick = onOpenSettings,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Text("Fungura Settings → Render URL", color = RogElectric)
                            }
                        }
                    }
                }

                // Mode Buttons (Générer / Éditer / Pick Photo)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = mode == 0,
                        onClick = { mode = 0 },
                        leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Générer") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Sapphire500,
                            selectedLabelColor = Color.White,
                        ),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("image_mode_generate"),
                    )
                    FilterChip(
                        selected = mode == 1,
                        onClick = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Éditer Ifoto") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Sapphire500,
                            selectedLabelColor = Color.White,
                        ),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("image_mode_edit"),
                    )
                }

                // Prompt Input Box
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = RogGlassNavy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.2.dp, RogBorderBlue.copy(alpha = 0.7f), RoundedCornerShape(16.dp)),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = prompt,
                            onValueChange = { prompt = it },
                            label = { Text(if (mode == 1) "Vuga uko ushaka guhindura ifoto..." else "Andika ifoto ushaka ko AI igukorera...") },
                            minLines = 3,
                            maxLines = 5,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = RogElectric,
                                unfocusedBorderColor = RogBorderBlue.copy(alpha = 0.45f),
                                focusedContainerColor = Obsidian800.copy(alpha = 0.6f),
                                unfocusedContainerColor = Obsidian800.copy(alpha = 0.4f),
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("image_prompt_input"),
                        )

                        // Creative Quick Presets (Ad / Poster, Remove BG, Replace BG, Enhance HD)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            creativePresets.forEach { (label, presetPrompt) ->
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        prompt = presetPrompt
                                        if (label != "Ad / Poster" && sourceBitmap == null) {
                                            statusMessage = "Hitamwo ifoto yawe (Éditer Ifoto) kugira ukoreshe '$label'."
                                            isError = false
                                        } else {
                                            statusMessage = "Preset '$label' yashizwemwo."
                                            isError = false
                                        }
                                    },
                                    label = { Text(label, fontSize = 12.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = Obsidian800.copy(alpha = 0.7f),
                                        labelColor = RogElectric,
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("image_preset_${label.lowercase().replace(" / ", "_").replace(" ", "_")}"),
                                )
                            }
                        }

                        // Style Chips
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            styles.forEach { st ->
                                FilterChip(
                                    selected = selectedStyle == st,
                                    onClick = { selectedStyle = st },
                                    label = { Text(st, fontSize = 12.sp) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                )
                            }
                        }

                        // Aspect Ratios
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            GeneratedImageAspect.entries.forEach { a ->
                                FilterChip(
                                    selected = aspect == a,
                                    onClick = { aspect = a },
                                    label = { Text(a.label) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                )
                            }
                        }

                        Button(
                            onClick = {
                                busy = true
                                statusMessage = "AI iriko irakora ifoto..."
                                isError = false
                                scope.launch {
                                    val fullPrompt = if (selectedStyle == "Realistic") prompt.trim()
                                    else "${prompt.trim()}, style: $selectedStyle"
                                    runCatching {
                                        generator.generateOrEditImage(
                                            context = context,
                                            prompt = fullPrompt,
                                            aspect = aspect,
                                            sourceImage = if (mode == 1) sourceBitmap else null,
                                        )
                                    }.onSuccess { result ->
                                        generatedResult = result
                                        statusMessage = "Ifoto yakozwe neza! (${result.modelUsed})"
                                        isError = false
                                    }.onFailure { err ->
                                        statusMessage = err.localizedMessage ?: "Ifoto yanze gukorwa. Suzuma Render Backend URL."
                                        isError = true
                                    }
                                    busy = false
                                }
                            },
                            enabled = (prompt.isNotBlank() || (mode == 1 && sourceBitmap != null)) && !busy,
                            colors = ButtonDefaults.buttonColors(containerColor = Sapphire500),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("image_generate_button"),
                        ) {
                            if (busy) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                                Spacer(Modifier.width(8.dp))
                                Text("Biriko birakorwa...")
                            } else {
                                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (mode == 1) "Hindura Ifoto" else "Kora Ifoto (AI)", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Selected Source Photo Preview (edit mode)
                if (mode == 1 && sourceBitmap != null && generatedResult == null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = RogGlassNavy,
                        modifier = Modifier.fillMaxWidth().border(1.dp, RogBorderBlue.copy(alpha = 0.5f), RoundedCornerShape(16.dp)),
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Ifoto yatoranyijwe (Original)", style = MaterialTheme.typography.labelSmall, color = RogElectric)
                            Image(
                                bitmap = sourceBitmap!!.asImageBitmap(),
                                contentDescription = "Original photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp)),
                            )
                        }
                    }
                }

                statusMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) Rose400 else RogSuccessGreen,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

                // Generated Result Card with Download & Share
                generatedResult?.let { res ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = RogGlassNavy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.5.dp, RogElectric.copy(alpha = 0.75f), RoundedCornerShape(16.dp)),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            AsyncImage(
                                model = File(res.filePath),
                                contentDescription = "Generated AI image",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(12.dp)),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = {
                                        AiImageGenerator.saveToGallery(context, res.filePath)
                                            .onSuccess {
                                                statusMessage = "Ifoto yabitswe muri Gallery ✓"
                                                isError = false
                                            }.onFailure { err ->
                                                statusMessage = "Gallery error: ${err.localizedMessage}"
                                                isError = true
                                            }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = RogSuccessGreen, contentColor = Color(0xFF042014)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("image_download_button"),
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Download", fontWeight = FontWeight.Bold)
                                }
                                Button(
                                    onClick = {
                                        runCatching {
                                            AiImageGenerator.shareImage(context, res.filePath)
                                        }.onFailure { err ->
                                            statusMessage = "Share error: ${err.localizedMessage}"
                                            isError = true
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Sapphire900, contentColor = Color.White),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("image_share_button"),
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Share", fontWeight = FontWeight.Bold)
                                }
                            }
                            OutlinedButton(
                                onClick = onOpenVideoStudio,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("image_to_video_button"),
                            ) {
                                Icon(Icons.Rounded.Movie, contentDescription = null, tint = RogElectric, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Hindura Ifoto → Video Studio", color = RogElectric, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}
