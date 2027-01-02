package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.overlay.PermissionsBatchHelper
import com.example.ui.theme.GptAccentGreen
import com.example.ui.theme.GptBorder
import com.example.ui.theme.GptBubbleUser
import com.example.ui.theme.GptCanvas
import com.example.ui.theme.GptSendBg
import com.example.ui.theme.GptSendIcon
import com.example.ui.theme.GptSurface
import com.example.ui.theme.GptTextMuted
import com.example.ui.theme.GptTextPrimary
import com.example.ui.theme.GptTextSecondary
import com.example.ui.theme.Rose400

/**
 * Reusable one-tap "Grant All Permissions" card that requests every missing runtime
 * permission together in a single batch system prompt and guides the user through any
 * remaining Android special permissions (Overlay, Notification Listener, Accessibility,
 * Battery Optimization, Modify System Settings).
 */
@Composable
fun GrantAllPermissionsCard(
    modifier: Modifier = Modifier,
    onOpenDetails: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var snapshot by remember { mutableStateOf(PermissionsBatchHelper.inspect(context)) }
    var showGuideAfterBatch by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                snapshot = PermissionsBatchHelper.inspect(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val batchLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val updated = PermissionsBatchHelper.inspect(context)
        snapshot = updated
        if (updated.missingSpecialCount > 0) {
            showGuideAfterBatch = true
        }
    }

    val progress = if (snapshot.totalCount > 0) {
        snapshot.grantedCount.toFloat() / snapshot.totalCount.toFloat()
    } else 1f

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = GptSurface,
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (snapshot.allGranted) GptAccentGreen.copy(alpha = 0.55f) else GptBorder,
                shape = RoundedCornerShape(18.dp),
            ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (snapshot.allGranted) GptAccentGreen.copy(alpha = 0.18f)
                            else GptBubbleUser
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (snapshot.allGranted) Icons.Rounded.CheckCircle else Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = if (snapshot.allGranted) GptAccentGreen else GptTextPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (snapshot.allGranted) {
                            "Uburenganzira bwose bwemewe"
                        } else {
                            "Emerera uburenganzira bwose"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = GptTextPrimary,
                    )
                    Text(
                        text = "${snapshot.grantedCount} / ${snapshot.totalCount} bwemewe muri telefone",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (snapshot.allGranted) GptAccentGreen else GptTextSecondary,
                    )
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                color = GptAccentGreen,
                trackColor = GptBubbleUser,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp)),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = {
                        val missing = PermissionsBatchHelper.missingRuntimePermissions(context)
                        if (missing.isNotEmpty()) {
                            batchLauncher.launch(missing)
                        } else if (snapshot.missingSpecialCount > 0) {
                            showGuideAfterBatch = true
                            PermissionsBatchHelper.openNextMissingSpecialPermission(context)
                        } else {
                            showGuideAfterBatch = true
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (snapshot.allGranted) GptAccentGreen else GptSendBg,
                        contentColor = GptSendIcon,
                    ),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("grant_all_permissions_button"),
                ) {
                    Icon(
                        imageVector = if (snapshot.allGranted) Icons.Rounded.CheckCircle else Icons.Rounded.Security,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (snapshot.allGranted) {
                            "Vyose vyemewe"
                        } else if (snapshot.runtimePermissionsMissing.isNotEmpty()) {
                            "Emerera bwose icarimwe"
                        } else {
                            "Komeza kuri System"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (onOpenDetails != null) onOpenDetails() else showGuideAfterBatch = true
                    },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("view_all_permissions_button"),
                ) {
                    Text(
                        text = "Raba vyose",
                        color = GptTextPrimary,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }

    if (showGuideAfterBatch) {
        GrantAllPermissionsDialog(
            onDismiss = { showGuideAfterBatch = false },
        )
    }
}

@Composable
fun GrantAllPermissionsDialog(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var snapshot by remember { mutableStateOf(PermissionsBatchHelper.inspect(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                snapshot = PermissionsBatchHelper.inspect(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val batchLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        snapshot = PermissionsBatchHelper.inspect(context)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = GptCanvas,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .border(1.dp, GptBorder, RoundedCornerShape(24.dp))
                .testTag("grant_all_permissions_dialog"),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Uburenganzira bwose (${snapshot.grantedCount}/${snapshot.totalCount})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = GptTextPrimary,
                        )
                        Text(
                            text = "Fyonda rimwe wemere ubwa telefone, hama ufungure ubwa System busigaye.",
                            style = MaterialTheme.typography.bodySmall,
                            color = GptTextSecondary,
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_permissions_dialog_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Funga",
                            tint = GptTextPrimary,
                        )
                    }
                }

                Button(
                    onClick = {
                        val missingRuntime = PermissionsBatchHelper.missingRuntimePermissions(context)
                        if (missingRuntime.isNotEmpty()) {
                            batchLauncher.launch(missingRuntime)
                        } else {
                            val opened = PermissionsBatchHelper.openNextMissingSpecialPermission(context)
                            if (!opened) {
                                onDismiss()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (snapshot.allGranted) GptAccentGreen else GptSendBg,
                        contentColor = GptSendIcon,
                    ),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("dialog_grant_all_action_button"),
                ) {
                    Text(
                        text = when {
                            snapshot.allGranted -> "Vyose vyemewe — Funga"
                            snapshot.runtimePermissionsMissing.isNotEmpty() -> "Emerera uburenganzira bwose (${snapshot.runtimePermissionsMissing.size})"
                            else -> "Fungura igikurikira muri Settings (${snapshot.missingSpecialCount})"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(snapshot.items, key = { it.id }) { item ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = GptSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    if (item.granted) GptAccentGreen.copy(alpha = 0.4f) else GptBorder,
                                    RoundedCornerShape(14.dp),
                                )
                                .clickable {
                                    if (!item.granted) {
                                        if (item.isSpecialSystem) {
                                            PermissionsBatchHelper.openSpecialPermission(context, item.id)
                                        } else {
                                            val missing = PermissionsBatchHelper.missingRuntimePermissions(context)
                                            if (missing.isNotEmpty()) {
                                                batchLauncher.launch(missing)
                                            } else {
                                                PermissionsBatchHelper.openSpecialPermission(context, item.id)
                                            }
                                        }
                                    }
                                }
                                .testTag("permission_item_${item.id}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = if (item.granted) Icons.Rounded.CheckCircle else Icons.Rounded.Security,
                                    contentDescription = if (item.granted) "Granted" else "Not granted",
                                    tint = if (item.granted) GptAccentGreen else Rose400,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = GptTextPrimary,
                                    )
                                    Text(
                                        text = item.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = GptTextMuted,
                                    )
                                }
                                Text(
                                    text = if (item.granted) "OK" else "Emera",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (item.granted) GptAccentGreen else GptTextPrimary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
