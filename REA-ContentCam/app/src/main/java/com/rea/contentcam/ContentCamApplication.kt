package com.rea.contentcam

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class ContentCamApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(
            getString(R.string.notif_channel_id),
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps dual-camera recording and encoders active in the background."
            setShowBadge(false)
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }
}
