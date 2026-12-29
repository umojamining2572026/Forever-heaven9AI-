package com.example.ui.screens

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.SatelliteAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.overlay.DolphinOverlayService
import com.example.overlay.DolphinPermissionsHelper
import com.example.overlay.WhatsAppCallLocationHelper
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire900

@Composable
fun WhatsAppCallMapCard() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var enabled by remember { mutableStateOf(WhatsAppCallLocationHelper.isEnabled(context)) }
    var satelliteDefault by remember { mutableStateOf(WhatsAppCallLocationHelper.isSatelliteDefault(context)) }
    var hasLocation by remember { mutableStateOf(WhatsAppCallLocationHelper.hasLocationPermission(context)) }
    var hasFineLocation by remember { mutableStateOf(WhatsAppCallLocationHelper.hasFineLocationPermission(context)) }
    var canOverlay by remember { mutableStateOf(DolphinPermissionsHelper.canDrawOverlays(context)) }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        hasLocation = WhatsAppCallLocationHelper.hasLocationPermission(context)
        hasFineLocation = WhatsAppCallLocationHelper.hasFineLocationPermission(context)
        val msg = if (hasLocation) {
            "Uburenganzira bwa GPS / Maps bwaratanzwe!"
        } else {
            "GPS ntiyemewe — Satellite irakora ukayikoresha kandi ntabwo izobona GPS yawe."
        }
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasLocation = WhatsAppCallLocationHelper.hasLocationPermission(context)
                hasFineLocation = WhatsAppCallLocationHelper.hasFineLocationPermission(context)
                canOverlay = DolphinPermissionsHelper.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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
                    imageVector = Icons.Rounded.SatelliteAlt,
                    contentDescription = null,
                    tint = Cyan400,
                    modifier = Modifier.size(24.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Google Maps & Satellite (WhatsApp Call)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Akadirisha gato kerekana ikarita ya Satellite iyo umuntu aguhamagaye kuri WhatsApp.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Honest privacy / Android explanation
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Obsidian800,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Umucyo: Android na WhatsApp ntibitanga GPS y'ukuri y'uguhamagara. Dolphin izokwereka: (1) GPS yasangiye kuri WhatsApp, (2) igihugu gusa bivuye kuri nimero, canke (3) GPS yawe / akabuto ko kumusaba aho ari. Satellite ikoreshwa n'ikarita (nta permission idasanzwe ya satellite ibaho kuri Android).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Fungura akadirisha ka Map kuri WhatsApp Call",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = enabled,
                    onCheckedChange = {
                        enabled = it
                        WhatsAppCallLocationHelper.setEnabled(context, it)
                    },
                    modifier = Modifier.testTag("whatsapp_call_map_toggle"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Koresha Satellite nk'isanzwe",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = satelliteDefault,
                    onCheckedChange = {
                        satelliteDefault = it
                        WhatsAppCallLocationHelper.setSatelliteDefault(context, it)
                    },
                    modifier = Modifier.testTag("whatsapp_call_map_satellite_toggle"),
                )
            }

            Button(
                onClick = {
                    locationLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                            Manifest.permission.ACCESS_FINE_LOCATION,
                        ),
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (hasLocation) Sapphire900 else Cyan400,
                    contentColor = if (hasLocation) Emerald400 else Obsidian950,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("grant_gps_location_button"),
            ) {
                Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        hasFineLocation -> "GPS Precision & Satellite byemewe"
                        hasLocation -> "GPS iboneka (Fyonda utange Precision)"
                        else -> "Emera uburenganzira bwa GPS / Maps"
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        if (!canOverlay) {
                            Toast.makeText(context, "Banza wemere Overlay kugira akadirisha kaboneke.", Toast.LENGTH_SHORT).show()
                            DolphinPermissionsHelper.openOverlayPermissionSettings(context)
                        } else {
                            val point = WhatsAppCallLocationHelper.resolveCallMapLocation(context, "Test Call (+257)")
                            DolphinOverlayService.showIncomingCallMapPopup(
                                context = context,
                                callerName = "Test Call (+257)",
                                appLabel = "WhatsApp",
                                packageName = "com.whatsapp",
                                isVideo = false,
                                point = point,
                            )
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("preview_call_map_button"),
                ) {
                    Icon(Icons.Rounded.SatelliteAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Gerageza", maxLines = 1)
                }

                OutlinedButton(
                    onClick = {
                        val point = WhatsAppCallLocationHelper.getDeviceLastKnownLocation(context)
                        val lat = point?.latitude ?: -3.3822
                        val lng = point?.longitude ?: 29.3644
                        WhatsAppCallLocationHelper.openGoogleMaps(
                            context = context,
                            lat = lat,
                            lng = lng,
                            label = "Dolphin AI Satellite",
                            satellite = satelliteDefault,
                            zoom = point?.zoom ?: 12,
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("open_google_maps_satellite_button"),
                ) {
                    Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Google Maps", maxLines = 1)
                }
            }
        }
    }
}
