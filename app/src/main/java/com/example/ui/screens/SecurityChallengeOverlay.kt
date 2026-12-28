package com.example.ui.screens

import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraFront
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.auth.AuthorizedSecurityCamera
import com.example.auth.IntruderGuardStore
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Chocolate800
import com.example.ui.theme.Chocolate900
import com.example.ui.theme.Chocolate950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Rose900
import com.example.ui.theme.Sapphire900
import java.io.File

/**
 * Full-screen locked in-app Security Challenge modal shown immediately on wrong PIN.
 * Works 100% offline:
 * - Blocks back navigation inside Dolphin AI so only answering the verification questions is possible.
 * - Shows both the exact English Master Command warning and the Kirundi boss warning.
 * - When the owner enabled Security Camera AND granted CAMERA permission, opens a VISIBLE
 *   front camera preview with an unmistakable red indicator, captures a photo, and displays
 *   it right inside the screen so the person sees they were photographed.
 */
@Composable
fun SecurityChallengeOverlay(
    failedAttempts: Int,
    cooldownSeconds: Int,
    onSubmitAnswer: (who: String, why: String, contact: String, photoPath: String) -> Unit,
    onReturnToPin: () -> Unit,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current

    // Prevent leaving this challenge screen via Back button inside Dolphin AI
    BackHandler(enabled = true) { }

    var whoAnswer by remember { mutableStateOf("") }
    var whyAnswer by remember { mutableStateOf("") }
    var contactAnswer by remember { mutableStateOf("") }
    var answerSubmitted by remember { mutableStateOf(false) }

    val cameraEnabled = remember { IntruderGuardStore.isSecurityCameraEnabled(context) }
    val securityCamera = remember(context) { AuthorizedSecurityCamera(context.applicationContext) }
    val hasCameraPerm = remember(cameraEnabled) { cameraEnabled && securityCamera.hasCameraPermission() }

    var capturedPhotoFile by remember { mutableStateOf<File?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(securityCamera) {
        onDispose { securityCamera.release() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Chocolate950)
            .safeDrawingPadding()
            .testTag("security_challenge_overlay"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Prominent red security lock badge
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Rose900,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.5.dp, Rose400, RoundedCornerShape(14.dp)),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = "Umutekano",
                        tint = Rose400,
                        modifier = Modifier.size(28.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "AI DOLPHIN · SECURITY LOCK (Offline)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Rose400,
                        )
                        Text(
                            text = "PIN mbi (Inshuro $failedAttempts) · Ikora naho ata internet ihari",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = Rose400,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            // Bilingual warning message (Kirundi + exact Master Command English)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Chocolate900,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Rose400.copy(alpha = 0.45f), RoundedCornerShape(14.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Ndabivuga kwa boss wanje ko wakoze kuri phone!",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Amber400,
                    )
                    Text(
                        text = IntruderGuardStore.ENGLISH_WARNING_MESSAGE,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            // Authorized VISIBLE Front Camera capture & immediate photo proof
            if (hasCameraPerm) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Chocolate900,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.5.dp, if (capturedPhotoFile != null) Emerald400 else Rose400, RoundedCornerShape(16.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(if (capturedPhotoFile != null) Emerald400 else Rose400, CircleShape)
                            )
                            Icon(
                                imageVector = if (capturedPhotoFile != null) Icons.Rounded.CheckCircle else Icons.Rounded.CameraFront,
                                contentDescription = null,
                                tint = if (capturedPhotoFile != null) Emerald400 else Rose400,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = if (capturedPhotoFile != null) {
                                    "IFOTO YAWE YAFASHWE KANDI YABITSWE"
                                } else {
                                    "CAMERA IRI GUKORA · Ifoto y'umutekano irafashwe..."
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (capturedPhotoFile != null) Emerald400 else Rose400,
                            )
                        }

                        val photo = capturedPhotoFile
                        if (photo != null && photo.exists()) {
                            AsyncImage(
                                model = photo,
                                contentDescription = "Ifoto y'umutekano yafashwe",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(4f / 3f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, Emerald400.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                    .testTag("captured_security_photo_preview"),
                            )
                            Text(
                                text = "Iyi foto yafashwe kandi ibitswe mu bubiko bw'umutekano bwa nyene telefone.",
                                style = MaterialTheme.typography.labelSmall,
                                color = Amber400,
                                textAlign = TextAlign.Center,
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(4f / 3f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Chocolate800),
                            ) {
                                AndroidView(
                                    factory = { ctx ->
                                        TextureView(ctx).apply {
                                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                                override fun onSurfaceTextureAvailable(
                                                    surface: SurfaceTexture,
                                                    width: Int,
                                                    height: Int,
                                                ) {
                                                    securityCamera.openVisiblePreviewAndCapture(
                                                        surfaceTexture = surface,
                                                        previewWidth = width,
                                                        previewHeight = height,
                                                        captureDelayMs = 1_100L,
                                                        onPhotoSaved = { file ->
                                                            IntruderGuardStore.attachPhotoToLatestEvent(
                                                                context,
                                                                file.absolutePath,
                                                            )
                                                            post {
                                                                capturedPhotoFile = file
                                                                securityCamera.release()
                                                            }
                                                        },
                                                        onError = { err ->
                                                            post { cameraError = err }
                                                        },
                                                    )
                                                }

                                                override fun onSurfaceTextureSizeChanged(
                                                    surface: SurfaceTexture,
                                                    width: Int,
                                                    height: Int,
                                                ) {}

                                                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                                    securityCamera.release()
                                                    return true
                                                }

                                                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }

                        if (!cameraError.isNullOrBlank()) {
                            Text(
                                text = cameraError.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = Amber400,
                            )
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Chocolate800,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Security, contentDescription = null, tint = Cyan400, modifier = Modifier.size(20.dp))
                        Text(
                            text = if (cameraEnabled) {
                                "Emera uruhusha rwa Camera muri Settings kugira ifoto y'umutekano igaragare hano."
                            } else {
                                "Camera y'umutekano ntiracanywe (Settings → Umutekano wa PIN → Camera y'Umutekano)."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Locked verification questions (only action allowed inside the app)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Chocolate900,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Ibibazo vy'umutekano (Andika usubize hano gusa):",
                        style = MaterialTheme.typography.labelLarge,
                        color = Cyan400,
                    )
                    OutlinedTextField(
                        value = whoAnswer,
                        onValueChange = { whoAnswer = it },
                        label = { Text("1. Uri nde? (Izina ryawe)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("challenge_who_input"),
                    )
                    OutlinedTextField(
                        value = whyAnswer,
                        onValueChange = { whyAnswer = it },
                        label = { Text("2. Kubera iki uri gukora kuri iyi telefone?") },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth().testTag("challenge_why_input"),
                    )
                    OutlinedTextField(
                        value = contactAnswer,
                        onValueChange = { contactAnswer = it },
                        label = { Text("3. Numero yawe / uko bosi yakubona") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("challenge_contact_input"),
                    )

                    Button(
                        onClick = {
                            keyboard?.hide()
                            onSubmitAnswer(
                                whoAnswer.trim(),
                                whyAnswer.trim(),
                                contactAnswer.trim(),
                                capturedPhotoFile?.absolutePath.orEmpty(),
                            )
                            answerSubmitted = true
                        },
                        enabled = (whoAnswer.isNotBlank() || whyAnswer.isNotBlank()) && !answerSubmitted,
                        colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("challenge_submit_button"),
                    ) {
                        Text(
                            if (answerSubmitted) "Inyishu yabitswe! Subiza telefone nyeneyo." else "Rungika Inyishu kwa Bosi",
                            color = if (answerSubmitted) Emerald400 else Cyan400,
                        )
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    OutlinedButton(
                        onClick = onReturnToPin,
                        enabled = cooldownSeconds <= 0 && (answerSubmitted || failedAttempts < 2),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("challenge_return_pin_button"),
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                cooldownSeconds > 0 -> "Rindira amasegonda $cooldownSeconds..."
                                !answerSubmitted && failedAttempts >= 2 -> "Subiza ibibazo hejuru mbere"
                                else -> "Subira ku mubare wa PIN"
                            }
                        )
                    }
                }
            }

            if (answerSubmitted) {
                Text(
                    text = "Vyose vyabitswe (isaha, inyishu${if (capturedPhotoFile != null) ", n'ifoto" else ""}) kugira bosi abibone n'iyo ata internet ihari.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Emerald400,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
