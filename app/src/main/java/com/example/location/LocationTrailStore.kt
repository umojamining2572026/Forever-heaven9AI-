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
    private const val KEY_MAP_MODE = "trail_map_mode"
    private const val KEY_SESSION_EXPIRES_MS = "trail_session_expires_ms"
    private const val MAX_POINTS = 500
    const val SESSION_DURATION_MS = 12L * 60L * 60L * 1000L // 12 hours max opt-in session
    const val MAP_MODE_OFFLINE = "offline"
    const val MAP_MODE_SATELLITE = "satellite"
    const val MAP_MODE_MAP = "map"
    const val MIN_MOVE_METERS = 20.0
    const val MIN_TIME_GAP_MS = 5L * 60L * 1000L

    private val _points = MutableStateFlow<List<LocationPoint>>(emptyList())
    val points: StateFlow<List<LocationPoint>> = _points.asStateFlow()

    private val _isTracking = MutableStateFlow(false)
    val isTracking: StateFlow<Boolean> = _isTracking.asStateFlow()

    private val _sessionExpiresAtMs = MutableStateFlow(0L)
    val sessionExpiresAtMs: StateFlow<Long> = _sessionExpiresAtMs.asStateFlow()

    @Volatile
    private var hydrated = false

    fun hydrate(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!hydrated || _points.value.isEmpty()) {
            val raw = prefs.getString(KEY_POINTS_JSON, "[]").orEmpty()
            _points.value = parsePoints(raw)
        }
        val savedExpiry = prefs.getLong(KEY_SESSION_EXPIRES_MS, 0L)
        if (savedExpiry > System.currentTimeMillis()) {
            _sessionExpiresAtMs.value = savedExpiry
        } else if (savedExpiry != 0L) {
            _sessionExpiresAtMs.value = 0L
            prefs.edit().remove(KEY_SESSION_EXPIRES_MS).apply()
        }
        hydrated = true
    }

    fun startSession(
        context: Context,
        durationMs: Long = SESSION_DURATION_MS,
        preserveActiveExpiry: Boolean = true,
    ): Long {
        val now = System.currentTimeMillis()
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getLong(KEY_SESSION_EXPIRES_MS, 0L)
        val expiresAt = if (preserveActiveExpiry && existing > now + 60_000L) {
            existing
        } else {
            now + durationMs.coerceIn(60_000L, SESSION_DURATION_MS)
        }
        prefs.edit().putLong(KEY_SESSION_EXPIRES_MS, expiresAt).apply()
        _sessionExpiresAtMs.value = expiresAt
        _isTracking.value = true
        return expiresAt
    }

    fun endSession(context: Context) {
        _isTracking.value = false
        _sessionExpiresAtMs.value = 0L
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_SESSION_EXPIRES_MS)
            .apply()
    }

    fun remainingSessionMs(nowMs: Long = System.currentTimeMillis()): Long {
        val exp = _sessionExpiresAtMs.value
        if (exp <= nowMs) return 0L
        return exp - nowMs
    }

    fun formatRemainingDuration(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalMinutes = ((clamped + 59_999L) / 60_000L).toInt()
        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        return when {
            hours > 0 -> String.format(Locale.US, "%dh %02dm", hours, mins)
            else -> String.format(Locale.US, "%dm", mins)
        }
    }

    fun getMapMode(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_MAP_MODE, null)
        if (saved == MAP_MODE_OFFLINE || saved == MAP_MODE_SATELLITE || saved == MAP_MODE_MAP) {
            return saved
        }
        return if (prefs.getBoolean(KEY_SATELLITE, true)) MAP_MODE_SATELLITE else MAP_MODE_MAP
    }

    fun setMapMode(context: Context, mode: String) {
        val clean = when (mode) {
            MAP_MODE_OFFLINE, MAP_MODE_MAP -> mode
            else -> MAP_MODE_SATELLITE
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MAP_MODE, clean)
            .putBoolean(KEY_SATELLITE, clean == MAP_MODE_SATELLITE)
            .apply()
    }

    fun isSatelliteMode(context: Context): Boolean =
        getMapMode(context) == MAP_MODE_SATELLITE

    fun setSatelliteMode(context: Context, satellite: Boolean) {
        setMapMode(context, if (satellite) MAP_MODE_SATELLITE else MAP_MODE_MAP)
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
     * Pure HTML/Canvas slippy-tile + offline radar/grid map drawing the user's real GPS trail
     * (gold polyline + markers + compass + scale bar) with full zoom (+/-, pinch) and pan support.
     * In offlineOnly mode, zero network tile requests are made so it renders instantaneously offline.
     */
    fun buildTrailMapHtml(
        trail: List<LocationPoint>,
        satellite: Boolean,
        offlineOnly: Boolean = false,
        initialZoom: Int? = null,
    ): String {
        val latest = trail.lastOrNull()
        val centerLat = (latest?.lat ?: -3.3822).coerceIn(-85.0, 85.0)
        val centerLng = (latest?.lng ?: 29.3644).coerceIn(-180.0, 180.0)
        val startZoom = (initialZoom ?: when {
            trail.size >= 2 -> 15
            latest != null -> 16
            else -> 7
        }).coerceIn(3, 19)
        val tileTemplate = when {
            offlineOnly -> ""
            satellite -> "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
            else -> "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
        }
        val badge = when {
            offlineOnly -> "OFFLINE GPS"
            satellite -> "SATELLITE"
            else -> "MAP"
        }
        val ptsJson = JSONArray().apply {
            trail.takeLast(300).forEach { p ->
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
                * { box-sizing: border-box; margin: 0; padding: 0; -webkit-tap-highlight-color: transparent; }
                html, body, #map { width: 100%; height: 100%; overflow: hidden; background: #041336; font-family: sans-serif; touch-action: none; }
                #gridCanvas { position: absolute; inset: 0; width: 100%; height: 100%; z-index: 2; pointer-events: none; }
                #tiles { position: absolute; inset: 0; width: 100%; height: 100%; z-index: 4; }
                .tile { position: absolute; width: 256px; height: 256px; border: 0; user-select: none; -webkit-user-drag: none; }
                #trailCanvas { position: absolute; inset: 0; width: 100%; height: 100%; z-index: 8; pointer-events: none; }
                #badge {
                  position: absolute; top: 8px; left: 8px; z-index: 20;
                  background: rgba(4,19,54,0.88); color: #FFD54F; font-size: 10px; font-weight: 700;
                  padding: 4px 8px; border-radius: 99px; border: 1px solid rgba(255,213,79,0.75);
                  letter-spacing: 0.6px;
                }
                #compass {
                  position: absolute; top: 8px; right: 8px; z-index: 20;
                  width: 30px; height: 30px; border-radius: 50%;
                  background: rgba(4,19,54,0.88); border: 1px solid rgba(56,189,248,0.65);
                  color: #FFD54F; font-size: 11px; font-weight: 800;
                  display: flex; align-items: center; justify-content: center;
                }
                #coords {
                  position: absolute; bottom: 8px; left: 8px; right: 56px; z-index: 20;
                  background: rgba(4,19,54,0.86); color: #E2E8F0; font-size: 10.5px;
                  padding: 4px 8px; border-radius: 8px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
                }
                #scaleBar {
                  position: absolute; bottom: 36px; left: 8px; z-index: 20;
                  background: rgba(4,19,54,0.78); color: #93C5FD; font-size: 9.5px; font-weight: 700;
                  padding: 2px 6px; border-radius: 4px; border-bottom: 2px solid #FFD54F;
                }
                #zoom {
                  position: absolute; right: 8px; bottom: 8px; z-index: 20; display: flex; flex-direction: column; gap: 5px;
                }
                .zbtn {
                  width: 36px; height: 36px; border-radius: 10px; border: 1.2px solid rgba(255,213,79,0.8);
                  background: rgba(4,19,54,0.92); color: #FFFFFF; font-size: 18px; font-weight: bold;
                }
                .zbtn-sm { font-size: 12px; color: #38BDF8; }
              </style>
            </head>
            <body>
              <div id="map">
                <canvas id="gridCanvas"></canvas>
                <div id="tiles"></div>
                <canvas id="trailCanvas"></canvas>
                <div id="badge">$badge</div>
                <div id="compass">N</div>
                <div id="scaleBar">1 km</div>
                <div id="coords">$statusText</div>
                <div id="zoom">
                  <button class="zbtn" onclick="chgZoom(1)">+</button>
                  <button class="zbtn" onclick="chgZoom(-1)">-</button>
                  <button class="zbtn zbtn-sm" onclick="fitTrail()">◎</button>
                </div>
              </div>
              <script>
                var lat = $centerLat, lng = $centerLng, z = $startZoom;
                var tpl = "$tileTemplate";
                var pts = $ptsJson;
                var mapEl = document.getElementById('map');

                function lng2x(lo, zoom) { return ((lo + 180) / 360) * Math.pow(2, zoom); }
                function x2lng(x, zoom) { return (x / Math.pow(2, zoom)) * 360 - 180; }
                function lat2y(la, zoom) {
                  var r = Math.max(-85, Math.min(85, la)) * Math.PI / 180;
                  return (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2 * Math.pow(2, zoom);
                }
                function y2lat(y, zoom) {
                  var n = Math.PI - 2 * Math.PI * y / Math.pow(2, zoom);
                  return 180 / Math.PI * Math.atan(0.5 * (Math.exp(n) - Math.exp(-n)));
                }
                function metersPerPx(la, zoom) {
                  return 156543.03392 * Math.cos(la * Math.PI / 180) / Math.pow(2, zoom);
                }
                function drawOfflineGrid(gcv, w, h) {
                  gcv.width = w; gcv.height = h;
                  var g = gcv.getContext('2d');
                  var bg = g.createRadialGradient(w / 2, h / 2, 16, w / 2, h / 2, Math.max(w, h) * 0.72);
                  bg.addColorStop(0, '#0B2A6B');
                  bg.addColorStop(1, '#030E29');
                  g.fillStyle = bg;
                  g.fillRect(0, 0, w, h);

                  var step = 48;
                  g.strokeStyle = 'rgba(56, 189, 248, 0.16)';
                  g.lineWidth = 1;
                  for (var gx = (w / 2) % step; gx < w; gx += step) {
                    g.beginPath(); g.moveTo(gx, 0); g.lineTo(gx, h); g.stroke();
                  }
                  for (var gy = (h / 2) % step; gy < h; gy += step) {
                    g.beginPath(); g.moveTo(0, gy); g.lineTo(w, gy); g.stroke();
                  }
                  g.strokeStyle = 'rgba(255, 213, 79, 0.14)';
                  [step, step * 2.2, step * 3.5].forEach(function(r) {
                    g.beginPath(); g.arc(w / 2, h / 2, r, 0, Math.PI * 2); g.stroke();
                  });
                }
                function updateScale(w) {
                  var mpp = metersPerPx(lat, z);
                  var m60 = mpp * 68;
                  var label = m60 >= 1000 ? (m60 / 1000).toFixed(m60 >= 10000 ? 0 : 1) + ' km' : Math.max(5, Math.round(m60 / 5) * 5) + ' m';
                  document.getElementById('scaleBar').textContent = label + ' · Z' + z;
                }
                function render() {
                  var gcv = document.getElementById('gridCanvas');
                  var el = document.getElementById('tiles');
                  var cv = document.getElementById('trailCanvas');
                  var w = window.innerWidth || 320, h = window.innerHeight || 280;
                  drawOfflineGrid(gcv, w, h);
                  updateScale(w);
                  cv.width = w; cv.height = h;
                  var n = Math.pow(2, z);
                  var cx = lng2x(lng, z), cy = lat2y(lat, z);
                  if (tpl) {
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
                        html += '<img class="tile" src="' + src + '" onerror="this.style.display=\'none\'" style="left:' + left + 'px;top:' + top + 'px;" />';
                      }
                    }
                    el.innerHTML = html;
                  } else {
                    el.innerHTML = '';
                  }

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
                    ctx.strokeStyle = 'rgba(255, 213, 79, 0.35)';
                    ctx.lineWidth = 8;
                    ctx.lineJoin = 'round';
                    ctx.lineCap = 'round';
                    for (var k = 0; k < pts.length; k++) {
                      var qk = toPx(pts[k]);
                      if (k === 0) ctx.moveTo(qk.x, qk.y); else ctx.lineTo(qk.x, qk.y);
                    }
                    ctx.stroke();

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
                    var isFirst = (j === 0 && pts.length > 1);
                    if (isLast) {
                      ctx.beginPath();
                      ctx.arc(mp.x, mp.y, 15, 0, Math.PI * 2);
                      ctx.fillStyle = 'rgba(52, 211, 153, 0.25)';
                      ctx.fill();
                    }
                    ctx.beginPath();
                    ctx.arc(mp.x, mp.y, isLast ? 8 : (isFirst ? 6 : 3.5), 0, Math.PI * 2);
                    ctx.fillStyle = isLast ? '#34D399' : (isFirst ? '#38BDF8' : '#FFD54F');
                    ctx.fill();
                    ctx.lineWidth = isLast ? 3 : 1.5;
                    ctx.strokeStyle = '#041336';
                    ctx.stroke();
                  }
                }
                function chgZoom(d) { z = Math.max(3, Math.min(19, z + d)); render(); }
                function fitTrail() {
                  if (!pts || pts.length === 0) return;
                  if (pts.length === 1) { lat = pts[0].lat; lng = pts[0].lng; z = 16; render(); return; }
                  var minLa = 90, maxLa = -90, minLo = 180, maxLo = -180;
                  for (var i = 0; i < pts.length; i++) {
                    minLa = Math.min(minLa, pts[i].lat); maxLa = Math.max(maxLa, pts[i].lat);
                    minLo = Math.min(minLo, pts[i].lng); maxLo = Math.max(maxLo, pts[i].lng);
                  }
                  lat = (minLa + maxLa) / 2;
                  lng = (minLo + maxLo) / 2;
                  var span = Math.max(maxLa - minLa, maxLo - minLo);
                  z = span < 0.002 ? 17 : span < 0.008 ? 16 : span < 0.025 ? 14 : span < 0.08 ? 12 : span < 0.3 ? 10 : 8;
                  render();
                }

                // Touch pan + two-finger pinch-to-zoom
                var dragging = false, lastX = 0, lastY = 0, pinchDist = 0;
                mapEl.addEventListener('touchstart', function(e) {
                  if (e.target && e.target.tagName === 'BUTTON') return;
                  if (e.touches.length === 1) {
                    dragging = true;
                    lastX = e.touches[0].clientX;
                    lastY = e.touches[0].clientY;
                  } else if (e.touches.length === 2) {
                    dragging = false;
                    var dx = e.touches[0].clientX - e.touches[1].clientX;
                    var dy = e.touches[0].clientY - e.touches[1].clientY;
                    pinchDist = Math.hypot(dx, dy);
                  }
                }, { passive: true });
                mapEl.addEventListener('touchmove', function(e) {
                  if (e.touches.length === 1 && dragging) {
                    var nx = e.touches[0].clientX, ny = e.touches[0].clientY;
                    var dx = nx - lastX, dy = ny - lastY;
                    lastX = nx; lastY = ny;
                    var cx = lng2x(lng, z) - dx / 256;
                    var cy = lat2y(lat, z) - dy / 256;
                    lng = Math.max(-180, Math.min(180, x2lng(cx, z)));
                    lat = Math.max(-85, Math.min(85, y2lat(cy, z)));
                    render();
                  } else if (e.touches.length === 2 && pinchDist > 0) {
                    var pdx = e.touches[0].clientX - e.touches[1].clientX;
                    var pdy = e.touches[0].clientY - e.touches[1].clientY;
                    var nd = Math.hypot(pdx, pdy);
                    if (nd > pinchDist * 1.28) { pinchDist = nd; chgZoom(1); }
                    else if (nd < pinchDist * 0.78) { pinchDist = nd; chgZoom(-1); }
                  }
                }, { passive: true });
                mapEl.addEventListener('touchend', function() { dragging = false; pinchDist = 0; }, { passive: true });
                window.addEventListener('resize', render);
                render();
              </script>
            </body>
            </html>
        """.trimIndent()
    }
}
