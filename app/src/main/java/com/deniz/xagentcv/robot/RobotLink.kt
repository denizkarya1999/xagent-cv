package com.deniz.xagentcv.robot

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The single place where a decided action leaves the app.
 *
 * [onAction] is called once for every decision in Live mode, including the standard `ERROR` when
 * the VLM fails. File mode never calls it: it only shows the decision. Put the code that talks to your robot
 * (Bluetooth, USB serial, Wi-Fi, ...) inside [onAction] or set [handler].
 * It is called on a background thread, never on the main thread.
 */
object RobotLink {
    private const val TAG = "XAgentRobot"

    data class Sent(val action: String, val count: Long)

    /** Optional hook, for example `RobotLink.handler = { action -> serial.write(action) }`. */
    @Volatile
    var handler: ((String) -> Unit)? = null

    private val _lastSent = MutableStateFlow<Sent?>(null)
    val lastSent: StateFlow<Sent?> = _lastSent.asStateFlow()

    fun onAction(action: String) {
        Log.i(TAG, "onAction($action)")
        _lastSent.value = Sent(action, (_lastSent.value?.count ?: 0) + 1)
        try {
            handler?.invoke(action)
        } catch (t: Throwable) {
            Log.e(TAG, "Robot handler failed for $action", t)
        }
    }
}
