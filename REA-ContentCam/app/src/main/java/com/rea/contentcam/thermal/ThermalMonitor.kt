package com.rea.contentcam.thermal

import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.rea.contentcam.model.ThermalTier

/**
 * Monitors Android PowerManager thermal status (API 29+) so REA ContentCam
 * proactively steps down resolution/fps/bitrate BEFORE Snapdragon 888 thermal
 * throttling drops frames or halts the MediaCodec encoders.
 */
class ThermalMonitor(context: Context) {

    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private var listener: PowerManager.OnThermalStatusChangedListener? = null

    fun start(onThermalChanged: (ThermalTier) -> Unit) {
        onThermalChanged(mapStatus(powerManager.currentThermalStatus))
        val cb = PowerManager.OnThermalStatusChangedListener { status ->
            onThermalChanged(mapStatus(status))
        }
        listener = cb
        powerManager.addThermalStatusListener(cb)
    }

    fun stop() {
        listener?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                powerManager.removeThermalStatusListener(it)
            }
        }
        listener = null
    }

    private fun mapStatus(status: Int): ThermalTier {
        return when (status) {
            PowerManager.THERMAL_STATUS_NONE -> ThermalTier.NOMINAL
            PowerManager.THERMAL_STATUS_LIGHT -> ThermalTier.LIGHT
            PowerManager.THERMAL_STATUS_MODERATE -> ThermalTier.MODERATE
            PowerManager.THERMAL_STATUS_SEVERE -> ThermalTier.SEVERE
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN -> ThermalTier.CRITICAL
            else -> ThermalTier.NOMINAL
        }
    }
}
