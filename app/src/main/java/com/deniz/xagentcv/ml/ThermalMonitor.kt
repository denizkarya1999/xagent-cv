package com.deniz.xagentcv.ml

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Follows the device's thermal status (Android 10 and later; older versions always report "none").
 *
 * At `THERMAL_STATUS_MODERATE` or worse the app slows down: YOLO runs every 2 seconds, automatic VLM
 * runs pause and "Cooling down" is shown. Everything resumes when the status drops below moderate.
 */
class ThermalMonitor(context: Context) {
    private val powerManager = context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager

    private val _status = MutableStateFlow(STATUS_NONE)
    val status: StateFlow<Int> = _status.asStateFlow()

    private var listener: PowerManager.OnThermalStatusChangedListener? = null

    fun start() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || listener != null) return
        _status.value = powerManager.currentThermalStatus
        val created = PowerManager.OnThermalStatusChangedListener { status ->
            Log.i(TAG, "Thermal status $status (${name(status)})")
            _status.value = status
        }
        listener = created
        powerManager.addThermalStatusListener(created)
    }

    fun stop() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        listener?.let(powerManager::removeThermalStatusListener)
        listener = null
    }

    companion object {
        private const val TAG = "XAgentThermal"
        const val STATUS_NONE = 0
        const val STATUS_MODERATE = 2

        fun isCooling(status: Int): Boolean = status >= STATUS_MODERATE

        fun name(status: Int): String = when (status) {
            0 -> "none"
            1 -> "light"
            2 -> "moderate"
            3 -> "severe"
            4 -> "critical"
            5 -> "emergency"
            6 -> "shutdown"
            else -> "unknown"
        }
    }
}
