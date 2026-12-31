package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.audio.DolphinVoiceEngine
import com.example.auth.BiometricFaceLockHelper
import com.example.auth.BiometricStatus
import com.example.auth.IntruderGuardStore
import com.example.auth.PinSecurityManager
import com.example.data.AppSettingsStore
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Chocolate800
import com.example.ui.theme.Chocolate850
import com.example.ui.theme.Chocolate950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Rose900
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire500
import com.example.ui.theme.Sapphire900
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import java.io.File

@Composable
fun AuthScreen(
    customPhotoPath: String = "",
    startWithCheckInChallenge: Boolean = false,
    onUnlocked: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val settingsStore = remember(context) { AppSettingsStore(context.applicationContext) }
    val voiceEngine = remember(context) { DolphinVoiceEngine(context.applicationContext) }

    DisposableEffect(voiceEngine) {
        onDispose { voiceEngine.release() }
    }

    var pin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var successFlash by remember { mutableStateOf(false) }
    var failedAttempts by remember { mutableStateOf(IntruderGuardStore.getFailedCount(context)) }
    var showChallenge by remember(startWithCheckInChallenge) { mutableStateOf(startWithCheckInChallenge) }
    var challengeReply by remember { mutableStateOf("") }
    var challengeSaved by remember { mutableStateOf(false) }
    var cooldownSeconds by remember { mutableStateOf(0) }
    val shakeOffset = remember { Animatable(0f) }

    var activeBioSignal by remember { mutableStateOf<android.os.CancellationSignal?>(null) }
    DisposableEffect(Unit) {
        onDispose { activeBioSignal?.cancel() }
    }

    val faceLockAvailable = remember(context) {
        IntruderGuardStore.isFaceLockEnabled(context) &&
            BiometricFaceLockHelper.checkStatus(context) == BiometricStatus.READY
    }

    fun launchFaceUnlock() {
        activeBioSignal?.cancel()
        activeBioSignal = BiometricFaceLockHelper.promptFaceOrBiometric(
            context = context,
            title = "Dolphin AI · Face Lock",
            subtitle = "Emeza mu maso (canke urutoke) ko ari wewe nyene telefone.",
            negativeText = "Koresha PIN",
            onSuccess = {
                successFlash = true
                errorMessage = null
                showChallenge = false
                challengeSaved = false
                failedAttempts = 0
                IntruderGuardStore.resetFailedCount(context)
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                scope.launch {
                    delay(150)
                    onUnlocked()
                }
            },
            onError = { code, msg ->
                val isUserCancel = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P &&
                    code == android.hardware.biometrics.BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                if (!isUserCancel && msg.isNotBlank()) {
                    errorMessage = msg
                }
            },
        )
    }

    LaunchedEffect(faceLockAvailable, showChallenge) {
        if (faceLockAvailable && !showChallenge && cooldownSeconds <= 0) {
            delay(450L)
            launchFaceUnlock()
        }
    }

    LaunchedEffect(cooldownSeconds) {
        if (cooldownSeconds > 0) {
            delay(1_000L)
            cooldownSeconds -= 1
        }
    }

    val wrongPinText = stringResource(R.string.pin_wrong)

    fun submitPin(candidate: String) {
        if (cooldownSeconds > 0) return
        if (candidate.length != PinSecurityManager.PIN_LENGTH) return
        if (PinSecurityManager.verifyPin(candidate)) {
            successFlash = true
            errorMessage = null
            showChallenge = false
            challengeSaved = false
            failedAttempts = 0
            IntruderGuardStore.resetFailedCount(context)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch {
                delay(180)
                onUnlocked()
            }
        } else {
            val count = IntruderGuardStore.recordFailedAttempt(context)
            failedAttempts = count
            errorMessage = "Ndabivuga kwa boss wanje ko wakoze kuri phone! (Inshuro $count)"
            showChallenge = true
            challengeSaved = false
            // Silent text-only security challenge (no spoken warning voice)
            if (count >= 3) {
                cooldownSeconds = 20
            }
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch {
                for (delta in listOf(22f, -22f, 14f, -14f, 6f, 0f)) {
                    shakeOffset.animateTo(
                        delta,
                        spring(stiffness = Spring.StiffnessHigh),
                    )
                }
                delay(120)
                pin = ""
            }
        }
    }

    fun appendDigit(digit: String) {
        if (successFlash || cooldownSeconds > 0 || pin.length >= PinSecurityManager.PIN_LENGTH) return
        errorMessage = null
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val next = pin + digit
        pin = next
        if (next.length == PinSecurityManager.PIN_LENGTH) {
            submitPin(next)
        }
    }

    fun backspace() {
        if (successFlash || pin.isEmpty()) return
        errorMessage = null
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        pin = pin.dropLast(1)
    }

    val customCoverModel: Any = if (customPhotoPath.isNotBlank() && File(customPhotoPath).exists()) {
        File(customPhotoPath)
    } else {
        R.drawable.ic_fh_custom_cover
    }

    val heroPreviewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.ic_fh_custom_cover)
    } else null

    val iconPreviewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.ic_fh_custom_cover)
    } else null

    if (showChallenge) {
        SecurityChallengeOverlay(
            failedAttempts = failedAttempts.coerceAtLeast(1),
            cooldownSeconds = cooldownSeconds,
            onSubmitAnswer = { who, why, contact, photoPath ->
                val summary = buildString {
                    if (who.isNotBlank()) append("Izina: $who")
                    if (why.isNotBlank()) {
                        if (isNotEmpty()) append(" | ")
                        append("Impamvu: $why")
                    }
                    if (contact.isNotBlank()) {
                        if (isNotEmpty()) append(" | ")
                        append("Contact: $contact")
                    }
                }
                if (summary.isNotBlank()) {
                    IntruderGuardStore.attachNoteToLatestEvent(context, summary)
                }
                if (photoPath.isNotBlank()) {
                    IntruderGuardStore.attachPhotoToLatestEvent(context, photoPath)
                }
                challengeSaved = true
            },
            onReturnToPin = {
                showChallenge = false
                pin = ""
            },
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Chocolate950)
    ) {
        AsyncImage(
            model = customCoverModel,
            contentDescription = null,
            placeholder = heroPreviewPainter,
            error = heroPreviewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Chocolate950.copy(alpha = 0.22f),
                            Chocolate950.copy(alpha = 0.42f),
                            Chocolate950.copy(alpha = 0.62f),
                            Chocolate950.copy(alpha = 0.78f),
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 18.dp)
                .widthIn(max = 420.dp)
                .align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            // Emblem
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .border(
                        width = 1.5.dp,
                        brush = Brush.linearGradient(listOf(Sapphire400, Cyan400)),
                        shape = RoundedCornerShape(20.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = customCoverModel,
                    contentDescription = stringResource(R.string.app_name),
                    placeholder = iconPreviewPainter,
                    error = iconPreviewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Dolphin AI",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (successFlash) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = if (successFlash) Emerald400 else Sapphire400,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(R.string.pin_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (successFlash) Emerald400 else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = stringResource(R.string.pin_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(22.dp))

            // 8-digit PIN dots
            Row(
                modifier = Modifier
                    .offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
                    .testTag("pin_dots_row"),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(PinSecurityManager.PIN_LENGTH) { index ->
                    val filled = index < pin.length
                    val dotColor = when {
                        successFlash -> Emerald400
                        errorMessage != null -> Rose400
                        filled -> Cyan400
                        else -> Chocolate800
                    }
                    Box(
                        modifier = Modifier
                            .size(if (filled) 16.dp else 14.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                            .border(
                                width = 1.dp,
                                color = when {
                                    successFlash -> Emerald400
                                    errorMessage != null -> Rose400
                                    filled -> Sapphire400
                                    else -> MaterialTheme.colorScheme.outline
                                },
                                shape = CircleShape,
                            )
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            AnimatedVisibility(visible = !errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Rose900,
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .border(1.dp, Rose400.copy(alpha = 0.4f), RoundedCornerShape(10.dp)),
                ) {
                    Text(
                        text = if (cooldownSeconds > 0) {
                            "${errorMessage.orEmpty()}\nRindira amasegonda $cooldownSeconds..."
                        } else {
                            errorMessage.orEmpty()
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Rose400,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }

            AnimatedVisibility(visible = showChallenge) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Rose900.copy(alpha = 0.9f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .border(1.dp, Rose400.copy(alpha = 0.55f), RoundedCornerShape(14.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Warning, contentDescription = null, tint = Rose400, modifier = Modifier.size(20.dp))
                            Text(
                                text = "Ndabiga ko ukoze kuri phone ya bosi wanje!",
                                style = MaterialTheme.typography.labelLarge,
                                color = Rose400,
                            )
                        }
                        Text(
                            text = "Uri nde? Kubera iki uri gukora kuri iyi telefone? Andika impamvu kugira nyene telefone abibone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        OutlinedTextField(
                            value = challengeReply,
                            onValueChange = { challengeReply = it },
                            placeholder = { Text("Izina ryawe / impamvu...") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("intruder_reply_input"),
                        )
                        Button(
                            onClick = {
                                keyboard?.hide()
                                if (challengeReply.isNotBlank()) {
                                    IntruderGuardStore.attachNoteToLatestEvent(context, challengeReply)
                                    challengeSaved = true
                                    challengeReply = ""
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                            modifier = Modifier.fillMaxWidth().testTag("intruder_reply_submit"),
                        ) {
                            Text(
                                if (challengeSaved) "Vyabitswe! Subiza telefone nyeneyo." else "Emeza inyishu",
                                color = Cyan400,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Numeric Keypad
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
            )

            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth(),
            ) {
                rows.forEach { rowDigits ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        rowDigits.forEach { digit ->
                            KeypadDigitButton(
                                digit = digit,
                                onClick = { appendDigit(digit) },
                            )
                        }
                    }
                }

                // Bottom row: Backspace, 0, Unlock
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KeypadIconButton(
                        icon = Icons.AutoMirrored.Rounded.Backspace,
                        contentDescription = stringResource(R.string.pin_delete),
                        testTag = "pin_backspace_button",
                        enabled = pin.isNotEmpty() && !successFlash,
                        onClick = { backspace() },
                    )
                    KeypadDigitButton(
                        digit = "0",
                        onClick = { appendDigit("0") },
                    )
                    KeypadIconButton(
                        icon = Icons.Rounded.LockOpen,
                        contentDescription = stringResource(R.string.pin_unlock),
                        testTag = "pin_unlock_button",
                        enabled = pin.length == PinSecurityManager.PIN_LENGTH && !successFlash,
                        highlighted = pin.length == PinSecurityManager.PIN_LENGTH,
                        onClick = { submitPin(pin) },
                    )
                }
            }

            if (faceLockAvailable && cooldownSeconds <= 0) {
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = { launchFaceUnlock() },
                    colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                    modifier = Modifier.testTag("face_lock_unlock_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Face,
                        contentDescription = "Face Lock",
                        tint = Cyan400,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Fungura na Face Lock", color = Cyan400)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Protected offline access · Zero Google login required",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun KeypadDigitButton(
    digit: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = Chocolate850.copy(alpha = 0.62f),
        modifier = Modifier
            .size(72.dp)
            .border(1.5.dp, Cyan400.copy(alpha = 0.72f), CircleShape)
            .clip(CircleShape)
            .clickable { onClick() }
            .testTag("pin_key_$digit"),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = digit,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun KeypadIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    testTag: String,
    enabled: Boolean,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = if (highlighted) Sapphire500 else Sapphire900.copy(alpha = if (enabled) 0.7f else 0.35f),
        modifier = Modifier
            .size(72.dp)
            .border(
                1.dp,
                if (highlighted) Cyan400 else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                CircleShape,
            )
            .clip(CircleShape)
            .clickable(enabled = enabled) { onClick() }
            .testTag(testTag),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = when {
                    highlighted -> MaterialTheme.colorScheme.onPrimary
                    enabled -> Sapphire400
                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                },
                modifier = Modifier.size(24.dp),
            )
        }
    }
}
