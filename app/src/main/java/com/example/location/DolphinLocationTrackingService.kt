package com.example.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Play-policy compliant opt-in foreground location tracker.
 * Runs ONLY when the user explicitly taps "Tangura Gukurikirana" and stops immediately on "Hagarika".
 */
class DolphinLocationTrackingService : Service(), LocationListener {

    private var locationManager: LocationManager? = null
    private var updatesRegistered = false

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(LocationManager::class.java)
        ensureChannel()
        LocationTrailStore.hydrate(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always enter foreground immediately on Android 8+ to prevent ForegroundServiceDidNotStartInTimeException
        val fgOk = startForegroundSafe()
        if (intent?.action == ACTION_STOP) {
            stopTrackingCleanly()
            stopForegroundCleanly()
            stopSelf()
            return START_NOT_STICKY
        }
        if (!fgOk || !hasLocationPermission(this)) {
            Log.w(TAG, "Cannot start location tracking (fgOk=$fgOk, hasPerm=${hasLocationPermission(this)})")
            stopTrackingCleanly()
            stopForegroundCleanly()
            stopSelf()
            return START_NOT_STICKY
        }
        startLocationUpdates()
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        val lm = locationManager ?: return
        if (updatesRegistered) return
        val fineGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val providers = buildList {
            if (fineGranted && runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)) {
                add(LocationManager.NETWORK_PROVIDER)
            }
            if (isEmpty() && fineGranted) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (isEmpty()) {
                add(LocationManager.NETWORK_PROVIDER)
            }
        }

        // Capture last known position right away so the map immediately centers on the user
        var bestLast: Location? = null
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (bestLast == null || loc.time > bestLast.time) bestLast = loc
        }
        bestLast?.let { loc ->
            LocationTrailStore.recordPoint(
                context = applicationContext,
                point = LocationPoint(
                    lat = loc.latitude,
                    lng = loc.longitude,
                    accuracyM = if (loc.hasAccuracy()) loc.accuracy else 0f,
                    timestampMs = loc.time.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    speedMps = if (loc.hasSpeed()) loc.speed else 0f,
                ),
            )
        }

        var attachedAny = false
        for (provider in providers) {
            val ok = runCatching {
                lm.requestLocationUpdates(
                    provider,
                    UPDATE_INTERVAL_MS,
                    UPDATE_MIN_DISTANCE_M,
                    this,
                    Looper.getMainLooper(),
                )
                true
            }.onFailure { err ->
                Log.w(TAG, "Failed requesting updates from $provider: ${err.message}")
            }.getOrDefault(false)
            if (ok) attachedAny = true
        }
        updatesRegistered = attachedAny
        LocationTrailStore.setTracking(attachedAny)
        if (!attachedAny) {
            stopForegroundCleanly()
            stopSelf()
        }
    }

    override fun onLocationChanged(location: Location) {
        if (!LocationTrailStore.isValidCoord(location.latitude, location.longitude)) return
        LocationTrailStore.recordPoint(
            context = applicationContext,
            point = LocationPoint(
                lat = location.latitude,
                lng = location.longitude,
                accuracyM = if (location.hasAccuracy()) location.accuracy else 0f,
                timestampMs = location.time.takeIf { it > 0L } ?: System.currentTimeMillis(),
                speedMps = if (location.hasSpeed()) location.speed else 0f,
            ),
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = Unit

    override fun onDestroy() {
        stopTrackingCleanly()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun stopTrackingCleanly() {
        if (updatesRegistered) {
            runCatching { locationManager?.removeUpdates(this) }
            updatesRegistered = false
        }
        LocationTrailStore.setTracking(false)
    }

    private fun startForegroundSafe(): Boolean {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DolphinLocationTrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_fh)
            .setContentTitle("Dolphin GPS · Inzira Yawe")
            .setContentText("Ndiko ndakurikirana aho ugiye (kuri telefone yawe gusa).")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .addAction(0, "Hagarika", stopIntent)
            .build()

        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(NOTIF_ID, notif)
            }
            true
        }.onFailure { err ->
            Log.e(TAG, "Failed starting location foreground service", err)
        }.getOrDefault(false)
    }

    private fun stopForegroundCleanly() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        runCatching { getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID) }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Dolphin GPS Route Tracker",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Ongoing notification while Dolphin records your personal route."
                    setShowBadge(false)
                }
            )
        }
    }

    companion object {
        private const val TAG = "DolphinLocTrackSvc"
        private const val CHANNEL_ID = "dolphin_location_tracker_channel"
        private const val NOTIF_ID = 9077
        private const val UPDATE_INTERVAL_MS = 10_000L
        private const val UPDATE_MIN_DISTANCE_M = 15f

        const val ACTION_START = "com.example.location.ACTION_START"
        const val ACTION_STOP = "com.example.location.ACTION_STOP"

        fun hasLocationPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun start(context: Context): Boolean {
            if (!hasLocationPermission(context)) return false
            val intent = Intent(context, DolphinLocationTrackingService::class.java).apply {
                action = ACTION_START
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.onFailure { err ->
                Log.w(TAG, "Could not start tracking service: ${err.message}")
            }.getOrDefault(false)
        }

        fun stop(context: Context) {
            val intent = Intent(context, DolphinLocationTrackingService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.stopService(intent) }
            LocationTrailStore.setTracking(false)
        }
    }
}
