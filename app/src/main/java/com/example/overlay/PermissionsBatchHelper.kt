package com.example.overlay

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.agent.DolphinAccessibilityService

data class PermissionItemStatus(
    val id: String,
    val title: String,
    val subtitle: String,
    val granted: Boolean,
    val isSpecialSystem: Boolean,
)

data class PermissionsSnapshot(
    val runtimePermissionsMissing: List<String>,
    val items: List<PermissionItemStatus>,
    val grantedCount: Int,
    val totalCount: Int,
) {
    val allGranted: Boolean get() = grantedCount == totalCount && totalCount > 0
    val missingSpecialCount: Int get() = items.count { it.isSpecialSystem && !it.granted }
}

/**
 * Central helper for granting all app permissions in one unified flow:
 * - Requests all missing dangerous runtime permissions together via a single batch dialog.
 * - Tracks special system permissions (Overlay, Notification Listener, Accessibility,
 *   Battery Optimization, Modify System Settings) and opens the next missing settings page on tap.
 *
 * Strictly complies with Play Policy: never requests READ_MEDIA_IMAGES or READ_MEDIA_VIDEO.
 */
object PermissionsBatchHelper {

    fun allRuntimePermissions(): Array<String> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
            add(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.CAMERA)
        add(Manifest.permission.READ_CONTACTS)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
    }.toTypedArray()

    fun missingRuntimePermissions(context: Context): Array<String> =
        allRuntimePermissions()
            .filter { perm ->
                ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
            }
            .toTypedArray()

    private fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun inspect(context: Context): PermissionsSnapshot {
        val missingRuntime = missingRuntimePermissions(context).toList()
        val hasAudioFiles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            isGranted(context, Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            isGranted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            isGranted(context, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
        val hasLocation = isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION) ||
            isGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION)

        val items = listOf(
            PermissionItemStatus(
                id = "notifications",
                title = "Amakuru n'Ubutumwa (Notifications)",
                subtitle = "Kwerekana inyishu, ibikubwire n'ibikorwa vya AI",
                granted = hasNotif,
                isSpecialSystem = false,
            ),
            PermissionItemStatus(
                id = "mic",
                title = "Ijwi (Microphone)",
                subtitle = "Kuvugana na Dolphin AI n'ijwi",
                granted = isGranted(context, Manifest.permission.RECORD_AUDIO),
                isSpecialSystem = false,
            ),
            PermissionItemStatus(
                id = "camera",
                title = "Kamera (Camera)",
                subtitle = "Gufata amafoto no gusuzuma ibintu",
                granted = isGranted(context, Manifest.permission.CAMERA),
                isSpecialSystem = false,
            ),
            PermissionItemStatus(
                id = "contacts",
                title = "Abantu bawe (Contacts)",
                subtitle = "Guhamagara canke kwandikira kuri WhatsApp",
                granted = isGranted(context, Manifest.permission.READ_CONTACTS),
                isSpecialSystem = false,
            ),
            PermissionItemStatus(
                id = "location",
                title = "Aho uri (Location GPS)",
                subtitle = "Ikirere, amakarita n'umutekano",
                granted = hasLocation,
                isSpecialSystem = false,
            ),
            PermissionItemStatus(
                id = "audio_files",
                title = "Indirimbo (Audio Files)",
                subtitle = "Gucuranga indirimbo ziri muri telefone",
                granted = hasAudioFiles,
                isSpecialSystem = false,
            ),
            PermissionItemStatus(
                id = "overlay",
                title = "Akadirisha hejuru (Display over apps)",
                subtitle = "Floating chat n'ububasha bwihuta",
                granted = DolphinPermissionsHelper.canDrawOverlays(context),
                isSpecialSystem = true,
            ),
            PermissionItemStatus(
                id = "notif_listener",
                title = "Gusoma Notifications (Listener)",
                subtitle = "Kwitaba ubutumwa bwa WhatsApp na SMS",
                granted = DolphinPermissionsHelper.isNotificationListenerEnabled(context),
                isSpecialSystem = true,
            ),
            PermissionItemStatus(
                id = "accessibility",
                title = "Amaso n'Amaboko (Accessibility)",
                subtitle = "Gukoresha porogaramu n'écran ubwonyene",
                granted = DolphinAccessibilityService.isRunning(),
                isSpecialSystem = true,
            ),
            PermissionItemStatus(
                id = "battery",
                title = "Batiri itagabanijwe (Unrestricted Battery)",
                subtitle = "Kugira AI ntiyifunge iri inyuma",
                granted = DolphinPermissionsHelper.isIgnoringBatteryOptimizations(context),
                isSpecialSystem = true,
            ),
            PermissionItemStatus(
                id = "write_settings",
                title = "Guhindura Settings (System Write)",
                subtitle = "Umuco, ijwi n'ibindi vya telefone",
                granted = DolphinPermissionsHelper.canWriteSystemSettings(context),
                isSpecialSystem = true,
            ),
        )
        return PermissionsSnapshot(
            runtimePermissionsMissing = missingRuntime,
            items = items,
            grantedCount = items.count { it.granted },
            totalCount = items.size,
        )
    }

    fun openSpecialPermission(context: Context, id: String) {
        when (id) {
            "overlay" -> DolphinPermissionsHelper.openOverlayPermissionSettings(context)
            "notif_listener" -> DolphinPermissionsHelper.openNotificationListenerSettings(context)
            "accessibility" -> DolphinAccessibilityService.openAccessibilitySettings(context)
            "battery" -> DolphinPermissionsHelper.openBatteryOptimizationSettings(context)
            "write_settings" -> DolphinPermissionsHelper.openSystemWriteSettings(context)
            else -> DolphinPermissionsHelper.openAppDetailsSettings(context)
        }
    }

    fun openNextMissingSpecialPermission(context: Context): Boolean {
        val next = inspect(context).items.firstOrNull { it.isSpecialSystem && !it.granted } ?: return false
        openSpecialPermission(context, next.id)
        return true
    }
}
