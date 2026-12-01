package com.rea.contentcam.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import com.rea.contentcam.MainActivity
import com.rea.contentcam.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Foreground service keeping CameraX, OpenGL ES compositor, AudioRecord, and dual MediaCodec
 * pipelines alive even if MIUI throttles background processes or the screen dims.
 */
class RecordingForegroundService : LifecycleService() {

    inner class LocalBinder : Binder() {
        fun getService(): RecordingForegroundService = this@RecordingForegroundService
    }

    private val binder = LocalBinder()
    private val _serviceActions = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val serviceActions = _serviceActions.asSharedFlow()

    override fun onBind(intent: Intent): IBinder {
        super.onBind(intent)
        return binder
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> promoteToForeground("00:00", isPaused = false)
            ACTION_UPDATE -> {
                val elapsed = intent.getStringExtra(EXTRA_ELAPSED) ?: "00:00"
                val paused = intent.getBooleanExtra(EXTRA_PAUSED, false)
                promoteToForeground(elapsed, paused)
            }
            ACTION_TOGGLE_PAUSE -> _serviceActions.tryEmit(ACTION_TOGGLE_PAUSE)
            ACTION_STOP_FROM_NOTIF -> _serviceActions.tryEmit(ACTION_STOP_FROM_NOTIF)
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun promoteToForeground(elapsedText: String, isPaused: Boolean) {
        val notification = buildNotification(elapsedText, isPaused)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(elapsedText: String, isPaused: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RecordingForegroundService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, RecordingForegroundService::class.java).setAction(ACTION_STOP_FROM_NOTIF),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val title = if (isPaused) {
            getString(R.string.notif_recording_paused)
        } else {
            getString(R.string.notif_recording_title)
        }

        return NotificationCompat.Builder(this, getString(R.string.notif_channel_id))
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle(title)
            .setContentText("Elapsed: $elapsedText · Saving to Movies/REA ContentCam")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(
                0,
                if (isPaused) "Resume" else "Pause",
                pauseIntent
            )
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    companion object {
        const val NOTIFICATION_ID = 4110
        const val ACTION_START = "com.rea.contentcam.START_FGS"
        const val ACTION_UPDATE = "com.rea.contentcam.UPDATE_FGS"
        const val ACTION_STOP = "com.rea.contentcam.STOP_FGS"
        const val ACTION_TOGGLE_PAUSE = "com.rea.contentcam.TOGGLE_PAUSE"
        const val ACTION_STOP_FROM_NOTIF = "com.rea.contentcam.STOP_FROM_NOTIF"
        const val EXTRA_ELAPSED = "elapsed"
        const val EXTRA_PAUSED = "paused"
    }
}
