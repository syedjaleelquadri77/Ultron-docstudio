package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

private const val TAG = "DocBackgroundService"

/**
 * Google Play-compliant dataSync Foreground Service that keeps long-running
 * documentary AI production, Gemini image rendering, and H.264 MP4 stitching alive
 * cleanly when the user minimizes the app or locks their screen.
 */
class DocumentaryBackgroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                releaseWakeLock()
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE)?.ifBlank { null }
                    ?: "Ultron DocStudio — Working in Background"
                val detail = intent?.getStringExtra(EXTRA_DETAIL)?.ifBlank { null }
                    ?: "Producing documentary frames and voiceover..."
                val progressPct = intent?.getIntExtra(EXTRA_PROGRESS_PCT, -1) ?: -1

                acquireBoundedWakeLock()
                val notification = buildNotification(title, detail, progressPct)
                try {
                    val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    } else {
                        0
                    }
                    ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
                } catch (e: Exception) {
                    Log.w(TAG, "Unable to elevate to foreground service (graceful fallback)", e)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    private fun acquireBoundedWakeLock() {
        try {
            val current = wakeLock
            if (current == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "UltronDocStudio::ProductionWakeLock")
                wl.setReferenceCounted(false)
                wl.acquire(45 * 60 * 1000L) // Bounded 45-minute safety ceiling
                wakeLock = wl
            } else if (!current.isHeld) {
                current.acquire(45 * 60 * 1000L)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Partial wake lock unavailable", e)
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let { wl ->
                if (wl.isHeld) wl.release()
            }
        } catch (_: Exception) {
        } finally {
            wakeLock = null
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Documentary Background Production",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows live progress while Ultron DocStudio generates scripts, Gemini images, voiceovers, or renders MP4 videos in the background."
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, detail: String, progressPct: Int): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        val contentPending = PendingIntent.getActivity(this, 1001, openIntent, pendingFlags)

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(contentPending)

        if (progressPct in 0..100) {
            builder.setProgress(100, progressPct, false)
        } else {
            builder.setProgress(100, 0, true)
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "ultron_docstudio_background_work"
        private const val NOTIFICATION_ID = 4109
        private const val ACTION_START_OR_UPDATE = "com.example.service.ACTION_START_OR_UPDATE"
        private const val ACTION_STOP = "com.example.service.ACTION_STOP"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_DETAIL = "extra_detail"
        private const val EXTRA_PROGRESS_PCT = "extra_progress_pct"

        fun startOrUpdate(context: Context, title: String, detail: String, progressFraction: Float) {
            val appCtx = context.applicationContext
            val pct = (progressFraction.coerceIn(0f, 1f) * 100f).toInt()
            val intent = Intent(appCtx, DocumentaryBackgroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_DETAIL, detail)
                putExtra(EXTRA_PROGRESS_PCT, pct)
            }
            try {
                ContextCompat.startForegroundService(appCtx, intent)
            } catch (e: Exception) {
                Log.w(TAG, "startForegroundService deferred/skipped: ${e.localizedMessage}")
            }
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, DocumentaryBackgroundService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                appCtx.stopService(intent)
            } catch (e: Exception) {
                Log.w(TAG, "stopService skipped: ${e.localizedMessage}")
            }
        }
    }
}
