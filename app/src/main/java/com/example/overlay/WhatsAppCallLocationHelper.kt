package com.example.overlay

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.provider.ContactsContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.ai.RenderBackendClient
import com.example.data.AppSettingsStore
import java.util.Locale
import org.json.JSONObject

data class LocationShareSession(
    val token: String,
    val url: String,
    val expiresAtMs: Long,
    val callerName: String,
)

data class GeoPointInfo(
    val latitude: Double,
    val longitude: Double,
    val zoom: Int,
    val sourceLabel: String,
    val isApproximate: Boolean,
    val isSharedPin: Boolean,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Honest, privacy-respecting Google Maps + Satellite helper for incoming WhatsApp calls.
 *
 * Important Android / WhatsApp privacy note:
 * WhatsApp never shares an incoming caller's live GPS location with third-party apps.
 * Therefore this helper resolves location in strict truthful priority:
 * 1) Real GPS coordinates or Google Maps links that the caller actually sent via WhatsApp message.
 * 2) Approximate country/region center inferred from an international phone prefix (clearly labeled).
 * 3) Owner's own foreground device GPS (if granted), clearly labeled as the owner's device.
 * 4) Default East Africa / Burundi overview with a clear privacy note + one-tap "Saba GPS" button.
 */
object WhatsAppCallLocationHelper {

    private const val TAG = "WhatsAppCallLocHelper"
    private const val PREFS_NAME = "dolphin_whatsapp_call_map_prefs"
    private const val KEY_ENABLED = "call_map_enabled"
    private const val KEY_SATELLITE_DEFAULT = "call_map_satellite_default"
    private const val KEY_SHARED_PINS = "shared_location_pins_json"
    private val LOCATION_TOKEN_REGEX = Regex("^[A-Za-z0-9_-]{16,48}$")

    const val ACTION_REQUEST_LOCATION_PERMISSION = "com.example.ACTION_REQUEST_LOCATION_PERMISSION"

    private const val DEFAULT_LAT = -3.3822
    private const val DEFAULT_LNG = 29.3644
    private const val DEFAULT_ZOOM = 6

    private val WHATSAPP_PACKAGES = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
    )

    private val CALL_KEYWORDS = listOf(
        "incoming voice call",
        "incoming video call",
        "incoming call",
        "whatsapp voice call",
        "whatsapp video call",
        "voice call",
        "video call",
        "appel vocal",
        "appel vidéo",
        "appel video",
        "appel entrant",
        "simu ya sauti",
        "simu ya video",
        "simu inayoingia",
        "araguhamagaye",
        "ari kuguhamagara",
        "guhamagara",
        "ringing",
    )

    private val VIDEO_KEYWORDS = listOf(
        "video",
        "vidéo",
        "amashusho",
    )

    private val SKIP_CALL_END_KEYWORDS = listOf(
        "missed",
        "ended",
        "declined",
        "canceled",
        "cancelled",
        "manqué",
        "manque",
        "terminé",
        "termine",
        "yacitse",
        "yarangiye",
    )

    private val GEO_URI_REGEX = Regex("""geo:\s*(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)""", RegexOption.IGNORE_CASE)
    private val MAPS_PARAM_REGEX = Regex("""[?&](?:q|query|ll|daddr|saddr)=(-?\d{1,2}\.\d+)\s*(?:,|%2C)\s*(-?\d{1,3}\.\d+)""", RegexOption.IGNORE_CASE)
    private val MAPS_AT_REGEX = Regex("""@(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)""")
    private val RAW_COORDS_REGEX = Regex("""(?<!\d)(-?\d{1,2}\.\d{3,})\s*,\s*(-?\d{1,3}\.\d{3,})(?!\d)""")

    // Country calling prefixes -> approximate country center (never exact caller GPS)
    private val COUNTRY_PREFIXES: List<Triple<String, String, Pair<Double, Double>>> = listOf(
        Triple("+257", "Burundi (+257)", -3.3822 to 29.3644),
        Triple("+250", "Rwanda (+250)", -1.9441 to 30.0619),
        Triple("+255", "Tanzania (+255)", -6.3690 to 34.8888),
        Triple("+254", "Kenya (+254)", -1.2921 to 36.8219),
        Triple("+256", "Uganda (+256)", 0.3476 to 32.5825),
        Triple("+243", "DR Congo (+243)", -4.3276 to 15.3136),
        Triple("+242", "Congo (+242)", -4.2634 to 15.2429),
        Triple("+27", "South Africa (+27)", -25.7479 to 28.2293),
        Triple("+234", "Nigeria (+234)", 9.0765 to 7.3986),
        Triple("+233", "Ghana (+233)", 5.6037 to -0.1870),
        Triple("+251", "Ethiopia (+251)", 9.0320 to 38.7469),
        Triple("+20", "Egypt (+20)", 30.0444 to 31.2357),
        Triple("+32", "Belgium (+32)", 50.8503 to 4.3517),
        Triple("+33", "France (+33)", 48.8566 to 2.3522),
        Triple("+44", "UK (+44)", 51.5072 to -0.1276),
        Triple("+49", "Germany (+49)", 52.5200 to 13.4050),
        Triple("+39", "Italy (+39)", 41.9028 to 12.4964),
        Triple("+34", "Spain (+34)", 40.4168 to -3.7038),
        Triple("+31", "Netherlands (+31)", 52.3676 to 4.9041),
        Triple("+41", "Switzerland (+41)", 46.9480 to 7.4474),
        Triple("+971", "UAE (+971)", 25.2048 to 55.2708),
        Triple("+91", "India (+91)", 28.6139 to 77.2090),
        Triple("+86", "China (+86)", 39.9042 to 116.4074),
        Triple("+1", "USA / Canada (+1)", 38.9072 to -77.0369),
    )

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun isSatelliteDefault(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SATELLITE_DEFAULT, true)

    fun setSatelliteDefault(context: Context, satellite: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SATELLITE_DEFAULT, satellite).apply()
    }

    fun hasLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasFineLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun isWhatsAppPackage(pkg: String): Boolean =
        WHATSAPP_PACKAGES.contains(pkg.lowercase(Locale.ROOT))

    fun isWhatsAppCallNotification(
        pkg: String,
        category: String?,
        title: String,
        text: String,
    ): Boolean {
        if (!isWhatsAppPackage(pkg)) return false
        val combined = "$title $text".lowercase(Locale.ROOT)
        if (SKIP_CALL_END_KEYWORDS.any { combined.contains(it) }) return false
        if (category == Notification.CATEGORY_CALL) return true
        return CALL_KEYWORDS.any { combined.contains(it) }
    }

    fun isVideoCall(title: String, text: String): Boolean {
        val combined = "$title $text".lowercase(Locale.ROOT)
        return VIDEO_KEYWORDS.any { combined.contains(it) }
    }

    fun extractCoordinatesFromText(text: String): Pair<Double, Double>? {
        if (text.isBlank()) return null
        val matchers = listOf(GEO_URI_REGEX, MAPS_PARAM_REGEX, MAPS_AT_REGEX, RAW_COORDS_REGEX)
        for (regex in matchers) {
            val match = regex.find(text) ?: continue
            val lat = match.groupValues.getOrNull(1)?.toDoubleOrNull() ?: continue
            val lng = match.groupValues.getOrNull(2)?.toDoubleOrNull() ?: continue
            if (isValidLatLng(lat, lng)) {
                return lat to lng
            }
        }
        return null
    }

    fun isValidLatLng(lat: Double, lng: Double): Boolean =
        lat in -90.0..90.0 && lng in -180.0..180.0 && !(lat == 0.0 && lng == 0.0)

    fun tryExtractAndSaveSharedLocation(context: Context, senderTitle: String, text: String): GeoPointInfo? {
        val coords = extractCoordinatesFromText(text) ?: return null
        val info = GeoPointInfo(
            latitude = coords.first,
            longitude = coords.second,
            zoom = 16,
            sourceLabel = "GPS yasangiwe na $senderTitle",
            isApproximate = false,
            isSharedPin = true,
            updatedAtMs = System.currentTimeMillis(),
        )
        saveSharedPin(context, senderTitle, info)
        return info
    }

    fun saveSharedPin(context: Context, senderTitle: String, info: GeoPointInfo) {
        val key = normalizeSenderKey(senderTitle)
        if (key.isBlank() || !isValidLatLng(info.latitude, info.longitude)) return
        runCatching {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val root = runCatching {
                JSONObject(prefs.getString(KEY_SHARED_PINS, "{}").orEmpty())
            }.getOrElse { JSONObject() }
            root.put(
                key,
                JSONObject().apply {
                    put("lat", info.latitude)
                    put("lng", info.longitude)
                    put("ts", info.updatedAtMs)
                    put("label", senderTitle.take(60))
                },
            )
            prefs.edit().putString(KEY_SHARED_PINS, root.toString()).apply()
        }
    }

    fun parseLocationShareSession(
        rawJson: String,
        fallbackCaller: String = "Contact",
    ): LocationShareSession? {
        val obj = runCatching { JSONObject(rawJson.trim()) }.getOrNull() ?: return null
        val token = obj.optString("token").trim()
        val url = obj.optString("url").trim()
        if (!LOCATION_TOKEN_REGEX.matches(token)) return null
        val lowerUrl = url.lowercase(Locale.ROOT)
        val validScheme = lowerUrl.startsWith("https://") || lowerUrl.startsWith("http://localhost")
        if (!validScheme) return null
        val expiresAt = obj.optLong("expiresAt", System.currentTimeMillis() + 2 * 60 * 60 * 1000L)
        val caller = obj.optString("caller").trim().ifBlank { fallbackCaller }
        return LocationShareSession(
            token = token,
            url = url,
            expiresAtMs = expiresAt,
            callerName = caller,
        )
    }

    fun parseLocationShareStatus(
        rawJson: String,
        fallbackCaller: String = "Contact",
    ): GeoPointInfo? {
        val obj = runCatching { JSONObject(rawJson.trim()) }.getOrNull() ?: return null
        if (!obj.optBoolean("shared", false)) return null
        val lat = obj.optDouble("lat", Double.NaN)
        val lng = obj.optDouble("lng", Double.NaN)
        if (!lat.isFinite() || !lng.isFinite() || !isValidLatLng(lat, lng)) return null
        val caller = obj.optString("caller").trim().ifBlank { fallbackCaller }
        val accuracy = if (obj.isNull("accuracy")) Double.NaN else obj.optDouble("accuracy", Double.NaN)
        val accSuffix = if (accuracy.isFinite() && accuracy > 0.0) {
            " (±${accuracy.toInt()}m)"
        } else {
            ""
        }
        val updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
        return GeoPointInfo(
            latitude = lat,
            longitude = lng,
            zoom = 16,
            sourceLabel = "Yemejwe! Aho $caller ari ubu$accSuffix",
            isApproximate = false,
            isSharedPin = true,
            updatedAtMs = updatedAt,
        )
    }

    suspend fun createLocationShareLink(
        context: Context,
        callerName: String,
    ): LocationShareSession? {
        return runCatching {
            val client = RenderBackendClient(AppSettingsStore(context))
            val payload = JSONObject().apply {
                put("callerName", callerName.trim().ifBlank { "Contact" }.take(60))
            }
            val body = client.postJson(
                endpointPath = RenderBackendClient.LOCATION_SHARE_CREATE_ENDPOINT,
                payload = payload,
                readTimeoutMs = 12_000,
            )
            parseLocationShareSession(body, callerName)
        }.onFailure { err ->
            Log.w(TAG, "Failed to create location share link: ${err.message}")
        }.getOrNull()
    }

    suspend fun pollLocationShareStatus(
        context: Context,
        token: String,
        callerName: String,
    ): GeoPointInfo? {
        if (!LOCATION_TOKEN_REGEX.matches(token)) return null
        return runCatching {
            val client = RenderBackendClient(AppSettingsStore(context))
            val body = client.getJson(
                endpointPath = RenderBackendClient.LOCATION_SHARE_STATUS_PREFIX + token,
                readTimeoutMs = 10_000,
            )
            parseLocationShareStatus(body, callerName)
        }.onFailure { err ->
            Log.d(TAG, "Location share poll failed: ${err.message}")
        }.getOrNull()
    }

    fun getLastSharedLocationFor(context: Context, senderTitle: String): GeoPointInfo? {
        val key = normalizeSenderKey(senderTitle)
        if (key.isBlank()) return null
        return runCatching {
            val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_SHARED_PINS, "{}").orEmpty()
            val obj = JSONObject(raw).optJSONObject(key) ?: return null
            val lat = obj.optDouble("lat", Double.NaN)
            val lng = obj.optDouble("lng", Double.NaN)
            if (!isValidLatLng(lat, lng)) return null
            val ts = obj.optLong("ts", System.currentTimeMillis())
            val label = obj.optString("label", senderTitle).ifBlank { senderTitle }
            GeoPointInfo(
                latitude = lat,
                longitude = lng,
                zoom = 16,
                sourceLabel = "Aho $label yasangiye kuri WhatsApp",
                isApproximate = false,
                isSharedPin = true,
                updatedAtMs = ts,
            )
        }.getOrNull()
    }

    fun inferApproxRegionFromPhone(phoneOrTitle: String): GeoPointInfo? {
        val compact = phoneOrTitle.replace(Regex("""[\s\-().]"""), "")
        val normalized = when {
            compact.startsWith("00") -> "+${compact.drop(2)}"
            else -> compact
        }
        val plusIdx = normalized.indexOf('+')
        if (plusIdx < 0) return null
        val fromPlus = normalized.substring(plusIdx)
        val match = COUNTRY_PREFIXES.firstOrNull { (prefix, _, _) ->
            fromPlus.startsWith(prefix)
        } ?: return null
        return GeoPointInfo(
            latitude = match.third.first,
            longitude = match.third.second,
            zoom = 7,
            sourceLabel = "${match.second} · igihugu gusa (ntabwo ari GPS y'ukuri)",
            isApproximate = true,
            isSharedPin = false,
        )
    }

    private fun lookupContactPhone(context: Context, senderTitle: String): String? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val clean = senderTitle.trim()
        if (clean.isBlank()) return null
        return runCatching {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} = ?"
            context.contentResolver.query(uri, projection, selection, arrayOf(clean), null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    fun getDeviceLastKnownLocation(context: Context): GeoPointInfo? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = buildList {
            if (hasFineLocationPermission(context)) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        var best: Location? = null
        for (provider in providers) {
            val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        best ?: return null
        if (!isValidLatLng(best.latitude, best.longitude)) return null
        return GeoPointInfo(
            latitude = best.latitude,
            longitude = best.longitude,
            zoom = 15,
            sourceLabel = "GPS yawe (WhatsApp ntiha GPS y'uguhamagara)",
            isApproximate = true,
            isSharedPin = false,
            updatedAtMs = best.time,
        )
    }

    /**
     * Resolves the most truthful map point for an incoming WhatsApp call.
     */
    fun resolveCallMapLocation(context: Context, callerTitle: String): GeoPointInfo {
        getLastSharedLocationFor(context, callerTitle)?.let { return it }
        inferApproxRegionFromPhone(callerTitle)?.let { return it }
        lookupContactPhone(context, callerTitle)?.let { phone ->
            inferApproxRegionFromPhone(phone)?.let { return it }
        }
        getDeviceLastKnownLocation(context)?.let { return it }
        return GeoPointInfo(
            latitude = DEFAULT_LAT,
            longitude = DEFAULT_LNG,
            zoom = DEFAULT_ZOOM,
            sourceLabel = "Nta GPS ya caller iboneka — saba aho ari kuri WhatsApp",
            isApproximate = true,
            isSharedPin = false,
        )
    }

    fun buildGoogleMapsSatelliteUrl(
        lat: Double,
        lng: Double,
        zoom: Int = 16,
        satellite: Boolean = true,
    ): String {
        val safeZoom = zoom.coerceIn(3, 20)
        return if (satellite) {
            String.format(
                Locale.US,
                "https://www.google.com/maps/@%.6f,%.6f,%dz/data=!3m1!1e3",
                lat,
                lng,
                safeZoom,
            )
        } else {
            String.format(
                Locale.US,
                "https://www.google.com/maps/search/?api=1&query=%.6f,%.6f",
                lat,
                lng,
            )
        }
    }

    fun openGoogleMaps(
        context: Context,
        lat: Double,
        lng: Double,
        label: String,
        satellite: Boolean = true,
        zoom: Int = 16,
    ): Boolean {
        val webUrl = buildGoogleMapsSatelliteUrl(lat, lng, zoom, satellite)
        val candidates = buildList {
            // 1. Native Google Maps app with satellite layer URL
            add(
                Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)).apply {
                    setPackage("com.google.android.apps.maps")
                },
            )
            // 2. Standard geo: URI with pin label
            val encodedLabel = Uri.encode(label.ifBlank { "Location" })
            val geoUri = String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(%s)", lat, lng, lat, lng, encodedLabel)
            add(Intent(Intent.ACTION_VIEW, Uri.parse(geoUri)))
            // 3. Browser fallback
            add(Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)))
        }
        for (intent in candidates) {
            if (context !is Activity) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                return true
            }
        }
        return false
    }

    /**
     * Lightweight, zero-CDN, pure-HTML slippy tile map renderer for the floating mini-map WebView.
     * Supports real Esri World Imagery satellite tiles and OpenStreetMap standard tiles.
     */
    fun buildMiniMapHtml(
        lat: Double,
        lng: Double,
        zoom: Int,
        label: String,
        satellite: Boolean,
    ): String {
        val safeLat = String.format(Locale.US, "%.6f", lat.coerceIn(-85.0, 85.0))
        val safeLng = String.format(Locale.US, "%.6f", lng.coerceIn(-180.0, 180.0))
        val safeZoom = zoom.coerceIn(3, 18)
        val safeLabel = label
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
        val modeBadge = if (satellite) "SATELLITE" else "MAP"
        val tileTemplate = if (satellite) {
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
        } else {
            "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
        }
        return """
            <!doctype html>
            <html>
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no" />
              <style>
                * { box-sizing: border-box; margin: 0; padding: 0; }
                html, body, #map { width: 100%; height: 100%; overflow: hidden; background: #041336; font-family: sans-serif; }
                #tiles { position: absolute; inset: 0; }
                .tile { position: absolute; width: 256px; height: 256px; border: 0; user-select: none; -webkit-user-drag: none; }
                #pin {
                  position: absolute; left: 50%; top: 50%; transform: translate(-50%, -100%);
                  z-index: 10; pointer-events: none; text-align: center;
                }
                .dot {
                  width: 18px; height: 18px; border-radius: 50%; margin: 0 auto;
                  background: #FFD54F; border: 3px solid #0B3DB8;
                  box-shadow: 0 0 14px rgba(255,213,79,0.95);
                }
                .stem { width: 3px; height: 10px; background: #FFD54F; margin: -1px auto 0; border-radius: 2px; }
                #badge {
                  position: absolute; top: 6px; left: 6px; z-index: 20;
                  background: rgba(4,19,54,0.82); color: #FFD54F; font-size: 9px; font-weight: 700;
                  padding: 3px 7px; border-radius: 99px; border: 1px solid rgba(255,213,79,0.65);
                  letter-spacing: 0.6px;
                }
                #coords {
                  position: absolute; bottom: 6px; left: 6px; right: 44px; z-index: 20;
                  background: rgba(4,19,54,0.78); color: #E2E8F0; font-size: 9.5px;
                  padding: 3px 7px; border-radius: 8px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
                }
                #zoom {
                  position: absolute; right: 6px; bottom: 6px; z-index: 20; display: flex; flex-direction: column; gap: 4px;
                }
                .zbtn {
                  width: 28px; height: 28px; border-radius: 8px; border: 1px solid rgba(255,213,79,0.6);
                  background: rgba(4,19,54,0.85); color: #FFFFFF; font-size: 16px; font-weight: bold;
                }
              </style>
            </head>
            <body>
              <div id="map">
                <div id="tiles"></div>
                <div id="pin"><div class="dot"></div><div class="stem"></div></div>
                <div id="badge">$modeBadge</div>
                <div id="coords">$safeLabel · $safeLat, $safeLng</div>
                <div id="zoom">
                  <button class="zbtn" onclick="chgZoom(1)">+</button>
                  <button class="zbtn" onclick="chgZoom(-1)">-</button>
                </div>
              </div>
              <script>
                var lat = $safeLat, lng = $safeLng, z = $safeZoom;
                var tpl = "$tileTemplate";
                function lng2x(lo, zoom) { return ((lo + 180) / 360) * Math.pow(2, zoom); }
                function lat2y(la, zoom) {
                  var r = la * Math.PI / 180;
                  return (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2 * Math.pow(2, zoom);
                }
                function render() {
                  var el = document.getElementById('tiles');
                  var w = window.innerWidth || 300, h = window.innerHeight || 175;
                  var n = Math.pow(2, z);
                  var cx = lng2x(lng, z), cy = lat2y(lat, z);
                  var tx0 = Math.floor(cx), ty0 = Math.floor(cy);
                  var offX = (cx - tx0) * 256, offY = (cy - ty0) * 256;
                  var html = '';
                  for (var dx = -1; dx <= 1; dx++) {
                    for (var dy = -1; dy <= 1; dy++) {
                      var tx = ((tx0 + dx) % n + n) % n;
                      var ty = ty0 + dy;
                      if (ty < 0 || ty >= n) continue;
                      var left = Math.round(w / 2 - offX + dx * 256);
                      var top = Math.round(h / 2 - offY + dy * 256);
                      var src = tpl.replace('{z}', z).replace('{x}', tx).replace('{y}', ty);
                      html += '<img class="tile" src="' + src + '" style="left:' + left + 'px;top:' + top + 'px;" />';
                    }
                  }
                  el.innerHTML = html;
                }
                function chgZoom(d) { z = Math.max(3, Math.min(18, z + d)); render(); }
                window.addEventListener('resize', render);
                render();
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun normalizeSenderKey(sender: String): String =
        sender.trim().lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ").take(64)
}
