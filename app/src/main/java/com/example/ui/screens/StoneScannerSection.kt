package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.ai.RenderBackendClient
import com.example.nature.StoneIdentificationResult
import com.example.nature.StoneIdentifierClient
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
import com.example.ui.theme.Slate200
import com.example.ui.theme.Slate400
import com.example.ui.theme.Slate50
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.launch

@Composable
fun StoneScannerSection(
    backendClient: RenderBackendClient,
    defaultLanguage: String,
    isOnline: Boolean,
    onSpeak: (String) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember(backendClient) { StoneIdentifierClient(backendClient) }

    var selectedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var userNotes by remember { mutableStateOf("") }
    var analyzing by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var currentResult by remember { mutableStateOf<StoneIdentificationResult?>(null) }
    var history by remember { mutableStateOf(StoneIdentifierClient.loadHistory(context)) }
    var pendingCaptureFile by remember { mutableStateOf<File?>(null) }

    fun handleImageUri(uri: Uri) {
        val bmp = StoneIdentifierClient.loadOrientedBitmap(context, uri)
        if (bmp != null) {
            selectedBitmap = bmp
            currentResult = null
            errorText = null
        } else {
            onShowMessage("Ntivyakunze gusoma iyo foto. Gerageza indi.")
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) handleImageUri(uri)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        if (success) {
            val file = pendingCaptureFile
            if (file != null && file.exists()) {
                handleImageUri(Uri.fromFile(file))
            }
        }
    }

    fun launchCamera() {
        val dir = File(context.filesDir, "captured_media").apply { mkdirs() }
        val file = File(dir, "stone_${System.currentTimeMillis()}.jpg")
        pendingCaptureFile = file
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        runCatching { cameraLauncher.launch(uri) }
            .onFailure { onShowMessage("Ntivyakunze gufungura kamera kuri iyi telefone.") }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            launchCamera()
        } else {
            onShowMessage("Emera uruhusha rwa kamera kugira ufotore ibuye, canke ukoreshe 'Tora mu Mafoto'.")
        }
    }

    fun runIdentify() {
        val bmp = selectedBitmap
        if (bmp == null) {
            onShowMessage("Banza ufotore ibuye canke utore ifoto yaryo.")
            return
        }
        if (!isOnline) {
            errorText = "Gusuzuma ibuye na AI bikeneye internet."
            return
        }
        if (analyzing) return
        scope.launch {
            analyzing = true
            errorText = null
            val scanId = UUID.randomUUID().toString()
            val savedPath = StoneIdentifierClient.saveScanThumbnail(context, bmp, scanId)
            client.identifyStone(
                context = context,
                bitmap = bmp,
                userNotes = userNotes,
                language = defaultLanguage,
                savedImagePath = savedPath,
            ).onSuccess { result ->
                val withId = result.copy(id = scanId)
                currentResult = withId
                StoneIdentifierClient.saveToHistory(context, withId)
                history = StoneIdentifierClient.loadHistory(context)
            }.onFailure { err ->
                errorText = err.localizedMessage ?: "AI ntiyashoboye gusuzuma iri buye ubu."
            }
            analyzing = false
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Intro & Photo Preview Card
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Sapphire400.copy(alpha = 0.45f), RoundedCornerShape(20.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Brush.linearGradient(listOf(Sapphire500, Color(0xFF06B6D4)))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Diamond, contentDescription = null, tint = Cyan400, modifier = Modifier.size(24.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Menya ubwoko bw'ibuye na AI",
                                color = Slate50,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Fotora ibuye/ubutare mu mucyo mwiza; AI isuzuma ibara, umuco, imiterere kandi ikagereranya n'ayo bisa.",
                                color = Slate400,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }

                    // Preview box
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Obsidian950)
                            .border(1.dp, Obsidian700, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bmp = selectedBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Ifoto y'ibuye ririko rirasuzumwa",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
                                Icon(Icons.Rounded.CameraAlt, contentDescription = null, tint = Sapphire400, modifier = Modifier.size(40.dp))
                                Text(
                                    text = "Nta foto iratorwa",
                                    color = Slate200,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Fata ifoto iri hafi, idafise igicucu, kandi udanyeganye.",
                                    color = Slate400,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                        if (analyzing) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Obsidian950.copy(alpha = 0.72f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    CircularProgressIndicator(color = Cyan400)
                                    Text("AI iriko irasuzuma ibuye...", color = Slate50, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    // Camera & Photo Picker buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                val hasCam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                                if (hasCam) launchCamera() else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Sapphire500),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("stone_camera_button"),
                        ) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Fotora", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("stone_gallery_button"),
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = Cyan400, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Tora ifoto", color = Slate50, maxLines = 1)
                        }
                    }

                    // Optional context notes for even higher precision
                    OutlinedTextField(
                        value = userNotes,
                        onValueChange = { userNotes = it },
                        label = { Text("Aho wabikuye / uburemere (siyo ngombwa)") },
                        placeholder = { Text("Urugero: Kayanza, iraremereye, ikurura magnet...") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Cyan400,
                            unfocusedBorderColor = Obsidian700,
                            focusedTextColor = Slate50,
                            unfocusedTextColor = Slate50,
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("stone_notes_input"),
                    )

                    Button(
                        onClick = { runIdentify() },
                        enabled = selectedBitmap != null && !analyzing,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0E7490)),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("stone_identify_button"),
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Cyan400, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (analyzing) "Iri gusuzuma..." else "Menya ubwoko bw'ibuye",
                            color = Slate50,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        if (errorText != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF3B1220),
                    modifier = Modifier.fillMaxWidth().border(1.dp, Rose400.copy(alpha = 0.65f), RoundedCornerShape(12.dp)),
                ) {
                    Text(errorText.orEmpty(), color = Slate50, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                }
            }
        }

        // Result Card
        currentResult?.let { result ->
            item {
                StoneResultCard(result = result, onSpeak = onSpeak)
            }
        }

        // Saved Scan History
        if (history.isNotEmpty()) {
            item {
                Text(
                    text = "Amabuye wasuzumye mbere (${history.size})",
                    color = Slate50,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            items(history, key = { it.id }) { item ->
                StoneHistoryRow(
                    item = item,
                    onClick = { currentResult = item },
                    onDelete = {
                        StoneIdentifierClient.deleteFromHistory(context, item.id)
                        history = StoneIdentifierClient.loadHistory(context)
                        if (currentResult?.id == item.id) currentResult = null
                    },
                )
            }
        }
    }
}

@Composable
private fun StoneResultCard(
    result: StoneIdentificationResult,
    onSpeak: (String) -> Unit,
) {
    val confColor = when {
        result.confidencePercent >= 75 -> Emerald400
        result.confidencePercent >= 50 -> Amber400
        else -> Rose400
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Obsidian900,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, confColor.copy(alpha = 0.6f), RoundedCornerShape(20.dp)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = result.category.uppercase(Locale.US),
                        color = Cyan400,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = result.primaryName,
                        color = Slate50,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    if (result.kirundiName.isNotBlank() && !result.kirundiName.equals(result.primaryName, ignoreCase = true)) {
                        Text(result.kirundiName, color = Sapphire400, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                    val meta = listOfNotNull(
                        result.scientificGroup.takeIf { it.isNotBlank() },
                        result.chemicalFormula.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(meta, color = Slate400, style = MaterialTheme.typography.labelSmall)
                    }
                }
                IconButton(
                    onClick = {
                        onSpeak("${result.primaryName}. ${result.summaryKirundi}. Icyizere ni ${result.confidencePercent} ku ijana. ${result.uncertaintyNote}")
                    },
                    modifier = Modifier.testTag("stone_speak_result_button"),
                ) {
                    Icon(Icons.Rounded.VolumeUp, contentDescription = "Soma ibisubizo", tint = Cyan400)
                }
            }

            // Confidence bar
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Icyizere ca AI (Accuracy)", color = Slate200, style = MaterialTheme.typography.labelMedium)
                    Text("${result.confidencePercent}%", color = confColor, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
                LinearProgressIndicator(
                    progress = { (result.confidencePercent / 100f).coerceIn(0f, 1f) },
                    color = confColor,
                    trackColor = Obsidian800,
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                )
            }

            if (result.imageRetakeNeeded || result.confidencePercent < 55) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Amber400.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth().border(1.dp, Amber400.copy(alpha = 0.6f), RoundedCornerShape(12.dp)),
                ) {
                    Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = Amber400, modifier = Modifier.size(20.dp))
                        Text(
                            text = "Ifoto ntirasobanutse neza 100%. Subira ufotore mu mucyo mwiza kandi hafi kugira AI itabeshe.",
                            color = Slate50,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }

            Text(result.summaryKirundi, color = Slate200, style = MaterialTheme.typography.bodyMedium)

            if (result.visibleTraits.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Ibimenyetso biboneka:", color = Cyan400, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    result.visibleTraits.forEach { t ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Emerald400, modifier = Modifier.size(16.dp).padding(top = 2.dp))
                            Text(t, color = Slate200, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            if (result.alternatives.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Ayo bisa (ntusimbe na):", color = Amber400, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    result.alternatives.forEach { alt ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Obsidian850,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(alt.name, color = Slate50, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                if (alt.whySimilar.isNotBlank()) {
                                    Text(alt.whySimilar, color = Slate400, style = MaterialTheme.typography.labelSmall)
                                }
                                if (alt.howToDistinguish.isNotBlank()) {
                                    Text("Uko wabihindura: ${alt.howToDistinguish}", color = Sapphire400, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }

            if (result.verificationTests.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Science, contentDescription = null, tint = Sapphire400, modifier = Modifier.size(16.dp))
                        Text("Ibipimo ushobora gukora mu rugo:", color = Sapphire400, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                    result.verificationTests.forEach { test ->
                        Text("• $test", color = Slate200, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            if (result.estimatedUseOrValue.isNotBlank()) {
                Text("Akamaro / agaciro: ${result.estimatedUseOrValue}", color = Slate200, style = MaterialTheme.typography.bodySmall)
            }

            // Honest geology disclaimer
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Obsidian950,
                modifier = Modifier.fillMaxWidth().border(1.dp, Obsidian700, RoundedCornerShape(10.dp)),
            ) {
                Text(
                    text = result.uncertaintyNote,
                    color = Slate400,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
    }
}

@Composable
private fun StoneHistoryRow(
    item: StoneIdentificationResult,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val dateLabel = remember(item.scannedAtMs) {
        runCatching { SimpleDateFormat("d/M HH:mm", Locale.getDefault()).format(Date(item.scannedAtMs)) }.getOrDefault("")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Obsidian850)
            .border(1.dp, Obsidian700, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.imagePath.isNotBlank() && File(item.imagePath).exists()) {
            AsyncImage(
                model = File(item.imagePath),
                contentDescription = item.primaryName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
            )
        } else {
            Box(
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(Obsidian950),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Diamond, contentDescription = null, tint = Cyan400)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(item.primaryName, color = Slate50, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${item.confidencePercent}% · ${item.category} · $dateLabel", color = Slate400, style = MaterialTheme.typography.labelSmall)
        }
        IconButton(onClick = onDelete, modifier = Modifier.testTag("stone_delete_${item.id.take(8)}")) {
            Icon(Icons.Rounded.Delete, contentDescription = "Futa", tint = Rose400)
        }
    }
}
