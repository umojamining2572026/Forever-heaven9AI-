package com.example.location

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class LocationPoint(
    val lat: Double,
    val lng: Double,
    val accuracyM: Float = 0f,
    val timestampMs: Long = System.currentTimeMillis(),
    val speedMps: Float = 0f,
    val label: String = "",
)

/**
 * Device-local, opt-in personal GPS trail store.
 * Stores real Android LocationManager fixes only — never fabricates or simulates movement.
 */
object LocationTrailStore {
    private const val PREFS_NAME = "dolphin_location_trail_prefs"
    private const val KEY_POINTS_JSON = "trail_points_json"
    private const val KEY_SATELLITE = "trail_satellite_mode"
    private const val MAX_POINTS = 500
    const val MIN_MOVE_METERS = 20.0
    const val MIN_TIME_GAP_MS = 5L * 60L * 1000L

    private val _points = MutableStateFlow<List<LocationPoint>>(emptyList())
    val points: StateFlow<List<LocationPoint>> = _points.asStateFlow()

    private val _isTracking = MutableStateFlow(false)
    val isTracking: StateFlow<Boolean> = _isTracking.asStateFlow()

    @Volatile
    private var hydrated = false

    fun hydrate(context: Context) {
        if (hydrated && _points.value.isNotEmpty()) return
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_POINTS_JSON, "[]")
            .orEmpty()
        _points.value = parsePoints(raw)
        hydrated = true
    }

    fun isSatelliteMode(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SATELLITE, true)

    fun setSatelliteMode(context: Context, satellite: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SATELLITE, satellite)
            .apply()
    }

    fun setTracking(active: Boolean) {
        _isTracking.value = active
    }

    fun recordPoint(
        context: Context,
        point: LocationPoint,
        forceSave: Boolean = false,
    ): Boolean {
        if (!isValidCoord(point.lat, point.lng)) return false
        hydrate(context)
        val current = _points.value
        if (!forceSave && current.isNotEmpty()) {
            val last = current.last()
            val moved = haversineMeters(last.lat, last.lng, point.lat, point.lng)
            val elapsed = point.timestampMs - last.timestampMs
            if (moved < MIN_MOVE_METERS && elapsed < MIN_TIME_GAP_MS) {
                return false
            }
        }
        val updated = (current + point).takeLast(MAX_POINTS)
        _points.value = updated
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_POINTS_JSON, serializePoints(updated))
            .apply()
        return true
    }

    fun clearAll(context: Context) {
        _points.value = emptyList()
        hydrated = true
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_POINTS_JSON)
            .apply()
    }

    fun isValidCoord(lat: Double, lng: Double): Boolean =
        lat.isFinite() && lng.isFinite() && lat in -90.0..90.0 && lng in -180.0..180.0 && !(lat == 0.0 && lng == 0.0)

    fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2.0).pow(2.0) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2.0).pow(2.0)
        return 2.0 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    fun computeTotalDistanceMeters(list: List<LocationPoint>): Double {
        if (list.size < 2) return 0.0
        var total = 0.0
        for (i in 1 until list.size) {
            total += haversineMeters(list[i - 1].lat, list[i - 1].lng, list[i].lat, list[i].lng)
        }
        return total
    }

    fun formatDistance(meters: Double): String =
        if (meters >= 1000.0) {
            String.format(Locale.US, "%.2f km", meters / 1000.0)
        } else {
            String.format(Locale.US, "%d m", meters.toInt())
        }

    fun formatTimestamp(ms: Long): String =
        SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()).format(Date(ms))

    fun serializePoints(list: List<LocationPoint>): String {
        val arr = JSONArray()
        list.takeLast(MAX_POINTS).forEach { p ->
            if (isValidCoord(p.lat, p.lng)) {
                arr.put(
                    JSONObject().apply {
                        put("lat", p.lat)
                        put("lng", p.lng)
                        put("acc", p.accuracyM.toDouble())
                        put("ts", p.timestampMs)
                        put("spd", p.speedMps.toDouble())
                        if (p.label.isNotBlank()) put("lbl", p.label.take(80))
                    }
                )
            }
        }
        return arr.toString()
    }

    fun parsePoints(rawJson: String): List<LocationPoint> {
        val arr = runCatching { JSONArray(rawJson.trim()) }.getOrNull() ?: return emptyList()
        val result = ArrayList<LocationPoint>(arr.length().coerceAtMost(MAX_POINTS))
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val lat = o.optDouble("lat", Double.NaN)
            val lng = o.optDouble("lng", Double.NaN)
            if (!isValidCoord(lat, lng)) continue
            val acc = o.optDouble("acc", 0.0).takeIf { it.isFinite() && it >= 0.0 }?.toFloat() ?: 0f
            val spd = o.optDouble("spd", 0.0).takeIf { it.isFinite() && it >= 0.0 }?.toFloat() ?: 0f
            val ts = o.optLong("ts", 0L)
            val lbl = o.optString("lbl", "").take(80)
            result.add(LocationPoint(lat = lat, lng = lng, accuracyM = acc, timestampMs = ts, speedMps = spd, label = lbl))
        }
        return result.takeLast(MAX_POINTS)
    }

    /**
     * Pure HTML/Canvas slippy-tile map drawing the user's real GPS trail (gold polyline + markers)
     * over Esri World Imagery (Satellite) or OpenStreetMap tiles.
     */
    fun buildTrailMapHtml(
        trail: List<LocationPoint>,
        satellite: Boolean,
    ): String {
        val latest = trail.lastOrNull()
        val centerLat = (latest?.lat ?: -3.3822).coerceIn(-85.0, 85.0)
        val centerLng = (latest?.lng ?: 29.3644).coerceIn(-180.0, 180.0)
        val startZoom = when {
            trail.size >= 2 -> 15
            latest != null -> 16
            else -> 6
        }
        val tileTemplate = if (satellite) {
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
        } else {
            "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
        }
        val badge = if (satellite) "SATELLITE" else "MAP"
        val ptsJson = JSONArray().apply {
            trail.takeLast(200).forEach { p ->
                put(
                    JSONObject().apply {
                        put("lat", p.lat)
                        put("lng", p.lng)
                    }
                )
            }
        }.toString()
        val statusText = if (latest != null) {
            String.format(Locale.US, "%d ahantu · %.5f, %.5f", trail.size, latest.lat, latest.lng)
        } else {
            "Nta GPS irafatwa — fyonda Tangura"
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
                #tiles, #trailCanvas { position: absolute; inset: 0; width: 100%; height: 100%; }
                .tile { position: absolute; width: 256px; height: 256px; border: 0; user-select: none; -webkit-user-drag: none; }
                #trailCanvas { z-index: 8; pointer-events: none; }
                #badge {
                  position: absolute; top: 8px; left: 8px; z-index: 20;
                  background: rgba(4,19,54,0.85); color: #FFD54F; font-size: 10px; font-weight: 700;
                  padding: 4px 8px; border-radius: 99px; border: 1px solid rgba(255,213,79,0.7);
                  letter-spacing: 0.6px;
                }
                #coords {
                  position: absolute; bottom: 8px; left: 8px; right: 50px; z-index: 20;
                  background: rgba(4,19,54,0.82); color: #E2E8F0; font-size: 10.5px;
                  padding: 4px 8px; border-radius: 8px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
                }
                #zoom {
                  position: absolute; right: 8px; bottom: 8px; z-index: 20; display: flex; flex-direction: column; gap: 5px;
                }
                .zbtn {
                  width: 32px; height: 32px; border-radius: 8px; border: 1px solid rgba(255,213,79,0.65);
                  background: rgba(4,19,54,0.88); color: #FFFFFF; font-size: 17px; font-weight: bold;
                }
              </style>
            </head>
            <body>
              <div id="map">
                <div id="tiles"></div>
                <canvas id="trailCanvas"></canvas>
                <div id="badge">$badge</div>
                <div id="coords">$statusText</div>
                <div id="zoom">
                  <button class="zbtn" onclick="chgZoom(1)">+</button>
                  <button class="zbtn" onclick="chgZoom(-1)">-</button>
                </div>
              </div>
              <script>
                var lat = $centerLat, lng = $centerLng, z = $startZoom;
                var tpl = "$tileTemplate";
                var pts = $ptsJson;
                function lng2x(lo, zoom) { return ((lo + 180) / 360) * Math.pow(2, zoom); }
                function lat2y(la, zoom) {
                  var r = Math.max(-85, Math.min(85, la)) * Math.PI / 180;
                  return (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2 * Math.pow(2, zoom);
                }
                function render() {
                  var el = document.getElementById('tiles');
                  var cv = document.getElementById('trailCanvas');
                  var w = window.innerWidth || 320, h = window.innerHeight || 280;
                  cv.width = w; cv.height = h;
                  var n = Math.pow(2, z);
                  var cx = lng2x(lng, z), cy = lat2y(lat, z);
                  var tx0 = Math.floor(cx), ty0 = Math.floor(cy);
                  var offX = (cx - tx0) * 256, offY = (cy - ty0) * 256;
                  var html = '';
                  for (var dx = -2; dx <= 2; dx++) {
                    for (var dy = -2; dy <= 2; dy++) {
                      var tx = ((tx0 + dx) % n + n) % n;
                      var ty = ty0 + dy;
                      if (ty < 0 || ty >= n) continue;
                      var left = Math.round(w / 2 - offX + dx * 256);
                      var top = Math.round(h / 2 - offY + dy * 256);
                      if (left > w || top > h || left + 256 < 0 || top + 256 < 0) continue;
                      var src = tpl.replace('{z}', z).replace('{x}', tx).replace('{y}', ty);
                      html += '<img class="tile" src="' + src + '" style="left:' + left + 'px;top:' + top + 'px;" />';
                    }
                  }
                  el.innerHTML = html;

                  var ctx = cv.getContext('2d');
                  ctx.clearRect(0, 0, w, h);
                  if (!pts || pts.length === 0) return;

                  function toPx(p) {
                    return {
                      x: w / 2 + (lng2x(p.lng, z) - cx) * 256,
                      y: h / 2 + (lat2y(p.lat, z) - cy) * 256
                    };
                  }

                  if (pts.length >= 2) {
                    ctx.beginPath();
                    ctx.strokeStyle = '#FFD54F';
                    ctx.lineWidth = 4;
                    ctx.lineJoin = 'round';
                    ctx.lineCap = 'round';
                    for (var i = 0; i < pts.length; i++) {
                      var q = toPx(pts[i]);
                      if (i === 0) ctx.moveTo(q.x, q.y); else ctx.lineTo(q.x, q.y);
                    }
                    ctx.stroke();
                  }

                  for (var j = 0; j < pts.length; j++) {
                    var mp = toPx(pts[j]);
                    var isLast = (j === pts.length - 1);
                    ctx.beginPath();
                    ctx.arc(mp.x, mp.y, isLast ? 8 : 4, 0, Math.PI * 2);
                    ctx.fillStyle = isLast ? '#34D399' : '#FFD54F';
                    ctx.fill();
                    ctx.lineWidth = isLast ? 3 : 1.5;
                    ctx.strokeStyle = '#041336';
                    ctx.stroke();
                  }
                }
                function chgZoom(d) { z = Math.max(3, Math.min(18, z + d)); render(); }
                window.addEventListener('resize', render);
                render();
              </script>
            </body>
            </html>
        """.trimIndent()
    }
}
